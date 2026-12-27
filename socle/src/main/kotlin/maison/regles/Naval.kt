package maison.regles

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** Bataille navale « Mer commune » : toutes les flottes partagent la même grille et peuvent se superposer. Moteur pur, sans réseau ni écran. */
@Serializable
enum class PhaseNavale { SALON, PLACEMENT, COMBAT, FINIE }

/** Ce que touche un tir sur une case où plusieurs navires sont superposés. */
@Serializable
enum class Superposition {
    /** STACK_SHOCKWAVE : tous les navires de la case, d'un seul tir. */
    ONDE_DE_CHOC,
    /** STACK_FIFO : seulement le plus ancien. La case peut être visée de nouveau. */
    ANCIENNETE,
}

@Serializable
enum class FinNavale { DERNIER_A_FLOT, SCORE, CHRONO }

@Serializable
data class ConfigNavale(
    val flotte: List<Int> = listOf(4, 3, 2, 2),
    /** Navires au plus sur une même case. */
    val couches: Int = 2,
    val superposition: Superposition = Superposition.ONDE_DE_CHOC,
    /** Un simple « touché » ne dit pas à qui est le navire. */
    val brouillard: Boolean = true,
    val fin: FinNavale = FinNavale.DERNIER_A_FLOT,
    /** Durée d'une partie au score, en manches. */
    val manches: Int = 12,
    /** Durée d'une partie chronométrée, en minutes. */
    val minutes: Int = 15,
) {
    val valable get() = flotte.size in 1..8 && flotte.all { it in 2..6 } && couches in 1..3 && manches in 1..100 && minutes in 1..180
}

/** Coulé quand toutes ses cases sont touchées. `pose` : instant du placement, qui donne l'ordre des couches. */
@Serializable
data class Navire(val joueur: String, val numero: Int, val cases: List<Int>, val touches: Set<Int> = emptySet(), val pose: Long = 0) {
    val coule get() = touches.size == cases.size
}

@Serializable
data class JoueurNaval(
    val id: String, val pret: Boolean = false, val score: Int = 0,
    /** Dernière manche où un joueur éliminé a envoyé son signal. */
    val signal: Int = 0,
    val parti: Boolean = false,
)

/** Tir et son résultat, publics. `a` : propriétaires touchés, vide dans le brouillard. `coules` : navires coulés par ce tir. */
@Serializable
data class Tir(val joueur: String, val case: Int, val touches: Int, val manche: Int, val quand: Long, val a: List<String> = emptyList(), val coules: List<Navire> = emptyList())

/** Signal d'un joueur éliminé : un écho sur une case, ou une réaction. */
@Serializable
data class SignalNaval(val joueur: String, val manche: Int, val quand: Long, val case: Int? = null, val reaction: String? = null)

/** Occupant d'une case, du plus ancien au plus récent. */
data class Occupant(val joueur: String, val navire: Int, val pose: Long)

class RegleNavale(message: String, val navire: Int? = null) : Exception(message)

