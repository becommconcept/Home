package maison.services

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.KeyFactory
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.UUID
import javax.net.ssl.KeyManager
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import maison.regles.Alertes
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.json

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

data class EtatTondeuse(val nom: String, val etat: String, val batterie: Int? = null, val panne: String? = null, val zone: Int? = null, val avancement: Int? = null, val total: Int? = null, val genre: Int? = null)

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

    private class Machine(val id: String?, val adresse: String?, val nom: String, val serveur: String, val hiberne: Boolean, val modele: String)

    /** Réponse claire de la tondeuse : inutile d'essayer un autre chemin. */
    private class Refusee(raison: String) : IOException("La tondeuse a refusé : $raison")

    private var jeton: String? = null
    private var recu = 0L
    private var machine: Machine? = null
    private var vue = 0L
    /** Serveur où la tondeuse a répondu, et moment avant lequel la liaison directe n'est pas réessayée en premier. */
    private var bon: String? = null
    private var reprise = 0L

    val possible get() = secrets.presents
    val relie get() = coffre.lire(RENOUVELLEMENT) != null

    private val comptes = ComptesFirebase(reseau, secrets.cle, "Stiga")
    fun motDePasseParMail(email: String) = comptes.motDePasseParMail(email)

    fun relier(email: String, motDePasse: String) {
        val r = comptes.entrer(email, motDePasse)
        retenir(r.objet()["idToken"].chaine, r.objet()["refreshToken"].chaine)
        repartir()
        machine()
    }

    fun oublier() { coffre.garder(RENOUVELLEMENT, null); repartir(); jeton = null }
    private fun repartir() {
        (listOf(GENERAL, machine?.serveur) + (1..9).map { GENERAL + it }).filterNotNull().distinct().forEach { PriseChiffree.oublier(coffre, CLE_SERVEUR, adresse(it)) }
        machine = null; bon = null; reprise = 0
    }
    private fun adresse(serveur: String) = "robot-mqtt-$serveur.stiga.com"

    fun lire(): EtatTondeuse {
        val t = machine()
        return parDeuxVoies(t, { direct(t) { m -> demanderEtat(m, t) } }) { etatParService(t) } ?: EtatTondeuse(t.nom, if (t.hiberne) HIVER else MUETTE)
    }

    /** Résultat de la dernière demande, à montrer avec l'essai de la liaison. */
    @Volatile private var derniere: String? = null

    fun commander(action: String): EtatTondeuse = try { demander(action).also { derniere = "$action, acceptée (${it.etat})" } } catch (e: IOException) { derniere = "$action, sans succès. ${expliquer(e)}"; throw e }

    private fun demander(action: String): EtatTondeuse {
        val t = machine()
        val ordre = when (action) { LANCER -> 1; ARRETER -> 0; RENTRER -> 4; else -> throw IOException("Demande inconnue") }
        return parDeuxVoies(t, {
            direct(t) { m ->
                m.publier("${t.adresse}/CMD_ROBOT", Compact.ecrire(1 to ordre, 3 to ordre), sur = true)
                val accord = attendre(m, "CMD_ROBOT_ACK/${t.adresse}", 12_000) { a -> if ((Compact.entier(a, 1) ?: 0) != ordre) null else Compact.entier(a, 2) ?: 0 }
                if (accord != null && accord != 1) {
                    val e = runCatching { demanderEtat(m, t) }.getOrNull()
                    throw Refusee(e?.panne ?: "réponse $accord, état ${e?.genre ?: "inconnu"}")
                }
                if (accord == null) null else {
                    // Le temps qu'elle change d'état. La demande est acceptée, même si l'état tarde.
                    m.lire(2_000)
                    demanderEtat(m, t) ?: EtatTondeuse(t.nom, ATTENDU.getValue(action))
                }
            }
        }) { commanderParService(t, action) } ?: throw Panne(if (t.hiberne) "La tondeuse est en hivernage. Réveillez-la d’abord dans l’application STIGA.GO" else "La tondeuse ne répond pas. Vérifiez qu’elle est allumée et reliée à Internet")
    }

    /**
     * Deux chemins mènent à la tondeuse : la liaison directe avec son serveur, plus précise, et le service en ligne, plus simple.
     * Rien : la tondeuse n'a répondu par aucun. Une erreur n'est montrée que si les deux échouent.
     */
    private fun <T : Any> parDeuxVoies(t: Machine, direct: () -> T?, service: () -> T?): T? {
        val voies = listOfNotNull(direct.takeIf { t.adresse != null }, service.takeIf { t.id != null }).let { if (horloge() < reprise) it.reversed() else it }
        val echecs = ArrayList<IOException>(); var muette = false
        for (v in voies) try {
            val r = v()
            if (r != null) { if (v === service && voies.first() === direct) reprise = horloge() + 3_600_000L; return r }
            muette = true
        } catch (e: Refusee) { throw e } catch (e: IOException) { echecs += e }
        if (muette) return null
        throw if (echecs.size < 2 || echecs[0] is Reconnexion) echecs.first() else Panne("${echecs[0].message}. Par l’autre chemin : ${echecs[1].message}", echecs[0])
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

    /** Certains comptes annoncent un serveur où la tondeuse ne répond pas : le serveur général est alors essayé. */
    private fun serveurs(t: Machine) = listOfNotNull(bon, t.serveur, GENERAL).distinct()

    private fun <T : Any> direct(t: Machine, faire: (Mqtt) -> T?): T? {
        var echec: IOException? = null; var muette = false
        for (s in serveurs(t)) try {
            converser(t, s, faire)?.let { bon = s; return it }
            muette = true
        } catch (e: Refusee) { throw e } catch (e: IOException) { if (echec == null) echec = e }
        if (muette) return null
        throw echec!!
    }

    private fun <T> converser(t: Machine, serveur: String, faire: (Mqtt) -> T): T {
        val acces = jeton()
        val m = try { Mqtt.ouvrir(prise.ouvrir(adresse(serveur), 8883), "maison_${UUID.randomUUID().toString().take(13)}", "firebaseauth|connectivity-production.stiga.com", acces) }
        catch (e: Exception) { throw Panne("Compte Stiga accepté, mais liaison impossible avec le serveur de la tondeuse ($serveur) : ${expliquer(e)}", e) }
        return m.use { m.abonner("CMD_ROBOT_ACK/${t.adresse}"); m.abonner("${t.adresse}/LOG/+"); faire(m) }
    }

    /** Rien si le service n'a pas de nouvelles de la tondeuse. */
    private fun etatParService(t: Machine): EtatTondeuse? {
        val r = etape("Compte Stiga accepté, mais état de la tondeuse refusé par le service") { api("GET", "/api/devices/${t.id}/mqttstatus").objet() }
        return comprendreService(t.nom, r)
    }

    private fun commanderParService(t: Machine, action: String): EtatTondeuse {
        // Ce chemin ne sait pas arrêter sur place : la tondeuse rentre à sa base.
        etape("Le service Stiga n’a pas transmis la demande") { api("POST", "/api/devices/${t.id}/command/" + if (action == LANCER) "startsession" else "endsession") }
        val attendu = ATTENDU.getValue(if (action == ARRETER) RENTRER else action)
        val lu = runCatching { etatParService(t) }.getOrNull() ?: return EtatTondeuse(t.nom, attendu)
        // Le service a un peu de retard : l'état d'avant la demande ne doit pas s'afficher.
        val avant = if (action == LANCER) setOf(BASE, CHARGE, ATTENTE) else setOf(TONTE, PREPARE)
        return if (lu.etat in avant) lu.copy(etat = attendu) else lu
    }

    private fun machine(): Machine {
        machine?.takeIf { horloge() - vue < 12 * 3_600_000L }?.let { return it }
        // La liste complète, sinon celle que Stiga réserve aux autres applications.
        val (a, id) = etape("Compte Stiga accepté, mais liste des tondeuses refusée") {
            fun liste(chemin: String) = runCatching { choisir(api("GET", chemin).objet()) }
            val complete = liste("/api/garage?relationships=base,connpack")
            complete.getOrNull() ?: liste("/api/garage/integration").getOrElse { throw complete.exceptionOrNull() ?: it }
        } ?: throw Panne("Compte Stiga accepté, mais aucune tondeuse n’y est enregistrée. Vérifiez que c’est bien le compte de l’application STIGA.GO")
        val adresse = a["mac_address"].chaine?.takeIf { Regex("[0-9A-Fa-f:]{12,17}").matches(it) }
        if (adresse == null && id == null) throw Panne("Compte Stiga accepté, mais la tondeuse n’est pas reliée à Internet")
        // « broker1 » est souvent annoncé, mais il n'existe pas.
        val serveur = a["broker_id"].chaine?.takeIf { Regex("[a-z0-9-]{1,20}").matches(it) && it != "broker1" } ?: GENERAL
        vue = horloge()
        return Machine(id, adresse, a["name"].chaine ?: "Tondeuse", serveur, a["settings"].premier["hibernated"].chaine == "true", a["product_code"].chaine?.take(30) ?: "inconnu").also { machine = it }
    }

    /** Le compte peut contenir d'autres machines : la tondeuse est celle qui a une adresse et un serveur. */
    private fun choisir(r: JsonElement): Pair<JsonElement, String?>? = (r as? JsonArray ?: r["data"].let { it as? JsonArray ?: listOfNotNull(it) })
        .map { m -> (m["attributes"] ?: m).let { a -> a to (a["uuid"].chaine ?: m["id"].chaine)?.takeIf { Regex("[0-9A-Za-z-]{4,64}").matches(it) } } }
        .filter { (a, id) -> a["mac_address"].chaine != null || id != null }
        .maxByOrNull { (a, _) -> listOf("mac_address", "broker_id", "base_uuid").count { a[it].chaine != null } }

    /** Essaie chaque étape et raconte ce qui s'est passé, sans adresse ni identifiant. */
    fun essayer(): List<String> = buildList {
        vue = 0
        val t = try { machine() } catch (e: IOException) { add("Compte : ${e.message}"); return@buildList }
        add("Compte : accepté, tondeuse trouvée (modèle ${t.modele}, serveur ${t.serveur}${if (t.hiberne) ", en hivernage" else ""})")
        fun noter(quoi: String, lire: () -> EtatTondeuse?) = add("$quoi : " + try { lire()?.let { "la tondeuse répond (${it.etat}${it.batterie?.let { b -> ", batterie $b %" }.orEmpty()})" } ?: "relié, mais la tondeuse ne répond pas" } catch (e: IOException) { e.message })
        if (t.adresse == null) add("Liaison directe : adresse de la tondeuse absente du compte") else serveurs(t).forEach { s -> noter("Liaison directe, $s") { converser(t, s) { m -> demanderEtat(m, t) } } }
        if (t.id == null) add("Service en ligne : identifiant de la tondeuse absent du compte") else noter("Service en ligne") { etatParService(t) }
        derniere?.let { add("Dernière demande : $it") }
    }

    private fun api(methode: String, chemin: String): Reponse {
        repeat(2) { essai ->
            val r = reseau.appeler(Requete(methode, "https://connectivity-production.stiga.com$chemin", mapOf("Authorization" to "Bearer ${jeton()}", "Accept" to "application/json", "Content-Type" to "application/json")))
            if (r.code == 401 && essai == 0) jeton = null else return if (r.bon) r else throw Refus(r.code, r.texte)
        }
        error("impossible")
    }

    private fun jeton(): String {
        jeton?.takeIf { horloge() - recu < 45 * 60_000 }?.let { return it }
        val ancien = coffre.lire(RENOUVELLEMENT) ?: throw Reconnexion("Compte non relié")
        val r = etape("Renouvellement de l’accès Stiga") { reseau.appeler(formulaire("https://securetoken.googleapis.com/v1/token?key=${secrets.cle}", "grant_type" to "refresh_token", "refresh_token" to ancien)) }
        if (r.code in 400..403) throw Reconnexion("Le compte Stiga doit être relié de nouveau")
        if (!r.bon) throw Panne("Renouvellement de l’accès Stiga : ${expliquer(Refus(r.code, r.texte))}")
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
        private val ATTENDU = mapOf(LANCER to PREPARE, ARRETER to ATTENTE, RENTRER to RETOUR)
        private const val GENERAL = "broker"
        private const val RENOUVELLEMENT = "stiga"
        private const val CLE_SERVEUR = "stiga"

        /** État donné par le service en ligne : des mots, ou des nombres pour les plus anciens modèles. */
        internal fun comprendreService(nom: String, r: JsonElement): EtatTondeuse? {
            fun ouvrir(e: JsonElement?) = if (e is JsonPrimitive) runCatching { json.parseToJsonElement(e.content) }.getOrNull() else e
            val infos = r["data"]["attributes"]["device_info"]
            val e = ouvrir(infos["status"]["description"]) ?: r["attributes"] ?: r
            val batterie = ouvrir(infos["battery"]["description"]) ?: e["battery"]
            if (e["hasData"].chaine == "false") return null
            val action = e["currentAction"].chaine?.uppercase(); val mode = e["mowingMode"].chaine?.uppercase()
            if (action == null && mode == null && e["isDocked"] == null) return null
            val etat = ACTIONS[action] ?: if (e["isDocked"].chaine == "true") BASE else MODES[mode] ?: ATTENTE
            return EtatTondeuse(nom, if (etat == ATTENTE && e["isDocked"].chaine == "true") BASE else etat, batterie["percentage"].entier?.coerceIn(0, 100), when {
                action == "LID_OPEN" -> "le capot est ouvert"
                action == "STARTUP_REQUIRED" -> "elle demande à être démarrée sur place"
                etat == BLOQUEE -> "elle demande votre aide"
                else -> null
            })
        }

        private val ACTIONS = mapOf(
            TONTE to "MOWING WORKING BORDER BORDER_CUTTING CUTTING_BORDER", PREPARE to "PLANNING_ONGOING REACHING_FIRST_POINT NAVIGATING_TO_AREA CALIBRATION BLADES_CALIBRATING UPDATING STORING_DATA",
            RETOUR to "GOING_HOME BACK_HOME BACK_HOME_MANUAL", CHARGE to "CHARGING", BASE to "DOCKED AT_HOME", ATTENTE to "PAUSE WAITING WAITING_FOR_COMMAND STOPPED NONE",
            BLOQUEE to "ERROR ROBOT_ERROR BLOCKED LID_OPEN STARTUP_REQUIRED",
        ).flatMap { (e, mots) -> mots.split(' ').map { it to e } }.toMap()
        private val MODES = mapOf(
            TONTE to "WORKING BORDER MANUAL 1 7", RETOUR to "GOING_HOME", CHARGE to "CHARGING", BASE to "SLEEPING UPDATING 0 5 8", ATTENTE to "PAUSE 2 3", BLOQUEE to "ERROR LOCKED 4 6",
        ).flatMap { (e, mots) -> mots.split(' ').map { it to e } }.toMap()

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
                // 252 : elle attend d'être démarrée sur place, par exemple après une coupure.
                6, 8, 252 -> BLOQUEE
                5, 18, 20, 25, 27, 28, 29, 30 -> PREPARE
                255 -> if (passager) PREPARE else if (base) BASE else BLOQUEE
                else -> if (base) BASE else ATTENTE
            }
            val panne = when {
                genre == 8 -> "le capot est ouvert"
                genre == 252 -> "elle demande à être démarrée sur place"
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
                tonte?.let { Compact.entier(it, 1) }, tonte?.let { Compact.entier(it, 2) }?.takeIf { it in 0..100 }, tonte?.let { Compact.entier(it, 3) }?.takeIf { it in 0..100 }, genre,
            )
        }
    }
}

