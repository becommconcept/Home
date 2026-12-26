package maison.app

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import java.time.LocalDate
import maison.app.modules.ArriveesApp
import maison.app.modules.CoursesApp
import maison.app.modules.MessagesApp
import maison.app.modules.TachesApp
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Modules
import maison.socle.Noeud
import maison.socle.Role
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.nouvelId

/** Tout ce qu'un module reçoit. Il lit et écrit les données partagées sans savoir sur quel appareil il tourne. */
class Contexte(
    val noeud: Noeud,
    val docs: Map<Cle, Doc>,
    val role: Role,
    val moi: String?,
    val aujourdhui: LocalDate,
) {
    val profils = docs.deType("profil").sortedBy { it.texte("nom").lowercase() }
    fun nom(profil: String) = profils.find { it.id == profil }?.texte("nom") ?: "Maison"
}

/** Partie visible d'un module. Pour en ajouter un : créer son fichier dans `modules`, puis l'inscrire ci-dessous. */
interface ModuleApp {
    val module: Module
    @get:DrawableRes val icone: Int
    /** Résumé en une ou deux lignes pour l'accueil. */
    fun resume(x: Contexte): Pair<String, String>
    /** Ce qui attend la personne de ce téléphone et mérite un rappel régulier. */
    fun attente(x: Contexte): List<String> = emptyList()
    @Composable fun Ecran(x: Contexte)
}

val MODULES: List<ModuleApp> = listOf(MessagesApp, CoursesApp, ArriveesApp, TachesApp)
private val registre = Modules(MODULES.map { it.module })

fun modulesPour(role: Role, coupes: Set<String>): List<ModuleApp> {
    val gardes = registre.pour(role, coupes).map { it.id }
    return MODULES.filter { it.module.id in gardes }
}

fun Noeud.creerProfil(nom: String): String = ecrire("profil", nouvelId(), "nom" to nom.trim())