@Serializable
data class PartieNavale(
    val id: String,
    val code: String,
    /** Nul quand la partie est créée depuis l'écran central. */
    val createur: String?,
    val quand: Long,
    val config: ConfigNavale = ConfigNavale(),
    val phase: PhaseNavale = PhaseNavale.SALON,
    /** matchVersion : augmente à chaque recommencement. Une action d'une version passée est ignorée. */
    val version: Int = 1,
    val joueurs: List<JoueurNaval> = emptyList(),
    val taille: Int = 12,
    val recifs: Set<Int> = emptySet(),
    val navires: List<Navire> = emptyList(),
    val tirs: List<Tir> = emptyList(),
    val ordre: List<String> = emptyList(),
    val tour: Int = 0,
    /** Tirs déjà faits dans ce tour. */
    val serie: Int = 0,
    val manche: Int = 1,
    /** Augmente à chaque tir ou tour passé : une même action envoyée deux fois ne compte qu'une fois. */
    val coup: Int = 0,
    val signaux: List<SignalNaval> = emptyList(),
    val finPrevue: Long? = null,
    val gagnants: List<String> = emptyList(),
) {
    fun joueur(id: String) = joueurs.find { it.id == id }
    val actif: String? get() = if (phase == PhaseNavale.COMBAT) ordre.getOrNull(tour) else null
    fun occupants(case: Int) = navires.filter { case in it.cases }.map { Occupant(it.joueur, it.numero, it.pose) }.sortedWith(compareBy({ it.pose }, { o -> joueurs.indexOfFirst { it.id == o.joueur } }))

    /** Navires encore à flot. Juste aussi sur une partie masquée, qui ne contient que les épaves. */
    fun aFlot(joueur: String) = if (phase == PhaseNavale.SALON || phase == PhaseNavale.PLACEMENT) config.flotte.size else config.flotte.size - navires.count { it.joueur == joueur && it.coule }
    fun elimine(joueur: String) = phase.ordinal >= PhaseNavale.COMBAT.ordinal && aFlot(joueur) == 0
    val enVie get() = joueurs.filter { !elimine(it.id) }

    fun ciblable(case: Int): Boolean {
        if (case !in 0 until taille * taille || case in recifs) return false
        val deja = tirs.filter { it.case == case }
        return deja.isEmpty() || config.superposition == Superposition.ANCIENNETE && deja.last().touches > 0 && deja.size < config.couches
    }

    /** Seule version à donner aux autres appareils : aucun navire encore à flot n'y figure avant la fin. */
    fun masquee() = if (phase == PhaseNavale.FINIE) this else copy(navires = navires.filter { it.coule })

    /** Peut lancer, régler, passer un tour ou supprimer. `null` : écran central. */
    fun dirige(qui: String?) = qui == null || qui == createur
    fun peutRecommencer(qui: String?) = when (phase) {
        PhaseNavale.SALON -> false
        PhaseNavale.FINIE -> qui == null || joueur(qui) != null
        else -> dirige(qui)
    }

    /** Secteur de la case : numéro de joueur, ou nul pour la zone centrale neutre. */
    fun secteur(case: Int) = MoteurNaval.secteur(case, taille, joueurs.size)
    fun nom(case: Int) = MoteurNaval.nomCase(case, taille)

    companion object { const val MAX = 6 }
}

object MoteurNaval {
    private const val TIRS_PAR_TOUR = 2
    private const val POINTS_COULE = 3
    /** Annule largement les points gagnés en touchant son propre navire, sans rien révéler avant qu'il coule. */
    private const val PENALITE = 8

    fun nomCase(case: Int, taille: Int) = "${'A' + case % taille}${case / taille + 1}"

    fun secteur(case: Int, taille: Int, joueurs: Int): Int? {
        if (case in centre(taille)) return null
        val milieu = (taille - 1) / 2.0
        val angle = atan2(case / taille - milieu, case % taille - milieu) + PI / 2
        return (((angle + 2 * PI) % (2 * PI)) / (2 * PI) * joueurs.coerceAtLeast(1)).toInt().coerceAtMost(joueurs.coerceAtLeast(1) - 1)
    }

    private fun centre(taille: Int): Set<Int> {
        val large = if (taille % 2 == 0) 4 else 5; val debut = (taille - large) / 2
        return (0 until large * large).map { (debut + it / large) * taille + debut + it % large }.toSet()
    }

    fun creer(id: String, createur: String?, config: ConfigNavale, codes: Set<String>, quand: Long, hasard: Random): PartieNavale {
        exiger(config.valable) { "Réglages impossibles." }
        var code: String
        do code = (1..4).map { ALPHABET.random(hasard) }.joinToString("") while (code in codes)
        return PartieNavale(id, code, createur, quand, config, joueurs = listOfNotNull(createur?.let { JoueurNaval(it) }))
    }

