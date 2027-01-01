package maison.jeux.chessy

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.serialization.Serializable

enum class StatChessy(val nom: String) { PV("PV"), DEGATS("Dégâts"), SOIN("Soin"), CRITIQUE("Critique"), ESQUIVE("Esquive"), BLOCAGE("Blocage"), VITESSE("Vitesse") }
enum class Rarete(val nom: String, internal val bonus: Int, internal val points: Int, internal val vagues: Int) {
    COMMUN("Commun", 0, 0, 10), PEU_COMMUN("Peu commun", 1, 5, 20), RARE("Rare", 2, 8, 40), EPIQUE("Épique", 3, 12, 90), LEGENDAIRE("Légendaire", 4, 16, 200);
    internal companion object { fun tirer(h: Random): Rarete { val d = h.nextDouble(); return if (d < .6) COMMUN else if (d < .85) PEU_COMMUN else if (d < .95) RARE else if (d < .99) EPIQUE else LEGENDAIRE } }
}
enum class PlaceObjet(val nom: String, internal val modeles: List<String>, internal val bonus: List<StatChessy>) {
    ARME("Arme", emptyList(), listOf(StatChessy.CRITIQUE, StatChessy.VITESSE)),
    CASQUE("Casque", listOf("Casque", "Heaume", "Capuche"), listOf(StatChessy.BLOCAGE, StatChessy.CRITIQUE)),
    PLASTRON("Plastron", listOf("Plastron", "Cuirasse", "Tunique"), listOf(StatChessy.BLOCAGE, StatChessy.ESQUIVE)),
    GANTS("Gants", listOf("Gants", "Gantelets", "Mitaines"), listOf(StatChessy.CRITIQUE, StatChessy.BLOCAGE)),
    BOTTES("Bottes", listOf("Bottes", "Jambières", "Sabots"), listOf(StatChessy.VITESSE, StatChessy.ESQUIVE)),
    TALISMAN("Talisman", listOf("Talisman", "Amulette", "Médaillon"), listOf(StatChessy.CRITIQUE, StatChessy.ESQUIVE)),
}
private val SUITES = listOf("simple", "du Portail", "de la Véranda", "du Boulodrome", "du Potager", "des Vignes", "des Pierres dorées")

/** `rang` 1 au départ ; `xp` déjà gagnée vers le rang suivant. */
@Serializable
data class Maitrise(val rang: Int = 1, val xp: Double = 0.0) {
    val cout get() = 60.0 + 4 * rang * rang
    fun gagner(x: Double): Maitrise { var m = copy(xp = xp + x); while (m.xp >= m.cout) m = Maitrise(m.rang + 1, m.xp - m.cout); return m }
}

@Serializable
data class Objet(val place: PlaceObjet, val niveau: Int, val rarete: Rarete = Rarete.COMMUN, val bonus: Map<StatChessy, Int> = emptyMap(), val modele: Int = 0, val suite: Int = 0) {
    val prix get() = (rarete.vagues * (10 + niveau) / 2.0).roundToInt()
    val reprise get() = (prix * .2).roundToInt()
    /** L'arme prend le nom de celle du rôle. */
    fun nom(role: RoleChessy) = (if (place == PlaceObjet.ARME) when (role) { RoleChessy.TANK -> "Masse et bouclier"; RoleChessy.EPEISTE -> "Épée"; RoleChessy.TIREUR -> "Arc"; RoleChessy.SOIGNEUR -> "Bâton" } else place.modeles[modele % place.modeles.size]) + " " + SUITES[suite % SUITES.size]
}

/** Sortie d'une à douze heures. `fin` : heure du retour, donnée par l'écran central. `depart` : jour du départ. */
@Serializable
data class Expedition(val fin: Long, val depart: Long, val heures: Int = LONGUE) { companion object { const val HEURE = 3_600_000L; const val LONGUE = 12 } }

