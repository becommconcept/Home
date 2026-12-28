package maison.app

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import maison.app.modules.PhotosApp
import maison.app.modules.degres
import maison.app.modules.enMs
import maison.app.modules.TachesApp
import maison.regles.Alertes
import maison.regles.Conversation
import maison.regles.Meteos
import maison.regles.Reglages
import maison.regles.Saints
import maison.services.Actualites
import maison.services.ServiceActualites

enum class Scene { MAISON, PHOTOS, ACTUALITES }

/** Les actualités prennent la place de la maison cinq minutes sur dix ; les photos, s'il y en a, une fois sur deux celle de la maison. */
fun scene(minutes: Long, photos: Boolean, actualites: Boolean): Scene {
    val tour = minutes / 5
    val image = if (photos && (if (actualites) tour / 2 else tour) % 2 == 1L) Scene.PHOTOS else Scene.MAISON
    return if (actualites && tour % 2 == 1L) Scene.ACTUALITES else image
}

/** Écran central au repos. Un toucher n'importe où revient à l'accueil. */
@Composable
fun Veille(x: Contexte, debut: Long, taches: Boolean = true, sortir: () -> Unit) {
    val m = LocalMaintenant.current
    val r = Reglages.veille(x.docs)
    val photos = if (r.photos) PhotosApp.toutes(x) else emptyList()
    val service = ServiceActualites.etat(x.docs)
    val titres = Actualites.titres(service)
    val minutes = ((m.enMs() - debut) / 60_000).coerceAtLeast(0)
    val scene = scene(minutes, photos.isNotEmpty(), titres.isNotEmpty())
    Box(Modifier.fillMaxSize().background(Color(0xFF0B1322)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Réveiller l’écran", onClick = sortir)) {
        Crossfade(scene, animationSpec = tween(1500), label = "veille") { s ->
            when (s) {
                Scene.MAISON -> {
                    val nuit = LocalNuit.current
                    val t = LocalTemps.current
                    // Le ciel de l'image se prolonge jusqu'en haut de l'écran, et le sol jusqu'en bas.
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.45f to Decor.hautDuCiel(t, nuit), .75f to if (nuit) Color(0xFF0B1322) else Color(0xFFDDE7EF)))) {
                        Box(Modifier.align(BiasAlignment(0f, .72f)).fillMaxWidth().aspectRatio(1080f / 840f)) {
                            Image(painterResource(Decor.paysage(t, nuit, true)), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            MaisonFixe(t, nuit, 118f, Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Decor.hautDuCiel(t, nuit), .28f to Color.Transparent)))
                        }
                        Box(Modifier.fillMaxSize().temps(LocalTemps.current, nuit))
                    }
                }
                Scene.PHOTOS -> Photos(x, photos.map { it.texte("photo") })
                Scene.ACTUALITES -> Titres(titres, Actualites.SOURCES.find { it.id == service?.texte("source") }?.nom.orEmpty())
            }
        }
        // L'heure bouge un peu chaque minute : une image fixe marquerait l'écran à la longue.
        val dx = listOf(0, 10, 20, 10)[(m.minute % 4)]; val dy = listOf(0, 8, 0, 14)[(m.minute % 4)]
        Infos(x, taches, Modifier.offset(d(dx, 0), d(dy, 0)))
        // La nuit, l'écran éclaire moins la pièce.
        if (m.hour >= 23 || m.hour < 6) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)))
    }
}

@Composable
private fun Infos(x: Contexte, taches: Boolean, modifier: Modifier) {
    val m = LocalMaintenant.current
    val e = Meteos.etat(x.docs, x.maintenant)
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xB3060C1C), Color(0x66060C1C), Color.Transparent))).systemBarsPadding().padding(d(56, 20)).padding(bottom = d(70, 30)).then(modifier)) {
        Texte(DateTimeFormatter.ofPattern("HH:mm").format(m), t(210, 90), graisse = 700, couleur = Color.White)
        Texte(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH).format(m).replaceFirstChar { it.uppercase() }, t(46, 20), graisse = 600, couleur = Color.White)
        Texte(Saints.du(x.aujourdhui), t(34, 16), graisse = 500, couleur = Color(0xFFD5DEEA))
        if (e != null) Row(Modifier.padding(top = d(14, 6)), Arrangement.spacedBy(d(16, 8)), Alignment.CenterVertically) {
            IconeTemps(e.ciel, d(72, 32), LocalNuit.current); Texte("${degres(e.temperature)}, ${e.ciel.nom.lowercase()}", t(42, 18), graisse = 600, couleur = Color.White)
        }
        val depuis = Conversation.messages(x.docs, null).lastOrNull()?.takeIf { it.texte("auteur").isNotEmpty() && x.maintenant - it.nombre("quand") < 60 * 60_000L }
        val lignes = Alertes.actives(x.docs).map { it.texte("texte") } + (if (taches) TachesApp.annoncees(x).map { "À faire : ${it.tache.texte("nom")}" } else emptyList()) + listOfNotNull(depuis?.let { "Nouveau message de ${x.nom(it.texte("auteur"))}" })
        lignes.take(3).forEach { Texte(it, t(34, 16), Modifier.padding(top = d(16, 8)), 700, Color(0xFFFFDDB5)) }
    }
}