    fun regler(p: PartieNavale, config: ConfigNavale): PartieNavale {
        exiger(p.phase == PhaseNavale.SALON) { "La partie a déjà commencé." }
        exiger(config.valable) { "Réglages impossibles." }
        return p.copy(config = config)
    }

    fun rejoindre(p: PartieNavale, qui: String): PartieNavale {
        if (p.joueur(qui) != null) return p
        exiger(p.phase == PhaseNavale.SALON) { "La partie a déjà commencé." }
        exiger(p.joueurs.size < PartieNavale.MAX) { "La partie est complète." }
        return p.copy(joueurs = p.joueurs + JoueurNaval(qui))
    }

    /** Nul quand plus personne ne reste dans le salon d'une partie créée par un téléphone. En combat, la flotte du partant est sabordée. */
    fun quitter(p: PartieNavale, qui: String, quand: Long, hasard: Random): PartieNavale? {
        if (p.joueur(qui) == null || p.phase == PhaseNavale.FINIE) return p
        val createur = if (p.createur == qui) p.joueurs.firstOrNull { it.id != qui && !it.parti }?.id else p.createur
        if (p.phase == PhaseNavale.COMBAT) {
            if (p.elimine(qui)) return p.copy(createur = createur ?: p.createur, joueurs = p.joueurs.map { if (it.id == qui) it.copy(parti = true) else it })
            val sabordee = p.copy(
                createur = createur ?: p.createur, coup = p.coup + 1,
                joueurs = p.joueurs.map { if (it.id == qui) it.copy(parti = true) else it },
                navires = p.navires.map { if (it.joueur == qui) it.copy(touches = it.cases.toSet()) else it },
            )
            return conclure(if (p.actif == qui) suivant(sabordee) else sabordee)
        }
        val reste = p.copy(createur = createur, joueurs = p.joueurs.filter { it.id != qui }, navires = p.navires.filter { it.joueur != qui })
        if (reste.joueurs.isEmpty() && p.createur != null) return null
        // La taille de la grille dépend du nombre de joueurs : si elle change, chacun replace sa flotte.
        return when {
            p.phase == PhaseNavale.SALON -> reste
            reste.joueurs.size < 2 -> reste.copy(phase = PhaseNavale.SALON, joueurs = reste.joueurs.map { it.copy(pret = false) }, navires = emptyList(), version = p.version + 1)
            taille(reste.joueurs.size) != p.taille -> preparer(reste, hasard)
            else -> commencerSiPret(reste, quand, hasard)
        }
    }

    fun lancer(p: PartieNavale, hasard: Random): PartieNavale {
        exiger(p.phase == PhaseNavale.SALON) { "La partie a déjà commencé." }
        exiger(p.joueurs.size >= 2) { "Il faut au moins deux joueurs." }
        return preparer(p, hasard)
    }

    /** restartGame : mêmes joueurs, mêmes réglages, tout le reste est effacé. */
    fun recommencer(p: PartieNavale, hasard: Random): PartieNavale {
        exiger(p.phase != PhaseNavale.SALON) { "La partie n’a pas commencé." }
        val presents = p.joueurs.filter { !it.parti }
        val propre = p.copy(joueurs = presents, createur = if (p.createur == null || presents.any { it.id == p.createur }) p.createur else presents.firstOrNull()?.id)
        return if (presents.size < 2) vider(propre, PhaseNavale.SALON) else preparer(propre, hasard)
    }

    private fun taille(joueurs: Int) = if (joueurs <= 3) 12 else 15

    private fun vider(p: PartieNavale, phase: PhaseNavale) =
        PartieNavale(p.id, p.code, p.createur, p.quand, p.config, phase, p.version + 1, p.joueurs.map { JoueurNaval(it.id) }, taille(p.joueurs.size))

    private fun preparer(p: PartieNavale, hasard: Random) =
        vider(p, PhaseNavale.PLACEMENT).let { it.copy(recifs = centre(it.taille).shuffled(hasard).take(hasard.nextInt(2, 5)).toSet()) }

