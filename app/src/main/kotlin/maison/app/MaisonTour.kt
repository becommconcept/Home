package maison.app

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.dp
import java.io.IOException
import maison.socle.Cle
import maison.socle.Doc
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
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

    // Le modèle est rendu sans perspective, vu de 28,6 degrés au-dessus du sol : un point du jardin se place par calcul.
    private const val CENTRE_X = 539.5f
    private const val CENTRE_Y = 372.9f
    private const val PENTE = .4786f
    private const val MONTEE = .878f

    /** Où tombe, sur une vue, un point donné depuis le centre du terrain. Tout est dans la mesure des images, 1080 × 760. */
    fun placer(lieu: Lieu, vue: Int): Offset {
        val angle = Math.toRadians(vue * 360.0 / NOMBRE)
        val (co, si) = cos(angle).toFloat() to sin(angle).toFloat()
        return Offset(CENTRE_X + lieu.x * co - lieu.y * si, CENTRE_Y + (lieu.x * si + lieu.y * co) * PENTE - lieu.haut * MONTEE)
    }

    fun fichier(ambiance: String, vue: Int): String = "maison/${ambiance}_${vue.toString().padStart(2, '0')}.webp"

    fun lire(assets: AssetManager, ambiance: String, vue: Int): ImageBitmap? {
        val nom = fichier(ambiance, vue)
        cache.get(nom)?.let { return it }
        val image = try { assets.open(nom).use(BitmapFactory::decodeStream) } catch (e: IOException) { null } ?: return null
        return image.asImageBitmap().also { cache.put(nom, it) }
    }
}

/** Les vues font 1080 × 760 dans la maquette ; `haut` est leur distance au bord supérieur, dans la même mesure. */
private fun DrawScope.maison(image: ImageBitmap, cadrage: Cadrage) {
    val (coin, k) = cadrage.ecran(Offset.Zero) to cadrage.k
    drawImage(image, dstOffset = IntOffset(coin.x.roundToInt(), coin.y.roundToInt()), dstSize = IntSize((1080 * k).roundToInt(), (760 * k).roundToInt()), filterQuality = FilterQuality.Medium)
}

/** Ce que deux doigts ont choisi de voir : `echelle` 1 montre toute la maison, `coin` est le décalage de l'image, en pixels. */
internal data class Zoom(val echelle: Float = 1f, val coin: Offset = Offset.Zero) {
    /** Le point entre les deux doigts reste sous eux. L'image couvre toujours tout le cadre. */
    fun pincer(facteur: Float, centre: Offset, glisse: Offset, cadre: Size): Zoom {
        val e = (echelle * facteur).coerceIn(1f, MAX)
        val c = centre + glisse - (centre - coin) * (e / echelle)
        return Zoom(e, Offset(c.x.coerceIn(cadre.width * (1 - e), 0f), c.y.coerceIn(cadre.height * (1 - e), 0f)))
    }
    /** Étape du retour à la vue entière : 0 pour ce zoom, 1 pour toute la maison. */
    fun reduire(part: Float) = Zoom(echelle + (1 - echelle) * part, coin * (1 - part))

    companion object { /** Au-delà, les images de la maison deviennent floues. */ const val MAX = 3f }
}

/** Passe de la mesure des images, 1080 de large, aux pixels de l'écran. */
internal class Cadrage(largeur: Float, private val haut: Float, private val zoom: Zoom = Zoom()) {
    val k = largeur / 1080f * zoom.echelle
    fun ecran(o: Offset) = Offset(o.x * k, (o.y + haut) * k) + zoom.coin
}

@Composable
fun MaisonFixe(t: Temps, nuit: Boolean, haut: Float, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val ambiance = Decor.ambiance(t, nuit)
    val image = remember(ambiance) { VuesMaison.lire(assets, ambiance, 0) } ?: return
    Canvas(modifier.clipToBounds()) { maison(image, Cadrage(size.width, haut)) }
}

/** Point du modèle 3D, relevé sur plusieurs vues. */
data class Lieu(val x: Float, val y: Float, val haut: Float) {
    companion object {
        /** Base de la tondeuse, au bout de la haie. */
        val TONDEUSE = Lieu(-95.8f, 91.1f, -31.2f)
        /** Borne de recharge, à gauche de la porte du garage. */
        val BORNE = Lieu(21.5f, 25.9f, -26.6f)
        /** Porte de la véranda, côté terrasse. */
        val VERANDA = Lieu(132f, -277f, 45f)
        private val FAITE = Lieu(174f, 26f, 128f) to Lieu(-105f, -271f, 128f)

        /** Le haut du toit se voit de tous les côtés : `nombre` places y sont réparties. */
        fun toit(rang: Int, nombre: Int): Lieu {
            val (a, b) = FAITE; val f = (rang + .5f) / nombre
            return Lieu(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.haut)
        }
    }
}

