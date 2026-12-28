package maison.regles

import java.text.Normalizer

/** Recherche sans tenir compte des accents ni des majuscules. */
object Recherche {
    private val ACCENTS = Regex("\\p{Mn}+")
    private val SEPARATEURS = Regex("[^\\p{L}\\p{N}]+")

    fun simplifier(texte: String): String = mots(texte).joinToString(" ")

    private fun mots(texte: String) = Normalizer.normalize(texte.lowercase().replace("œ", "oe").replace("æ", "ae"), Normalizer.Form.NFD)
        .replace(ACCENTS, "").split(SEPARATEURS).filter { it.isNotEmpty() }

    /** Chaque mot cherché doit commencer un mot du texte. Un nombre d'un ou deux chiffres est un jour : il doit être entier. */
    fun trouve(cherche: String, texte: String): Boolean {
        val la = mots(texte)
        return mots(cherche).all { m -> if (m.length <= 2 && m.all(Char::isDigit)) m.trimStart('0') in la else la.any { it.startsWith(m) } }
    }
}