class ServiceTondeuse(private val n: Noeud, val stiga: Stiga, private val horloge: () -> Long = System::currentTimeMillis) : Service(ID, "Tondeuse Stiga", n, horloge) {
    private var frais: EtatTondeuse? = null
    override val relie get() = stiga.relie
    /** Éteinte tout l'hiver, elle ne doit pas créer d'alerte. */
    override val discret get() = true
    override val suivi get() = true
    override fun executer(action: String, valeur: Int?) { frais = stiga.commander(action) }
    override fun rythme(etat: Doc?) = when (etat?.texte("etat")) { Stiga.TONTE, Stiga.RETOUR, Stiga.PREPARE -> 60_000L; Stiga.BLOQUEE -> 5 * 60_000L; Stiga.HIVER, Stiga.MUETTE -> 60 * 60_000L; else -> 10 * 60_000L }

    override fun lire(): Map<String, Any?> {
        val e = frais ?: stiga.lire()
        frais = null
        if (e.panne != null) Alertes.signaler(n, PANNE, "${e.nom} : ${e.panne}.", horloge()) else Alertes.resoudre(n, PANNE)
        return mapOf("retire" to null, "nom" to e.nom, "etat" to e.etat, "batterie" to e.batterie, "panne" to e.panne, "zone" to e.zone, "avancement" to e.avancement, "total" to e.total)
    }

    fun oublier() { stiga.oublier(); Alertes.resoudre(n, PANNE); retirer() }

    companion object { const val ID = "stiga"; private const val PANNE = "stiga-panne" }
}
