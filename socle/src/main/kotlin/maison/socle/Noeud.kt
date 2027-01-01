package maison.socle

import java.util.UUID
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** Ce que voient les modules : les mêmes appels sur l'écran central et sur un téléphone. */
interface Noeud {
    val docs: StateFlow<Map<Cle, Doc>>
    val fichiers: Fichiers
    /** Fichiers d'installation de l'application. */
    val paquets: Paquets
    fun modifier(modif: Modif)
    /** Garde une photo ou un son et le partage. Rend le nom à citer dans une donnée. */
    fun joindre(octets: ByteArray): String
    /** Réclame un fichier cité mais absent de cet appareil. Il apparaît ensuite dans `fichiers.presents`. */
    fun demander(id: String)
    /** Réclame un fichier d'installation. Un téléphone le demande toujours à l'écran central, qui le demande à l'appareil `de`. */
    fun reclamer(id: String, taille: Long, de: String)
    /** Nom de cet appareil pour les passages directs. */
    val appareil: String
    /** Envoie à un appareil, ou à tous les autres si `vers` est nul. Faux si la liaison ne le permet pas maintenant. */
    fun direct(vers: String?, contenu: String): Boolean
    /** `recu` est appelé hors du fil principal avec l'appareil d'origine et le contenu. */
    fun ecouter(recu: (de: String, contenu: String) -> Unit)
    fun fermer()
}

fun nouvelId(): String = UUID.randomUUID().toString()

fun Noeud.ecrire(type: String, id: String = nouvelId(), vararg champs: Pair<String, Any?>): String {
    modifier(Modif(nouvelId(), type, id, champs.associate { (k, v) -> k to v.enJson() }))
    return id
}

fun Noeud.supprimer(type: String, id: String) = modifier(Modif(nouvelId(), type, id, supprime = true))

fun Map<Cle, Doc>.deType(type: String): List<Doc> = values.filter { it.type == type && !it.supprime }

internal fun Any?.enJson(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is Boolean -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is Collection<*> -> JsonArray(map { it.enJson() })
    else -> JsonPrimitive(toString())
}
