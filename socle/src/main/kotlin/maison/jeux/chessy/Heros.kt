package maison.jeux.chessy

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.serialization.Serializable

enum class StatChessy(val nom: String) { PV("PV"), DEGATS("Dégâts"), SOIN("Soin"), CRITIQUE("Critique"), ESQUIVE("Esquive"), BLOCAGE("Blocage"), VITESSE("Vitesse") }
enum class Rarete(val nom: String, internal val bonus: Int, internal val points: Int, internal val vagues: Int) {
    COMMUN("Commun", 0, 0, 10), PEU_COMMUN("Peu commun", 1, 5, 20), RARE("Rare", 2, 8, 40), EPIQUE("Épique", 3, 12, 90), LEGENDAIRE("Légendaire", 4, 16, 200)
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

/** Héros d'une personne. `version` augmente à chaque changement ; `jour` est le dernier jour compté, en jours depuis 1970. */
@Serializable
data class Heros(
    val role: RoleChessy, val graine: Long, val version: Int = 0,
    val maitrises: Map<StatChessy, Maitrise> = StatChessy.entries.associateWith { Maitrise() },
    val porte: Map<PlaceObjet, Objet> = PlaceObjet.entries.associateWith { Objet(it, 1) },
    val sac: List<Objet> = emptyList(), val pieces: Int = 40,
    val jour: Long = 0, val defenses: Int = 0, val duels: Int = 0, val boutique: List<Objet?> = emptyList(),
    val record: Int = 0, val victoires: Int = 0, val malchance: Int = 0,
) {
    /** Stat que fait monter l'arme du rôle. */
    val arme get() = if (role == RoleChessy.SOIGNEUR) StatChessy.SOIN else StatChessy.DEGATS
    fun rang(s: StatChessy) = maitrises[s]?.rang ?: 1
    private fun moyenne(vararg p: PlaceObjet) = p.map { porte[it]?.niveau ?: 1 }.average()
    private val solidite get() = moyenne(PlaceObjet.CASQUE, PlaceObjet.PLASTRON, PlaceObjet.BOTTES, PlaceObjet.TALISMAN)
    private val tranchant get() = moyenne(PlaceObjet.ARME, PlaceObjet.GANTS)
    /** Points de critique, esquive, blocage et vitesse : un par rang, et ceux de l'équipement. */
    fun points(s: StatChessy) = rang(s) + porte.values.sumOf { it.bonus[s] ?: 0 }
    val niveau get() = max(1, ((rang(StatChessy.PV) + rang(arme)) / 2.0 + .75 * (solidite + tranchant) / 2).roundToInt())
    fun porter(o: Objet) = copy(porte = porte + (o.place to o))

    /** Le héros prêt à se battre. `foyer` : un héros trop faible est relevé à 80 % de la puissance du foyer. */
    fun combattant(nom: String, foyer: Int): Combattant {
        val aide = max(1.0, .8 * puissance(foyer) / puissance(niveau))
        val pv = (1 + .04 * rang(StatChessy.PV) + .03 * solidite) * aide; val arme = (1 + .04 * rang(arme) + .03 * tranchant) * aide
        return combattant(role, nom, false, max(niveau, (foyer * .8).toInt()), pv, arme, ::points, true)
    }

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
        fun puissance(niveau: Int) = 1 + .04 * niveau

        internal fun combattant(role: RoleChessy, nom: String, ennemi: Boolean, niveau: Int, pv: Double, arme: Double, points: (StatChessy) -> Int, moi: Boolean = false): Combattant {
            // Ces quatre stats montent toujours, mais de moins en moins vite : personne ne devient intouchable.
            fun plus(s: StatChessy, plafond: Double) = points(s).let { plafond * it / (it + 100.0) }
            return Combattant(nom, role, null, ennemi, niveau, role.pv * pv, role.degats * arme, role.soin * arme, role.critique + plus(StatChessy.CRITIQUE, 45.0),
                role.esquive + plus(StatChessy.ESQUIVE, 25.0), role.blocage + plus(StatChessy.BLOCAGE, 35.0), role.vitesse * (1 + plus(StatChessy.VITESSE, .4)), moi)
        }

        internal fun tirer(h: Random, niveau: Int, place: PlaceObjet, r: Rarete): Objet {
            val stats = (place.bonus + (listOf(StatChessy.CRITIQUE, StatChessy.ESQUIVE, StatChessy.BLOCAGE, StatChessy.VITESSE) - place.bonus.toSet()).shuffled(h)).take(r.bonus)
            return Objet(place, max(1, (niveau * (.7 + .3 * h.nextDouble())).roundToInt()), r, stats.associateWith { r.points }, h.nextInt(3), 1 + h.nextInt(SUITES.size - 1))
        }
    }
}