/**
 * Un appareil montré sur la vue de la maison. Avec `trait`, son icône est posée à côté et reliée à l'endroit exact.
 * Toucher l'icône ouvre `fiche` ; `alerte` la signale en rouge.
 */
class Repere(val id: String, val nom: String, @DrawableRes val icone: Int, val lieu: Lieu, val trait: Boolean, val actif: Boolean, val alerte: Boolean, val fiche: @Composable () -> Unit)

/** Place de chaque icône sur une vue. Celles qui ont un trait s'écartent des autres et du haut de l'écran. */
internal fun disposer(reperes: List<Repere>, vue: Int, ecart: Float = 74f, plafond: Float = 160f): Map<String, Offset> {
    val places = LinkedHashMap<String, Offset>()
    reperes.filter { !it.trait }.forEach { places[it.id] = VuesMaison.placer(it.lieu, vue) }
    val lieux = reperes.map { VuesMaison.placer(it.lieu, vue) }
    reperes.filter { it.trait }.forEach { r ->
        val p = VuesMaison.placer(r.lieu, vue)
        val essais = TRAITS.flatMap { l -> SENS.map { p + it * l } }
        places[r.id] = essais.firstOrNull { e -> e.x in 50f..1030f && e.y in plafond..660f && (places.values + lieux).all { (it - e).getDistance() > ecart } } ?: essais.first()
    }
    return places
}
private val TRAITS = listOf(100f, 140f, 180f)
private val SENS = listOf(Offset(0f, -1f), Offset(-.7f, -.7f), Offset(.7f, -.7f), Offset(-1f, 0f), Offset(1f, 0f), Offset(-.7f, .7f), Offset(.7f, .7f))

/**
 * Un doigt fait tourner la maison sur 360 degrés, deux doigts l'agrandissent et la déplacent. Elle garde son élan, puis reprend sa place après une minute.
 * On y voit les appareils ou le nom des pièces. Avec `choix`, l'écran montre lui-même la fiche de l'appareil touché.
 */
