package maison.services

import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.TimeZone
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import maison.regles.Alertes
import maison.regles.PhaseSerrure
import maison.regles.Serrure
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.json

/** Liaison Bluetooth avec la serrure, le temps d'un échange. */
interface Echange {
    /** Force du signal, en dBm. */
    val signal: Int
    fun ecrire(octets: ByteArray)
    /** Message suivant de la serrure, ou rien au bout de `ms`. */
    fun attendre(ms: Long): ByteArray?
}

/** Fournie par l'appareil. Referme la liaison dans tous les cas ; une `Panne` dit ce qui a manqué. */
interface Bluetooth { fun <T> joindre(adresse: String?, nom: String, faire: (Echange) -> T): T }

/** L'ordre est peut-être arrivé jusqu'à la serrure : il ne faut pas le prendre pour un échec. */
class Incertain(cause: Throwable? = null) : IOException("Ordre envoyé, sans réponse de la serrure", cause)

/**
 * Serrure WELOCK, ouverte par le Bluetooth de l'écran central. À chaque ouverture la serrure donne un nombre, et seul
 * le compte WELOCK sait en tirer l'ordre qui l'ouvre : il faut donc aussi Internet.
 *
 * Méthode non officielle, reprise du projet libre Ebenhoeh80/welock-bluetooth (licence MIT), vérifiée là-bas sur une
 * SECBREBL01. Une réponse d'une autre forme n'est jamais interprétée au hasard : rien n'est alors envoyé.
 */
class Welock(private val coffre: Coffre, private val reseau: Reseau, private val bluetooth: Bluetooth, private val horloge: () -> Long = System::currentTimeMillis) {
    @Serializable
    private data class Acces(val email: String, val motDePasse: String, val telephone: String, val numero: String, val serrure: String, val adresse: String?, val nom: String, val modele: String)

    class Etat(val nom: String, val modele: String, val piles: Int, val signal: Int)
    private class Reponse55(val defi: Int, val piles: Int)

    /** La serrure n'accepte qu'une liaison à la fois. */
    private val seul = Any()

    val relie get() = acces() != null
    private fun acces(): Acces? = coffre.lire(NOM)?.let { runCatching { json.decodeFromString<Acces>(it) }.getOrNull() }
    private fun acquis() = acces() ?: throw Reconnexion("Serrure non reliée")
    fun oublier() = coffre.garder(NOM, null)

    fun relier(email: String, motDePasse: String) {
        val telephone = UUID.randomUUID().toString().uppercase()
        val jeton = etape("Connexion à WELOCK") { jeton(email.trim(), motDePasse, telephone) }
        val liste = etape("Lecture de la serrure") { donnees(appeler("/Device/GetDevices", telephone, jeton, "pageSize" to "40", "pageNo" to "1")) }.elements
        val (s, b) = liste.firstNotNullOfOrNull { s -> s["ble"].elements.find { !it["deviceName"].chaine.isNullOrBlank() }?.takeIf { !s["deviceNumber"].chaine.isNullOrBlank() }?.let { s to it } }
            ?: throw Panne("Aucune serrure sur ce compte WELOCK. Ajoutez-la d’abord dans l’application WELOCK")
        coffre.garder(NOM, json.encodeToString(Acces.serializer(), Acces(email.trim(), motDePasse, telephone, s["deviceNumber"].chaine!!.trim(), b["deviceName"].chaine!!.trim(), adresse(b["deviceMac"].chaine), s["deviceName"].chaine?.ifBlank { null } ?: "Serrure", s["model"].chaine.orEmpty())))
    }

    /** Par le Bluetooth seul : se connecter au compte ferme la session de l'application WELOCK, on ne le fait pas pour rien. N'ouvre rien. */
    fun lire(): Etat = acquis().let { a -> joindre(a) { e -> Etat(a.nom, a.modele, interroger(e).piles, e.signal) } }