@Composable
private fun Photos(x: Contexte, ids: List<String>) {
    var i by remember { mutableIntStateOf(0) }
    LaunchedEffect(ids.size) { while (ids.size > 1) { delay(20_000); i++ } }
    Crossfade(ids[i % ids.size], animationSpec = tween(1500), label = "photo") { id ->
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            val photo = image(x.noeud, id, 1600) ?: return@Box
            // Une photo couchée garde toute son image, posée sur elle-même agrandie et assombrie.
            Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (photo.width > photo.height) {
                Box(Modifier.fillMaxSize().background(Color(0xCC060C1C)))
                Image(photo, null, Modifier.fillMaxWidth().aspectRatio(photo.width / photo.height.toFloat()), contentScale = ContentScale.Fit)
            }
        }
    }
}

private const val PAR_PAGE = 3

@Composable
private fun Titres(titres: List<Actualites.Titre>, source: String) {
    val pages = titres.chunked(PAR_PAGE)
    var i by remember { mutableIntStateOf(0) }
    LaunchedEffect(pages.size) { while (pages.size > 1) { delay(25_000); i++ } }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF12224A), Color(0xFF0B1322)))).systemBarsPadding().padding(d(56, 20)).padding(top = d(560, 250)), Arrangement.spacedBy(d(30, 14))) {
        Row(horizontalArrangement = Arrangement.spacedBy(d(16, 8)), verticalAlignment = Alignment.CenterVertically) {
            Texte("Actualités", t(40, 19), graisse = 800, couleur = Color.White)
            Texte(source, t(32, 15), graisse = 600, couleur = Color(0xFF9CC3F2))
        }
        Crossfade(i % pages.size, animationSpec = tween(1000), label = "titres") { p ->
            Column(verticalArrangement = Arrangement.spacedBy(d(38, 16))) {
                pages.getOrElse(p) { pages[0] }.forEach { t ->
                    Row(horizontalArrangement = Arrangement.spacedBy(d(24, 12))) {
                        Box(Modifier.padding(top = d(10, 5)).width(d(8, 4)).height(d(84, 40)).clip(CircleShape).background(Color(0xFF4FA3E8)))
                        Column {
                            if (t.quand > 0) Texte(DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(t.quand).atZone(ZoneId.systemDefault())), t(28, 13), graisse = 600, couleur = Color(0xFF9CC3F2))
                            Texte(t.titre, t(42, 19), graisse = 700, couleur = Color.White, lignes = 3)
                            if (t.texte.isNotBlank()) Texte(t.texte, t(30, 14), graisse = 500, couleur = Color(0xFFB4C2D3), lignes = 2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReglagesVeille(x: Contexte) = Section("Écran de veille") {
    val r = Reglages.veille(x.docs)
    val espace = Arrangement.spacedBy(d(12, 8))
    Note("Quand personne ne touche l’écran, il montre la maison, l’heure et la météo. Un toucher le réveille.")
    Row(horizontalArrangement = espace) {
        listOf(0 to "Jamais", 2 to "2 min", 5 to "5 min", 15 to "15 min").forEach { (n, nom) -> Bouton(nom, Modifier.weight(1f), fort = r.minutes == n) { Reglages.veille(x.noeud, r.copy(minutes = n)) } }
    }
    Coche(r.photos, { Reglages.veille(x.noeud, r.copy(photos = it)) }, Modifier.fillMaxWidth()) { Corps("Montrer les photos"); Note("À choisir dans Loisirs, Photos de la veille") }
    Corps("Fil d’actualités, 5 minutes sur 10")
    Row(horizontalArrangement = espace) {
        (listOf("" to "Aucun") + Actualites.SOURCES.map { it.id to it.nom }).forEach { (id, nom) -> Bouton(nom, Modifier.weight(1f), fort = r.actualites == id) { Reglages.veille(x.noeud, r.copy(actualites = id)) } }
    }
}
