package maison.regles

import java.time.LocalDate
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

/** Seuls les profils administrateurs changent la configuration. Tant qu'aucun n'est choisi, tout le monde le peut. */
object Profils {
    fun admins(docs: Map<Cle, Doc>) = docs.deType("profil").filter { it.oui("admin") }
    fun peutConfigurer(docs: Map<Cle, Doc>, moi: String?) = admins(docs).let { a -> a.isEmpty() || a.any { it.id == moi } }
}

object Repas {
    const val TYPE = "repas"
    val MOMENTS = listOf("midi" to "Midi", "soir" to "Soir")

    fun du(docs: Map<Cle, Doc>, date: LocalDate, moment: String): String = docs[Cle(TYPE, "$date-$moment")]?.texte("texte").orEmpty()

    fun ecrire(n: Noeud, date: LocalDate, moment: String, texte: String) {
        if (texte.trim() != du(n.docs.value, date, moment)) n.ecrire(TYPE, "$date-$moment", "texte" to texte.trim())
    }

    fun prevus(docs: Map<Cle, Doc>, date: LocalDate) = MOMENTS.map { (id, nom) -> nom to du(docs, date, id) }.filter { it.second.isNotEmpty() }
}

/** Une note est à son auteur, à des personnes choisies ou à toute la maison. Ceux qui la voient peuvent la modifier. */
object Notes {
    const val TYPE = "note"
    const val TOUS = "tous"

    fun visibles(docs: Map<Cle, Doc>, moi: String?): List<Doc> = docs.deType(TYPE).filter { n ->
        TOUS in n.liste("pour") || n.texte("auteur") == moi.orEmpty() || moi != null && moi in n.liste("pour")
    }.sortedByDescending { it.nombre("quand") }
}

/** Tableau blanc commun. Un trait est une suite de points dans un cadre de 1000 sur 1300, le même sur tous les appareils. */
object Tableau {
    const val TYPE = "trait"
    const val LARGEUR = 1000f
    const val HAUTEUR = 1300f

    data class Point(val x: Float, val y: Float)

    fun traits(docs: Map<Cle, Doc>) = docs.deType(TYPE).sortedWith(compareBy({ it.nombre("quand") }, { it.id }))

    fun points(t: Doc): List<Point> = t.texte("points").split(' ').mapNotNull { p ->
        val (x, y) = p.split(',').mapNotNull(String::toFloatOrNull).takeIf { it.size == 2 } ?: return@mapNotNull null
        Point(x, y)
    }

    fun tracer(n: Noeud, points: List<Point>, couleur: Int, epaisseur: Int, auteur: String?, maintenant: Long): String? {
        if (points.isEmpty()) return null
        val texte = alleger(points).joinToString(" ") { "${it.x.toInt()},${it.y.toInt()}" }
        return n.ecrire(TYPE, champs = arrayOf("points" to texte, "couleur" to couleur, "epaisseur" to epaisseur, "auteur" to auteur, "quand" to maintenant))
    }

    /** Traits touchés par la gomme. */
    fun touches(docs: Map<Cle, Doc>, ou: Point, rayon: Float = 22f): List<Doc> = traits(docs).filter { t ->
        val p = points(t)
        if (p.size == 1) carre(p[0], ou) <= rayon * rayon else p.zipWithNext().any { (a, b) -> distance2(ou, a, b) <= rayon * rayon }
    }

    fun effacer(n: Noeud, traits: List<Doc>) = traits.forEach { n.supprimer(TYPE, it.id) }

    /** Garde la forme avec bien moins de points (Douglas-Peucker). */
    internal fun alleger(p: List<Point>, ecart: Float = 1.5f): List<Point> {
        if (p.size < 3) return p
        val garde = BooleanArray(p.size).also { it[0] = true; it[p.size - 1] = true }
        val pile = ArrayDeque(listOf(0 to p.size - 1))
        while (pile.isNotEmpty()) {
            val (a, b) = pile.removeLast()
            val loin = (a + 1 until b).maxByOrNull { distance2(p[it], p[a], p[b]) } ?: continue
            if (distance2(p[loin], p[a], p[b]) > ecart * ecart) { garde[loin] = true; pile.add(a to loin); pile.add(loin to b) }
        }
        return p.filterIndexed { i, _ -> garde[i] }
    }

    private fun carre(a: Point, b: Point) = (a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y)

    private fun distance2(p: Point, a: Point, b: Point): Float {
        val l = carre(a, b)
        if (l == 0f) return carre(p, a)
        val t = (((p.x - a.x) * (b.x - a.x) + (p.y - a.y) * (b.y - a.y)) / l).coerceIn(0f, 1f)
        return carre(p, Point(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y)))
    }
}
