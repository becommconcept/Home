package maison.socle

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Paquet en cours de réception. `echec` : il est abandonné, à réclamer de nouveau. */
data class Arrivee(val id: String, val recu: Long, val total: Long, val echec: Boolean = false)

/**
 * Fichiers d'installation, trop gros pour `Fichiers` : ils ne sont jamais tenus en mémoire et ne partent que réclamés,
 * morceau après morceau. Après une coupure, la réception reprend où elle s'était arrêtée.
 */
class Paquets(private val dossier: File) {
    init { dossier.mkdirs() }

    private val _presents = MutableStateFlow(dossier.list().orEmpty().filter(Fichiers::valide).toSet())
    val presents: StateFlow<Set<String>> = _presents.asStateFlow()
    private val _arrivee = MutableStateFlow<Arrivee?>(null)
    val arrivee: StateFlow<Arrivee?> = _arrivee.asStateFlow()

    fun lire(id: String): File? = if (id in _presents.value) File(dossier, id) else null
    val place: Long get() = dossier.usableSpace

    /** Copie un fichier de l'appareil et rend l'empreinte qui le nomme. */
    fun ajouter(source: InputStream): String {
        val copie = File.createTempFile("copie", null, dossier)
        try {
            val id = DigestInputStream(source, MessageDigest.getInstance("SHA-256")).let { flux ->
                FileOutputStream(copie).use { flux.copyTo(it); it.fd.sync() }
                flux.messageDigest.digest().hexa()
            }
            check(copie.renameTo(File(dossier, id))) { "Impossible de garder le fichier" }
            _presents.update { it + id }
            return id
        } finally { copie.delete() }
    }

    /** Efface tout le reste, sauf ce qui est en train d'arriver. */
    @Synchronized
    fun garder(ids: Set<String>) {
        _presents.update { it intersect ids }
        val attendu = enCours()?.id
        dossier.listFiles().orEmpty().filter { it.name !in ids && it.name != "$attendu$PARTIEL" && !it.name.startsWith("copie") }.forEach { it.delete() }
    }

    /** N'attend plus rien. Ce qui est déjà arrivé reste, pour une prochaine demande. */
    @Synchronized
    fun renoncer() { _arrivee.value = null }

    /** Rend la première demande à envoyer, nulle si le paquet est déjà là. */
    @Synchronized
    internal fun vouloir(id: String, total: Long): Message.DemandePaquet? {
        if (!Fichiers.valide(id) || total !in 1..MAX || id in _presents.value) return null
        _arrivee.value = Arrivee(id, partiel(id).length().takeIf { it < total } ?: 0L.also { partiel(id).delete() }, total)
        return demande()
    }

    private fun enCours() = _arrivee.value?.takeIf { !it.echec }
    private fun partiel(id: String) = File(dossier, id + PARTIEL)

    /** Demande à refaire après une coupure. */
    @Synchronized
    internal fun demande() = enCours()?.let { Message.DemandePaquet(it.id, it.recu) }

    /** Range un morceau et rend la demande du suivant. Un morceau arrivé deux fois est ignoré. */
    @Synchronized
    internal fun recevoir(p: Message.Paquet): Message.DemandePaquet? {
        val a = enCours()?.takeIf { it.id == p.id } ?: return null
        val octets = Secret.lire(p.donnees)
        if (octets.isEmpty()) { _arrivee.value = a.copy(echec = true); return null }
        if (p.debut != a.recu) return null
        val fichier = partiel(a.id)
        val recu = a.recu + octets.size
        if (recu <= a.total) FileOutputStream(fichier, true).use { it.write(octets) }
        if (recu < a.total) { _arrivee.value = a.copy(recu = recu); return demande() }
        if (recu == a.total && empreinte(fichier) == a.id && fichier.renameTo(File(dossier, a.id))) {
            _arrivee.value = null
            _presents.update { it + a.id }
        } else { fichier.delete(); _arrivee.value = a.copy(echec = true) }
        return null
    }

    /** Morceau vide si le fichier n'est pas ici : l'autre appareil cesse d'attendre. */
    internal fun piece(d: Message.DemandePaquet): Message.Paquet {
        val octets = runCatching {
            RandomAccessFile(lire(d.id)!!, "r").use { f -> ByteArray((f.length() - d.debut).coerceIn(0, PIECE).toInt()).also { f.seek(d.debut); f.readFully(it) } }
        }.getOrDefault(ByteArray(0))
        return Message.Paquet(d.id, d.debut, Secret.texte(octets))
    }

    private fun empreinte(f: File) = DigestInputStream(FileInputStream(f), MessageDigest.getInstance("SHA-256")).use { flux ->
        val tampon = ByteArray(1 shl 16)
        while (flux.read(tampon) >= 0) Unit
        flux.messageDigest.digest().hexa()
    }

    private fun ByteArray.hexa() = joinToString("") { "%02x".format(it) }

    companion object {
        const val MAX = 400L shl 20
        private const val PIECE = 256L * 1024
        private const val PARTIEL = ".partiel"
    }
}