@Composable
fun MaisonQuiTourne(t: Temps, nuit: Boolean, haut: Float, modifier: Modifier, reperes: List<Repere> = emptyList(), docs: Map<Cle, Doc> = emptyMap(), choix: MutableState<String?>? = null) {
    val assets = LocalContext.current.assets
    val ambiance = Decor.ambiance(t, nuit)
    val portee = rememberCoroutineScope()
    val position = remember { Animatable(0f) }
    val vue by remember { derivedStateOf { VuesMaison.vue(position.value) } }
    var taille by remember { mutableStateOf(IntSize(1, 1)) }
    val largeur = taille.width
    var zoom by remember { mutableStateOf(Zoom()) }
    val cadrage = Cadrage(largeur.toFloat(), haut, zoom)
    var image by remember(ambiance) { mutableStateOf(VuesMaison.lire(assets, ambiance, VuesMaison.vue(position.value))) }

    var ouvert by choix ?: remember { mutableStateOf<String?>(null) }
    var pieces by rememberSaveable { mutableStateOf(false) }
    val presents = if (pieces) emptyList() else reperes

    LaunchedEffect(ambiance) {
        // Si le doigt va plus vite que la lecture, on saute à la vue la plus récente.
        snapshotFlow { vue }.conflate().collect { v -> withContext(Dispatchers.IO) { VuesMaison.lire(assets, ambiance, v) }?.let { image = it } }
    }
    LaunchedEffect(vue, zoom) {
        if (vue == 0 && zoom.echelle == 1f) return@LaunchedEffect
        delay(60_000)
        // Dans la portée de l'écran : cet effet s'arrête à chaque changement de vue ou de zoom.
        portee.launch { position.animateTo(VuesMaison.repos(position.value), tween(1200)) }
        val depart = zoom
        portee.launch { animate(0f, 1f, animationSpec = tween(1200)) { part, _ -> zoom = depart.reduire(part) } }
    }

    LaunchedEffect(ouvert) { if (ouvert != null) { delay(60_000); ouvert = null } }

    fun tourner(vues: Int) = portee.launch { position.animateTo(position.value.roundToInt() + vues.toFloat(), tween(400)) }
    val geste = rememberDraggableState { dx -> portee.launch { position.snapTo(position.value - dx / largeur * VuesMaison.PAR_LARGEUR) } }
    fun zoomer(facteur: Float) { zoom = zoom.pincer(facteur, taille.center.toOffset(), Offset.Zero, taille.toSize()) }
    Box(modifier.clipToBounds().deuxDoigts { facteur, centre, glisse -> zoom = zoom.pincer(facteur, centre, glisse, taille.toSize()) }) {
        Canvas(
            Modifier.fillMaxSize().onSizeChanged { taille = IntSize(it.width.coerceAtLeast(1), it.height.coerceAtLeast(1)) }
                .pointerInput(Unit) { detectTapGestures { ouvert = null } }
                .draggable(
                    geste, Orientation.Horizontal,
                    onDragStopped = { vitesse -> portee.launch { position.animateDecay(-vitesse / largeur * VuesMaison.PAR_LARGEUR, exponentialDecay(frictionMultiplier = 1.6f)) } },
                )
                .semantics {
                    contentDescription = "Vue de la maison"
                    customActions = listOf(
                        CustomAccessibilityAction("Tourner vers la gauche") { tourner(9); true },
                        CustomAccessibilityAction("Tourner vers la droite") { tourner(-9); true },
                        CustomAccessibilityAction("Agrandir") { zoomer(1.5f); true },
                        CustomAccessibilityAction("Réduire") { zoomer(1 / 1.5f); true },
                    )
                },
        ) { image?.let { maison(it, cadrage) } }
        Box(Modifier.matchParentSize().temps(t, nuit))
        // Agrandie, la maison passe sous l'heure et la date : un voile les garde lisibles.
        if (haut > 0 && zoom.echelle > 1f) {
            val voile = (if (nuit) Color(0xFF0B1322) else Color.White).copy(alpha = .8f * (zoom.echelle - 1).coerceAtMost(1f))
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to voile, .18f to voile, .34f to voile.copy(alpha = 0f))))
        }
        val places = if (grand) disposer(presents, vue) else disposer(presents, vue, 96f, 45f)
        Canvas(Modifier.matchParentSize()) {
            val k = size.width / 1080f
            presents.filter { it.trait }.forEach { r ->
                val (bout, icone) = cadrage.ecran(VuesMaison.placer(r.lieu, vue)) to cadrage.ecran(places.getValue(r.id))
                drawLine(Color(0x99122033), icone, bout, 8 * k, StrokeCap.Round); drawLine(Color.White, icone, bout, 4 * k, StrokeCap.Round)
                drawCircle(Color.White, 11 * k, bout); drawCircle(r.fond, 7 * k, bout)
            }
        }
        presents.forEach { r ->
            Box(Modifier.poser({ cadrage.ecran(places.getValue(r.id)) })) { Point(r) { ouvert = r.id.takeIf { it != ouvert } } }
        }
        if (choix == null) presents.find { it.id == ouvert }?.let { r ->
            Box(Modifier.poser({ cadrage.ecran(places.getValue(r.id)) }, ECART).widthIn(max = d(520, 290))) { Carte { r.fiche() } }
        }
        if (pieces) Noms(docs, vue, haut, largeur, cadrage)
        Bouton(if (pieces) "Appareils" else "Pièces", Modifier.align(Alignment.BottomEnd).padding(d(20, 10))) { pieces = !pieces; ouvert = null }
    }
}

