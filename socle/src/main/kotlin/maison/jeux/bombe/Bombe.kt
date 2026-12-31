package maison.jeux.bombe

import kotlin.random.Random
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import maison.jeux.commun.Etape
import maison.jeux.commun.JeuEnSalle
import maison.jeux.commun.Salle
import maison.jeux.commun.SeanceEnSalle
import maison.jeux.commun.exiger

/**
 * Qui a posé la Bombe ? Machine à états : SALON, ACTIONS (une action secrète chacun), RESOLUTION (indices publics), puis pour
 * chaque explosion VOTE et VERDICT, et de nouveau ACTIONS… jusqu'à FINIE.
 */
@Serializable
enum class PhaseBombe { SALON, ACTIONS, RESOLUTION, VOTE, VERDICT, FINIE }

@Serializable
enum class Geste { BOMBE, LEURRE, SCANNER, DESAMORCER, OBSERVER }

@Serializable
data class ConfigBombe(
    val manches: Int = 9, val bombes: Int = 2, val leurres: Int = 2, val desamorcages: Int = 2,
    /** Manches entre la pose et l'explosion. */
    val meche: Int = 3,
    /** Temps laissé aux autres une fois que le premier joueur a choisi. Zéro : sans limite. */
    val secondes: Int = 60,
)

@Serializable data class Choix(val geste: Geste, val zone: Int? = null)

@Serializable
sealed interface ActionBombe {
    @Serializable @SerialName("agir") data class Agir(val choix: Choix) : ActionBombe
    /** Change d'avis tant que la manche n'est pas jouée. */
    @Serializable @SerialName("reprendre") data object Reprendre : ActionBombe
    /** Nul : s'abstenir. */
    @Serializable @SerialName("voter") data class Voter(val accuse: String?) : ActionBombe
}

/** Zone telle que tous la voient. `minuteries` : un nombre par engin, sans dire si c'est une bombe ou un leurre ; leur nombre est la pression. */
@Serializable data class Zone(val nom: String, val minuteries: List<Int> = emptyList(), val ruine: Boolean = false)

/** Bombe ou leurre. Ne quitte pas l'écran central avant la fin, sauf vers son auteur. */
@Serializable data class Engin(val numero: Int, val auteur: String, val zone: Int, val bombe: Boolean, val reste: Int, val manche: Int)

@Serializable enum class Indice { EXPLOSION, LEURRE_ETEINT, DESAMORCAGE, FAUSSE_ALERTE, TEMOIN, SCANNERS }
/** Indice public. `suspects` : l'un d'eux a posé un engin dans la zone. `nombre` : scanners utilisés pendant la manche. */
@Serializable data class Evenement(val indice: Indice, val zone: Int? = null, val suspects: List<String> = emptyList(), val nombre: Int = 0)

@Serializable data class Verdict(val zone: Int, val auteur: String, val votes: Map<String, String?>, val demasque: Boolean)

/** Engin trouvé par un scanner. `suspects` : l'auteur et un innocent, ou soi-même. */
@Serializable data class Trouvaille(val bombe: Boolean, val reste: Int, val suspects: List<String>, val numero: Int = 0)
@Serializable enum class Issue { SCAN, DESAMORCEE, PIEGE, RIEN, POSE_MANQUEE }
@Serializable data class NoteCarnet(val manche: Int, val zone: Int, val issue: Issue, val trouvailles: List<Trouvaille> = emptyList())
@Serializable data class Stock(val bombes: Int, val leurres: Int, val desamorcages: Int)

/** Ce qu'un joueur est seul à voir. */
@Serializable
data class VueBombe(
    val choix: Choix? = null, val stock: Stock? = null, val engins: List<Engin> = emptyList(), val carnet: List<NoteCarnet> = emptyList(),
    /** Points gagnés en secret, dévoilés à la fin : les afficher plus tôt trahirait leur auteur. */
    val discrets: Int = 0,
    val aVote: Boolean = false, val vote: String? = null,
)

/** Ce que l'écran central est seul à savoir. */
@Serializable
data class SecretBombe(
    val engins: List<Engin> = emptyList(), val choix: Map<String, Choix> = emptyMap(), val votes: Map<String, String?> = emptyMap(),
    val stocks: Map<String, Stock> = emptyMap(), val carnets: Map<String, List<NoteCarnet>> = emptyMap(), val discrets: Map<String, Int> = emptyMap(),
    /** Bombes explosées dont l'auteur reste à trouver. La première est celle du vote en cours. */
    val enquetes: List<Engin> = emptyList(), val poses: List<Engin> = emptyList(), val numero: Int = 0,
)

