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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import maison.app.jeux.bombe.BombeApp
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
    Cadre("Maison", Color(0xFF5B9DFF), RobotsApp, TondeuseApp, WifiApp, MiroirApp),
    Cadre("Cuisine", Color(0xFFFF9F45), MenuApp, CoursesApp, MinuteursApp),
    Cadre("Voiture", Color(0xFF4CD08A), VoitureApp, RechargeApp),
    Cadre("Famille", Color(0xFFFFD54A), AppelsApp, ActivitesApp, TachesApp, NotesApp, TableauApp),
    Cadre("Loisirs", Color(0xFFFF7EB6), MusiqueApp, PhotosApp, FilmsApp),
    Cadre("Jeux", Color(0xFFA78BFA), EchecsApp, NavalApp, TerritoiresApp, BombeApp),
)

/** Range les cadres dans l'ordre, plusieurs par rangée tant que leurs icônes tiennent. Un cadre sans module actif n'est pas montré. */
fun rangees(modules: List<ModuleApp>, parRang: Int): List<List<Pair<Cadre, List<ModuleApp>>>> =
    CADRES.map { it to it.modules.filter(modules::contains) }.filter { it.second.isNotEmpty() }.fold(emptyList()) { faites, cadre ->
        val derniere = faites.lastOrNull()
        if (derniere != null && derniere.sumOf { it.second.size } + cadre.second.size <= parRang) faites.dropLast(1) + listOf(derniere + cadre) else faites + listOf(listOf(cadre))
    }

@Composable
fun Cadres(modules: List<ModuleApp>, ouvrir: (String) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 10))) {
    val parRang = if (grand) 7 else 5
    rangees(modules, parRang).forEach { rangee ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(d(20, 10))) {
            rangee.forEach { (cadre, siens) ->
                // Sur le fond clair du jour, le jaune et l'orange seraient illisibles : les dessins et le nom y sont assombris.
                val vive = if (LocalNuit.current) cadre.couleur else lerp(cadre.couleur, Color(0xFF122033), .55f)
                val forme = RoundedCornerShape(d(32, 18))
                Column(Modifier.weight(siens.size.toFloat()).fillMaxHeight().clip(forme).background(c.carteBas.copy(alpha = .55f)).border(d(3, 1), cadre.couleur, forme).padding(d(12, 5), d(16, 8))) {
                    Texte(cadre.nom, t(26, 13), Modifier.padding(start = d(12, 7), bottom = d(8, 3)).semantics { heading() }, 800, vive, 1)
                    siens.chunked(parRang).forEach { rang ->
                        Row(Modifier.fillMaxWidth()) {
                            rang.forEach { m -> Acces(m, cadre.couleur, vive, Modifier.weight(1f)) { ouvrir(m.module.id) } }
                            if (siens.size > parRang) repeat(parRang - rang.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Acces(m: ModuleApp, couleur: Color, vive: Color, modifier: Modifier, clic: () -> Unit) =
    Column(modifier.clip(RoundedCornerShape(d(24, 14))).clickable(role = Role.Button, onClick = clic).padding(vertical = d(8, 5)), Arrangement.spacedBy(d(8, 4)), Alignment.CenterHorizontally) {
        val logo = m.logo
        if (logo != null) Image(painterResource(logo), null, Modifier.size(d(76, 44)))
        else Box(Modifier.size(d(76, 44)).clip(CircleShape).background(couleur.copy(alpha = .18f)), Alignment.Center) { Icone(m.icone, d(36, 21), couleur = vive) }
        Texte(m.nomCourt, t(22, 11), graisse = 600, lignes = 1)
    }
