package maison.jeux.territoires

import kotlin.random.Random
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import maison.jeux.commun.Etape
import maison.jeux.commun.JeuEnSalle
import maison.jeux.commun.Salle
import maison.jeux.commun.SeanceEnSalle
import maison.jeux.commun.exiger

/**
 * Guerre de Territoires. Machine à états : SALON, ORDRES (tous en secret et en même temps), RESOLUTION (l'écran central montre
 * les combats), de nouveau ORDRES… puis FINIE.
 */
@Serializable
enum class PhaseTerritoires { SALON, ORDRES, RESOLUTION, FINIE }

@Serializable
enum class FinTerritoires { MAJORITE, ELIMINATION, CHRONO }

@Serializable
data class ConfigTerritoires(
    val fin: FinTerritoires = FinTerritoires.MAJORITE,
    /** À la majorité, si personne ne l'atteint avant : le plus grand territoire gagne à la fin du dernier tour. */
    val tours: Int = 12,
    /** Durée d'une partie chronométrée, en minutes. */
    val minutes: Int = 20,
    /** Temps laissé aux autres une fois que le premier joueur a validé. Zéro : sans limite. */
    val secondes: Int = 90,
)

@Serializable
data class OrdreTroupes(val de: Int, val vers: Int, val troupes: Int)

/** Ordres secrets d'un joueur pour un tour. `renforts` : troupes ajoutées par secteur. `soutien` : secteur aidé par un joueur éliminé. */
@Serializable
data class PlanTerritoires(val renforts: Map<Int, Int> = emptyMap(), val ordres: List<OrdreTroupes> = emptyList(), val soutien: Int? = null)

@Serializable
sealed interface ActionTerritoires {
    @Serializable @SerialName("valider") data class Valider(val plan: PlanTerritoires) : ActionTerritoires
    /** Reprend ses ordres tant que le tour n'est pas joué. */
    @Serializable @SerialName("reprendre") data object Reprendre : ActionTerritoires
}

@Serializable data class Mouvement(val joueur: String, val de: Int, val vers: Int, val troupes: Int)
/** Deux armées parties l'une vers l'autre : elles se heurtent en chemin et perdent autant de troupes. */
@Serializable data class Choc(val a: Int, val b: Int, val joueurA: String, val joueurB: String, val troupesA: Int, val troupesB: Int)
/** Combat pour un secteur. `assaillants` : troupes arrivées de chacun, avant tout combat. */
@Serializable data class Bataille(val secteur: Int, val defenseur: String?, val garnison: Int, val assaillants: Map<String, Int>, val maitre: String?, val reste: Int) {
    val prise get() = maitre != defenseur
    val melee get() = assaillants.size > 1
}

/** Ce que tout le monde apprend d'un tour, une fois joué. `avant` : troupes de chaque secteur, renforts compris, avant les mouvements. */
@Serializable
data class RapportTerritoires(
    val tour: Int, val avant: List<Int>, val maitres: List<String?>, val mouvements: List<Mouvement> = emptyList(), val chocs: List<Choc> = emptyList(),
    val batailles: List<Bataille> = emptyList(), val soutiens: Map<String, Int> = emptyMap(), val elimines: List<String> = emptyList(),
)

/** Ce que l'écran central est seul à savoir. */
@Serializable
data class SecretTerritoires(val plans: Map<String, PlanTerritoires> = emptyMap())

/** Ce qu'un joueur est seul à voir : ses propres ordres, retrouvés après une coupure. */
@Serializable
data class VueTerritoires(val plan: PlanTerritoires? = null)

