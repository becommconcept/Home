package maison.socle

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** Donnée partagée entre les appareils. `rev` est attribué par l'écran central et ne fait que croître. */
@Serializable
data class Doc(
    val type: String,
    val id: String,
    val champs: Map<String, JsonElement> = emptyMap(),
    val rev: Long = 0,
    val supprime: Boolean = false,
) {
    val cle get() = Cle(type, id)
    fun texte(nom: String): String = (champs[nom] as? JsonPrimitive)?.contentOrNull ?: ""
    fun oui(nom: String): Boolean = (champs[nom] as? JsonPrimitive)?.booleanOrNull ?: false
    fun a(nom: String): Boolean = nom in champs
    fun liste(nom: String): List<String> = (champs[nom] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    fun nombre(nom: String): Long = (champs[nom] as? JsonPrimitive)?.longOrNull ?: 0
}

/** Profils à qui une donnée privée est destinée. Fixé à la création ; absent, la donnée est pour tous. */
const val ENTRE = "entre"

/** Une donnée supprimée n'a plus de contenu : son retrait peut être annoncé à tous. */
fun Doc.visiblePar(profil: String?) = !a(ENTRE) || profil != null && profil in liste(ENTRE)

@Serializable
data class Cle(val type: String, val id: String)

/**
 * Modification demandée par un appareil. Seuls les champs cités changent : deux personnes peuvent donc
 * modifier deux champs différents de la même donnée sans s'écraser. Une valeur JSON nulle retire le champ.
 */
@Serializable
data class Modif(
    val op: String,
    val type: String,
    val id: String,
    val champs: Map<String, JsonElement> = emptyMap(),
    val supprime: Boolean = false,
) {
    val cle get() = Cle(type, id)

    fun appliquerA(doc: Doc?): Doc {
        // Une donnée supprimée le reste : une modification faite hors ligne ne la fait pas réapparaître.
        if (doc?.supprime == true) return doc
        if (supprime) return Doc(type, id, rev = doc?.rev ?: 0, supprime = true)
        val fusion = (doc?.champs.orEmpty() + champs).filterValues { it !is JsonNull }
        return Doc(type, id, fusion, doc?.rev ?: 0)
    }
}