    /** Une seule fois, et jamais après `limite`. Rend faux si la serrure n'a pas confirmé. */
    fun deverrouiller(limite: Long): Boolean {
        val a = acquis()
        // Avant la liaison : la serrure n'attend pas longtemps.
        val jeton = etape("Connexion à WELOCK") { jeton(a.email, a.motDePasse, a.telephone) }
        return joindre(a) { e ->
            val r = interroger(e)
            val ordre = etape("Demande de l’ordre à WELOCK") { ordre(donnees(appeler("/Command/UnLock", a.telephone, jeton, "deviceNumber" to a.numero, "deviceName" to a.serrure, "battery" to "${r.piles}", "randomFactor" to "${r.defi}"))) }
            if (horloge() > limite) throw Panne("L’ouverture a pris trop de temps, rien n’a été envoyé. Refaites la demande si besoin")
            try { e.ecrire(ordre); suivant(e, 3_000) { !etat(it) } != null } catch (x: Exception) { throw Incertain(x) }
        }
    }

    private fun <T> joindre(a: Acces, faire: (Echange) -> T): T = synchronized(seul) { bluetooth.joindre(a.adresse, a.serrure, faire) }

    private fun interroger(e: Echange): Reponse55 {
        e.ecrire(byteArrayOf(0x55, 0x30) + ByteArray(13))
        val o = suivant(e, 8_000, ::etat) ?: throw Panne("La serrure est jointe mais ne répond pas. Approchez l’écran central ou vérifiez les piles")
        val piles = o.getOrNull(3)?.toInt()?.and(0xff)
        if (o.size != 4 || piles == null || piles > 100) throw Panne("Cette serrure répond dans une forme que Maison ne sait pas encore lire (${o.joinToString("") { "%02x".format(it) }})")
        return Reponse55(o[2].toInt() and 0xff, piles)
    }

    private fun etat(o: ByteArray) = o.size >= 2 && o[0] == 0x55.toByte() && o[1] == 0x30.toByte()
    /** Premier message voulu : un état répété en retard n'est pas une confirmation. */
    private fun suivant(e: Echange, ms: Long, voulu: (ByteArray) -> Boolean): ByteArray? {
        val fin = System.nanoTime() + ms * 1_000_000
        while (true) { val o = e.attendre((fin - System.nanoTime()) / 1_000_000) ?: return null; if (voulu(o)) return o }
    }

    private fun ordre(d: JsonElement?): ByteArray {
        val o = d["command"].chaine?.takeIf { it.length == 30 }?.chunked(2)?.mapNotNull { it.toIntOrNull(16)?.toByte() }?.toByteArray()
        if (o == null || o.size != 15 || !o.decodeToString().let { it.startsWith("U1") && it.all { c -> c in '0'..'9' || c in 'A'..'Z' || c in 'a'..'z' } }) throw Panne("WELOCK a donné un ordre d’une forme inconnue, rien n’a été envoyé")
        return o
    }

    private fun jeton(email: String, motDePasse: String, telephone: String): String {
        val r = appeler(
            "/Account/token/welock", telephone, null, "account" to email, "password" to motDePasse, "timeOffset" to "${TimeZone.getDefault().getOffset(horloge()) / 1000}",
            "platform" to "ios", "model" to "iPhone", "language" to "en", "Jpushid" to md5("${email}welockid-$telephone"), "isIot" to "1",
        )
        if (r.code in 400..403) throw Reconnexion(REFUSE)
        if (!r.bon) throw Refus(r.code, r.texte)
        return r.objet()["data"]["access_token"].chaine?.ifEmpty { null } ?: throw Reconnexion(REFUSE)
    }

    private fun donnees(r: Reponse): JsonElement? {
        if (!r.bon) throw Refus(r.code, r.texte)
        val o = r.objet()
        return if (o["code"].entier == 0) o["data"] else throw Panne("WELOCK a refusé la demande (${o["code"].chaine ?: "sans motif"})")
    }