@Serializable
data class PartieTerritoires(
    override val salle: Salle,
    val config: ConfigTerritoires = ConfigTerritoires(),
    val phase: PhaseTerritoires = PhaseTerritoires.SALON,
    override val coup: Int = 0,
    val tour: Int = 0,
    val secteurs: List<Secteur> = emptyList(),
    /** Joueurs dont les ordres sont donnés. Leur contenu reste secret. */
    val prets: Set<String> = emptySet(),
    val rapport: RapportTerritoires? = null,
    val finTour: Long? = null,
    val finPartie: Long? = null,
    override val gagnants: List<String> = emptyList(),
    /** Nul partout ailleurs que sur l'écran central. */
    val secret: SecretTerritoires? = null,
) : SeanceEnSalle {
    override val etape get() = when (phase) { PhaseTerritoires.SALON -> Etape.SALON; PhaseTerritoires.FINIE -> Etape.FINIE; else -> Etape.EN_COURS }
    override val echeance get() = if (etape == Etape.EN_COURS) listOfNotNull(finTour, finPartie).minOrNull() else null

    fun siens(qui: String) = secteurs.indices.filter { secteurs[it].maitre == qui }
    fun troupes(qui: String) = secteurs.filter { it.maitre == qui }.sumOf { it.troupes }
    /** Sans secteur : ne donne plus d'ordres, mais envoie du soutien. */
    fun elimine(qui: String) = etape != Etape.SALON && secteurs.none { it.maitre == qui }
    val enVie get() = presents.filter { !elimine(it) }
    val attendus get() = if (phase == PhaseTerritoires.ORDRES) enVie.filter { it !in prets } else emptyList()
    fun renforts(qui: String) = if (elimine(qui)) 0 else Territoires.RENFORTS + siens(qui).size / 3
    /** Secteurs à tenir pour gagner à la majorité. */
    val majorite get() = secteurs.size / 2 + 1
}

