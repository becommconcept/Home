package maison.jeux.chessy

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** Force du foyer au début d'un combat. `niveau` : moyenne des héros actifs. `meilleur` : le plus avancé, que les autres rattrapent plus vite. */
@Serializable
data class Foyer(val niveau: Int = 1, val meilleur: Int = 1)

/** Héros joué par l'application aux côtés du joueur. */
@Serializable
data class Allie(val role: RoleChessy, val nom: String, val avatar: Avatar? = null)

/** Un combat en cours, sur l'appareil du joueur ou rejoué par l'écran central. `gestes` : tout ce que le joueur a choisi, dans l'ordre. */
sealed class Affrontement(val depart: Heros, val foyer: Foyer, graine: Long, /** Début du combat, en millisecondes : une galette mangée juste avant compte jusqu'à la fin. */ val debut: Long) {
    val galette = depart.galetteA(debut)
    protected fun Combattant.nourri() = also { if (galette) it.renforcer(Heros.GALETTE) }
    protected val hasard = Random(graine)
    abstract val combat: Combat
    abstract val moi: Combattant
    private val choisis = mutableListOf<GesteChessy>()
    val gestes: List<GesteChessy> get() = choisis
    private var enAttente: Combattant? = null
    /** Prochain à jouer. Tant qu'il n'a pas joué, c'est toujours lui : un écran recréé en plein tour ne le saute pas. */
    fun prochain(faits: MutableList<Fait>): Combattant? = enAttente ?: combat.suivant(faits).also { enAttente = it }
    fun jouer(g: GesteChessy): List<Fait> {
        choisis += g; if (g.action == Action.CHANGER) return combat.changer(moi, g.role)
        enAttente = null; return combat.agir(moi, g)
    }
    /** Tour d'un zombie, d'un allié ou de l'adversaire. */
    fun laisserJouer(c: Combattant): List<Fait> { enAttente = null; return combat.agir(c, combat.conseil(c)) }
}

/** Ce que rapporte une défense, vague après vague. */
class GainsDefense {
    val xp = StatChessy.entries.associateWith { 0.0 }.toMutableMap()
    var pieces = 0; internal set
    val butin = mutableListOf<Objet>()
}

/** Défense de la maison : des vagues sans fin, jusqu'à la chute des héros ou leur retraite. */
class Defense(depart: Heros, foyer: Foyer, nom: String, val allies: List<Allie>, graine: Long, val comptee: Boolean, debut: Long = 0) : Affrontement(depart, foyer, graine, debut) {
    override val moi = depart.combattant(nom, foyer.niveau).nourri()
    val heros = listOf(moi) + renforts(allies, foyer)
    /** Vagues repoussées. */
    var vagues = 0; private set
    val gains = GainsDefense()
    private var malchance = depart.malchance
    internal val malchanceFinale get() = malchance
    override var combat = vague(1); private set

    private fun vague(v: Int): Combat {
        val g = foyer.niveau; val k = heros.size; val m = min(A_L_ECRAN, parHeros(g) * k)
        // Les talents rendent les héros plus forts que leur seul niveau : les zombies suivent, sans tout rattraper.
        val force = Heros.puissance(g) * (1 + min(.2, .004 * g)) * (.6 + .12 * (v - 1)); val pv = 163.0 * k / m * force; val degats = 40.0 * k / (m + k) * force
        val possibles = Zombie.entries.filter { it < Zombie.COLOSSE && g + 5 * (v - 1) >= it.seuil }; var hurleur = false
        val zombies = List(m) { i ->
            var z = possibles[hasard.nextInt(possibles.size)]
            if (z == Zombie.HURLEUR) if (m == 1 || hurleur) z = Zombie.RODEUR else hurleur = true
            if (i == 0 && v % COLOSSE == 0) z = Zombie.COLOSSE
            Combattant(z.nom, null, z, true, g, pv * z.pv, degats * z.degats, 0.0, 5.0, z.esquive, z.blocage, z.vitesse)
        }
        return Combat(heros, zombies, hasard)
    }

    private var encaissee = false
    private var dernier: Objet? = null

    /** À appeler quand la vague est gagnée. Rend l'objet trouvé, s'il y en a un. Une vague n'est comptée qu'une fois. */
    fun gagner(): Objet? {
        check(combat.issue == true); if (encaissee) return dernier
        encaissee = true; vagues++
        val c = moi; var trouve: Objet? = null
        if (comptee) {
            val x = xpVague(foyer.niveau)
            fun plus(s: StatChessy, v: Double) { gains.xp[s] = gains.xp.getValue(s) + min(x, v) }
            plus(StatChessy.PV, x); plus(c.role!!.arme, x)
            plus(StatChessy.CRITIQUE, c.critiques * 3.0); plus(StatChessy.ESQUIVE, c.esquives * 5.0); plus(StatChessy.BLOCAGE, c.blocages * 3.0); plus(StatChessy.VITESSE, 3 + 12.0 / max(1, c.gestes))
            gains.pieces += ((10 + foyer.niveau) / 2.0).roundToInt()
            val minimum = if (vagues % COLOSSE == 0) Rarete.RARE else if (vagues % 5 == 0) Rarete.PEU_COMMUN else if (hasard.nextDouble() < .2) Rarete.COMMUN else null
            if (minimum != null) trouve = trouver(minimum).also(gains.butin::add)
        }
        heros.forEach { it.recuperer() }
        dernier = trouve; return trouve
    }

