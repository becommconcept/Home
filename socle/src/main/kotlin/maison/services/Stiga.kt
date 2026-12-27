package maison.services

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.UnknownHostException
import java.security.KeyFactory
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.UUID
import javax.net.ssl.KeyManager
import maison.regles.Alertes
import maison.socle.Doc
import maison.socle.Noeud

/** Lecture et écriture minimales du format compact des messages de la tondeuse. */
internal object Compact {
    fun ecrire(vararg champs: Pair<Int, Any>): ByteArray = ByteArrayOutputStream().apply {
        champs.forEach { (n, v) ->
            when (v) { is Int -> { nombre(n shl 3); nombre(v) }; is ByteArray -> { nombre(n shl 3 or 2); nombre(v.size); write(v) }; else -> error("type") }
        }
    }.toByteArray()

    private fun ByteArrayOutputStream.nombre(v: Int) { var r = v; while (r > 127) { write(r and 127 or 128); r = r ushr 7 }; write(r) }

    /** Champs entiers et groupes seulement ; les autres sont sautés. */
    fun lire(o: ByteArray): Map<Int, Any> {
        val f = ByteArrayInputStream(o); val m = HashMap<Int, Any>()
        fun nombre(): Long { var r = 0L; var d = 0; while (true) { val b = f.read(); if (b < 0 || d > 63) throw IOException("Message illisible"); r = r or ((b and 127).toLong() shl d); d += 7; if (b < 128) return r } }
        fun sauter(n: Int) { if (n < 0 || f.available() < n) throw IOException("Message illisible"); f.skip(n.toLong()) }
        while (f.available() > 0) {
            val e = nombre().toInt()
            when (e and 7) {
                0 -> m[e ushr 3] = nombre()
                1 -> sauter(8)
                2 -> { val n = nombre().toInt(); if (n < 0 || n > f.available()) throw IOException("Message illisible"); m[e ushr 3] = ByteArray(n).also { f.read(it, 0, n) } }
                5 -> sauter(4)
                else -> throw IOException("Message illisible")
            }
        }
        return m
    }

    fun entier(m: Map<Int, Any>, n: Int) = (m[n] as? Long)?.toInt()
    fun groupe(m: Map<Int, Any>, n: Int) = (m[n] as? ByteArray)?.let { runCatching { lire(it) }.getOrNull() }
}

data class EtatTondeuse(val nom: String, val etat: String, val batterie: Int? = null, val panne: String? = null, val zone: Int? = null, val avancement: Int? = null, val total: Int? = null)

/**
 * Tondeuse Stiga de la série A, par le service de son application. Il n'est pas public : il peut changer sans prévenir.
 * `secrets` : clé du service, puis certificat et clé de liaison de l'application Stiga, donnés à la compilation.
 */