/** Nom de chaque pièce dont on voit la façade, relié à sa fenêtre. */
@Composable
private fun BoxScope.Noms(docs: Map<Cle, Doc>, vue: Int, haut: Float, largeur: Int, cadrage: Cadrage) {
    val k = largeur / 1080f
    val style = TextStyle(c.encre, t(25, 12), FontWeight(700), fontFamily = Manrope)
    val mesure = rememberTextMeasurer()
    val marge = with(LocalDensity.current) { Offset(d(16, 8).toPx(), d(8, 4).toPx()) }
    val textes = Pieces.TOUTES.filter { Pieces.visible(it, vue) }.mapNotNull { p -> Pieces.nom(docs, p).ifEmpty { null }?.let { p to mesure.measure(it, style, maxLines = 1) } }
    val places = disposerNoms(textes.map { (p, m) -> p to Size((m.size.width + 2 * marge.x) / k, (m.size.height + 2 * marge.y) / k) }, vue, if (haut > 0) 130f else 12f)
    val (fond, ligne) = c.carte to c.encre
    Canvas(Modifier.matchParentSize().semantics { contentDescription = "Pièces : " + textes.joinToString { it.second.layoutInput.text.text } }) {
        textes.forEach { (p, _) ->
            val (bout, nom) = cadrage.ecran(VuesMaison.placer(p.lieu, vue)) to cadrage.ecran(places.getValue(p).center)
            drawLine(ligne, nom, bout, 7 * k, StrokeCap.Round); drawLine(fond, nom, bout, 4 * k, StrokeCap.Round)
            drawCircle(ligne, 10 * k, bout); drawCircle(fond, 7 * k, bout)
        }
        textes.forEach { (p, m) ->
            val r = places.getValue(p); val taille = r.size * k; val coin = cadrage.ecran(r.center) - taille.center
            drawRoundRect(fond, coin, taille, CornerRadius(taille.height / 2))
            drawText(m, topLeft = coin + marge)
        }
    }
}

/** Distance entre un repère et sa fiche, dans la mesure des images. */
private const val ECART = 58f
/** Hauteur prise par l'heure et les réglages, au-dessus de la maison. */
private const val TITRE = 178f

/**
 * Zoom et déplacement à deux doigts. Lu avant tous les autres gestes : un doigt posé sur une icône compte aussi,
 * et la page ne défile pas pendant ce temps.
 */
private fun Modifier.deuxDoigts(change: (facteur: Float, centre: Offset, glisse: Offset) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.changes.count { it.pressed } > 1) {
                val centre = e.calculateCentroid(useCurrent = false)
                if (centre != Offset.Unspecified) change(e.calculateZoom(), centre, e.calculatePan())
                e.changes.forEach { it.consume() }
            }
        } while (e.changes.any { it.pressed })
    }
}

/** Centre l'élément sur un point de l'écran ou, avec un écart, le met à côté, du côté où il y a le plus de place, sans sortir du cadre. */
private fun Modifier.poser(point: () -> Offset, ecart: Float? = null) = layout { mesurable, limites ->
    val p = mesurable.measure(limites.copy(minWidth = 0, minHeight = 0))
    val (l, h) = limites.maxWidth to limites.maxHeight
    layout(l, h) {
        val k = l / 1080f
        val (px, py) = point()
        if (ecart == null) p.place((px - p.width / 2).roundToInt(), (py - p.height / 2).roundToInt())
        else {
            val x = if (px < l / 2) px + ecart * k else px - ecart * k - p.width
            val bord = 16 * k
            p.place(x.coerceIn(bord, (l - p.width - bord).coerceAtLeast(bord)).roundToInt(), (py - p.height / 2).coerceIn(TITRE * k, (h - p.height - bord).coerceAtLeast(TITRE * k)).roundToInt())
        }
    }
}

private val Repere.fond get() = when { alerte -> Color(0xFFC62F2F); actif -> Color(0xFF1F7A3D); else -> Color(0xFF122033) }

@Composable
private fun Point(r: Repere, clic: () -> Unit) = Box(
    Modifier.size(d(92, 48)).clip(CircleShape).clickable(role = Role.Button, onClick = clic).semantics { contentDescription = "${r.nom} sur la maison" },
    Alignment.Center,
) {
    Box(Modifier.size(d(60, 32)).clip(CircleShape).background(r.fond).border(3.dp, Color.White, CircleShape), Alignment.Center) { Icone(r.icone, d(34, 18), couleur = Color.White) }
}

/** Fiche commune : l'état de l'appareil, puis le chemin vers sa place dans l'application. */
@Composable
fun FicheRepere(nom: String, titre: String, notes: List<String>, souci: String? = null, voir: () -> Unit) {
    Note(nom)
    Texte(titre, t(40, 20), graisse = 800)
    notes.filter { it.isNotEmpty() }.forEach { Note(it.replace(" %", "\u00A0%")) }
    souci?.ifEmpty { null }?.let { Corps(it.replaceFirstChar { l -> l.uppercase() }) }
    Espace(16, 10)
    Bouton("Voir dans Maison", fort = true, clic = voir)
}
