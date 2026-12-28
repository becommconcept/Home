package maison.services

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/** Détection de mouvement sur des images grises réduites. Une image donnée est comparée à une moyenne des précédentes. */
class DetecteurMouvement(sensibilite: Int) {
    private val part = when (sensibilite) { 1 -> .06f; 3 -> .015f; else -> .03f }
    private val ecart = when (sensibilite) { 1 -> 26f; 3 -> 12f; else -> 18f }
    private var fond: FloatArray? = null
    private var vues = 0
    private var suite = 0
    /** Vrai si l'image est presque noire : la caméra ne peut rien voir. */
    var noir = false
        private set

    /** `cases` : clarté moyenne de chaque case de l'image, de 0 à 255. Vrai si quelque chose bouge depuis plusieurs images. */
    fun voir(cases: FloatArray): Boolean {
        val moyenne = cases.average().toFloat()
        noir = moyenne < 10
        val f = fond?.takeIf { it.size == cases.size }
        if (f == null) { fond = cases.copyOf(); vues = 1; suite = 0; return false }
        // Une lampe ou un nuage change toute l'image à la fois : seul compte ce qui change plus que le reste. La médiane résiste à un corps qui remplit la moitié de l'image.
        val ecarts = FloatArray(cases.size) { cases[it] - f[it] }
        val global = ecarts.sortedArray()[ecarts.size / 2]
        val touchees = ecarts.count { abs(it - global) > ecart }.toFloat() / cases.size
        val bouge = vues >= DEBUT && !noir && touchees >= part
        // Le fond suit lentement la lumière du jour, et plus vite au début.
        val poids = if (vues < DEBUT) .4f else if (bouge) .02f else .08f
        for (i in f.indices) f[i] += ecarts[i] * poids
        vues++
        suite = if (bouge) suite + 1 else 0
        return suite >= CONFIRME
    }

    companion object {
        const val COLONNES = 32
        const val LIGNES = 24
        private const val DEBUT = 10
        private const val CONFIRME = 3

        /** Réduit une image en `COLONNES` x `LIGNES` cases. `pas` : octets d'une ligne à la suivante. */
        fun reduire(largeur: Int, hauteur: Int, lire: (x: Int, y: Int) -> Int): FloatArray = FloatArray(COLONNES * LIGNES) { i ->
            val x0 = i % COLONNES * largeur / COLONNES; val y0 = i / COLONNES * hauteur / LIGNES
            val x1 = (i % COLONNES + 1) * largeur / COLONNES; val y1 = (i / COLONNES + 1) * hauteur / LIGNES
            var somme = 0; var n = 0
            for (y in y0 until y1 step 4) for (x in x0 until x1 step 4) { somme += lire(x, y); n++ }
            somme / n.coerceAtLeast(1).toFloat()
        }
    }
}

/** L'écran central a-t-il changé de position ? Compare la direction du poids à celle du départ. */
class DetecteurDeplacement {
    private var repos: FloatArray? = null
    private val derniers = ArrayDeque<FloatArray>()
    private var dehors = 0L

    fun voir(x: Float, y: Float, z: Float, maintenant: Long): Boolean {
        derniers += floatArrayOf(x, y, z); if (derniers.size > MESURES) derniers.removeFirst()
        if (derniers.size < MESURES) return false
        // Une moyenne courte : une porte qui claque fait vibrer sans changer la position.
        val m = FloatArray(3) { a -> derniers.map { it[a] }.average().toFloat() }
        val r = repos ?: m.also { repos = it }
        if (angle(m, r) < ANGLE) { dehors = 0; return false }
        if (dehors == 0L) dehors = maintenant
        return maintenant - dehors >= DUREE
    }

    private fun angle(a: FloatArray, b: FloatArray): Double {
        fun norme(v: FloatArray) = sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble())
        val n = norme(a) * norme(b)
        return if (n < 1) 0.0 else Math.toDegrees(acos(((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / n).coerceIn(-1.0, 1.0)))
    }

    private companion object { const val MESURES = 5; const val ANGLE = 10.0; const val DUREE = 600L }
}

/** Bruit de verre brisé, d'après les notes du modèle de reconnaissance de sons YAMNet. */
object BruitVerre {
    /** Verre, éclats, fracas, casse : rangs dans la liste des sons du modèle. */
    private val RANGS = intArrayOf(435, 437, 463, 464)
    /** Réglés sur les 40 enregistrements de verre brisé du jeu public ESC-50 : 36 reconnus au niveau 2, sans fausse alerte sur 400 autres sons de maison. */
    private fun seuil(sensibilite: Int) = when (sensibilite) { 1 -> .4f; 3 -> .15f; else -> .2f }
    fun reconnu(notes: FloatArray, sensibilite: Int) = RANGS.any { notes[it] >= seuil(sensibilite) }
}

/** Dernières secondes gardées en mémoire vive, jamais écrites tant que rien ne se passe. */
class Tampon<T>(private val duree: Long) {
    private val elements = ArrayDeque<Pair<Long, T>>()
    @Synchronized fun ajouter(quand: Long, e: T) { elements += quand to e; while (elements.first().first < quand - duree) elements.removeFirst() }
    @Synchronized fun derniere(): T? = elements.lastOrNull()?.second
    /** Rend ce qui est gardé, puis vide le tampon : le morceau suivant commence où celui-ci finit. */
    @Synchronized fun prendre(): List<Pair<Long, T>> = elements.toList().also { elements.clear() }
}
