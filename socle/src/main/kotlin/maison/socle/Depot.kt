package maison.socle

import java.io.File
import java.io.FileOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; classDiscriminator = "t" }

/**
 * Journal sur disque : une ligne JSON par changement, relue au démarrage puis compactée.
 * Une dernière ligne incomplète (coupure de courant) est ignorée.
 */
class Journal(private val fichier: File) {
    private var sortie: FileOutputStream? = null

    fun lire(): List<Doc> {
        if (!fichier.exists()) return emptyList()
        val docs = LinkedHashMap<Cle, Doc>()
        fichier.forEachLine { ligne ->
            runCatching { json.decodeFromString<Doc>(ligne) }.getOrNull()?.let { docs[it.cle] = it }
        }
        remplacer(docs.values)
        return docs.values.toList()
    }

    fun ajouter(docs: Collection<Doc>) {
        val flux = sortie ?: FileOutputStream(fichier, true).also { sortie = it }
        flux.write(docs.joinToString("") { json.encodeToString(it) + "\n" }.toByteArray())
        flux.fd.sync()
    }

    fun remplacer(docs: Collection<Doc>) {
        sortie?.close(); sortie = null
        fichier.ecrireSansRisque(docs.joinToString("") { json.encodeToString(it) + "\n" })
    }

    fun fermer() { sortie?.close(); sortie = null }
}

/** Écrit à côté puis renomme : le fichier est toujours l'ancien ou le nouveau, jamais un mélange. */
fun File.ecrireSansRisque(texte: String) = ecrireOctets(texte.toByteArray())

fun File.ecrireOctets(octets: ByteArray) {
    parentFile?.mkdirs()
    val temp = File(parentFile, "$name.tmp")
    FileOutputStream(temp).use { it.write(octets); it.fd.sync() }
    check(temp.renameTo(this)) { "Impossible d'écrire $name" }
}

@Serializable
data class Appareil(val id: String, val nom: String, val cle: String)
