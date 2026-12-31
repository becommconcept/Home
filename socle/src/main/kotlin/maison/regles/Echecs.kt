package maison.regles

import kotlin.math.abs
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.nouvelId
import maison.socle.supprimer

/** Déplacement d'une case à une autre. Les cases vont de 0 (a1) à 63 (h8). */
data class Coup(val de: Int, val vers: Int, val promotion: Char? = null) {
    val texte get() = nomCase(de) + nomCase(vers) + (promotion ?: "")

    companion object {
        fun nomCase(c: Int) = "${'a' + c % 8}${'1' + c / 8}"
        fun lire(t: String): Coup? {
            if (!Regex("([a-h][1-8]){2}[qrbn]?").matches(t)) return null
            fun case(i: Int) = (t[i] - 'a') + 8 * (t[i + 1] - '1')
            return Coup(case(0), case(2), t.getOrNull(4))
        }
    }
}

/** Échiquier à un moment donné. Majuscules pour les blancs, comme dans la notation internationale : K, Q, R, B, N, P. */
class Position private constructor(private val cases: CharArray, val auxBlancs: Boolean, private val roques: String, private val passant: Int, val calmes: Int) {
    operator fun get(c: Int): Char? = cases[c].takeIf { it != VIDE }

    /** Deux positions sont les mêmes si elles offrent les mêmes coups. */
    val empreinte get() = String(cases) + auxBlancs + roques + if (passant >= 0 && coups().any { it.vers == passant && cases[it.de].uppercaseChar() == 'P' }) passant else ""

    val echec get() = attaquee(roi(auxBlancs), !auxBlancs)
    val roiMenace get() = if (echec) roi(auxBlancs) else null
    private fun roi(blanc: Boolean) = cases.indexOf(if (blanc) 'K' else 'k')

    fun coups(): List<Coup> = possibles().filter { val p = apres(it); !p.attaquee(p.roi(auxBlancs), !auxBlancs) }

    /** Applique le coup sans le vérifier. */
    fun apres(m: Coup): Position {
        val t = cases.copyOf(); val piece = t[m.de]; val genre = piece.uppercaseChar(); val prise = t[m.vers] != VIDE
        t[m.vers] = m.promotion?.let { if (auxBlancs) it.uppercaseChar() else it } ?: piece
        t[m.de] = VIDE
        if (genre == 'P' && m.vers == passant) t[m.vers + if (auxBlancs) -8 else 8] = VIDE
        if (genre == 'K' && abs(m.vers - m.de) == 2) {
            val court = m.vers > m.de; val coin = if (court) m.de + 3 else m.de - 4
            t[(m.de + m.vers) / 2] = t[coin]; t[coin] = VIDE
        }
        val restent = roques.filter { r -> val (roi, tour) = ROQUES.getValue(r); m.de != roi && m.de != tour && m.vers != tour }
        val saut = if (genre == 'P' && abs(m.vers - m.de) == 16) (m.de + m.vers) / 2 else -1
        return Position(t, !auxBlancs, restent, saut, if (genre == 'P' || prise) 0 else calmes + 1)
    }

    /** Trop peu de pièces pour mater : roi seul, ou roi et une seule pièce légère, ou fous de même couleur. */
    val insuffisant: Boolean get() {
        val reste = cases.indices.filter { cases[it] != VIDE && cases[it].uppercaseChar() != 'K' }
        if (reste.any { cases[it].uppercaseChar() !in "BN" }) return false
        return reste.size <= 1 || reste.all { cases[it].uppercaseChar() == 'B' } && reste.map { (it % 8 + it / 8) % 2 }.distinct().size == 1
    }