    /** Toute la flotte d'un joueur est acceptée ou refusée d'un bloc. */
    fun placer(p: PartieNavale, qui: String, flotte: List<List<Int>>, quand: Long, hasard: Random): PartieNavale {
        exiger(p.phase == PhaseNavale.PLACEMENT) { "Le placement est terminé." }
        val joueur = p.joueur(qui) ?: throw RegleNavale("Vous ne jouez pas dans cette partie.")
        if (joueur.pret) return p
        exiger(flotte.map { it.size }.sorted() == p.config.flotte.sorted()) { "La flotte est incomplète." }
        flotte.forEachIndexed { i, cases -> if (!droit(cases, p.taille) || cases.any { it in p.recifs }) throw RegleNavale("Ce navire ne tient pas ici.", i) }
        exiger(flotte.flatten().let { it.toSet().size == it.size }) { "Deux de vos navires se croisent." }
        flotte.forEachIndexed { i, cases -> if (cases.any { p.occupants(it).size >= p.config.couches }) throw RegleNavale(SATUREE, i) }
        val pose = p.copy(
            navires = p.navires + flotte.mapIndexed { i, cases -> Navire(qui, i, cases.sorted(), pose = quand) },
            joueurs = p.joueurs.map { if (it.id == qui) it.copy(pret = true) else it },
        )
        return commencerSiPret(pose, quand, hasard)
    }

    /** Cases alignées, qui se suivent, dans la grille. */
    fun droit(cases: List<Int>, taille: Int): Boolean {
        if (cases.isEmpty() || cases.any { it !in 0 until taille * taille }) return false
        val c = cases.sorted(); val pas = if (c.size == 1) 1 else c[1] - c[0]
        if (pas != 1 && pas != taille || c.zipWithNext().any { (a, b) -> b - a != pas }) return false
        return pas == taille || c.first() / taille == c.last() / taille
    }

    private fun commencerSiPret(p: PartieNavale, quand: Long, hasard: Random): PartieNavale {
        if (p.joueurs.any { !it.pret }) return p
        return p.copy(
            phase = PhaseNavale.COMBAT, ordre = p.joueurs.map { it.id }.shuffled(hasard),
            finPrevue = if (p.config.fin == FinNavale.CHRONO) quand + p.config.minutes * 60_000L else null,
        )
    }

    fun tirer(p: PartieNavale, qui: String, case: Int, quand: Long): PartieNavale {
        exiger(p.actif == qui) { "Ce n’est pas votre tour." }
        exiger(p.ciblable(case)) { "Cette case ne peut pas être visée." }
        val presents = p.navires.filter { case in it.cases && case !in it.touches }
            .sortedWith(compareBy({ it.pose }, { n -> p.joueurs.indexOfFirst { it.id == n.joueur } }))
        val atteints = if (p.config.superposition == Superposition.ONDE_DE_CHOC) presents else presents.take(1)
        val apres = atteints.associateWith { it.copy(touches = it.touches + case) }
        val coules = apres.values.filter { it.coule }
        // Un tir sur son propre navire rapporte autant qu'un autre : la différence le trahirait. Elle se paie quand il coule.
        val points = atteints.size + coules.sumOf { if (it.joueur == qui) -PENALITE else POINTS_COULE }
        val tir = Tir(qui, case, atteints.size, p.manche, quand, if (p.config.brouillard) emptyList() else atteints.map { it.joueur }, coules)
        val suite = p.copy(
            navires = p.navires.map { apres[it] ?: it }, tirs = p.tirs + tir, coup = p.coup + 1, serie = p.serie + 1,
            joueurs = p.joueurs.map { if (it.id == qui) it.copy(score = it.score + points) else it },
        )
        // Toucher donne un second tir, un seul. Un joueur qui vient de se couler lui-même s'arrête là.
        val rejoue = atteints.isNotEmpty() && suite.serie < TIRS_PAR_TOUR && !suite.elimine(qui)
        return conclure(if (rejoue) suite else suivant(suite))
    }

