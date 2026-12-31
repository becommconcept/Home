package maison.jeux.chessy

/** Personnage incarné, choisi une seule fois. Il ne change rien aux règles, seulement au dessin. */
enum class Avatar(val nom: String) { GARCON("Garçon"), FILLE("Fille") }

/**
 * Arbre de talents : une branche par rôle, montée avec les points gagnés à chaque niveau. Un talent n'agit que dans son rôle.
 * `rangs` : points qu'il accepte ; `besoin` : points déjà placés dans la branche pour l'ouvrir ; `action` : compétence apprise.
 */
enum class Talent(val role: RoleChessy, private val titre: String, val rangs: Int, val besoin: Int, val action: Action?, private val decrire: (Int) -> String) {
    TANK_PV(RoleChessy.TANK, "Peau dure", 5, 0, null, { "+${2 * it} % de PV" }),
    TANK_BLOCAGE(RoleChessy.TANK, "Garde haute", 5, 0, null, { "+$it % de blocage" }),
    TANK_AVANCEE(RoleChessy.TANK, "", 1, 4, Action.AVANCEE, { "" }),
    TANK_SIGNATURE(RoleChessy.TANK, "Défi", 3, 6, null, { "Provocation réduit les coups de ${30 + 5 * it} %" }),
    TANK_ULTIME(RoleChessy.TANK, "", 1, 10, Action.ULTIME, { "" }),
    TANK_LEGENDE(RoleChessy.TANK, "Légende du rempart", SANS_FIN, 14, null, ::legende),

    EPEISTE_DEGATS(RoleChessy.EPEISTE, "Lame affûtée", 5, 0, null, { "+${2 * it} % de dégâts" }),
    EPEISTE_CRITIQUE(RoleChessy.EPEISTE, "Œil du duelliste", 5, 0, null, { "+${2 * it} % de critique" }),
    EPEISTE_AVANCEE(RoleChessy.EPEISTE, "", 1, 4, Action.AVANCEE, { "" }),
    EPEISTE_SIGNATURE(RoleChessy.EPEISTE, "Plaie profonde", 3, 6, null, { "Le saignement d’Entaille fait ${25 * it} % de dégâts en plus" }),
    EPEISTE_ULTIME(RoleChessy.EPEISTE, "", 1, 10, Action.ULTIME, { "" }),
    EPEISTE_LEGENDE(RoleChessy.EPEISTE, "Légende de l’épée", SANS_FIN, 14, null, ::legende),

    TIREUR_ESQUIVE(RoleChessy.TIREUR, "Pas léger", 5, 0, null, { "+$it % d’esquive" }),
    TIREUR_CRITIQUE(RoleChessy.TIREUR, "Tir précis", 5, 0, null, { "+${2 * it} % de critique" }),
    TIREUR_AVANCEE(RoleChessy.TIREUR, "", 1, 4, Action.AVANCEE, { "" }),
    TIREUR_SIGNATURE(RoleChessy.TIREUR, "Point faible", 3, 6, null, { "Une cible marquée subit ${20 + 5 * it} % de plus" }),
    TIREUR_ULTIME(RoleChessy.TIREUR, "", 1, 10, Action.ULTIME, { "" }),
    TIREUR_LEGENDE(RoleChessy.TIREUR, "Légende de l’arc", SANS_FIN, 14, null, ::legende),

    SOIGNEUR_SOIN(RoleChessy.SOIGNEUR, "Mains chaudes", 5, 0, null, { "+${3 * it} % de soin" }),
    SOIGNEUR_PV(RoleChessy.SOIGNEUR, "Robe épaisse", 5, 0, null, { "+${3 * it} % de PV" }),
    SOIGNEUR_AVANCEE(RoleChessy.SOIGNEUR, "", 1, 4, Action.AVANCEE, { "" }),
    SOIGNEUR_SIGNATURE(RoleChessy.SOIGNEUR, "Lumière vive", 3, 6, null, { "Lueur soigne ${6 * it} % de plus" }),
    SOIGNEUR_ULTIME(RoleChessy.SOIGNEUR, "", 1, 10, Action.ULTIME, { "" }),
    SOIGNEUR_LEGENDE(RoleChessy.SOIGNEUR, "Légende de la lumière", SANS_FIN, 14, null, ::legende);

    val nom get() = action?.let { competence(role, it)!!.nom } ?: titre
    val sansFin get() = rangs == SANS_FIN
    /** Ce que donne ce talent au rang voulu. */
    fun effet(rang: Int) = action?.let { competence(role, it)!!.effet } ?: decrire(rang)

    companion object {
        fun branche(role: RoleChessy) = entries.filter { it.role == role }
        fun pour(role: RoleChessy, a: Action) = entries.find { it.role == role && it.action == a }
    }
}

private const val SANS_FIN = Int.MAX_VALUE
private fun legende(rang: Int) = "+${rang / 2}${if (rang % 2 == 1) ",5" else ""} % de PV, de dégâts et de soin"

internal typealias Talents = Map<Talent, Int>
internal fun Talents.rang(t: Talent) = this[t] ?: 0