/** Ce qu'une expédition rapporte. */
data class Coffre(val objet: Objet, val pieces: Int, val galette: Boolean)

/** Héros d'une personne. `version` augmente à chaque changement ; `jour` est le dernier jour compté, en jours depuis 1970. */
@Serializable
data class Heros(
    val role: RoleChessy, val graine: Long, val version: Int = 0,
    val maitrises: Map<StatChessy, Maitrise> = StatChessy.entries.associateWith { Maitrise() },
    val porte: Map<PlaceObjet, Objet> = PlaceObjet.entries.associateWith { Objet(it, 1) },
    val sac: List<Objet> = emptyList(), val pieces: Int = 40,
    val jour: Long = 0, val defenses: Int = 0, val duels: Int = 0, val boutique: List<Objet?> = emptyList(),
    val record: Int = 0, val victoires: Int = 0, val malchance: Int = 0,
    /** Garçon ou fille, choisi une fois pour toutes. Nul pour un héros créé avant ce choix. */
    val avatar: Avatar? = null, val talents: Map<Talent, Int> = emptyMap(),
    /** Parti en expédition, ou revenu avec un coffre encore fermé. Rien d'autre n'est possible d'ici là. */
    val expedition: Expedition? = null,
    /** Parts de galette des rois gardées, et fin de l'effet de la dernière mangée. */
    val galettes: Int = 0, val regal: Long = 0,
    /** Dernier jour où Mme Picazombie a été affrontée, et victoires contre elle. */
    val boss: Long = 0, val tableaux: Int = 0,
) {
    fun galetteA(quand: Long) = quand in regal - REGAL until regal
    fun bossLe(j: Long) = boss < j
    val arme get() = role.arme
    fun rang(s: StatChessy) = maitrises[s]?.rang ?: 1
    private fun moyenne(vararg p: PlaceObjet) = p.map { porte[it]?.niveau ?: 1 }.average()
    private val solidite get() = moyenne(PlaceObjet.CASQUE, PlaceObjet.PLASTRON, PlaceObjet.BOTTES, PlaceObjet.TALISMAN)
    private val tranchant get() = moyenne(PlaceObjet.ARME, PlaceObjet.GANTS)
    /** Points de critique, esquive, blocage et vitesse : un par rang, et ceux de l'équipement. */
    fun points(s: StatChessy) = rang(s) + porte.values.sumOf { it.bonus[s] ?: 0 }
    /** Le même dans tous les rôles : seule compte l'arme la mieux maîtrisée. */
    val niveau get() = max(1, ((rang(StatChessy.PV) + max(rang(StatChessy.DEGATS), rang(StatChessy.SOIN))) / 2.0 + .75 * (solidite + tranchant) / 2).roundToInt())
    fun porter(o: Objet) = copy(porte = porte + (o.place to o))

    /** Points de talent gagnés, à peu près un par niveau. Ils ne viennent que de l'entraînement : un équipement prêté n'en donne pas. */
    val pointsGagnes get() = (.875 * (rang(StatChessy.PV) + max(rang(StatChessy.DEGATS), rang(StatChessy.SOIN)))).toInt()
    val pointsLibres get() = max(0, pointsGagnes - talents.values.sum())
    fun places(r: RoleChessy) = talents.entries.sumOf { if (it.key.role == r) it.value else 0 }
    fun ouvert(t: Talent) = places(t.role) >= t.besoin
    fun peutApprendre(t: Talent) = pointsLibres > 0 && ouvert(t) && talents.rang(t) < t.rangs

    /** Le héros prêt à se battre. `foyer` : un héros trop faible est relevé à 80 % de la puissance du foyer. */
    fun combattant(nom: String, foyer: Int): Combattant {
        val aide = max(1.0, .8 * puissance(foyer) / puissance(niveau))
        val pv = (1 + .04 * rang(StatChessy.PV) + .03 * solidite) * aide; val force = max(niveau, (foyer * .8).toInt())
        return formes { r -> combattant(r, nom, false, force, pv, (1 + .04 * rang(r.arme) + .03 * tranchant) * aide, ::points, true, talents, true) }
    }

    /** Le héros du joueur, prêt à prendre n'importe quel rôle. */
    internal fun formes(forme: (RoleChessy) -> Combattant) = forme(role).also { c -> c.avatar = avatar; c.formes = RoleChessy.entries.associateWith(forme) }

    fun gagner(s: StatChessy, x: Double) = copy(maitrises = maitrises + (s to (maitrises[s] ?: Maitrise()).gagner(x)))

    /** Nouveau jour : combats rendus, avec deux jours de réserve au plus, et boutique renouvelée. */
    fun aujourdhui(j: Long): Heros {
        if (j <= jour) return this
        val passes = min(j - jour, 100L).toInt(); val h = Random(graine + j * 31)
        return copy(jour = j, defenses = if (jour == 0L) DEFENSES else min(defenses + passes * DEFENSES, DEFENSES * 3), duels = if (jour == 0L) DUELS else min(duels + passes * DUELS, DUELS * 3),
            boutique = PlaceObjet.entries.map { p -> tirer(h, niveau, p, if (h.nextInt(6) == 0) Rarete.RARE else Rarete.entries[h.nextInt(2)]) })
    }

    companion object {
        const val DEFENSES = 3
        const val DUELS = 2
        /** Une galette : 10 % de mieux partout pendant dix minutes. */
        const val GALETTE = 1.1
        const val REGAL = 10 * 60_000L
        fun puissance(niveau: Int) = 1 + .04 * niveau

        internal fun combattant(role: RoleChessy, nom: String, ennemi: Boolean, niveau: Int, pv: Double, arme: Double, points: (StatChessy) -> Int, moi: Boolean = false, talents: Talents? = null, passifs: Boolean = false): Combattant {
            // Ces quatre stats montent toujours, mais de moins en moins vite : personne ne devient intouchable.
            fun plus(s: StatChessy, plafond: Double) = points(s).let { plafond * it / (it + 100.0) }
            fun t(vararg l: Talent) = if (passifs) l.sumOf { if (it.role == role) talents?.rang(it) ?: 0 else 0 } else 0
            val legende = .005 * t(Talent.TANK_LEGENDE, Talent.EPEISTE_LEGENDE, Talent.TIREUR_LEGENDE, Talent.SOIGNEUR_LEGENDE)
            return Combattant(nom, role, null, ennemi, niveau, role.pv * pv * (1 + legende + .02 * t(Talent.TANK_PV) + .03 * t(Talent.SOIGNEUR_PV)), role.degats * arme * (1 + legende + .02 * t(Talent.EPEISTE_DEGATS)), role.soin * arme * (1 + legende + .03 * t(Talent.SOIGNEUR_SOIN)),
                role.critique + plus(StatChessy.CRITIQUE, 45.0) + 2 * t(Talent.EPEISTE_CRITIQUE, Talent.TIREUR_CRITIQUE), role.esquive + plus(StatChessy.ESQUIVE, 25.0) + t(Talent.TIREUR_ESQUIVE),
                role.blocage + plus(StatChessy.BLOCAGE, 35.0) + t(Talent.TANK_BLOCAGE), role.vitesse * (1 + plus(StatChessy.VITESSE, .4)), moi, talents)
        }

        internal fun tirer(h: Random, niveau: Int, place: PlaceObjet, r: Rarete): Objet {
            val stats = (place.bonus + (listOf(StatChessy.CRITIQUE, StatChessy.ESQUIVE, StatChessy.BLOCAGE, StatChessy.VITESSE) - place.bonus.toSet()).shuffled(h)).take(r.bonus)
            return Objet(place, max(1, (niveau * (.7 + .3 * h.nextDouble())).roundToInt()), r, stats.associateWith { r.points }, h.nextInt(3), 1 + h.nextInt(SUITES.size - 1))
        }
    }
}