/** Règles, et accès aux parties. Aucun hasard dans les combats : le même plan donne toujours le même résultat. */
object Territoires : JeuEnSalle<PartieTerritoires, ConfigTerritoires, ActionTerritoires, VueTerritoires>(
    "territoires", PartieTerritoires.serializer(), ConfigTerritoires.serializer(), ActionTerritoires.serializer(), VueTerritoires.serializer(),
) {
    const val RENFORTS = 3
    const val ORDRES = 4
    const val SOUTIEN = 2
    private const val DEPART = 4

    override val reglagesParDefaut = ConfigTerritoires()
    override fun reglagesValables(c: ConfigTerritoires) = c.minutes in 1..180 && c.tours in 3..100 && c.secondes in 0..600
    override fun reglages(p: PartieTerritoires) = p.config
    override fun masquer(p: PartieTerritoires) = p.copy(secret = null)
    override fun vue(p: PartieTerritoires, qui: String) = VueTerritoires(p.secret?.plans?.get(qui))
    override fun nouvelle(salle: Salle, config: ConfigTerritoires) = PartieTerritoires(salle, config)

    override fun commencer(p: PartieTerritoires, quand: Long, hasard: Random): PartieTerritoires {
        val carte = Cartographe.dessiner(Cartographe.taille(p.inscrits.size), hasard)
        val departs = Cartographe.departs(carte, p.inscrits.size, hasard); val ordre = p.inscrits.shuffled(hasard)
        val secteurs = carte.mapIndexed { i, s -> departs.indexOfFirst { i in it }.let { j -> if (j < 0) s else s.copy(maitre = ordre[j], troupes = DEPART) } }
        return p.copy(
            phase = PhaseTerritoires.ORDRES, coup = 1, tour = 1, secteurs = secteurs, secret = SecretTerritoires(),
            finPartie = if (p.config.fin == FinTerritoires.CHRONO) quand + p.config.minutes * 60_000L else null,
        )
    }

    override fun jouer(p: PartieTerritoires, qui: String, action: ActionTerritoires, quand: Long, hasard: Random): PartieTerritoires {
        exiger(p.phase == PhaseTerritoires.ORDRES) { "Les ordres de ce tour sont déjà partis." }
        val secret = p.secret ?: SecretTerritoires()
        return when (action) {
            is ActionTerritoires.Valider -> {
                exiger(qui !in p.prets) { "Vos ordres sont déjà donnés." }
                verifier(p, qui, action.plan)
                val prets = p.prets + qui; val suite = p.copy(prets = prets, secret = secret.copy(plans = secret.plans + (qui to action.plan)))
                when {
                    suite.attendus.isEmpty() -> resoudre(suite, quand)
                    // Le premier qui valide lance le compte à rebours des autres : une partie que personne ne joue ne tourne pas seule.
                    p.finTour == null && p.config.secondes > 0 && !p.elimine(qui) -> suite.copy(finTour = quand + p.config.secondes * 1000L)
                    else -> suite
                }
            }
            ActionTerritoires.Reprendre -> {
                val prets = p.prets - qui
                p.copy(prets = prets, secret = secret.copy(plans = secret.plans - qui), finTour = p.finTour.takeIf { prets.any { !p.elimine(it) } })
            }
        }
    }

    /** Lève `RegleJeu` si ce plan est impossible. Les écrans s'en servent aussi avant l'envoi. */
    fun verifier(p: PartieTerritoires, qui: String, plan: PlanTerritoires) {
        if (p.elimine(qui)) {
            exiger(plan.renforts.isEmpty() && plan.ordres.isEmpty()) { "Vous n’avez plus de secteur." }
            exiger(plan.soutien == null || p.secteurs.getOrNull(plan.soutien)?.maitre != null) { "Le soutien va au secteur d’un joueur." }
            return
        }
        exiger(plan.soutien == null) { "Le soutien est réservé aux joueurs éliminés." }
        exiger(plan.renforts.all { (s, n) -> n > 0 && p.secteurs.getOrNull(s)?.maitre == qui }) { "Les renforts vont dans vos secteurs." }
        exiger(plan.renforts.values.sumOf { it.toLong() } <= p.renforts(qui)) { "Trop de renforts." }
        exiger(plan.ordres.size <= ORDRES) { "$ORDRES ordres au plus par tour." }
        exiger(plan.ordres.map { it.de to it.vers }.let { it.toSet().size == it.size }) { "Deux ordres identiques." }
        exiger(plan.ordres.all { o -> o.troupes > 0 && p.secteurs.getOrNull(o.de)?.let { it.maitre == qui && o.vers in it.voisins } == true }) { "Une troupe va d’un de vos secteurs à un secteur voisin." }
        plan.ordres.groupBy { it.de }.forEach { (de, l) ->
            exiger(l.sumOf { it.troupes.toLong() } < p.secteurs[de].troupes + (plan.renforts[de] ?: 0)) { "Une troupe au moins reste dans chaque secteur." }
        }
    }

    /** Secteur où vont les renforts oubliés : le moins gardé de ceux qui touchent un autre camp. */
    private fun fragile(p: PartieTerritoires, qui: String): Int? {
        val siens = p.siens(qui)
        return siens.filter { s -> p.secteurs[s].voisins.any { p.secteurs[it].maitre != qui } }.ifEmpty { siens }.minByOrNull { p.secteurs[it].troupes }
    }

    /**
     * Joue tous les ordres en même temps, dans cet ordre :
     * 1. renforts et soutiens ;
     * 2. toutes les troupes quittent leur secteur ;
     * 3. choc frontal : deux armées ennemies qui se croisent perdent chacune l'effectif de la plus petite ;
     * 4. les troupes amies rejoignent la garnison ;
     * 5. attaques simultanées sur un même secteur : les assaillants se battent d'abord entre eux, le plus fort perd autant que le deuxième, une égalité les détruit tous ;
     * 6. assaut : il faut être strictement plus nombreux que la garnison pour prendre le secteur. Sinon elle perd autant que l'assaillant et garde au moins une troupe.
     */
    internal fun resoudre(p: PartieTerritoires, quand: Long): PartieTerritoires {
        val plans = p.secret?.plans.orEmpty(); val n = p.secteurs.size; val maitres = p.secteurs.map { it.maitre }
        val troupes = IntArray(n) { p.secteurs[it].troupes }
        p.enVie.forEach { j ->
            val r = plans[j]?.renforts.orEmpty(); r.forEach { (s, t) -> troupes[s] += t }
            fragile(p, j)?.let { troupes[it] += p.renforts(j) - r.values.sum() }
        }
        val soutiens = plans.filterKeys { it in p.presents && p.elimine(it) }.mapNotNull { (j, plan) -> plan.soutien?.let { j to it } }.toMap()
        soutiens.values.forEach { troupes[it] += SOUTIEN }
        val avant = troupes.toList()

        val mouvements = p.enVie.flatMap { j -> plans[j]?.ordres.orEmpty().map { Mouvement(j, it.de, it.vers, it.troupes) } }
        mouvements.forEach { troupes[it.de] -= it.troupes }
        val enRoute = mouvements.associate { (it.de to it.vers) to it.troupes }.toMutableMap(); val chocs = mutableListOf<Choc>()
        mouvements.filter { it.de < it.vers }.forEach { m ->
            val face = mouvements.find { it.de == m.vers && it.vers == m.de && it.joueur != m.joueur } ?: return@forEach
            chocs += Choc(m.de, m.vers, m.joueur, face.joueur, m.troupes, face.troupes)
            val pertes = minOf(m.troupes, face.troupes)
            enRoute[m.de to m.vers] = m.troupes - pertes; enRoute[face.de to face.vers] = face.troupes - pertes
        }
        val arrivees = mouvements.map { it.copy(troupes = enRoute.getValue(it.de to it.vers)) }.filter { it.troupes > 0 }
        arrivees.filter { maitres[it.vers] == it.joueur }.forEach { troupes[it.vers] += it.troupes }

        val apres = maitres.toMutableList()
        val batailles = arrivees.filter { maitres[it.vers] != it.joueur }.groupBy { it.vers }.toSortedMap().map { (s, l) ->
            val assaillants = l.groupBy { it.joueur }.mapValues { (_, m) -> m.sumOf { it.troupes } }; val garnison = troupes[s]
            val rang = assaillants.entries.sortedByDescending { it.value }
            val force = rang[0].value - (rang.getOrNull(1)?.value ?: 0)
            if (force > garnison) { apres[s] = rang[0].key; troupes[s] = force - garnison } else troupes[s] = (garnison - force).coerceAtLeast(1)
            Bataille(s, maitres[s], garnison, assaillants, apres[s], troupes[s])
        }
        val suite = p.copy(secteurs = p.secteurs.mapIndexed { i, s -> s.copy(maitre = apres[i], troupes = troupes[i]) })
        val rapport = RapportTerritoires(p.tour, avant, maitres, mouvements, chocs, batailles, soutiens, p.enVie.filter { suite.elimine(it) })
        val duree = 5_000L + 1_500L * (batailles.size + chocs.size).coerceAtMost(8)
        return conclure(suite.copy(phase = PhaseTerritoires.RESOLUTION, coup = p.coup + 1, prets = emptySet(), rapport = rapport, finTour = quand + duree, secret = SecretTerritoires()))
    }

    override fun avancer(p: PartieTerritoires, quand: Long, hasard: Random) = when (p.phase) {
        PhaseTerritoires.ORDRES -> resoudre(p, quand)
        PhaseTerritoires.RESOLUTION -> p.copy(phase = PhaseTerritoires.ORDRES, coup = p.coup + 1, tour = p.tour + 1, finTour = null)
        else -> p
    }

    override fun sonner(p: PartieTerritoires, quand: Long, hasard: Random) = if (p.finPartie != null && quand >= p.finPartie) terminer(p) else avancer(p, quand, hasard)

    /** Les secteurs du partant deviennent neutres, avec leurs troupes. */
    override fun partir(p: PartieTerritoires, salle: Salle, qui: String, quand: Long, hasard: Random): PartieTerritoires {
        val suite = conclure(p.copy(
            salle = salle, secteurs = p.secteurs.map { if (it.maitre == qui) it.copy(maitre = null) else it },
            prets = p.prets - qui, secret = p.secret?.copy(plans = p.secret.plans - qui),
        ))
        // Un ordre déjà donné vers un secteur devenu neutre reste valable : l'attaque se fait contre sa garnison.
        return if (suite.phase == PhaseTerritoires.ORDRES && suite.prets.any { it in suite.enVie } && suite.attendus.isEmpty()) resoudre(suite, quand) else suite
    }

    private fun conclure(p: PartieTerritoires): PartieTerritoires {
        val majorite = p.config.fin == FinTerritoires.MAJORITE && (p.enVie.any { p.siens(it).size >= p.majorite } || p.phase == PhaseTerritoires.RESOLUTION && p.tour >= p.config.tours)
        return if (p.enVie.size <= 1 || majorite) terminer(p) else p
    }

    /** Le plus de secteurs, puis le plus de troupes. Une égalité parfaite est partagée. */
    private fun terminer(p: PartieTerritoires): PartieTerritoires {
        val force = compareBy<String>({ p.siens(it).size }, { p.troupes(it) }); val premier = p.enVie.maxWithOrNull(force)
        return p.copy(phase = PhaseTerritoires.FINIE, coup = p.coup + 1, prets = emptySet(), finTour = null, finPartie = null, secret = null, gagnants = p.enVie.filter { force.compare(it, premier) == 0 })
    }
}
