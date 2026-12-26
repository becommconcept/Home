package maison.socle

import java.util.UUID
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** Ce que voient les modules : les mêmes appels sur l'écran central et sur un téléphone. */
interface Noeud {
    val docs: StateFlow<Map<Cle, Doc>>
    fun modifier(modif: Modif)
    fun fermer()
}

fun nouvelId(): String = UUID.randomUUID().toString()

fun Noeud.ecrire(type: String, id: String = nouvelId(), vararg champs: Pair<String, Any?>): String {
    modifier(Modif(nouvelId(), type, id, champs.associate { (k, v) -> k to v.enJson() }))
    return id
}

fun Noeud.supprimer(type: String, id: String) = modifier(Modif(nouvelId(), type, id, supprime = true))

fun Map<Cle, Doc>.deType(type: String): List<Doc> = values.filter { it.type == type && !it.supprime }

private fun Any?.enJson(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is Boolean -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    else -> JsonPrimitive(toString())
}
