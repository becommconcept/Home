package maison.services

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import maison.regles.Alertes
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.json

/** Accès à un robot. Reste dans le coffre de l'écran central. */
@Serializable
data class AccesRobot(val id: String, val motDePasse: String, val nom: String, val modele: String, val adresse: String = "")

/** Robot qui a répondu sur le réseau de la maison. */
data class RobotVu(val id: String, val nom: String, val modele: String, val adresse: String)

data class EtatRobot(val phase: String, val batterie: Int?, val erreur: Int, val bacPlein: Boolean, val reservoir: Int?)

/**
 * Robots iRobot. Le compte sert une fois, à retrouver le mot de passe de chaque robot ;
 * ensuite tout se passe sur le Wi-Fi de la maison, sans Internet.
 */
class Irobot(private val coffre: Coffre, private val reseau: Reseau, val chercher: () -> List<RobotVu> = ::chercherRobots, private val prise: (String) -> Prise = { PriseChiffree(coffre, it, ancien = true) }) {
    var robots: List<AccesRobot>
        get() = coffre.lire(ROBOTS)?.let { runCatching { json.decodeFromString<List<AccesRobot>>(it) }.getOrNull() }.orEmpty()
        private set(l) = coffre.garder(ROBOTS, if (l.isEmpty()) null else json.encodeToString(l))

    /** Adresse du service, clé et domaine des comptes, tels qu'iRobot les annonce. */
    private fun service(): Triple<String, String, String> {
        fun reperes(pays: String) = etape("Service iRobot") { reseau.appeler(Requete("GET", "https://disc-prod.iot.irobotapi.com/v1/discover/endpoints?country_code=$pays")).also { if (!it.bon) throw Refus(it.code, it.texte) }.objet() }
        val d = reperes("FR").let { if (it["gigya"]["api_key"] == null) reperes("US") else it }
        val base = d["deployments"][d["current_deployment"].chaine.orEmpty()]["httpBase"].chaine; val cle = d["gigya"]["api_key"].chaine; val domaine = d["gigya"]["datacenter_domain"].chaine
        if (base == null || cle == null || domaine == null || !base.startsWith("https://") || !Regex("[a-z0-9.-]+\\.gigya\\.com").matches(domaine)) throw Panne("Service iRobot : réponse incomplète")
        return Triple(base, cle, domaine)
    }

    /** iRobot répond de la même façon que l'adresse soit connue ou non. */
    fun motDePasseParMail(email: String) {
        val (_, cle, domaine) = service()
        val r = etape("Demande d’e-mail à iRobot") { reseau.appeler(formulaire("https://accounts.$domaine/accounts.resetPassword", "loginID" to email.trim(), "lang" to "fr", "apikey" to cle)).objet() }
        if ((r["errorCode"].entier ?: 0) != 0) throw Panne("iRobot n’envoie pas d’e-mail pour ce compte" + r["errorMessage"].chaine?.let { " (${it.take(80)})" }.orEmpty())
    }

    /** Rend le nombre de robots du compte. */
    fun relier(email: String, motDePasse: String): Int {
        val (base, cle, domaine) = service()
        val g = etape("Connexion au compte iRobot") { reseau.appeler(formulaire(
            "https://accounts.$domaine/accounts.login", "loginMode" to "standard", "loginID" to email.trim(), "password" to motDePasse,
            "include" to "profile,data,emails,subscriptions,preferences,", "includeUserInfo" to "true", "targetEnv" to "mobile", "source" to "showScreenSet",
            "sdk" to "ios_swift_1.3.0", "sessionExpiration" to "-2", "apikey" to cle,
        ).let { it.copy(entetes = it.entetes + ("User-Agent" to APPAREIL)) }).objet() }
        when (g["errorCode"].entier ?: 0) {
            0 -> Unit
            403041, 403120 -> throw Reconnexion("Trop d’essais : le compte est bloqué quelques minutes par iRobot")
            403042, 400006 -> throw Reconnexion("iRobot refuse cette adresse ou ce mot de passe")
            else -> throw Panne("Connexion au compte iRobot : refus ${g["errorCode"].entier}" + g["errorMessage"].chaine?.let { ", ${it.take(80)}" }.orEmpty())
        }
        val corps = buildJsonObject {
            put("app_id", APPLI); put("assume_robot_ownership", "0"); put("skip_ownership_check", "0"); put("multiple_authorizer_token_support", true)
            putJsonObject("app_info") { put("device_id", APPLI); put("device_name", "python"); put("language", "en_US"); put("version", "7.16.2") }
            putJsonObject("authorizer_params") { put("devices_per_token", 5) }
            putJsonObject("gigya") { put("signature", g["UIDSignature"].chaine); put("timestamp", g["signatureTimestamp"].chaine); put("uid", g["UID"].chaine) }
            // Attendu par le service, même sans notification.
            putJsonObject("push_info") { put("platform", "APNS"); put("push_token", "0".repeat(64)); putJsonArray("supported_push_types") { listOf("cr", "cse", "bf", "ae", "pm", "te", "dt").forEach { add(it) } } }
        }
        val quoi = "Compte iRobot accepté, mais liste des robots refusée"
        val r = etape(quoi) { reseau.appeler(Requete("POST", "$base/v2/login", mapOf("Content-Type" to "application/json"), corps.toString())).objet() }
        r["errorMessage"].chaine?.let { throw if ("mqtt slot" in it.lowercase()) Reconnexion("Fermez l’application iRobot sur tous les téléphones, attendez une minute, puis réessayez") else Panne("$quoi : ${it.take(90)}") }
        val trouves = (r["robots"] as? JsonObject).orEmpty().mapNotNull { (id, v) -> v["password"].chaine?.let { AccesRobot(id, it, v["name"].chaine ?: "Robot", modele(v["sku"].chaine)) } }
        if (trouves.isEmpty()) throw Panne("Compte iRobot accepté, mais aucun robot n’y est enregistré")
        // Un robot éteint ou introuvable maintenant sera cherché de nouveau à chaque lecture.
        val vus = runCatching(chercher).getOrDefault(emptyList())
        ajouter(trouves.map { t -> t.copy(adresse = vus.find { it.id == t.id }?.adresse.orEmpty()) })
        return trouves.size
    }