    private fun possibles(): List<Coup> = buildList {
        for (de in 0..63) {
            val p = cases[de]; if (p == VIDE || p.isUpperCase() != auxBlancs) continue
            when (val genre = p.uppercaseChar()) {
                'P' -> pion(de)
                'N', 'K' -> (if (genre == 'N') CAVALIER else ROI).forEach { (dx, dy) -> val v = pas(de, dx, dy); if (v >= 0 && libre(v)) add(Coup(de, v)) }
                else -> rayons(genre).forEach { (dx, dy) ->
                    var v = pas(de, dx, dy)
                    while (v >= 0 && libre(v)) { add(Coup(de, v)); if (cases[v] != VIDE) break; v = pas(v, dx, dy) }
                }
            }
        }
        roques.filter { it.isUpperCase() == auxBlancs }.forEach { r ->
            val (roi, tour) = ROQUES.getValue(r); val sens = if (tour > roi) 1 else -1
            val vide = (minOf(roi, tour) + 1 until maxOf(roi, tour)).all { cases[it] == VIDE }
            if (vide && (0..2).none { attaquee(roi + it * sens, !auxBlancs) }) add(Coup(roi, roi + 2 * sens))
        }
    }

    private fun MutableList<Coup>.pion(de: Int) {
        val sens = if (auxBlancs) 1 else -1
        fun ajouter(v: Int) { if (v / 8 == 0 || v / 8 == 7) "qrbn".forEach { add(Coup(de, v, it)) } else add(Coup(de, v)) }
        val devant = pas(de, 0, sens)
        if (devant >= 0 && cases[devant] == VIDE) {
            ajouter(devant)
            if (de / 8 == (if (auxBlancs) 1 else 6) && cases[devant + 8 * sens] == VIDE) add(Coup(de, devant + 8 * sens))
        }
        listOf(-1, 1).forEach { dx -> val v = pas(de, dx, sens); if (v >= 0 && (cases[v] != VIDE && libre(v) || v == passant)) ajouter(v) }
    }

    private fun libre(c: Int) = cases[c] == VIDE || cases[c].isUpperCase() != auxBlancs

    private fun attaquee(c: Int, parBlancs: Boolean): Boolean {
        if (c < 0) return false
        fun est(v: Int, genres: String) = v >= 0 && cases[v] != VIDE && cases[v].isUpperCase() == parBlancs && cases[v].uppercaseChar() in genres
        if (listOf(-1, 1).any { est(pas(c, it, if (parBlancs) -1 else 1), "P") } || CAVALIER.any { (x, y) -> est(pas(c, x, y), "N") } || ROI.any { (x, y) -> est(pas(c, x, y), "K") }) return true
        return ROI.any { (x, y) ->
            var v = pas(c, x, y); while (v >= 0 && cases[v] == VIDE) v = pas(v, x, y)
            est(v, if (x == 0 || y == 0) "QR" else "QB")
        }
    }

    companion object {
        private const val VIDE = '.'
        private val ROI = (-1..1).flatMap { x -> (-1..1).map { y -> x to y } } - (0 to 0)
        private val CAVALIER = listOf(1 to 2, 2 to 1, -1 to 2, -2 to 1, 1 to -2, 2 to -1, -1 to -2, -2 to -1)
        /** Cases de départ du roi et de la tour pour chaque roque encore permis. */
        private val ROQUES = mapOf('K' to (4 to 7), 'Q' to (4 to 0), 'k' to (60 to 63), 'q' to (60 to 56))
        private fun rayons(genre: Char) = when (genre) { 'R' -> ROI.filter { it.first == 0 || it.second == 0 }; 'B' -> ROI.filter { it.first != 0 && it.second != 0 }; else -> ROI }
        private fun pas(c: Int, dx: Int, dy: Int): Int { val x = c % 8 + dx; val y = c / 8 + dy; return if (x in 0..7 && y in 0..7) x + 8 * y else -1 }

        val DEPART = lire("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")

        /** Lit une position en notation FEN. */
        fun lire(fen: String): Position {
            val (plateau, trait, roques, passant, calmes) = fen.split(' ')
            val t = CharArray(64) { VIDE }
            plateau.split('/').forEachIndexed { i, rang -> var x = 0; rang.forEach { if (it.isDigit()) x += it - '0' else t[(7 - i) * 8 + x++] = it } }
            return Position(t, trait == "w", roques.filter { it != '-' }, if (passant == "-") -1 else (passant[0] - 'a') + 8 * (passant[1] - '1'), calmes.toInt())
        }
    }
}