@Serializable
data class PartieBombe(
    override val salle: Salle,
    val config: ConfigBombe = ConfigBombe(),
    val phase: PhaseBombe = PhaseBombe.SALON,
    override val coup: Int = 0,
    val manche: Int = 0,
    val zones: List<Zone> = emptyList(),
    val colonnes: Int = 3,
    /** À deux joueurs, un inconnu joue aussi : sans lui, l'auteur serait toujours évident. */
    val inconnu: Boolean = false,
    /** Ont choisi leur action, ou voté. */
    val prets: Set<String> = emptySet(),
    val indices: List<Evenement> = emptyList(),
    /** Zone dont l'explosion est jugée. */
    val enquete: Int? = null,
    val verdict: Verdict? = null,
    /** Points connus de tous. Les points discrets s'y ajoutent à la fin. */
    val points: Map<String, Int> = emptyMap(),
    /** Tous les engins posés, publiés à la fin seulement. */
    val bilan: List<Engin> = emptyList(),
    val finTour: Long? = null,
    override val gagnants: List<String> = emptyList(),
    /** Nul partout ailleurs que sur l'écran central. */
    val secret: SecretBombe? = null,
) : SeanceEnSalle {
    override val etape get() = when (phase) { PhaseBombe.SALON -> Etape.SALON; PhaseBombe.FINIE -> Etape.FINIE; else -> Etape.EN_COURS }
    override val echeance get() = finTour?.takeIf { etape == Etape.EN_COURS }

    /** Ceux qui peuvent avoir posé un engin. */
    val suspects get() = inscrits + if (inconnu) listOf(Bombe.INCONNU) else emptyList()
    val attendus get() = if (phase == PhaseBombe.ACTIONS || phase == PhaseBombe.VOTE) presents.filter { it !in prets } else emptyList()
    /** Un engin posé maintenant aurait-il le temps d'exploser ? */
    val poseUtile get() = manche + config.meche <= config.manches
}