    /** Sans compte : le robot, sur sa base, donne son mot de passe après un appui long sur son bouton Home. */
    fun relierDirectement(vu: RobotVu) {
        val recu = prise(vu.id).ouvrir(vu.adresse, PORT).use { s ->
            s.soTimeout = 8_000
            s.getOutputStream().apply { write(DEMANDE); flush() }
            val tout = ByteArray(256); var n = 0
            try {
                while (n < 2 || n < 2 + (tout[1].toInt() and 255)) {
                    val lu = s.getInputStream().read(tout, n, tout.size - n)
                    if (lu <= 0) break
                    n += lu
                    if (n == 7 && tout.copyOf(7).contentEquals(REFUS)) throw Refus(403, "")
                }
            } catch (_: SocketTimeoutException) { n = 0 }
            tout.copyOf(n)
        }
        if (recu.size <= 7) throw Reconnexion("Le robot n’a pas donné son accès. Posez-le sur sa base, maintenez le bouton Home environ deux secondes, puis réessayez")
        ajouter(listOf(AccesRobot(vu.id, recu.decodeToString(7).trimEnd('\u0000'), vu.nom, vu.modele, vu.adresse)))
    }

    private fun ajouter(l: List<AccesRobot>) { l.forEach { PriseChiffree.oublier(coffre, it.id) }; robots = robots.filter { r -> l.none { it.id == r.id } } + l }
    fun oublier() { robots.forEach { PriseChiffree.oublier(coffre, it.id) }; robots = emptyList() }

    fun lire(id: String): EtatRobot = converser(id) { m -> suivre(m) { it["cleanMissionStatus"] != null && it["batPct"] != null } }

    /** Rend l'état du robot après la demande. */
    fun commander(id: String, action: String): EtatRobot = converser(id) { m ->
        val avant = suivre(m) { it["cleanMissionStatus"] != null && it["batPct"] != null }
        fun dire(ordre: String) = m.publier("cmd", buildJsonObject { put("command", ordre); put("time", System.currentTimeMillis() / 1000); put("initiator", "localApp") }.toString().toByteArray())
        when (action) {
            LANCER -> dire(if (avant.phase == PAUSE) "resume" else "start")
            ARRETER -> dire("stop")
            // Un robot au travail doit d'abord s'arrêter.
            RENTRER -> { if (avant.phase == TRAVAIL) { dire("pause"); suivre(m, 8_000) { phase(it) != TRAVAIL } }; dire("dock") }
        }
        runCatching { suivre(m, 10_000) { phase(it) != avant.phase } }.getOrDefault(avant)
    }

    private val connu = HashMap<String, JsonElement>()

    /** Le robot envoie son état par morceaux dès la connexion. Un ancien modèle peut mettre plus de vingt secondes. */
    private fun suivre(m: Mqtt, delai: Int = 40_000, assez: (JsonObject) -> Boolean): EtatRobot {
        val fin = System.nanoTime() + delai * 1_000_000L
        while (true) {
            val (_, contenu) = m.lire(((fin - System.nanoTime()) / 1_000_000).toInt()) ?: break
            val neuf = runCatching { json.parseToJsonElement(contenu.decodeToString()) }.getOrNull()["state"]["reported"] as? JsonObject ?: continue
            neuf.forEach { (k, v) -> val a = connu[k]; connu[k] = if (a is JsonObject && v is JsonObject) JsonObject(a + v) else v }
            if (assez(JsonObject(connu))) break
        }
        val e = JsonObject(connu)
        if (e["cleanMissionStatus"] == null) throw IOException("Le robot n’a pas donné son état")
        return EtatRobot(phase(e), e["batPct"].entier, e["cleanMissionStatus"]["error"].entier ?: 0, e["bin"]["full"].chaine == "true", e["tankLvl"].entier)
    }