/** Partie partagée : la liste des coups suffit à la retrouver sur chaque appareil. */
class Partie(val doc: Doc) {
    val blancs get() = doc.texte("blancs")
    val noirs get() = doc.texte("noirs")
    private val positions = arrayListOf(Position.DEPART)
    val coups = ArrayList<Coup>()

    init {
        for (t in doc.liste("coups")) {
            val m = Coup.lire(t)?.takeIf { it in positions.last().coups() } ?: break
            coups += m; positions += positions.last().apres(m)
        }
    }

    val position get() = positions.last()
    val dernier get() = coups.lastOrNull()
    /** Profil qui doit jouer. */
    val trait get() = if (position.auxBlancs) blancs else noirs

    enum class Fin(val texte: String) {
        MAT("Échec et mat"), PAT("Pat, partie nulle"), REPETITION("Partie nulle, trois fois la même position"), CALME("Partie nulle, cinquante coups sans prise"),
        MATERIEL("Partie nulle, plus assez de pièces"), ABANDON("Abandon"), ACCORD("Partie nulle, d’un commun accord")
    }

    val fin: Fin? = when {
        doc.a("abandon") -> Fin.ABANDON
        doc.oui("accord") -> Fin.ACCORD
        position.coups().isEmpty() -> if (position.echec) Fin.MAT else Fin.PAT
        position.insuffisant -> Fin.MATERIEL
        position.calmes >= 100 -> Fin.CALME
        positions.count { it.empreinte == position.empreinte } >= 3 -> Fin.REPETITION
        else -> null
    }
    /** Vrai pour les blancs, faux pour les noirs, nul s'il n'y a pas de gagnant. */
    val gagnantBlanc: Boolean? = when (fin) { Fin.MAT -> !position.auxBlancs; Fin.ABANDON -> doc.texte("abandon") != "blancs"; else -> null }

    /** Pièces prises, de la plus forte à la plus faible. */
    fun prises(blanches: Boolean): List<Char> {
        val sur = (0..63).mapNotNull { position[it] }.filter { it.isUpperCase() == blanches }.groupingBy { it.uppercaseChar() }.eachCount()
        return listOf('Q' to 1, 'R' to 2, 'B' to 2, 'N' to 2, 'P' to 8).flatMap { (p, n) ->
            // Une promotion remplace un pion : il n'est pas compté comme pris.
            val promus = if (p == 'P') "QRBN".sumOf { maxOf(0, (sur[it] ?: 0) - if (it == 'Q') 1 else 2) } else 0
            List(maxOf(0, n - (sur[p] ?: 0) - promus)) { if (blanches) p else p.lowercaseChar() }
        }
    }

    /** Coups en notation française : R, D, T, F, C. */
    fun notation(): List<String> = coups.mapIndexed { i, m ->
        val p = positions[i]; val piece = p[m.de]!!.uppercaseChar(); val apres = positions[i + 1]
        val prise = p[m.vers] != null || piece == 'P' && m.de % 8 != m.vers % 8
        val corps = when {
            piece == 'K' && m.vers - m.de == 2 -> "0-0"
            piece == 'K' && m.de - m.vers == 2 -> "0-0-0"
            piece == 'P' -> (if (prise) "${'a' + m.de % 8}x" else "") + Coup.nomCase(m.vers) + (m.promotion?.let { "=${LETTRES[it.uppercaseChar()]}" } ?: "")
            else -> {
                val autres = p.coups().filter { it.vers == m.vers && it.de != m.de && p[it.de] == p[m.de] }
                val precision = when { autres.isEmpty() -> ""; autres.none { it.de % 8 == m.de % 8 } -> Coup.nomCase(m.de).take(1); autres.none { it.de / 8 == m.de / 8 } -> Coup.nomCase(m.de).drop(1); else -> Coup.nomCase(m.de) }
                "${LETTRES[piece]}$precision${if (prise) "x" else ""}${Coup.nomCase(m.vers)}"
            }
        }
        corps + if (!apres.echec) "" else if (apres.coups().isEmpty()) "#" else "+"
    }

