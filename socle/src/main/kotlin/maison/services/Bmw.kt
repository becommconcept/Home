package maison.services

import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/** Demande d'accès à valider par la personne sur la page de BMW. */
data class Autorisation(val code: String, val page: String, val attente: Int, val expire: Long, internal val appareil: String, internal val preuve: String)

data class EtatVoiture(
    val batterie: Int?, val cible: Int?, val autonomie: Int?, val enCharge: Boolean?, val minutes: Int?, val branchee: Boolean?,
    val verrouillee: Boolean?, val kilometres: Int?, val quand: Long?,
)

/** Le nombre d'appels permis par BMW pour la journée est presque atteint. */
class QuotaAtteint : IOException("Limite de BMW atteinte pour aujourd'hui")

/** Lecture officielle BMW CarData. Elle ne permet aucune commande et se limite à 50 appels par jour. */
class Bmw(private val coffre: Coffre, private val reseau: Reseau, private val horloge: () -> Long = System::currentTimeMillis) {
    private var jeton: String? = null
    private var recu = 0L

    val relie get() = coffre.lire(RENOUVELLEMENT) != null

    fun demander(client: String): Autorisation {
        val alea = ByteArray(48).also(SecureRandom()::nextBytes)
        val preuve = B64.encodeToString(alea)
        val defi = B64.encodeToString(MessageDigest.getInstance("SHA-256").digest(preuve.toByteArray()))
        fun demande(acces: String) = reseau.appeler(
            formulaire("$COMPTE/device/code", "client_id" to client.trim(), "response_type" to "device_code", "code_challenge" to defi, "code_challenge_method" to "S256", "scope" to "authenticate_user openid $acces"),
        )
        // BMW attend les deux accès activés sur le site ; le second ne sert pas ici et peut manquer.
        var r = demande("cardata:api:read cardata:streaming:read")
        if (r.code in 400..403 && "scope" in r.texte) r = demande("cardata:api:read")
        if (r.code in 400..403) throw Reconnexion("BMW refuse cet identifiant (${raison(r.code, r.texte)}). Vérifiez que « CarData API » et « CarData Stream » sont activés, attendez deux minutes, puis réessayez")
        if (!r.bon) throw Refus(r.code, r.texte)
        val o = r.objet()
        coffre.garder(CLIENT, client.trim())
        val code = o["user_code"].chaine ?: throw IOException("Réponse incomplète")
        return Autorisation(
            code, o["verification_uri_complete"].chaine ?: o["verification_uri"].chaine?.let { "$it?user_code=$code" } ?: throw IOException("Réponse incomplète"),
            (o["interval"].entier ?: 5).coerceIn(5, 60), horloge() + (o["expires_in"].long ?: 600) * 1000, o["device_code"].chaine.orEmpty(), preuve,
        )
    }

    /** Vrai une fois l'accès validé. Rend une demande plus espacée si BMW le réclame. */
    fun verifier(a: Autorisation): Pair<Boolean, Autorisation> {
        val r = reseau.appeler(
            formulaire("$COMPTE/token", "client_id" to coffre.lire(CLIENT).orEmpty(), "grant_type" to "urn:ietf:params:oauth:grant-type:device_code", "device_code" to a.appareil, "code_verifier" to a.preuve),
        )
        if (r.bon) { retenir(r.objet()); return true to a }
        return when (runCatching { r.objet()["error"].chaine }.getOrNull()) {
            "authorization_pending" -> false to a
            "slow_down" -> false to a.copy(attente = a.attente + 5)
            else -> throw if (r.code >= 500) Refus(r.code, r.texte) else Reconnexion("BMW n’a pas validé l’accès (${raison(r.code, r.texte)}). Recommencez avec un nouveau code")
        }
    }

    fun oublier() { listOf(RENOUVELLEMENT, CLIENT, VOITURE, GROUPE).forEach { coffre.garder(it, null) }; jeton = null }