    private fun phase(e: JsonObject): String {
        val s = e["cleanMissionStatus"]; val mission = s["cycle"].chaine.let { it != null && it != "none" }
        return when (s["phase"].chaine) {
            "charge", "recharge", "chargingerror", "completed", "refill" -> if (mission) RECHARGE else BASE
            "run", "new", "resume", "spot" -> TRAVAIL
            "hmUsrDock", "hmPostMsn", "hmMidMsn", "dock", "dockend" -> RETOUR
            "evac" -> VIDANGE
            "stuck" -> BLOQUE
            "pause", "stop", "cancelled" -> if (mission) PAUSE else ARRET
            else -> if (mission) TRAVAIL else ARRET
        }
    }

    private fun <T> converser(id: String, faire: (Mqtt) -> T): T {
        val r = robots.find { it.id == id } ?: throw IOException("Robot inconnu")
        connu.clear()
        fun essayer(adresse: String) = etape("${r.nom} trouvé sur le Wi-Fi à l’adresse $adresse") { Mqtt.ouvrir(prise(id).ouvrir(adresse, PORT), id, id, r.motDePasse).use { m -> m.abonner("#"); faire(m) } }
        return try { if (r.adresse.isEmpty()) throw Panne("${r.nom} est introuvable sur le Wi-Fi de cette tablette. Vérifiez qu’il est allumé et sur le même réseau") else essayer(r.adresse) } catch (e: IOException) {
            // L'adresse a pu changer.
            val neuve = if (e is Reconnexion) null else runCatching(chercher).getOrNull()?.find { it.id == id }?.adresse
            if (neuve == null || neuve == r.adresse) throw e
            robots = robots.map { if (it.id == id) it.copy(adresse = neuve) else it }
            essayer(neuve)
        }
    }

    /** Essaie chaque étape et raconte ce qui s'est passé, sans adresse ni identifiant. */
    fun essayer(): List<String> = buildList {
        val vus = runCatching(chercher).getOrDefault(emptyList())
        add("Robots vus sur le Wi-Fi : " + if (vus.isEmpty()) "aucun" else vus.joinToString { "${it.nom} (${it.modele})" })
        robots.forEach { r ->
            add("${r.nom} (${r.modele}) : " + (if (vus.any { it.id == r.id }) "vu sur le Wi-Fi, " else "pas vu sur le Wi-Fi, ") + try { lire(r.id).let { "il répond (${it.phase}, batterie ${it.batterie ?: "?"} %)" } } catch (e: IOException) { e.message.orEmpty().replace(Regex("\\d+\\.\\d+\\.\\d+\\.\\d+"), "trouvée") })
        }
    }

    companion object {
        const val LANCER = "lancer"
        const val ARRETER = "arreter"
        const val RENTRER = "rentrer"
        const val BASE = "base"
        const val RECHARGE = "recharge"
        const val TRAVAIL = "travail"
        const val RETOUR = "retour"
        const val VIDANGE = "vidange"
        const val BLOQUE = "bloque"
        const val PAUSE = "pause"
        const val ARRET = "arret"
        private const val ROBOTS = "irobot"
        private const val APPLI = "roombapy-prime"
        private const val APPAREIL = "iRobot/7.16.2.140449 CFNetwork/1568.100.1.2.1 Darwin/24.0.0"
        private const val PORT = 8883
        private val DEMANDE = byteArrayOf(0xF0.toByte(), 5, 0xEF.toByte(), 0xCC.toByte(), 0x3B, 0x29, 0)
        private val REFUS = byteArrayOf(0xF0.toByte(), 5, 0xEF.toByte(), 0xCC.toByte(), 0x3B, 0x29, 3)

        internal fun modele(sku: String?) = when { sku == null -> "iRobot"; sku.startsWith("m") -> "Braava jet"; sku.startsWith("C", true) -> "Roomba Combo"; else -> "Roomba" }

        /** Panne expliquée simplement, ou rien si tout va bien. */
        fun panne(code: Int): String? = when (code) {
            0 -> null
            1, 3, 13 -> "une roue ne touche plus le sol"
            2 -> "les brosses sont bloquées"
            4, 5, 7, 10, 78, 79 -> "une roue est bloquée"
            6, 12 -> "il est arrêté près d’un vide, ou ses capteurs sont sales"
            8, 11 -> "le bac a un problème"
            9, 16 -> "le pare-chocs est coincé"
            14 -> "le bac n’est pas en place"
            17, 33, 48 -> "le passage est bloqué"
            18, 20, 85, 86 -> "il n’arrive pas à rejoindre sa base"
            23, in 101..123 -> "la batterie ou la charge a un problème"
            35, 44 -> "il n’arrive pas à laver"
            36 -> "le bac est plein"
            37 -> "le réservoir est à remplir"
            45 -> "le couvercle est ouvert"
            46 -> "la batterie est trop faible"
            52, 73 -> "la lingette est à vérifier"
            1000, 1001 -> "la brosse latérale est bloquée"
            else -> "il signale l’erreur $code"
        }
    }
}