    private companion object { val LETTRES = mapOf('K' to 'R', 'Q' to 'D', 'R' to 'T', 'B' to 'F', 'N' to 'C') }
}

object Echecs {
    const val TYPE = "partie"

    fun parties(docs: Map<Cle, Doc>) = docs.deType(TYPE).sortedByDescending { it.nombre("quand") }.map(::Partie)

    /** Partie en cours entre ces deux personnes. Deux inconnus peuvent être n'importe qui : ils n'en ont pas. */
    fun enCours(docs: Map<Cle, Doc>, a: String, b: String): Partie? =
        if (a.isEmpty() || b.isEmpty()) null else parties(docs).find { setOf(it.blancs, it.noirs) == setOf(a, b) && it.fin == null }

    /** Un joueur vide est une personne sans profil, devant l'écran central. Une seule partie à la fois entre deux personnes : celle en cours est rendue. */
    fun commencer(n: Noeud, blancs: String, noirs: String, maintenant: Long): String =
        enCours(n.docs.value, blancs, noirs)?.doc?.id ?: n.ecrire(TYPE, nouvelId(), "blancs" to blancs, "noirs" to noirs, "coups" to emptyList<String>(), "quand" to maintenant)

    /** Faux si le coup n'est pas permis : l'échiquier affiché n'était plus à jour. */
    fun jouer(n: Noeud, id: String, m: Coup, maintenant: Long): Boolean {
        val p = n.docs.value[Cle(TYPE, id)]?.takeIf { !it.supprime }?.let(::Partie) ?: return false
        if (p.fin != null || m !in p.position.coups()) return false
        n.ecrire(TYPE, id, "coups" to (p.coups + m).map { it.texte }, "nulle" to null, "quand" to maintenant)
        return true
    }

    fun reprendre(n: Noeud, p: Partie) = n.ecrire(TYPE, p.doc.id, "coups" to p.coups.dropLast(1).map { it.texte }, "nulle" to null)
    fun abandonner(n: Noeud, id: String, blancs: Boolean) = n.ecrire(TYPE, id, "abandon" to if (blancs) "blancs" else "noirs")
    fun proposerNulle(n: Noeud, id: String, blancs: Boolean) = n.ecrire(TYPE, id, "nulle" to if (blancs) "blancs" else "noirs")
    fun repondreNulle(n: Noeud, id: String, oui: Boolean) = n.ecrire(TYPE, id, "nulle" to null, "accord" to if (oui) true else null)
    fun effacer(n: Noeud, id: String) = n.supprimer(TYPE, id)
    /** Vrai une fois que chacun a joué : avant, refuser une partie proposée ne coûte rien. */
    fun entamee(p: Partie) = p.fin == null && p.coups.size >= 2
    /** Suppression par une personne, nulle sur l'écran central. Entamée, la partie est d'abord abandonnée : c'est une défaite pour qui la supprime. */
    fun supprimer(n: Noeud, p: Partie, qui: String?) {
        if (qui != null && entamee(p) && qui in listOf(p.blancs, p.noirs)) abandonner(n, p.doc.id, blancs = p.blancs == qui)
        effacer(n, p.doc.id)
    }

    /** Parties où c'est à cette personne de jouer. */
    fun aJouer(docs: Map<Cle, Doc>, moi: String) = parties(docs).filter { it.fin == null && it.trait == moi && it.blancs != it.noirs }
}