    /** Mêmes champs et même signature que l'application de la marque : le service n'en accepte pas d'autres. */
    private fun appeler(chemin: String, telephone: String, jeton: String?, vararg champs: Pair<String, String>): Reponse {
        val heure = "${horloge()}"
        val marque = Base64.getEncoder().encodeToString((telephone + heure).reversed().toByteArray())
        val f = formulaire(BASE + chemin, *champs)
        return reseau.appeler(f.copy(entetes = f.entetes + listOfNotNull(
            "User-Agent" to "Dart/3.7 (dart:io)", "identifierForVendor" to telephone, "isPhysicalDevice" to "true", "deviceModel" to "iPhone", "operatingSystem" to "ios", "appVersion" to "4.5.2",
            "requestClientTimestamp" to heure, "nonce" to (1..12).joinToString("") { "${hasard.nextInt(10)}" }, "sign" to md5(md5(marque)), jeton?.let { "Authorization" to it },
        )))
    }

    companion object {
        private const val NOM = "welock"
        private const val BASE = "https://clientapi.welock.com.cn/api"
        private const val REFUSE = "WELOCK refuse cette adresse e-mail ou ce mot de passe"
        private val hasard = SecureRandom()
        private fun md5(v: String) = MessageDigest.getInstance("MD5").digest(v.toByteArray()).joinToString("") { "%02x".format(it) }
        private fun adresse(v: String?) = v?.filter { it.isDigit() || it.uppercaseChar() in 'A'..'F' }?.uppercase()?.takeIf { it.length == 12 }?.chunked(2)?.joinToString(":")
    }
}

/** Ne réagit qu'à une ouverture acceptée par `ArbitreSerrure`. Une commande ordinaire ne sait que relire l'état. */
class ServiceSerrure(private val n: Noeud, val welock: Welock, private val horloge: () -> Long = System::currentTimeMillis) : Service(ID, "Serrure", n, horloge) {
    override val relie get() = welock.relie
    override fun executer(action: String, valeur: Int?) = throw IOException("Cette demande n’est pas permise pour la serrure")
    /** Chaque lecture use un peu les piles de la serrure. */
    override fun rythme(etat: Doc?) = 12 * 3_600_000L

    override fun lire(): Map<String, Any?> = welock.lire().let { e ->
        if (e.piles <= 20) Alertes.signaler(n, PANNE, "${e.nom} : piles à ${e.piles} %, à changer bientôt.", horloge()) else Alertes.resoudre(n, PANNE)
        mapOf("retire" to null, "nom" to e.nom, "modele" to e.modele, "batterie" to e.piles, "signal" to e.signal)
    }

    /** À appeler dès qu'une ouverture est acceptée. */
    fun servir() {
        val e = Serrure.etat(n.docs.value)
        if (e.phase != PhaseSerrure.DEMANDEE) return
        fun fin(phase: PhaseSerrure, ligne: String, motif: String? = null) { Serrure.publier(n, phase, horloge(), e.qui, motif); Serrure.noter(n, ligne, e.qui, horloge()) }
        fun echec(motif: String) = fin(PhaseSerrure.ECHEC, "Ouverture sans succès", motif)
        // Après un redémarrage, une vieille demande ne doit pas ouvrir la porte.
        if (horloge() - e.quand > Serrure.VALABLE) return echec("La demande est arrivée trop tard. Refaites-la si besoin.")
        if (!relie) return echec("La serrure n’est pas reliée.")
        // Notée avant d'être envoyée : elle ne repartira pas une seconde fois.
        Serrure.publier(n, PhaseSerrure.ENVOYEE, e.quand, e.qui)
        try {
            if (welock.deverrouiller(e.quand + Serrure.LIMITE)) fin(PhaseSerrure.OUVERTE, "Déverrouillage accepté") else throw Incertain()
        } catch (x: Incertain) { fin(PhaseSerrure.INCERTAINE, "Ordre envoyé, sans réponse de la serrure") }
        catch (x: Exception) { echec(expliquer(x).trimEnd('.').replaceFirstChar { it.uppercase() } + ".") }
    }

    fun oublier() { welock.oublier(); Alertes.resoudre(n, PANNE); retirer() }

    companion object { const val ID = "serrure"; private const val PANNE = "serrure-panne" }
}
