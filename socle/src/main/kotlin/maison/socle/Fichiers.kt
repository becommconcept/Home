package maison.socle

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Photos et sons. Chaque fichier porte l'empreinte de son contenu : une donnée le cite par ce nom,
 * il ne change jamais et ne peut pas être remplacé par un autre.
 */
class Fichiers(private val dossier: File) {
    init { dossier.mkdirs() }

    private val _presents = MutableStateFlow(dossier.list().orEmpty().filter(::valide).toSet())
    val presents: StateFlow<Set<String>> = _presents.asStateFlow()

    fun ajouter(octets: ByteArray): String {
        require(octets.size <= MAX) { "Fichier trop gros" }
        val id = empreinte(octets)
        if (id !in _presents.value) {
            File(dossier, id).ecrireOctets(octets)
            _presents.update { it + id }
        }
        return id
    }

    fun lire(id: String): File? = if (id in _presents.value) File(dossier, id) else null

    /** Retire ce qui n'est plus cité. Un fichier récent est gardé : la donnée qui le cite peut être en route. */
    fun nettoyer(docs: Collection<Doc>, maintenant: Long) {
        val cites = docs.filter { !it.supprime }.flatMap { d -> d.champs.keys.map(d::texte) }.toSet()
        _presents.value.filter { it !in cites && File(dossier, it).lastModified() < maintenant - JOUR }.forEach { id ->
            _presents.update { it - id }
            File(dossier, id).delete()
        }
    }

    internal fun pieces(id: String): List<Message.Piece> {
        val octets = lire(id)?.readBytes() ?: return emptyList()
        return (octets.indices step PIECE).map { d ->
            Message.Piece(id, d, octets.size, Secret.texte(octets.copyOfRange(d, minOf(d + PIECE, octets.size))))
        }
    }

    companion object {
        const val MAX = 8 shl 20
        private const val PIECE = 48 * 1024
        private const val JOUR = 86_400_000L
        private val FORME = Regex("[0-9a-f]{64}")
        fun valide(id: String) = FORME.matches(id)
        internal fun empreinte(o: ByteArray) = MessageDigest.getInstance("SHA-256").digest(o).joinToString("") { "%02x".format(it) }
    }
}

/** Reconstitue les fichiers reçus sur une connexion. Un contenu qui ne correspond pas à son empreinte est refusé. */
internal class Reception(private val fichiers: Fichiers) {
    private val enCours = HashMap<String, ByteArrayOutputStream>()

    /** Rend l'identifiant du fichier une fois complet. */
    fun recevoir(p: Message.Piece): String? {
        if (!Fichiers.valide(p.id) || p.total !in 1..Fichiers.MAX) throw IOException("Fichier refusé")
        if (p.debut == 0) enCours[p.id] = ByteArrayOutputStream(p.total)
        val suite = enCours[p.id]?.takeIf { it.size() == p.debut } ?: return null
        suite.write(Secret.lire(p.donnees))
        if (suite.size() < p.total) return null
        enCours.remove(p.id)
        val octets = suite.toByteArray()
        if (Fichiers.empreinte(octets) != p.id) throw IOException("Fichier abîmé")
        return fichiers.ajouter(octets)
    }
}
