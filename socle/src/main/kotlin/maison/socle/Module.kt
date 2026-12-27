package maison.socle

/** Rôle d'un appareil. Le même programme est installé partout ; seul le rôle change. */
enum class Role { CENTRAL, TELEPHONE }

enum class Onglet { MAISON, FAMILLE, AGENDA, TACHES, LOISIRS, JEUX }

/**
 * Une fonctionnalité. Un module déclare les types de données qu'il partage et les rôles où il existe ;
 * il ne connaît ni le réseau ni les autres modules.
 */
data class Module(
    val id: String,
    val nom: String,
    val onglet: Onglet,
    val types: Set<String>,
    val roles: Set<Role> = Role.entries.toSet(),
)

class Modules(val tous: List<Module>) {
    init {
        require(tous.map { it.id }.toSet().size == tous.size) { "Deux modules ont le même identifiant" }
        val types = tous.flatMap { it.types }
        require(types.toSet().size == types.size) { "Deux modules utilisent le même type de donnée" }
    }

    fun pour(role: Role, coupes: Set<String> = emptySet()) = tous.filter { role in it.roles && it.id !in coupes }
}
