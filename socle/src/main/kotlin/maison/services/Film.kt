package maison.services

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Film au format AVI : une suite d'images JPEG et le son brut. Moins compact qu'une vidéo moderne, mais chaque image reste lisible seule,
 * tout appareil sait l'écrire sans matériel particulier, et VLC ou un ordinateur le lit. `son` : 16 bits, une voie, 16 000 mesures par seconde.
 */
class Film(val largeur: Int, val hauteur: Int, val microsParImage: Int, val images: List<ByteArray>, val son: ByteArray) {
    val duree get() = images.size * microsParImage / 1000L

    fun enAvi(): ByteArray {
        val parImage = (SON_PAR_SECONDE.toLong() * microsParImage / 1_000_000).toInt() / 2 * 2
        val index = ByteArrayOutputStream()
        val corps = ByteArrayOutputStream()
        fun morceau(nom: String, o: ByteArray) {
            index.write(entier(nom, 0x10, corps.size() + 4, o.size))
            corps.write(bloc(nom, o))
        }
        var lu = 0
        images.forEachIndexed { i, image ->
            morceau("00dc", image)
            val fin = if (i == images.lastIndex) son.size else minOf(lu + parImage, son.size)
            if (fin > lu) { morceau("01wb", son.copyOfRange(lu, fin)); lu = fin }
        }
        val pistes = if (son.isEmpty()) 1 else 2
        val entete = bloc("avih", nombres(microsParImage, 0, 0, 0x10, images.size, 0, pistes, images.maxOfOrNull { it.size } ?: 0, largeur, hauteur, 0, 0, 0, 0))
        val video = liste(
            "strl",
            bloc("strh", "vidsMJPG".toByteArray() + nombres(0, 0, 0, microsParImage, 1_000_000, 0, images.size, images.maxOfOrNull { it.size } ?: 0, -1, 0) + courts(0, 0, largeur, hauteur)) +
                bloc("strf", nombres(40, largeur, hauteur) + courts(1, 24) + "MJPG".toByteArray() + nombres(largeur * hauteur * 3, 0, 0, 0, 0)),
        )
        val audio = if (pistes == 1) ByteArray(0) else liste(
            "strl",
            bloc("strh", "auds".toByteArray() + nombres(0, 0, 0, 0, 1, CADENCE, 0, son.size / 2, SON_PAR_SECONDE, -1, 2) + courts(0, 0, 0, 0)) +
                bloc("strf", courts(1, 1) + nombres(CADENCE, SON_PAR_SECONDE) + courts(2, 16)),
        )
        return bloc("RIFF", "AVI ".toByteArray() + liste("hdrl", entete + video + audio) + liste("movi", corps.toByteArray()) + bloc("idx1", index.toByteArray()))
    }

    companion object {
        const val CADENCE = 16_000
        const val SON_PAR_SECONDE = CADENCE * 2

        /** Rend nul si ce n'est pas un film de cette application. */
        fun lire(o: ByteArray): Film? = runCatching {
            val b = ByteBuffer.wrap(o).order(ByteOrder.LITTLE_ENDIAN)
            fun nom(i: Int) = String(o, i, 4, Charsets.US_ASCII)
            require(nom(0) == "RIFF" && nom(8) == "AVI ")
            var micros = 0; var l = 0; var h = 0
            val images = ArrayList<ByteArray>(); val son = ByteArrayOutputStream()
            fun parcourir(de: Int, a: Int) {
                var i = de
                while (i + 8 <= a) {
                    val taille = b.getInt(i + 4); require(taille >= 0 && i + 8L + taille <= a)
                    when (nom(i)) {
                        "LIST" -> parcourir(i + 12, i + 8 + taille)
                        "avih" -> { micros = b.getInt(i + 8); l = b.getInt(i + 40); h = b.getInt(i + 44) }
                        "00dc" -> images += o.copyOfRange(i + 8, i + 8 + taille)
                        "01wb" -> son.write(o, i + 8, taille)
                    }
                    i += 8 + taille + taille % 2
                }
            }
            parcourir(12, minOf(o.size, 8 + b.getInt(4)))
            require(images.isNotEmpty() && micros > 0)
            Film(l, h, micros, images, son.toByteArray())
        }.getOrNull()

        /** Réunit les morceaux d'un incident en un seul film. */
        fun reunir(films: List<Film>): Film? = films.firstOrNull()?.let { f ->
            Film(f.largeur, f.hauteur, films.sumOf { it.microsParImage.toLong() * it.images.size }.div(films.sumOf { it.images.size }).toInt(), films.flatMap { it.images }, films.fold(ByteArrayOutputStream()) { t, m -> t.apply { write(m.son) } }.toByteArray())
        }

        private fun nombres(vararg n: Int) = ByteBuffer.allocate(n.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { n.forEach(::putInt) }.array()
        private fun courts(vararg n: Int) = ByteBuffer.allocate(n.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { n.forEach { putShort(it.toShort()) } }.array()
        private fun entier(nom: String, vararg n: Int) = nom.toByteArray() + nombres(*n)
        private fun bloc(nom: String, o: ByteArray) = entier(nom, o.size) + o + ByteArray(o.size % 2)
        private fun liste(nom: String, o: ByteArray) = bloc("LIST", nom.toByteArray() + o)
    }
}
