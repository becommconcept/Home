package maison.app

import maison.socle.Onglet
import maison.app.modules.AlarmeApp
import maison.app.modules.AnniversairesApp
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import java.time.LocalDate
import maison.app.jeux.bombe.BombeApp
import maison.app.jeux.chessy.ChessyApp
import maison.app.jeux.territoires.TerritoiresApp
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
import maison.app.modules.MiroirApp
import maison.app.modules.MinuteursApp
import maison.app.modules.MusiqueApp
import maison.app.modules.NavalApp
import maison.app.modules.NotesApp
import maison.app.modules.PhotosApp
import maison.app.modules.PresenceApp
import maison.app.modules.RechargeApp
import maison.app.modules.RobotsApp
import maison.app.modules.SerrureApp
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

/** Partie visible d'un module. Pour en ajouter un : créer son fichier dans `modules`, puis l'inscrire ci-dessous dans `MODULES` et dans une rubrique. */
interface ModuleApp {
    val module: Module
    @get:DrawableRes val icone: Int
    /** Dessin en couleur, à afficher sans teinte, pour les modules qui en ont un : les jeux. */
    @get:DrawableRes val logo: Int? get() = null
    /** Nom sous une petite icône. */
    val nomCourt: String get() = module.nom.substringBefore(" ")
    /** Le module occupe tout l'écran, sans l'en-tête ni la barre d'onglets. */
    val pleinEcran: Boolean get() = false
    /** Le module défile lui-même : sur une page partagée, il reçoit une hauteur limitée. */
    fun hauteurFixe(x: Contexte): Boolean = false
    /** Module de la même rubrique posé à droite de celui-ci sur l'écran central. Un téléphone est trop étroit : il les montre l'un sous l'autre. */
    val aDroite: ModuleApp? get() = null
    /** Repères du module sur la vue 3D de l'écran central ; `ouvrir` mène à la place d'un module. */
    fun reperes(x: Contexte, ouvrir: (String) -> Unit): List<Repere> = emptyList()
    /** Vrai pour passer devant les autres tuiles de l'accueil. */
    fun prioritaire(x: Contexte): Boolean = false
    /** Titre de la page, ou de la page intérieure ouverte. */
    fun titre(x: Contexte, interieure: String?): String = module.nom
    /** Résumé en une ou deux lignes pour l'accueil. */
    fun resume(x: Contexte): Pair<String, String>
    /**
     * Vrai seulement s'il y a quelque chose à montrer maintenant. Sinon, pas de tuile sur l'accueil ; l'icône du module y reste, dans son cadre (`CADRES`).
     * Règle demandée pour tous les modules, d'où l'absence de réponse par défaut.
     */
    fun accueil(x: Contexte): Boolean
    /**
     * Ce que montre la tuile, élément par élément. Écartée d'un glissement, elle disparaît de l'accueil et ne revient que si un élément s'y ajoute.
     * Sans précision, tout changement de texte compte ; un module dont le texte change sans rien annoncer de neuf doit répondre lui-même.
     */
    fun nouveautes(x: Contexte): Set<String> = setOf(resume(x).toString())
    /** Faux quand la tuile annonce un danger : elle ne peut pas être écartée. */
    fun ecartable(x: Contexte): Boolean = true
    @Composable fun Ecran(x: Contexte)
}

val MODULES: List<ModuleApp> = listOf(AlarmeApp, MeteoApp, MessagesApp, AppelsApp, MenuApp, MinuteursApp, AgendaApp, AnniversairesApp, PresenceApp, ArriveesApp, ActivitesApp, CoursesApp, TachesApp, NotesApp, RobotsApp, TondeuseApp, SerrureApp, RechargeApp, VoitureApp, WifiApp, MusiqueApp, FilmsApp, MiroirApp, TableauApp, PhotosApp, NavalApp, TerritoiresApp, BombeApp, EchecsApp, ChessyApp)
/**
 * Sous-section d'un onglet : tous ses modules sont sur une même page.
 * `page` : identifiant d'une page propre à la rubrique, d'où chaque module s'ouvre seul. Aucun module ne doit porter ce nom.
 */
class Rubrique(val nom: String, val onglet: Onglet, vararg val modules: ModuleApp, val page: String? = null)

/** Dans l'ordre du sous-menu. Un module coupé disparaît de sa rubrique ; une rubrique vide n'est pas montrée. */
val RUBRIQUES = listOf(
    Rubrique("Appareils", Onglet.MAISON, RobotsApp, TondeuseApp, SerrureApp),
    Rubrique("Voiture", Onglet.MAISON, VoitureApp, RechargeApp),
    Rubrique("Météo", Onglet.MAISON, MeteoApp),
    Rubrique("Alarme, Wi-Fi", Onglet.MAISON, AlarmeApp, WifiApp),
    Rubrique("Échanges", Onglet.FAMILLE, MessagesApp, AppelsApp, NotesApp),
    Rubrique("Repas", Onglet.FAMILLE, MenuApp, CoursesApp, MinuteursApp),
    Rubrique("Présences", Onglet.FAMILLE, PresenceApp, ArriveesApp),
    Rubrique("Rendez-vous", Onglet.AGENDA, AgendaApp),
    Rubrique("Anniversaires", Onglet.AGENDA, AnniversairesApp),
    Rubrique("Tâches", Onglet.TACHES, TachesApp),
    Rubrique("Activités", Onglet.LOISIRS, ActivitesApp),
    Rubrique("Jeux", Onglet.LOISIRS, NavalApp, TerritoiresApp, BombeApp, EchecsApp, ChessyApp, page = PAGE_JEUX),
    Rubrique("Musique, films", Onglet.LOISIRS, MusiqueApp, FilmsApp),
    Rubrique("Images", Onglet.LOISIRS, MiroirApp, TableauApp, PhotosApp),
)

private val registre = Modules(MODULES.map { it.module })

fun modulesPour(role: Role, coupes: Set<String>): List<ModuleApp> {
    val gardes = registre.pour(role, coupes).map { it.id }
    return MODULES.filter { it.module.id in gardes }
}

fun Noeud.creerProfil(nom: String): String = ecrire("profil", nouvelId(), "nom" to nom.trim())