class Stiga(private val coffre: Coffre, private val reseau: Reseau, private val secrets: Secrets, private val prise: Prise = PriseChiffree(coffre, CLE_SERVEUR, secrets.identite(), parHote = true), private val horloge: () -> Long = System::currentTimeMillis) {
    class Secrets(val cle: String, private val certificat: String, private val clePrivee: String) {
        val presents get() = cle.isNotEmpty() && certificat.isNotEmpty()
        internal fun identite(): Array<KeyManager>? = if (!presents) null else runCatching {
            val c = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(Base64.getDecoder().decode(certificat))) as X509Certificate
            val k = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(clePrivee)))
            arrayOf<KeyManager>(IdentiteFixe(c, k))
        }.getOrNull()
    }

    private class Machine(val adresse: String, val nom: String, val serveur: String, val hiberne: Boolean)

    private var jeton: String? = null
    private var recu = 0L
    private var machine: Machine? = null
    private var vue = 0L

    val possible get() = secrets.presents
    val relie get() = coffre.lire(RENOUVELLEMENT) != null

    fun relier(email: String, motDePasse: String) {
        val r = etape("Connexion au compte Stiga") { reseau.appeler(formulaire("https://www.googleapis.com/identitytoolkit/v3/relyingparty/verifyPassword?key=${secrets.cle}", "email" to email.trim(), "password" to motDePasse, "returnSecureToken" to "true")) }
        if (!r.bon) {
            val motif = runCatching { r.objet()["error"]["message"].chaine }.getOrNull().orEmpty()
            throw when {
                "EMAIL_NOT_FOUND" in motif || "INVALID_EMAIL" in motif -> Reconnexion("Stiga ne connaît pas cette adresse e-mail")
                "TOO_MANY" in motif -> Reconnexion("Trop d’essais : Stiga bloque le compte un moment. Réessayez dans une heure")
                "PASSWORD" in motif || "CREDENTIALS" in motif -> Reconnexion("Stiga refuse ce mot de passe. Si vous entrez dans STIGA.GO avec Google ou Apple, créez d’abord un mot de passe avec « Mot de passe oublié »")
                r.code in 400..403 -> Reconnexion("Stiga refuse la connexion" + if (motif.isEmpty()) "" else " (${motif.take(60)})")
                else -> Panne("Connexion au compte Stiga : ${expliquer(Refus(r.code, r.texte))}")
            }
        }
        retenir(r.objet()["idToken"].chaine, r.objet()["refreshToken"].chaine)
        oublierServeurs()
        machine = null
        machine()
    }

    fun oublier() { coffre.garder(RENOUVELLEMENT, null); oublierServeurs(); jeton = null; machine = null }
    private fun oublierServeurs() { PriseChiffree.oublier(coffre, CLE_SERVEUR); (listOf(GENERAL, machine?.serveur) + (1..9).map { GENERAL + it }).filterNotNull().distinct().forEach { PriseChiffree.oublier(coffre, CLE_SERVEUR, adresse(it)) } }
    private fun adresse(serveur: String) = "robot-mqtt-$serveur.stiga.com"

    fun lire(): EtatTondeuse {
        val t = machine()
        return converser(t) { m -> demanderEtat(m, t) } ?: EtatTondeuse(t.nom, if (t.hiberne) HIVER else MUETTE)
    }

    fun commander(action: String): EtatTondeuse {
        val t = machine()
        val ordre = when (action) { LANCER -> 1; ARRETER -> 0; RENTRER -> 4; else -> throw IOException("Demande inconnue") }
        return converser(t) { m ->
            m.publier("${t.adresse}/CMD_ROBOT", Compact.ecrire(1 to ordre, 3 to ordre), sur = true)
            attendre(m, "CMD_ROBOT_ACK/${t.adresse}", 12_000) { a -> if ((Compact.entier(a, 1) ?: 0) != ordre) null else (Compact.entier(a, 2) == 1) }
                .let { if (it != true) throw IOException(if (it == null) "La tondeuse ne répond pas" else "La tondeuse a refusé") }
            // Le temps qu'elle change d'état.
            m.lire(2_000)
            demanderEtat(m, t)
        } ?: EtatTondeuse(t.nom, MUETTE)
    }

    private fun demanderEtat(m: Mqtt, t: Machine): EtatTondeuse? {
        m.publier("${t.adresse}/CMD_ROBOT", Compact.ecrire(1 to 28, 2 to Compact.ecrire(1 to 1, 2 to 1), 3 to 28), sur = true)
        val e = attendre(m, "${t.adresse}/LOG/STATUS", 12_000) { it } ?: return null
        runCatching { m.publier("${t.adresse}/LOG/STATUS/ACK", byteArrayOf(0), sur = true) }
        return comprendre(t.nom, e)
    }

    private fun <T> attendre(m: Mqtt, sujet: String, delai: Int, voir: (Map<Int, Any>) -> T?): T? {
        val fin = System.nanoTime() + delai * 1_000_000L
        while (true) {
            val (s, o) = m.lire(((fin - System.nanoTime()) / 1_000_000).toInt()) ?: return null
            if (s == sujet) runCatching { Compact.lire(o) }.getOrNull()?.let(voir)?.let { return it }
        }
    }

    private fun <T> converser(t: Machine, faire: (Mqtt) -> T): T {
        fun ouvrir(serveur: String) = Mqtt.ouvrir(prise.ouvrir(adresse(serveur), 8883), "maison_${UUID.randomUUID().toString().take(13)}", "firebaseauth|connectivity-production.stiga.com", jeton())
        // Certains modèles annoncent un serveur qui n'existe pas : le serveur général répond alors.
        val m = etape("Compte Stiga accepté, mais liaison impossible avec le serveur de la tondeuse (${t.serveur})") {
            try { ouvrir(t.serveur) } catch (e: IOException) { if (t.serveur == GENERAL) throw e else try { ouvrir(GENERAL) } catch (autre: IOException) { throw if (e is UnknownHostException) autre else e } }
        }
        return m.use { m.abonner("CMD_ROBOT_ACK/${t.adresse}"); m.abonner("${t.adresse}/LOG/+"); faire(m) }
    }

    private fun machine(): Machine {
        machine?.takeIf { horloge() - vue < 12 * 3_600_000L }?.let { return it }
        val r = etape("Compte Stiga accepté, mais liste des tondeuses refusée") { api("/api/garage?relationships=base,connpack") }
        val a = r.objet()["data"].elements.firstOrNull { it["type"].chaine == "devices" }["attributes"]
        val adresse = a["mac_address"].chaine?.takeIf { Regex("[0-9A-Fa-f:]{12,17}").matches(it) } ?: throw Panne("Compte Stiga accepté, mais aucune tondeuse reliée à Internet n’y est enregistrée")
        val serveur = a["broker_id"].chaine?.takeIf { Regex("[a-z0-9-]{1,20}").matches(it) } ?: GENERAL
        vue = horloge()
        return Machine(adresse, a["name"].chaine ?: "Tondeuse", serveur, a["settings"].premier["hibernated"].chaine == "true").also { machine = it }
    }

    private fun api(chemin: String): Reponse {
        repeat(2) { essai ->
            val r = reseau.appeler(Requete("GET", "https://connectivity-production.stiga.com$chemin", mapOf("Authorization" to "Bearer ${jeton()}", "Accept" to "application/json", "Content-Type" to "application/json")))
            if (r.code == 401 && essai == 0) jeton = null else return if (r.bon) r else throw Refus(r.code, r.texte)
        }
        error("impossible")
    }

    private fun jeton(): String {
        jeton?.takeIf { horloge() - recu < 45 * 60_000 }?.let { return it }
        val ancien = coffre.lire(RENOUVELLEMENT) ?: throw Reconnexion("Compte non relié")
        val r = etape("Renouvellement de l’accès Stiga") { reseau.appeler(formulaire("https://securetoken.googleapis.com/v1/token?key=${secrets.cle}", "grant_type" to "refresh_token", "refresh_token" to ancien)) }
        if (r.code in 400..403) throw Reconnexion("Le compte Stiga doit être relié de nouveau")
        if (!r.bon) throw Refus(r.code, r.texte)
        return retenir(r.objet()["id_token"].chaine, r.objet()["refresh_token"].chaine)
    }

    private fun retenir(neuf: String?, renouvellement: String?): String {
        if (neuf == null || renouvellement == null) throw IOException("Réponse incomplète")
        coffre.garder(RENOUVELLEMENT, renouvellement)
        jeton = neuf; recu = horloge()
        return neuf
    }

    companion object {
        const val LANCER = "lancer"
        const val ARRETER = "arreter"
        const val RENTRER = "rentrer"
        const val TONTE = "tonte"
        const val RETOUR = "retour"
        const val CHARGE = "charge"
        const val BASE = "base"
        const val BLOQUEE = "bloquee"
        const val PREPARE = "prepare"
        const val ATTENTE = "attente"
        const val HIVER = "hiver"
        const val MUETTE = "muette"
        private const val GENERAL = "broker"
        private const val RENOUVELLEMENT = "stiga"
        private const val CLE_SERVEUR = "stiga"

        internal fun comprendre(nom: String, e: Map<Int, Any>): EtatTondeuse {
            val genre = Compact.entier(e, 3) ?: 0
            val base = (Compact.entier(e, 13) ?: 0) != 0
            val erreur = Compact.groupe(e, 4); val cause = Compact.groupe(e, 10)?.let { Compact.entier(it, 1) }
            // Recherche du signal ou calculs de départ : l'état d'erreur est passager.
            val passager = Compact.entier(erreur.orEmpty(), 1) == 2 && Compact.entier(erreur.orEmpty(), 2) in setOf(18, 20)
            val etat = when (genre) {
                1, 17, 32 -> TONTE
                2, 13 -> RETOUR
                3 -> CHARGE
                4 -> BASE
                6, 8 -> BLOQUEE
                5, 18, 20, 25, 27, 28, 29, 30 -> PREPARE
                255 -> if (passager) PREPARE else if (base) BASE else BLOQUEE
                else -> if (base) BASE else ATTENTE
            }
            val panne = when {
                genre == 8 -> "le capot est ouvert"
                etat != BLOQUEE && (Compact.entier(e, 12) ?: 0) == 0 -> null
                else -> when (cause) {
                    0x64 -> "la batterie est trop faible"
                    0xDA -> "le moteur des lames a un problème"
                    0x1A2 -> "le capot est ouvert"
                    0x1AE -> "elle est retournée"
                    0x1B0 -> "elle est soulevée"
                    0x1B1, 0x1B3 -> "elle est coincée"
                    0x1B2 -> "la pente est trop forte"
                    0x1FA -> "elle n’arrive pas à rejoindre sa base"
                    0x389 -> "une roue a un problème"
                    0x3EF -> "le sol est trop glissant"
                    0x3F0 -> "elle est sortie de sa zone"
                    // La pluie n'est pas une panne.
                    0x1A9 -> null
                    else -> "elle demande votre aide"
                }
            }
            val tonte = Compact.groupe(e, 18)
            return EtatTondeuse(
                nom, etat, Compact.groupe(e, 17)?.let { Compact.entier(it, 2) ?: 0 }?.coerceIn(0, 100), panne,
                tonte?.let { Compact.entier(it, 1) }, tonte?.let { Compact.entier(it, 2) }?.takeIf { it in 0..100 }, tonte?.let { Compact.entier(it, 3) }?.takeIf { it in 0..100 },
            )
        }
    }
}

