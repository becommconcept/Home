package maison.services

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import maison.socle.json

data class Requete(val methode: String, val url: String, val entetes: Map<String, String> = emptyMap(), val corps: String? = null)
/** `suite` : nouvelle adresse indiquée par le site. */
data class Reponse(val code: Int, val texte: String, val suite: String? = null) {
    val bon get() = code in 200..299
    fun objet(): JsonElement = runCatching { json.parseToJsonElement(texte) }.getOrElse { throw IOException("Réponse illisible") }
}

fun interface Reseau { fun appeler(r: Requete): Reponse }

/** Range les secrets de l'écran central. Ils ne sont jamais partagés avec les téléphones. */
interface Coffre {
    fun lire(nom: String): String?
    fun garder(nom: String, valeur: String?)
}

/** Le service refuse le compte : la personne doit s'identifier de nouveau. */
class Reconnexion(message: String) : IOException(message)

/** Le service a répondu, mais refuse la demande. */
class Refus(val code: Int, val detail: String) : IOException("Demande refusée (${raison(code, detail)})")

/** Code et motif courts donnés par le service, sans recopier sa réponse entière. */
internal fun raison(code: Int, texte: String): String {
    val o = runCatching { json.parseToJsonElement(texte) }.getOrNull()
    val motif = listOf("error", "exveErrorId", "errorCode", "code").firstNotNullOfOrNull { o[it].chaine }
    return listOfNotNull("$code", motif?.take(40)).joinToString(", ")
}

object Internet : Reseau {
    override fun appeler(r: Requete): Reponse {
        val c = URL(r.url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000; c.readTimeout = 20_000; c.requestMethod = r.methode; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Maison")
            r.entetes.forEach(c::setRequestProperty)
            if (r.corps != null) { c.doOutput = true; c.outputStream.use { it.write(r.corps.toByteArray()) } }
            else if (r.methode in setOf("POST", "PUT")) { c.doOutput = true; c.outputStream.close() }
            val code = c.responseCode
            val flux = if (code < 400) c.inputStream else c.errorStream
            return Reponse(code, flux?.use { it.readBytes().decodeToString() }.orEmpty(), c.getHeaderField("Location"))
        } finally { c.disconnect() }
    }
}

internal fun formulaire(url: String, vararg champs: Pair<String, String>) = Requete(
    "POST", url, mapOf("Content-Type" to "application/x-www-form-urlencoded", "Accept" to "application/json"),
    champs.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" },
)

internal operator fun JsonElement?.get(nom: String): JsonElement? = (this as? JsonObject)?.get(nom)
internal val JsonElement?.premier: JsonElement? get() = (this as? JsonArray)?.firstOrNull()
internal val JsonElement?.elements: List<JsonElement> get() = (this as? JsonArray).orEmpty()
internal val JsonElement?.chaine: String? get() = (this as? JsonPrimitive)?.contentOrNull
internal val JsonElement?.entier: Int? get() = chaine?.toDoubleOrNull()?.toInt()
internal val JsonElement?.long: Long? get() = chaine?.toDoubleOrNull()?.toLong()
