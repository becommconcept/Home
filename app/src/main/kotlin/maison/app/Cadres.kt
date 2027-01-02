package maison.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import maison.app.jeux.bombe.BombeApp
import maison.app.jeux.chessy.ChessyApp
import maison.app.jeux.territoires.TerritoiresApp
import maison.app.modules.ActivitesApp
import maison.app.modules.AppelsApp
import maison.app.modules.CoursesApp
import maison.app.modules.EchecsApp
import maison.app.modules.FilmsApp
import maison.app.modules.MenuApp
import maison.app.modules.MinuteursApp
import maison.app.modules.MiroirApp
import maison.app.modules.MusiqueApp
import maison.app.modules.NavalApp
import maison.app.modules.NotesApp
import maison.app.modules.PhotosApp
import maison.app.modules.RechargeApp
import maison.app.modules.RobotsApp
import maison.app.modules.SerrureApp
import maison.app.modules.TableauApp
import maison.app.modules.TachesApp
import maison.app.modules.TondeuseApp
import maison.app.modules.VoitureApp
import maison.app.modules.WifiApp

/** Icônes d'accès de l'accueil réunies dans un cadre à fin liseré de couleur. */
class Cadre(val nom: String, val couleur: Color, vararg val modules: ModuleApp)

/**
 * Catégories et couleurs choisies par la famille. Toutes les icônes restent visibles, même quand une tuile du même module est affichée :
 * les tuiles sont des notifications, les icônes des accès.
 */
val CADRES = listOf(
    Cadre("Maison", Color(0xFF5B9DFF), RobotsApp, TondeuseApp, SerrureApp, WifiApp, MiroirApp),
    Cadre("Cuisine", Color(0xFFFF9F45), MenuApp, CoursesApp, MinuteursApp),
    Cadre("Voiture", Color(0xFF4CD08A), VoitureApp, RechargeApp),
    Cadre("Famille", Color(0xFFFFD54A), AppelsApp, ActivitesApp, TachesApp, NotesApp, TableauApp),
    Cadre("Loisirs", Color(0xFFFF7EB6), MusiqueApp, PhotosApp, FilmsApp),
    Cadre("Jeux", Color(0xFFA78BFA), EchecsApp, NavalApp, TerritoiresApp, BombeApp, ChessyApp),
)

/** Range les cadres dans l'ordre, plusieurs par rangée tant que leurs icônes tiennent. Un cadre sans module actif n'est pas montré. */
fun rangees(modules: List<ModuleApp>, parRang: Int): List<List<Pair<Cadre, List<ModuleApp>>>> =
    CADRES.map { it to it.modules.filter(modules::contains) }.filter { it.second.isNotEmpty() }.fold(emptyList()) { faites, cadre ->
        val derniere = faites.lastOrNull()
        if (derniere != null && derniere.sumOf { it.second.size } + cadre.second.size <= parRang) faites.dropLast(1) + listOf(derniere + cadre) else faites + listOf(listOf(cadre))
    }

/** Icônes par rangée, tous cadres confondus : les six cadres tiennent en trois rangées. */
private const val PAR_RANG = 8

@Composable
fun Cadres(modules: List<ModuleApp>, ouvrir: (String) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(12, 5))) {
    rangees(modules, PAR_RANG).forEach { rangee ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(d(14, 6))) {
            rangee.forEach { (cadre, siens) ->
                // Sur le fond clair du jour, le jaune et l'orange seraient illisibles : les dessins et le nom y sont assombris.
                val vive = if (LocalNuit.current) cadre.couleur else lerp(cadre.couleur, Color(0xFF122033), .55f)
                // Le nom est posé sur le liseré : il ne prend pas de ligne à lui.
                Box(Modifier.weight(siens.size.toFloat()).fillMaxHeight()) {
                    Column(Modifier.fillMaxWidth().fillMaxHeight().padding(top = d(16, 8)).border(d(3, 1), cadre.couleur, RoundedCornerShape(d(26, 14))).padding(d(6, 2), d(16, 8), d(6, 2), d(4, 1))) {
                        siens.chunked(PAR_RANG).forEach { rang ->
                            Row(Modifier.fillMaxWidth()) {
                                rang.forEach { m -> Acces(m, cadre.couleur, vive, Modifier.weight(1f)) { ouvrir(m.module.id) } }
                                if (siens.size > PAR_RANG) repeat(PAR_RANG - rang.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    Petit(cadre.nom, t(23, 11), vive, 800, Modifier.padding(start = d(22, 11)).background(c.fond).padding(horizontal = d(8, 4)).semantics { heading() })
                }
            }
        }
    }
}

@Composable
private fun Acces(m: ModuleApp, couleur: Color, vive: Color, modifier: Modifier, clic: () -> Unit) =
    Column(modifier.clip(RoundedCornerShape(d(20, 12))).clickable(role = Role.Button, onClick = clic).padding(vertical = d(6, 3)), Arrangement.spacedBy(d(4, 2)), Alignment.CenterHorizontally) {
        val logo = m.logo
        if (logo != null) Image(painterResource(logo), null, Modifier.size(d(62, 34)))
        else Box(Modifier.size(d(62, 34)).clip(CircleShape).background(couleur.copy(alpha = .18f)), Alignment.Center) { Icone(m.icone, d(34, 19), couleur = vive) }
        Petit(m.nomCourt, t(20, 9), c.encre, 600)
    }

/** Texte serré, qui ne grossit pas avec le réglage du téléphone : sept noms doivent tenir côte à côte. */
@Composable
private fun Petit(texte: String, taille: TextUnit, couleur: Color, graisse: Int, modifier: Modifier = Modifier) {
    val fixe = taille / LocalDensity.current.fontScale.coerceAtLeast(1f)
    Text(texte, modifier, couleur, fontSize = fixe, fontWeight = FontWeight(graisse), fontFamily = Manrope, letterSpacing = (-.02f).em, lineHeight = fixe * 1.3f, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
}