object Bombe : JeuEnSalle<PartieBombe, ConfigBombe, ActionBombe, VueBombe>(
    "bombe", PartieBombe.serializer(), ConfigBombe.serializer(), ActionBombe.serializer(), VueBombe.serializer(),
) {
    const val INCONNU = "inconnu"
    const val POINTS_BOMBE = 3
    const val POINTS_ACCUSATION = 2
    const val POINTS_ERREUR = -1
    const val POINTS_DESAMORCAGE = 2
    const val POINTS_PIEGE = 1

    override val reglagesParDefaut = ConfigBombe()
    override fun reglagesValables(c: ConfigBombe) = c.manches in 3..20 && c.bombes in 1..5 && c.leurres in 0..5 && c.desamorcages in 0..5 && c.meche in 1..5 && c.meche < c.manches && c.secondes in 0..600
    override fun reglages(p: PartieBombe) = p.config
    override fun masquer(p: PartieBombe) = p.copy(secret = null)
    override fun nouvelle(salle: Salle, config: ConfigBombe) = PartieBombe(salle, config)

    override fun vue(p: PartieBombe, qui: String): VueBombe {
        val s = p.secret ?: return VueBombe()
        return VueBombe(s.choix[qui], s.stocks[qui], s.engins.filter { it.auteur == qui }, s.carnets[qui].orEmpty(), s.discrets[qui] ?: 0, qui in s.votes, s.votes[qui])
    }

    override fun commencer(p: PartieBombe, quand: Long, hasard: Random): PartieBombe {
        val (nombre, colonnes) = when { p.inscrits.size <= 3 -> 9 to 3; p.inscrits.size == 4 -> 12 to 3; else -> 16 to 4 }
        val inconnu = p.inscrits.size == 2; val c = p.config
        val tous = p.inscrits + if (inconnu) listOf(INCONNU) else emptyList()
        return p.copy(
            phase = PhaseBombe.ACTIONS, coup = 1, manche = 1, zones = PIECES.shuffled(hasard).take(nombre).map { Zone(it) }, colonnes = colonnes, inconnu = inconnu,
            points = p.inscrits.associateWith { 0 }, secret = SecretBombe(stocks = tous.associateWith { Stock(c.bombes, c.leurres, c.desamorcages) }),
        )
    }

    /** Raison pour laquelle ce geste est impossible, ou nul. Les écrans s'en servent aussi avant l'envoi. */
    fun empeche(p: PartieBombe, stock: Stock, geste: Geste): String? = when (geste) {
        Geste.BOMBE -> if (stock.bombes <= 0) "Plus de bombe" else if (!p.poseUtile) "Trop tard pour poser" else null
        Geste.LEURRE -> if (stock.leurres <= 0) "Plus de leurre" else if (!p.poseUtile) "Trop tard pour poser" else null
        Geste.DESAMORCER -> if (stock.desamorcages <= 0) "Plus de pince" else null
        Geste.SCANNER, Geste.OBSERVER -> null
    }

    override fun jouer(p: PartieBombe, qui: String, action: ActionBombe, quand: Long, hasard: Random): PartieBombe {
        val s = p.secret ?: return p
        fun suite(q: PartieBombe) = when {
            q.attendus.isEmpty() -> avancer(q, quand, hasard)
            // Le premier qui joue lance le compte à rebours des autres : une partie que personne ne joue ne tourne pas seule.
            p.finTour == null && p.config.secondes > 0 -> q.copy(finTour = quand + p.config.secondes * 1000L)
            else -> q
        }
        return when (action) {
            is ActionBombe.Agir -> {
                exiger(p.phase == PhaseBombe.ACTIONS && qui !in p.prets) { "Votre action est déjà choisie." }
                val (geste, zone) = action.choix
                empeche(p, s.stocks.getValue(qui), geste).let { exiger(it == null) { it!! } }
                exiger(if (geste == Geste.OBSERVER) zone == null else p.zones.getOrNull(zone ?: -1)?.ruine == false) { "Choisissez une zone intacte." }
                suite(p.copy(prets = p.prets + qui, secret = s.copy(choix = s.choix + (qui to action.choix))))
            }
            ActionBombe.Reprendre -> {
                exiger(p.phase == PhaseBombe.ACTIONS) { "La manche est déjà jouée." }
                val prets = p.prets - qui
                p.copy(prets = prets, secret = s.copy(choix = s.choix - qui), finTour = p.finTour.takeIf { prets.isNotEmpty() })
            }
            is ActionBombe.Voter -> {
                exiger(p.phase == PhaseBombe.VOTE && qui !in p.prets) { "Votre vote est déjà compté." }
                exiger(action.accuse == null || action.accuse != qui && action.accuse in p.suspects) { "Vote impossible." }
                suite(p.copy(prets = p.prets + qui, secret = s.copy(votes = s.votes + (qui to action.accuse))))
            }
        }
    }

    override fun avancer(p: PartieBombe, quand: Long, hasard: Random): PartieBombe = when (p.phase) {
        PhaseBombe.ACTIONS -> resoudre(p, quand, hasard)
        PhaseBombe.VOTE -> juger(p, quand)
        PhaseBombe.RESOLUTION, PhaseBombe.VERDICT -> enqueter(p)
        else -> p
    }

    override fun sonner(p: PartieBombe, quand: Long, hasard: Random) = avancer(p, quand, hasard)

    /** Ses engins restent en place : les retirer dirait lesquels étaient à lui. */
    override fun partir(p: PartieBombe, salle: Salle, qui: String, quand: Long, hasard: Random): PartieBombe {
        val suite = p.copy(salle = salle, prets = p.prets - qui, secret = p.secret?.let { it.copy(choix = it.choix - qui, votes = it.votes - qui) })
        return when {
            suite.presents.size < 2 -> terminer(suite)
            suite.prets.isNotEmpty() && suite.attendus.isEmpty() -> avancer(suite, quand, hasard)
            else -> suite
        }
    }

    /**
     * Joue toutes les actions en même temps, dans cet ordre :
     * 1. les scanners lisent les zones telles qu'elles étaient ;
     * 2. les pinces retirent l'engin le plus proche d'exploser de leur zone, juste à temps s'il était à une manche ;
     * 3. toutes les minuteries avancent ; une bombe à zéro détruit sa zone et ce qui s'y trouve, un leurre s'éteint ;
     * 4. les nouveaux engins sont posés.
     */
    private fun resoudre(p: PartieBombe, quand: Long, hasard: Random): PartieBombe {
        val s = p.secret!!
        val choix = s.choix + if (p.inconnu) mapOf(INCONNU to inconnu(p, s.stocks.getValue(INCONNU), hasard)) else emptyMap()
        val stocks = s.stocks.toMutableMap(); val discrets = s.discrets.toMutableMap(); val carnets = s.carnets.toMutableMap(); val indices = mutableListOf<Evenement>()
        var engins = s.engins; val ruines = p.zones.indices.filter { p.zones[it].ruine }.toMutableSet()
        fun noter(qui: String, n: NoteCarnet) { carnets[qui] = carnets[qui].orEmpty() + n }
        fun gagner(qui: String, points: Int) { discrets[qui] = (discrets[qui] ?: 0) + points }
        fun de(g: Geste) = choix.filterValues { it.geste == g }.mapValues { it.value.zone!! }

        de(Geste.SCANNER).forEach { (qui, zone) ->
            val vus = engins.filter { it.zone == zone }.sortedBy { it.reste }
            noter(qui, NoteCarnet(p.manche, zone, Issue.SCAN, vus.map { Trouvaille(it.bombe, it.reste, doute(p, qui, it, carnets[qui].orEmpty(), hasard), it.numero) }))
        }
        if (de(Geste.SCANNER).isNotEmpty()) indices += Evenement(Indice.SCANNERS, nombre = de(Geste.SCANNER).size)

        de(Geste.DESAMORCER).entries.groupBy({ it.value }, { it.key }).toSortedMap().forEach { (zone, equipe) ->
            val cible = engins.filter { it.zone == zone }.minWithOrNull(compareBy({ it.reste }, { it.numero }))
            equipe.forEach { j ->
                stocks[j] = stocks.getValue(j).let { it.copy(desamorcages = it.desamorcages - 1) }
                noter(j, NoteCarnet(p.manche, zone, if (cible == null) Issue.RIEN else if (cible.bombe) Issue.DESAMORCEE else Issue.PIEGE))
                // Retirer son propre engin ne rapporte et ne coûte rien.
                if (cible != null && cible.auteur != j) if (cible.bombe) gagner(j, POINTS_DESAMORCAGE) else { gagner(j, POINTS_ERREUR); gagner(cible.auteur, POINTS_PIEGE) }
            }
            if (cible != null) { engins = engins - cible; indices += Evenement(if (cible.bombe) Indice.DESAMORCAGE else Indice.FAUSSE_ALERTE, zone) }
        }

        engins = engins.map { it.copy(reste = it.reste - 1) }
        val explosions = engins.filter { it.reste <= 0 && it.bombe }.groupBy { it.zone }.toSortedMap().map { it.value.minBy { e -> e.numero } }
        explosions.forEach { ruines += it.zone; indices += Evenement(Indice.EXPLOSION, it.zone) }
        engins.filter { it.reste <= 0 && !it.bombe && it.zone !in ruines }.sortedBy { it.zone }.forEach { indices += Evenement(Indice.LEURRE_ETEINT, it.zone) }
        engins = engins.filter { it.reste > 0 && it.zone !in ruines }

        val neufs = mutableListOf<Engin>()
        choix.entries.shuffled(hasard).forEach { (qui, c) ->
            if (c.geste != Geste.BOMBE && c.geste != Geste.LEURRE) return@forEach
            val zone = c.zone!!; val bombe = c.geste == Geste.BOMBE
            // La zone vient de sauter : l'engin n'est pas perdu.
            if (zone in ruines) return@forEach noter(qui, NoteCarnet(p.manche, zone, Issue.POSE_MANQUEE))
            stocks[qui] = stocks.getValue(qui).let { if (bombe) it.copy(bombes = it.bombes - 1) else it.copy(leurres = it.leurres - 1) }
            neufs += Engin(s.numero + neufs.size + 1, qui, zone, bombe, p.config.meche, p.manche)
        }
        engins = engins + neufs
        // Un seul témoin par manche, et seulement si trois noms laissent un vrai doute.
        if (p.suspects.size > 3) neufs.randomOrNull(hasard)?.let { e -> indices += Evenement(Indice.TEMOIN, e.zone, (p.suspects - e.auteur).shuffled(hasard).take(2).plus(e.auteur).sortedBy(p.suspects::indexOf)) }

        return p.copy(
            phase = PhaseBombe.RESOLUTION, coup = p.coup + 1, prets = emptySet(), indices = indices, verdict = null, enquete = null, finTour = quand + 4_000L + 1_500L * indices.size.coerceAtMost(6),
            zones = p.zones.mapIndexed { i, z -> Zone(z.nom, engins.filter { it.zone == i }.map { it.reste }.sorted(), i in ruines) },
            secret = s.copy(engins = engins, choix = emptyMap(), votes = emptyMap(), stocks = stocks, carnets = carnets, discrets = discrets, enquetes = explosions, poses = s.poses + neufs, numero = s.numero + neufs.size),
        )
    }

    /** L'auteur et un innocent, toujours le même pour ce joueur et cet engin : scanner deux fois n'apprend rien de plus. */
    private fun doute(p: PartieBombe, qui: String, e: Engin, carnet: List<NoteCarnet>, hasard: Random): List<String> {
        if (e.auteur == qui) return listOf(qui)
        carnet.flatMap { it.trouvailles }.find { it.numero == e.numero }?.let { return it.suspects }
        return (listOf(e.auteur) + listOfNotNull((p.suspects - e.auteur - qui).randomOrNull(hasard))).sortedBy(p.suspects::indexOf)
    }

    private fun inconnu(p: PartieBombe, stock: Stock, hasard: Random): Choix {
        val gestes = listOf(Geste.BOMBE, Geste.LEURRE).filter { empeche(p, stock, it) == null }
        val zone = p.zones.indices.filter { !p.zones[it].ruine }.randomOrNull(hasard)
        return if (zone == null || gestes.isEmpty() || hasard.nextInt(100) >= 60) Choix(Geste.OBSERVER) else Choix(gestes.random(hasard), zone)
    }

    /** Vote suivant s'il reste une explosion à juger, sinon manche suivante ou fin. */
    private fun enqueter(p: PartieBombe): PartieBombe {
        val e = p.secret!!.enquetes.firstOrNull()
        return when {
            e != null -> p.copy(phase = PhaseBombe.VOTE, coup = p.coup + 1, prets = emptySet(), enquete = e.zone, verdict = null, finTour = null, secret = p.secret.copy(votes = emptyMap()))
            p.manche >= p.config.manches || p.zones.all { it.ruine } -> terminer(p)
            else -> p.copy(phase = PhaseBombe.ACTIONS, coup = p.coup + 1, manche = p.manche + 1, prets = emptySet(), enquete = null, verdict = null, finTour = null)
        }
    }

    /** L'auteur est démasqué si plus de la moitié des autres l'accusent. */
    private fun juger(p: PartieBombe, quand: Long): PartieBombe {
        val s = p.secret!!; val e = s.enquetes.first(); val votes = p.presents.associateWith { s.votes[it] }
        val autres = votes.filterKeys { it != e.auteur }; val justes = autres.count { it.value == e.auteur }; val demasque = justes * 2 > autres.size
        val points = p.points.toMutableMap()
        fun gagner(qui: String, n: Int) { if (qui in points) points[qui] = points.getValue(qui) + n }
        // Le vote de l'auteur est un bluff : il ne rapporte ni ne coûte rien.
        autres.forEach { (j, accuse) -> if (accuse == e.auteur) gagner(j, POINTS_ACCUSATION) else if (accuse != null) gagner(j, POINTS_ERREUR) }
        if (!demasque) gagner(e.auteur, POINTS_BOMBE)
        return p.copy(phase = PhaseBombe.VERDICT, coup = p.coup + 1, prets = emptySet(), points = points, verdict = Verdict(e.zone, e.auteur, votes, demasque), finTour = quand + 9_000, secret = s.copy(enquetes = s.enquetes.drop(1), votes = emptyMap()))
    }

    private fun terminer(p: PartieBombe): PartieBombe {
        val points = p.points.mapValues { (j, n) -> n + (p.secret?.discrets?.get(j) ?: 0) }; val meilleur = p.presents.maxOfOrNull { points[it] ?: 0 }
        return p.copy(phase = PhaseBombe.FINIE, coup = p.coup + 1, prets = emptySet(), points = points, enquete = null, finTour = null, bilan = p.secret?.poses.orEmpty(), secret = null, gagnants = p.presents.filter { points[it] == meilleur })
    }

    private val PIECES = listOf("Cuisine", "Salon", "Garage", "Grenier", "Cave", "Véranda", "Bureau", "Buanderie", "Biblio", "Atelier", "Bains", "Entrée", "Serre", "Cellier", "Terrasse", "Chambre")
}