class ServiceTondeuse(private val n: Noeud, val stiga: Stiga, private val horloge: () -> Long = System::currentTimeMillis) : Service(ID, "Tondeuse Stiga", n, horloge) {
    private var frais: EtatTondeuse? = null
    override val relie get() = stiga.relie
    /** Éteinte tout l'hiver, elle ne doit pas créer d'alerte. */
    override val discret get() = true
    override fun executer(action: String, valeur: Int?) { frais = stiga.commander(action) }
    override fun rythme(etat: Doc?) = when (etat?.texte("etat")) { Stiga.TONTE, Stiga.RETOUR, Stiga.PREPARE -> 2 * 60_000L; Stiga.HIVER, Stiga.MUETTE -> 60 * 60_000L; else -> 10 * 60_000L }

    override fun lire(): Map<String, Any?> {
        val e = frais ?: stiga.lire()
        frais = null
        if (e.panne != null) Alertes.signaler(n, PANNE, "${e.nom} : ${e.panne}.", horloge()) else Alertes.resoudre(n, PANNE)
        return mapOf("retire" to null, "nom" to e.nom, "etat" to e.etat, "batterie" to e.batterie, "panne" to e.panne, "zone" to e.zone, "avancement" to e.avancement, "total" to e.total)
    }

    fun oublier() { stiga.oublier(); Alertes.resoudre(n, PANNE); retirer() }

    companion object { const val ID = "stiga"; private const val PANNE = "stiga-panne" }
}
