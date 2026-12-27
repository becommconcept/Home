package maison.app

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La vraie maison, photographiée tous les dix degrés dans son modèle 3D : une image par vue et par décor
 * dans `assets/maison`. La vue 0, celle du repos, est plus fine que les autres.
 */
object VuesMaison {
    const val NOMBRE = 36
    /** Un doigt qui traverse l'écran fait faire un tour complet. */
    const val PAR_LARGEUR = NOMBRE.toFloat()

    // Une vue décodée pèse 3 à 7 Mo : on ne garde que les dernières.
    private val cache = object : LruCache<String, ImageBitmap>(48 shl 20) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** Vue montrée pour une position du doigt, qui peut avoir fait plusieurs tours dans les deux sens. */
    fun vue(position: Float): Int = position.roundToInt().mod(NOMBRE)

    /** Position de repos la plus proche, pour revenir par le plus court chemin. */
    fun repos(position: Float): Float = (position / NOMBRE).roundToInt() * NOMBRE.toFloat()

    fun fichier(ambiance: String, vue: Int): String = "maison/${ambiance}_${vue.toString().padStart(2, '0')}.webp"

    fun lire(assets: AssetManager, ambiance: String, vue: Int): ImageBitmap? {
        val nom = fichier(ambiance, vue)
        cache.get(nom)?.let { return it }
        val image = try { assets.open(nom).use(BitmapFactory::decodeStream) } catch (e: IOException) { null } ?: return null
        return image.asImageBitmap().also { cache.put(nom, it) }
    }
}

/** Les vues font 1080 × 760 dans la maquette ; `haut` est leur distance au bord supérieur, dans la même mesure. */
private fun DrawScope.maison(image: ImageBitmap, haut: Float) {
    val k = size.width / 1080f
    drawImage(image, dstOffset = IntOffset(0, (haut * k).roundToInt()), dstSize = IntSize(size.width.roundToInt(), (760 * k).roundToInt()), filterQuality = FilterQuality.Medium)
}

@Composable
fun MaisonFixe(t: Temps, nuit: Boolean, haut: Float, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val ambiance = Decor.ambiance(t, nuit)
    val image = remember(ambiance) { VuesMaison.lire(assets, ambiance, 0) } ?: return
    Canvas(modifier.clipToBounds()) { maison(image, haut) }
}

/** Le doigt fait tourner la maison sur 360 degrés. Elle garde son élan, puis reprend sa place après une minute. */
@Composable
fun MaisonQuiTourne(t: Temps, nuit: Boolean, haut: Float, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val ambiance = Decor.ambiance(t, nuit)
    val portee = rememberCoroutineScope()
    val position = remember { Animatable(0f) }
    val vue by remember { derivedStateOf { VuesMaison.vue(position.value) } }
    var largeur by remember { mutableIntStateOf(1) }
    var image by remember(ambiance) { mutableStateOf(VuesMaison.lire(assets, ambiance, VuesMaison.vue(position.value))) }

    LaunchedEffect(ambiance) {
        // Si le doigt va plus vite que la lecture, on saute à la vue la plus récente.
        snapshotFlow { vue }.conflate().collect { v -> withContext(Dispatchers.IO) { VuesMaison.lire(assets, ambiance, v) }?.let { image = it } }
    }
    LaunchedEffect(vue) {
        if (vue == 0) return@LaunchedEffect
        delay(60_000)
        // Dans la portée de l'écran : cet effet s'arrête à chaque changement de vue.
        portee.launch { position.animateTo(VuesMaison.repos(position.value), tween(1200)) }
    }

    fun tourner(vues: Int) = portee.launch { position.animateTo(position.value.roundToInt() + vues.toFloat(), tween(400)) }
    val geste = rememberDraggableState { dx -> portee.launch { position.snapTo(position.value - dx / largeur * VuesMaison.PAR_LARGEUR) } }
    Canvas(
        modifier.clipToBounds().onSizeChanged { largeur = it.width.coerceAtLeast(1) }
            .draggable(
                geste, Orientation.Horizontal,
                onDragStopped = { vitesse -> portee.launch { position.animateDecay(-vitesse / largeur * VuesMaison.PAR_LARGEUR, exponentialDecay(frictionMultiplier = 1.6f)) } },
            )
            .semantics {
                contentDescription = "Vue de la maison"
                customActions = listOf(
                    CustomAccessibilityAction("Tourner vers la gauche") { tourner(9); true },
                    CustomAccessibilityAction("Tourner vers la droite") { tourner(-9); true },
                )
            },
    ) { image?.let { maison(it, haut) } }
}
