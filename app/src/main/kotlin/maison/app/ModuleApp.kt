package maison.app

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import java.time.LocalDate
import maison.app.modules.ActivitesApp
import maison.app.modules.AgendaApp
import maison.app.modules.AppelsApp
import maison.app.modules.ArriveesApp
import maison.app.modules.CoursesApp
import maison.app.modules.EchecsApp
import maison.app.modules.FilmsApp
import maison.app.modules.MenuApp
import maison.app.modules.MessagesApp
import maison.app.modules.MeteoApp
import maison.app.modules.MinuteursApp
import maison.app.modules.MusiqueApp
import maison.app.modules.NavalApp
import maison.app.modules.NotesApp
import maison.app.modules.PhotosApp
import maison.app.modules.PresenceApp
import maison.app.modules.RechargeApp
import maison.app.modules.RobotsApp
import maison.app.modules.TableauApp
import maison.app.modules.TachesApp
import maison.app.modules.TondeuseApp
import maison.app.modules.VoitureApp
import maison.app.modules.WifiApp
import maison.regles.Profils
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
    val maintenant: Long = System.currentTimeMillis(),
) {
    val profils = docs.deType("profil").sortedBy { it.texte("nom").lowercase() }
    fun profil(id: String) = profils.find { it.id == id }
    val configure get() = Profils.peutConfigurer(docs, moi)
    fun nom(profil: String) = profils.find { it.id == profil }?.texte("nom") ?: "Maison"
}

/**
 * Page intérieure d'un module, comme une conversation : le retour ramène à la page du module.
 * `retour` et `relie` servent aux modules en plein écran, qui dessinent eux-mêmes leur en-tête.
 */
class Interieure(val id: String? = null, val retour: () -> Unit = {}, val relie: Boolean = true, val ouvrir: (String) -> Unit = {})
val LocalInterieure = compositionLocalOf { Interieure() }

/** Partie visible d'un module. Pour en ajouter un : créer son fichier dans `modules`, puis l'inscrire ci-dessous. */
interface ModuleApp {
    val module: Module
    @get:DrawableRes val icone: Int
    /** Nom sous une petite icône. */
    val nomCourt: String get() = module.nom.substringBefore(" ")
    /** Le module occupe tout l'écran, sans l'en-tête ni la barre d'onglets. */
    val pleinEcran: Boolean get() = false
    /** Titre de la page, ou de la page intérieure ouverte. */
    fun titre(x: Contexte, interieure: String?): String = module.nom
    /** Résumé en une ou deux lignes pour l'accueil. */
    fun resume(x: Contexte): Pair<String, String>
    /**
     * Vrai seulement s'il y a quelque chose à montrer maintenant. Sinon, pas de tuile sur l'accueil : une petite icône sous les tuiles.
     * Règle demandée pour tous les modules, d'où l'absence de réponse par défaut.
     */
    fun accueil(x: Contexte): Boolean
    /** Ce qui attend la personne de ce téléphone et mérite un rappel régulier. */
    fun attente(x: Contexte): List<String> = emptyList()
    @Composable fun Ecran(x: Contexte)
}

val MODULES: List<ModuleApp> = listOf(MeteoApp, MessagesApp, AppelsApp, MenuApp, MinuteursApp, AgendaApp, PresenceApp, ArriveesApp, ActivitesApp, CoursesApp, TachesApp, NotesApp, RobotsApp, TondeuseApp, RechargeApp, VoitureApp, WifiApp, MusiqueApp, FilmsApp, TableauApp, PhotosApp, NavalApp, EchecsApp)
private val registre = Modules(MODULES.map { it.module })

fun modulesPour(role: Role, coupes: Set<String>): List<ModuleApp> {
    val gardes = registre.pour(role, coupes).map { it.id }
    return MODULES.filter { it.module.id in gardes }
}

fun Noeud.creerProfil(nom: String): String = ecrire("profil", nouvelId(), "nom" to nom.trim())