/** Demande à tous les robots du Wi-Fi de se présenter. */
fun chercherRobots(): List<RobotVu> = DatagramSocket().use { s ->
    s.broadcast = true
    val question = "irobotmcs".toByteArray()
    val cibles = NetworkInterface.getNetworkInterfaces().asSequence().filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }.flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }.toSet() + InetAddress.getByName("255.255.255.255")
    val vus = LinkedHashMap<String, RobotVu>(); val tampon = ByteArray(2048)
    for (tour in 1..4) {
        // Certaines bornes Wi-Fi ne relaient pas les messages adressés à tous : on demande alors à chaque adresse.
        if (tour == 4 && vus.isNotEmpty()) break
        (if (tour == 4) Voisinage.adresses().map { InetAddress.getByName(it) } else cibles).forEach { c -> runCatching { s.send(DatagramPacket(question, question.size, c, 5678)) } }
        val fin = System.nanoTime() + 1_500_000_000
        while (true) {
            s.soTimeout = ((fin - System.nanoTime()) / 1_000_000).toInt().takeIf { it > 0 } ?: break
            val p = DatagramPacket(tampon, tampon.size)
            try { s.receive(p) } catch (_: IOException) { break }
            presentation(String(tampon, 0, p.length))?.let { vus[it.id] = it.copy(adresse = p.address.hostAddress.orEmpty()) }
        }
    }
    vus.values.toList()
}

internal fun presentation(texte: String): RobotVu? {
    val o = runCatching { json.parseToJsonElement(texte) }.getOrNull()
    val id = o["hostname"].chaine?.takeIf { it.startsWith("Roomba-") || it.startsWith("iRobot-") }?.substringAfter('-')?.ifEmpty { null } ?: return null
    return RobotVu(id, o["robotname"].chaine ?: "Robot", Irobot.modele(o["sku"].chaine), o["ip"].chaine.orEmpty())
}

/** Un service par robot : l'un peut être éteint sans gêner les autres. */
class ServiceRobot(private val n: Noeud, private val irobot: Irobot, private val robot: String, private val horloge: () -> Long = System::currentTimeMillis) :
    Service(idDe(robot), irobot.robots.find { it.id == robot }?.nom ?: "Robot", n, horloge) {
    private var frais: EtatRobot? = null
    override val relie get() = irobot.robots.any { it.id == robot }
    override fun executer(action: String, valeur: Int?) { frais = irobot.commander(robot, action) }
    override fun rythme(etat: Doc?) = if (etat?.texte("etat") in setOf(Irobot.BASE, Irobot.ARRET, null)) 5 * 60_000L else 60_000L

    override fun lire(): Map<String, Any?> {
        val e = frais ?: irobot.lire(robot)
        frais = null
        val panne = Irobot.panne(e.erreur) ?: if (e.phase == Irobot.BLOQUE) "il est bloqué" else null
        if (panne != null) Alertes.signaler(n, "$id-panne", "$nom : $panne.", horloge()) else Alertes.resoudre(n, "$id-panne")
        return mapOf(
            "retire" to null, "nom" to nom, "modele" to irobot.robots.find { it.id == robot }?.modele, "etat" to e.phase, "batterie" to e.batterie, "panne" to panne,
            "plein" to e.bacPlein, "reservoir" to e.reservoir?.takeIf { it in 0..100 },
        )
    }

    fun oublier() { Alertes.resoudre(n, "$id-panne"); retirer() }

    companion object {
        private const val DEBUT = "robot-"
        /** L'identifiant du robot sert à s'y connecter : il n'est pas partagé. */
        fun idDe(robot: String) = DEBUT + robot.hashCode().toUInt().toString(16)
        fun tous(docs: Map<maison.socle.Cle, Doc>) = docs.values.filter { it.type == TYPE && it.id.startsWith(DEBUT) && !it.supprime && !it.oui("retire") }.sortedBy { it.texte("nom") }
    }
}