    fun passer(p: PartieNavale): PartieNavale {
        exiger(p.phase == PhaseNavale.COMBAT) { "La partie n’est pas en cours." }
        return conclure(suivant(p.copy(coup = p.coup + 1)))
    }

    private fun suivant(p: PartieNavale): PartieNavale {
        var tour = p.tour; var manche = p.manche
        repeat(p.ordre.size) {
            tour++
            if (tour >= p.ordre.size) { tour = 0; manche++ }
            if (!p.elimine(p.ordre[tour])) return p.copy(tour = tour, manche = manche, serie = 0)
        }
        return p.copy(serie = 0)
    }

    /** Un joueur éliminé envoie un seul signal par manche. */
    fun signaler(p: PartieNavale, qui: String, case: Int?, reaction: String?, quand: Long): PartieNavale {
        val j = p.joueur(qui)
        exiger(p.phase == PhaseNavale.COMBAT && j != null && p.elimine(qui) && !j.parti) { "Réservé aux joueurs éliminés." }
        exiger(j!!.signal < p.manche) { "Un seul signal par manche." }
        exiger(if (case != null) case in 0 until p.taille * p.taille && reaction == null else reaction in REACTIONS) { "Signal inconnu." }
        return p.copy(signaux = p.signaux + SignalNaval(qui, p.manche, quand, case, reaction), joueurs = p.joueurs.map { if (it.id == qui) it.copy(signal = p.manche) else it })
    }

    fun echeance(p: PartieNavale, maintenant: Long) =
        if (p.phase == PhaseNavale.COMBAT && p.finPrevue != null && maintenant >= p.finPrevue) terminer(p) else p

    private fun conclure(p: PartieNavale): PartieNavale = when {
        p.phase != PhaseNavale.COMBAT -> p
        p.enVie.size <= 1 -> terminer(p)
        p.config.fin == FinNavale.SCORE && p.manche > p.config.manches -> terminer(p)
        else -> p
    }

    /** Au dernier à flot, personne ne gagne si les derniers navires coulent ensemble. Au score, une égalité est partagée. */
    private fun terminer(p: PartieNavale): PartieNavale {
        val gagnants = if (p.config.fin == FinNavale.DERNIER_A_FLOT) p.enVie.map { it.id } else {
            val candidats = p.joueurs.filter { !it.parti }; val meilleur = candidats.maxOfOrNull { it.score }
            candidats.filter { it.score == meilleur }.map { it.id }
        }
        return p.copy(phase = PhaseNavale.FINIE, gagnants = gagnants)
    }

    /** Flotte posée au hasard, sans tenir compte des autres joueurs, dont le téléphone ne sait rien. */
    fun flotteAuHasard(taille: Int, recifs: Set<Int>, flotte: List<Int>, hasard: Random): List<List<Int>> {
        while (true) {
            val pris = recifs.toMutableSet()
            val essai = flotte.map { longueur ->
                (1..200).firstNotNullOfOrNull { cases(hasard.nextInt(taille * taille), longueur, hasard.nextBoolean(), taille)?.takeIf { c -> c.none { it in pris } } }?.also { pris += it }
            }
            if (essai.all { it != null }) return essai.filterNotNull()
        }
    }

    /** Cases d'un navire à partir de sa première case, ou nul s'il sort de la grille. */
    fun cases(depart: Int, longueur: Int, vertical: Boolean, taille: Int): List<Int>? =
        List(longueur) { depart + it * if (vertical) taille else 1 }.takeIf { droit(it, taille) }

    private inline fun exiger(vrai: Boolean, message: () -> String) { if (!vrai) throw RegleNavale(message()) }

    const val SATUREE = "Zone saturée"
    val REACTIONS = listOf("👏", "😱", "😂", "🎯")
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
}
