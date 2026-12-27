package maison.services

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException

/** Le strict nécessaire de MQTT 3.1.1 pour une courte conversation avec un appareil. À utiliser depuis un seul fil. */
class Mqtt private constructor(private val prise: Socket) : Closeable {
    private val entree = DataInputStream(prise.getInputStream().buffered())
    private val sortie = prise.getOutputStream()
    private val attente = ArrayDeque<Pair<String, ByteArray>>()
    private var numero = 0

    fun abonner(sujet: String) = envoyer(0x82, deux(++numero) + texte(sujet) + 0)

    /** `sur` : attend que le serveur confirme avoir reçu le message, une seule fois. */
    fun publier(sujet: String, contenu: ByteArray, sur: Boolean = false) {
        if (!sur) { envoyer(0x30, texte(sujet) + contenu); return }
        val n = ++numero
        envoyer(0x34, texte(sujet) + deux(n) + contenu)
        val fin = System.nanoTime() + 8_000_000_000
        while (true) {
            val (genre, corps) = paquet(((fin - System.nanoTime()) / 1_000_000).toInt()) ?: throw IOException("Pas de confirmation")
            if (genre shr 4 == 7 && corps.size >= 2 && entier(corps, 0) == n) return
            traiter(genre, corps)
        }
    }

    /** Message suivant, ou rien si le délai passe. */
    fun lire(delai: Int): Pair<String, ByteArray>? {
        val fin = System.nanoTime() + delai * 1_000_000L
        while (attente.isEmpty()) { val (genre, corps) = paquet(((fin - System.nanoTime()) / 1_000_000).toInt()) ?: return null; traiter(genre, corps) }
        return attente.removeFirst()
    }

    override fun close() { runCatching { envoyer(0xE0, ByteArray(0)) }; runCatching { prise.close() } }

    private fun traiter(genre: Int, corps: ByteArray) {
        when (genre shr 4) {
            3 -> {
                val qualite = genre shr 1 and 3; val long = entier(corps, 0); val debut = 2 + long + if (qualite > 0) 2 else 0
                if (debut > corps.size) throw IOException("Message illisible")
                attente += corps.decodeToString(2, 2 + long) to corps.copyOfRange(debut, corps.size)
                if (qualite > 0) envoyer(if (qualite == 1) 0x40 else 0x50, corps.copyOfRange(2 + long, debut))
            }
            5 -> envoyer(0x62, corps.copyOf(2))
            6 -> envoyer(0x70, corps.copyOf(2))
        }
    }

    private fun paquet(delai: Int): Pair<Int, ByteArray>? {
        if (delai <= 0) return null
        prise.soTimeout = delai
        val genre = try { entree.read() } catch (_: SocketTimeoutException) { return null }
        if (genre < 0) throw IOException("Liaison coupée")
        // Un message commencé doit arriver en entier.
        prise.soTimeout = 10_000
        var taille = 0; var rang = 0
        while (true) { val o = entree.readUnsignedByte(); taille = taille or ((o and 127) shl rang); rang += 7; if (o < 128) break; if (rang > 21) throw IOException("Message illisible") }
        if (taille > 4_000_000) throw IOException("Message trop long")
        return genre to ByteArray(taille).also(entree::readFully)
    }

    private fun envoyer(genre: Int, corps: ByteArray) {
        val t = ByteArrayOutputStream().apply { write(genre) }
        var reste = corps.size
        do { val o = reste and 127; reste = reste shr 7; t.write(if (reste > 0) o or 128 else o) } while (reste > 0)
        t.write(corps); sortie.write(t.toByteArray()); sortie.flush()
    }

    companion object {
        fun ouvrir(prise: Socket, client: String, nom: String, motDePasse: String): Mqtt {
            val m = Mqtt(prise)
            try {
                m.envoyer(0x10, texte("MQTT") + byteArrayOf(4, 0xC2.toByte(), 0, 60) + texte(client) + texte(nom) + texte(motDePasse))
                val (genre, corps) = m.paquet(10_000) ?: throw IOException("Pas de réponse")
                if (genre shr 4 != 2 || corps.size < 2) throw IOException("Réponse inattendue")
                when (corps[1].toInt()) { 0 -> Unit; 4, 5 -> throw Reconnexion("Accès refusé"); else -> throw IOException("Appareil occupé") }
                return m
            } catch (e: IOException) { runCatching { prise.close() }; throw e }
        }

        private fun deux(n: Int) = byteArrayOf((n shr 8).toByte(), n.toByte())
        private fun entier(o: ByteArray, i: Int) = (o[i].toInt() and 255 shl 8) or (o[i + 1].toInt() and 255)
        private fun texte(t: String) = t.toByteArray().let { deux(it.size) + it }
    }
}