    fun lire(): EtatVoiture {
        val voiture = coffre.lire(VOITURE) ?: trouver()
        val donnees = try {
            api("GET", "/customers/vehicles/$voiture/telematicData?containerId=${coffre.lire(GROUPE) ?: grouper()}")
        } catch (e: Refus) {
            // Le groupe de données a pu être supprimé chez BMW.
            if ("CU-105" !in e.detail) throw e
            coffre.garder(GROUPE, null)
            api("GET", "/customers/vehicles/$voiture/telematicData?containerId=${grouper()}")
        }.objet()["telematicData"]
        fun v(nom: String): String? = donnees[nom]["value"].chaine?.takeIf { it.isNotBlank() }
        fun n(vararg noms: String): Int? = noms.firstNotNullOfOrNull { v(it)?.toDoubleOrNull()?.toInt() }
        val charge = v(CHARGE)?.uppercase()?.filter(Char::isLetter)
        val serrure = v(SERRURE)?.uppercase()
        return EtatVoiture(
            n(NIVEAU, NIVEAU_AFFICHE), n(CIBLE), n(AUTONOMIE, AUTONOMIE_BIS),
            charge?.let { it.startsWith("CHARGINGACTIVE") || it == "CHARGING" }, n(DUREE), v(PRISE)?.lowercase()?.let { it == "true" || it == "1" },
            when { serrure == null -> null; "UNLOCKED" in serrure || "SELECTIVE" in serrure -> false; "LOCKED" in serrure || "SECURED" in serrure -> true; else -> null },
            n(KILOMETRES), listOf(NIVEAU, NIVEAU_AFFICHE, SERRURE, CHARGE).mapNotNull { nom -> donnees[nom]["timestamp"].chaine?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } }.maxOrNull(),
        )
    }

    private fun trouver(): String {
        val r = api("GET", "/customers/vehicles/mappings").objet()
        val voitures = r.elements.ifEmpty { r["mappings"].elements.ifEmpty { listOf(r) } }
        val vin = (voitures.find { it["mappingType"].chaine == "PRIMARY" } ?: voitures.firstOrNull())["vin"].chaine ?: throw IOException("Aucune voiture sur ce compte")
        return vin.also { coffre.garder(VOITURE, it) }
    }

    /** Reprend le groupe déjà créé par l'application : BMW en limite le nombre. */
    private fun grouper(): String {
        val liste = api("GET", "/customers/containers").objet().let { l -> l.elements.ifEmpty { l["containers"].elements } }
        val connu = liste.find { it["name"].chaine == NOM && it["state"].chaine.let { s -> s == null || s == "ACTIVE" } }
        val groupe = connu ?: api("POST", "/customers/containers", buildJsonObject {
            put("name", JsonPrimitive(NOM)); put("purpose", JsonPrimitive("Affichage dans la maison"))
            put("technicalDescriptors", buildJsonArray { DONNEES.forEach { add(JsonPrimitive(it)) } })
        }.toString()).objet()
        return (groupe["containerId"].chaine ?: throw IOException("Réponse incomplète")).also { coffre.garder(GROUPE, it) }
    }

    private fun api(methode: String, chemin: String, corps: String? = null): Reponse {
        val acces = jeton()
        compter()
        val entetes = mapOf("Authorization" to "Bearer $acces", "x-version" to "v1", "Accept" to "application/json") + if (corps != null) mapOf("Content-Type" to "application/json") else emptyMap()
        val r = reseau.appeler(Requete(methode, "https://api-cardata.bmwgroup.com$chemin", entetes, corps))
        if (r.code == 401) jeton = null
        return if (r.bon) r else throw Refus(r.code, r.texte)
    }

    /** Le compteur survit à un redémarrage : BMW bloque l'accès au-delà de 50 appels. */
    private fun compter() {
        val jour = Instant.ofEpochMilli(horloge()).atZone(ZoneOffset.UTC).toLocalDate().toString()
        val (d, n) = coffre.lire(APPELS)?.split(' ')?.takeIf { it.size == 2 } ?: listOf("", "0")
        val fait = if (d == jour) n.toIntOrNull() ?: 0 else 0
        if (fait >= LIMITE) throw QuotaAtteint()
        coffre.garder(APPELS, "$jour ${fait + 1}")
    }

    private fun jeton(): String {
        jeton?.takeIf { horloge() - recu < 45 * 60_000 }?.let { return it }
        val ancien = coffre.lire(RENOUVELLEMENT) ?: throw Reconnexion("Compte non relié")
        val r = reseau.appeler(formulaire("$COMPTE/token", "client_id" to coffre.lire(CLIENT).orEmpty(), "grant_type" to "refresh_token", "refresh_token" to ancien))
        if (r.code in 400..403) throw Reconnexion("Le compte BMW doit être relié de nouveau")
        if (!r.bon) throw Refus(r.code, r.texte)
        return retenir(r.objet())
    }

    /** Chaque renouvellement remplace le précédent : il est gardé aussitôt. */
    private fun retenir(o: JsonElement): String {
        val neuf = o["access_token"].chaine ?: throw IOException("Réponse incomplète")
        o["refresh_token"].chaine?.let { coffre.garder(RENOUVELLEMENT, it) }
        jeton = neuf; recu = horloge()
        return neuf
    }

    companion object {
    /** Forme des identifiants client de BMW. */
    fun plausible(client: String) = FORME.matches(client.trim())
        private const val COMPTE = "https://customer.bmwgroup.com/gcdm/oauth"
        private const val NOM = "Maison"
        private val FORME = Regex("[0-9A-Fa-f]{8}(-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}")
        private const val LIMITE = 45
        private const val CLIENT = "bmw-client"
        private const val RENOUVELLEMENT = "bmw"
        private const val VOITURE = "bmw-voiture"
        private const val GROUPE = "bmw-groupe"
        private const val APPELS = "bmw-appels"
        private val B64: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()

        private const val NIVEAU = "vehicle.drivetrain.batteryManagement.header"
        private const val NIVEAU_AFFICHE = "vehicle.powertrain.electric.battery.stateOfCharge.displayed"
        private const val CIBLE = "vehicle.powertrain.electric.battery.stateOfCharge.target"
        private const val AUTONOMIE = "vehicle.drivetrain.electricEngine.kombiRemainingElectricRange"
        private const val AUTONOMIE_BIS = "vehicle.drivetrain.electricEngine.remainingElectricRange"
        private const val CHARGE = "vehicle.drivetrain.electricEngine.charging.status"
        private const val DUREE = "vehicle.drivetrain.electricEngine.charging.timeToFullyCharged"
        private const val PRISE = "vehicle.powertrain.tractionBattery.charging.port.anyPosition.isPlugged"
        private const val SERRURE = "vehicle.cabin.door.lock.status"
        private const val KILOMETRES = "vehicle.vehicle.travelledDistance"
        private val DONNEES = listOf(NIVEAU, NIVEAU_AFFICHE, CIBLE, AUTONOMIE, AUTONOMIE_BIS, CHARGE, DUREE, PRISE, SERRURE, KILOMETRES)
    }
}