    fun continuer() { encaissee = false; combat = vague(vagues + 1) }

    /** Un objet épique est promis après 40 objets sans en trouver. */
    private fun trouver(minimum: Rarete): Objet {
        var r = maxOf(Rarete.tirer(hasard), minimum)
        if (r < Rarete.EPIQUE && ++malchance >= 40) r = Rarete.EPIQUE
        if (r >= Rarete.EPIQUE) malchance = 0
        return Heros.tirer(hasard, foyer.niveau, PlaceObjet.entries[hasard.nextInt(PlaceObjet.entries.size)], r)
    }

    companion object {
        const val COLOSSE = 8
        const val A_L_ECRAN = 8
        fun parHeros(niveau: Int) = when { niveau < 30 -> 1; niveau < 60 -> 2; niveau < 90 -> 3; else -> 4 }
        fun xpVague(niveau: Int) = 8 + .4 * niveau
    }
}

private fun renforts(allies: List<Allie>, foyer: Foyer) = allies.take(3).map { a -> Heros.puissance(foyer.niveau).let { p -> Heros.combattant(a.role, a.nom, false, foyer.niveau, p, p, { 0 }).also { it.avatar = a.avatar } } }

/** Mme Picazombie, une fois par jour : seule contre quatre héros, à coups de pinceau. Réglée pour être battue deux fois sur trois, à tous les niveaux. */
class Boss(depart: Heros, foyer: Foyer, nom: String, val allies: List<Allie>, graine: Long, debut: Long = 0) : Affrontement(depart, foyer, graine, debut) {
    override val moi = depart.combattant(nom, foyer.niveau).nourri()
    val heros = listOf(moi) + renforts(allies, foyer)
    override val combat = heros.size.let { k ->
        val z = Zombie.PICAZOMBIE; val g = foyer.niveau; val force = Heros.puissance(g) * (1 + min(.2, .004 * g))
        Combat(heros, listOf(Combattant(z.nom, null, z, true, g, 163.0 * k * force * z.pv, 40.0 * k / (1 + k) * force * z.degats, 0.0, 8.0, z.esquive, z.blocage, z.vitesse)), hasard)
    }
    /** Ce qu'elle laisse si elle est battue : toujours un objet rare ou mieux. */
    val butin by lazy { Random(graine xor 0x50).let { h -> Heros.tirer(h, foyer.niveau, PlaceObjet.entries[h.nextInt(PlaceObjet.entries.size)], maxOf(Rarete.tirer(h), Rarete.RARE)) } }
    val pieces get() = 3 * (10 + foyer.niveau)
    /** Une défaite instruit aussi, moitié moins. Un abandon ne rapporte rien. */
    val xp get() = when (combat.issue) { true -> 3.0; false -> 1.5; null -> 0.0 } * Defense.xpVague(foyer.niveau)
}

/** Arène d'entraînement : deux héros de même puissance. Seuls comptent le rôle, les compétences, les choix et le style d'équipement. Les bonus de talents n'y servent pas. */
class Duel(depart: Heros, foyer: Foyer, nom: String, val adversaire: Allie, val stat: StatChessy, graine: Long, val comptee: Boolean, debut: Long = 0) : Affrontement(depart, foyer, graine, debut) {
    private val p = Heros.puissance(depart.niveau)
    override val moi = depart.formes { r -> Heros.combattant(r, nom, false, depart.niveau, p, p, depart::points, true, depart.talents.filterKeys { it.action != null }) }.nourri()
    /** L'adversaire connaît les compétences de même rang que celles apprises par le joueur, quel que soit le rôle. */
    private val savoir = Talent.branche(adversaire.role).filter { t -> t.action != null && depart.talents.any { it.key.action == t.action && it.value > 0 } }.associateWith { 1 }
    val autre = POINTS.sumOf(depart::points).let { s -> Heros.combattant(adversaire.role, adversaire.nom, true, depart.niveau, p, p, { s / POINTS.size }, talents = savoir).also { it.avatar = adversaire.avatar } }
    override val combat = Combat(listOf(moi), listOf(autre), hasard, duel = true)

    companion object {
        private val POINTS = listOf(StatChessy.CRITIQUE, StatChessy.ESQUIVE, StatChessy.BLOCAGE, StatChessy.VITESSE)
        fun xp(niveau: Int, gagne: Boolean) = (30 + 1.5 * niveau) * if (gagne) 1.0 else .5
    }
}

/** Rejoue un combat à partir des seuls gestes du joueur. S'arrête là où il s'est arrêté. */
internal fun Affrontement.rejouer(gestes: List<GesteChessy>, vagues: Int) {
    val reste = gestes.iterator()
    while (true) {
        val issue = combat.issue
        if (issue == false) return
        if (issue == true) { if (this !is Defense) return; gagner(); if (this.vagues >= vagues) return; continuer(); continue }
        val a = prochain(mutableListOf()) ?: continue
        if (a === moi) { if (!reste.hasNext()) return; jouer(reste.next()) } else laisserJouer(a)
    }
}
