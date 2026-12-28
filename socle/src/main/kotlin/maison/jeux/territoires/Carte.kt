package maison.jeux.territoires

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** Secteur de l'île. `contour` : suite x, y, x, y… sur un carré de 1000 de côté. `maitre` nul : garnison neutre. */
@Serializable
data class Secteur(val nom: String, val x: Int, val y: Int, val contour: List<Int>, val voisins: List<Int>, val maitre: String? = null, val troupes: Int = NEUTRES) {
    companion object { const val NEUTRES = 2 }
}

/** Dessine une île découpée en secteurs de taille voisine, différente à chaque partie. */
object Cartographe {
    const val COTE = 1000
    /** Frontière commune la plus courte pour que deux secteurs soient voisins : en dessous, on ne la verrait pas sur un téléphone. */
    private const val FRONTIERE = 45.0
    private class P(val x: Double, val y: Double)

    fun taille(joueurs: Int) = when { joueurs <= 2 -> 12; joueurs == 3 -> 15; joueurs == 4 -> 18; joueurs == 5 -> 21; else -> 24 }

    fun dessiner(nombre: Int, hasard: Random): List<Secteur> {
        while (true) essayer(nombre, hasard)?.let { return it }
    }

    private val ile = List(36) { i ->
        val a = 2 * PI * i / 36
        fun r(v: Double) = 500 + 485 * sign(v) * abs(v).pow(.62)
        P(r(cos(a)), r(sin(a)))
    }

    private fun essayer(nombre: Int, hasard: Random): List<Secteur>? {
        var germes = List(nombre) { P(hasard.nextDouble(80.0, 920.0), hasard.nextDouble(80.0, 920.0)) }
        // Chaque germe rejoint plusieurs fois le milieu de son secteur : les tailles s'égalisent.
        repeat(9) { germes = germes.indices.map { milieu(cellule(it, germes)) ?: return null } }
        germes = germes.map { P(it.x + hasard.nextDouble(-22.0, 22.0), it.y + hasard.nextDouble(-22.0, 22.0)) }
        val cellules = germes.indices.map { cellule(it, germes) }
        val voisins = germes.indices.map { i -> germes.indices.filter { it != i && frontiere(cellules[i], germes[i], germes[it]) >= FRONTIERE } }
        if (cellules.any { it.size < 3 } || voisins.indices.any { i -> voisins[i].size < 2 || voisins[i].any { i !in voisins[it] } } || !relie(voisins)) return null
        val noms = NOMS.shuffled(hasard)
        return cellules.mapIndexed { i, c ->
            val m = milieu(c)!!
            Secteur(noms[i], m.x.roundToInt(), m.y.roundToInt(), c.flatMap { listOf(it.x.roundToInt(), it.y.roundToInt()) }, voisins[i])
        }
    }

    /** Partie de l'île plus proche du germe `i` que de tous les autres. */
    private fun cellule(i: Int, germes: List<P>): List<P> {
        var c = ile; val g = germes[i]
        for ((j, o) in germes.withIndex()) if (j != i) {
            fun cote(p: P) = (p.x - (g.x + o.x) / 2) * (o.x - g.x) + (p.y - (g.y + o.y) / 2) * (o.y - g.y)
            val garde = ArrayList<P>()
            for (k in c.indices) {
                val a = c[k]; val b = c[(k + 1) % c.size]; val ca = cote(a); val cb = cote(b)
                if (ca <= 0) garde += a
                if (ca < 0 && cb > 0 || ca > 0 && cb < 0) { val t = ca / (ca - cb); garde += P(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t) }
            }
            c = garde
        }
        return c
    }

    private fun milieu(c: List<P>): P? {
        var aire = 0.0; var x = 0.0; var y = 0.0
        for (k in c.indices) { val a = c[k]; val b = c[(k + 1) % c.size]; val v = a.x * b.y - b.x * a.y; aire += v; x += (a.x + b.x) * v; y += (a.y + b.y) * v }
        return if (abs(aire) < 1) null else P(x / (3 * aire), y / (3 * aire))
    }

    /** Longueur du bord de `c` situé à égale distance des deux germes. */
    private fun frontiere(c: List<P>, g: P, o: P): Double = c.indices.sumOf { k ->
        val a = c[k]; val b = c[(k + 1) % c.size]
        fun egal(p: P) = abs(hypot(p.x - g.x, p.y - g.y) - hypot(p.x - o.x, p.y - o.y)) < .01
        if (egal(a) && egal(b)) hypot(a.x - b.x, a.y - b.y) else 0.0
    }

    private fun relie(voisins: List<List<Int>>): Boolean {
        val vus = mutableSetOf(0); val file = ArrayDeque(listOf(0))
        while (file.isNotEmpty()) voisins[file.removeFirst()].forEach { if (vus.add(it)) file += it }
        return vus.size == voisins.size
    }

    /** Deux secteurs voisins par joueur, aussi loin que possible des autres. */
    fun departs(carte: List<Secteur>, joueurs: Int, hasard: Random): List<List<Int>> {
        fun loin(a: Int, b: Int) = hypot((carte[a].x - carte[b].x).toDouble(), (carte[a].y - carte[b].y).toDouble())
        val capitales = mutableListOf(carte.indices.maxBy { loin(it, hasard.nextInt(carte.size)) })
        while (capitales.size < joueurs) capitales += carte.indices.filter { it !in capitales }.maxBy { s -> capitales.minOf { loin(s, it) } }
        val pris = capitales.toMutableSet()
        return capitales.map { c ->
            val second = carte[c].voisins.filter { it !in pris }.maxByOrNull { v -> (capitales - c).minOf { loin(v, it) } }
            listOfNotNull(c, second?.also { pris += it })
        }
    }

    private val NOMS = listOf(
        "Valbrume", "Rochenoire", "Clairval", "Hautbois", "Montrive", "Sablonne", "Fontgrise", "Ventoux", "Marelle", "Pierrelune", "Corbeval", "Lormont",
        "Brisemer", "Aubépine", "Grandlac", "Tourvieille", "Boisfort", "Selvance", "Noirmont", "Belleroche", "Falaise", "Orval", "Cendrelle", "Roncevau",
    )
}
