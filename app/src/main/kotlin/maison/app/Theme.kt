package maison.app

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import maison.regles.Lieu
import maison.regles.Soleil

data class Couleurs(
    val fond: Color, val carte: Color, val carteBas: Color, val encre: Color, val discret: Color,
    val fort: Color, val surFort: Color, val doux: Color, val info: Color, val trait: Color,
)

private val JOUR = Couleurs(
    Color(0xFFDDE7EF), Color.White, Color(0xFFF3F8FC), Color(0xFF122033), Color(0xFF405365),
    Color(0xFF122033), Color.White, Color(0xFFCFE0EE), Color(0xFF1D5FA8), Color(0xFFB7C6D4),
)
private val NUIT = Couleurs(
    Color(0xFF0B1322), Color(0xFF2B3B58), Color(0xFF1F2C44), Color(0xFFF1F5FA), Color(0xFFB4C2D3),
    Color(0xFFF1F5FA), Color(0xFF122033), Color(0xFF2A3E5E), Color(0xFF9CC3F2), Color(0xFF3A4A66),
)

@OptIn(ExperimentalTextApi::class)
val Manrope = FontFamily(
    listOf(500, 600, 700, 800).map {
        Font(R.font.manrope, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    },
)

val LocalCouleurs = compositionLocalOf { JOUR }
val LocalNuit = compositionLocalOf { false }
val LocalMaintenant = compositionLocalOf<LocalDateTime> { LocalDateTime.now() }
private val LocalGrand = compositionLocalOf { false }
private val LocalUnite = compositionLocalOf { 1f }

val c @Composable get() = LocalCouleurs.current
val grand @Composable get() = LocalGrand.current

/** Mesures de la maquette : la première pour l'écran central (1080 de large), la seconde pour le téléphone (390). */
@Composable fun d(central: Int, tel: Int): Dp = ((if (grand) central else tel) * LocalUnite.current).dp
@Composable fun t(central: Int, tel: Int): TextUnit = ((if (grand) central else tel) * LocalUnite.current).sp

/** Centre de la France, tant que la commune n'est pas choisie : quelques minutes d'écart au plus. */
private const val LATITUDE = 46.6
private const val LONGITUDE = 2.4

@Composable
fun Theme(central: Boolean, forcerNuit: Boolean? = null, heure: LocalDateTime? = null, lieu: Lieu? = null, contenu: @Composable () -> Unit) {
    var maintenant by remember { mutableStateOf(heure ?: LocalDateTime.now()) }
    if (heure == null) LaunchedEffect(Unit) {
        while (true) { delay(60_000L - System.currentTimeMillis() % 60_000); maintenant = LocalDateTime.now() }
    }
    val nuit = forcerNuit ?: remember(maintenant, lieu) { Soleil.estCouche(Instant.now(), lieu?.latitude ?: LATITUDE, lieu?.longitude ?: LONGITUDE) }
    val couleurs = if (nuit) NUIT else JOUR
    val schema = if (nuit) darkColorScheme(primary = couleurs.info, surface = couleurs.carteBas, onSurface = couleurs.encre, surfaceContainerHigh = couleurs.fond, surfaceContainerHighest = couleurs.carteBas)
    else lightColorScheme(primary = couleurs.info, surface = couleurs.carte, onSurface = couleurs.encre, surfaceContainerHigh = couleurs.fond, surfaceContainerHighest = couleurs.carte)
    MaterialTheme(schema) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val unite = if (central) minOf(maxWidth.value / 1080f, maxHeight.value / 1700f) else (maxWidth.value / 390f).coerceIn(.9f, 1.25f)
            CompositionLocalProvider(
                LocalCouleurs provides couleurs, LocalNuit provides nuit, LocalMaintenant provides maintenant,
                LocalGrand provides central, LocalUnite provides unite,
            ) { contenu() }
        }
    }
}
