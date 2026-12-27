package maison.app

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.sin
import kotlinx.coroutines.delay
import maison.regles.Ciel
import maison.regles.Saison

/** Ce que montre le paysage. Sans météo connue, `ciel` est nul et seule la saison compte. */
data class Temps(val saison: Saison = Saison.HIVER, val neige: Boolean = false, val ciel: Ciel? = null)

val LocalTemps = compositionLocalOf { Temps() }

object Decor {
    /** Coupé pour les essais d'écran, où l'image doit rester fixe. */
    var anime = true

    @DrawableRes
    fun paysage(t: Temps, nuit: Boolean, maison: Boolean): Int = when {
        t.neige -> choix(nuit, maison, R.drawable.central_neige_jour, R.drawable.central_neige_nuit, R.drawable.tel_neige_jour, R.drawable.tel_neige_nuit)
        else -> when (t.saison) {
            Saison.HIVER -> choix(nuit, maison, R.drawable.central_hiver_jour, R.drawable.central_hiver_nuit, R.drawable.tel_hiver_jour, R.drawable.tel_hiver_nuit)
            Saison.PRINTEMPS -> choix(nuit, maison, R.drawable.central_printemps_jour, R.drawable.central_printemps_nuit, R.drawable.tel_printemps_jour, R.drawable.tel_printemps_nuit)
            Saison.ETE -> choix(nuit, maison, R.drawable.central_ete_jour, R.drawable.central_ete_nuit, R.drawable.tel_ete_jour, R.drawable.tel_ete_nuit)
            Saison.AUTOMNE -> choix(nuit, maison, R.drawable.central_automne_jour, R.drawable.central_automne_nuit, R.drawable.tel_automne_jour, R.drawable.tel_automne_nuit)
        }
    }

    /** Nom du décor, qui choisit les vues de la maison dans `assets/maison`. */
    fun ambiance(t: Temps, nuit: Boolean): String = (if (t.neige) "neige" else t.saison.name.lowercase()) + if (nuit) "_nuit" else "_jour"

    fun hautDuCiel(t: Temps, nuit: Boolean): Color = when {
        nuit -> Color(0xFF060C1C)
        t.neige -> Color(0xFF8DA9C4)
        t.saison == Saison.HIVER -> Color(0xFF8FAEC9)
        t.saison == Saison.PRINTEMPS -> Color(0xFF7FB2E0)
        t.saison == Saison.ETE -> Color(0xFF5FA3DF)
        else -> Color(0xFF8FB0CB)
    }

    private fun choix(nuit: Boolean, maison: Boolean, cj: Int, cn: Int, tj: Int, tn: Int) = if (maison) if (nuit) cn else cj else if (nuit) tn else tj

    @DrawableRes
    fun icone(c: Ciel, nuit: Boolean = false): Int = when (c) {
        Ciel.CLAIR -> if (nuit) R.drawable.tp_nuit else R.drawable.tp_clair
        Ciel.VOILE -> R.drawable.tp_voile
        Ciel.COUVERT -> R.drawable.tp_couvert
        Ciel.BROUILLARD -> R.drawable.tp_brouillard
        Ciel.BRUINE, Ciel.PLUIE, Ciel.AVERSES -> R.drawable.tp_pluie
        Ciel.NEIGE -> R.drawable.tp_neige
        Ciel.ORAGE -> R.drawable.tp_orage
    }
}

@Composable
fun IconeTemps(c: Ciel, taille: Dp, nuit: Boolean = false) = Image(painterResource(Decor.icone(c, nuit)), c.nom, Modifier.size(taille))

/** Nuages, pluie, neige, brume et éclairs posés sur le paysage. Rien ne bouge par temps calme : l'écran ne travaille pas pour rien. */
@Composable
fun Modifier.temps(t: Temps, nuit: Boolean): Modifier {
    val ciel = t.ciel ?: return this
    if (ciel == Ciel.CLAIR) return this
    val nuage = ImageBitmap.imageResource(R.drawable.nuage)
    var s by remember { mutableFloatStateOf(3f) }
    val vite = ciel.mouille || ciel == Ciel.NEIGE
    if (Decor.anime) LaunchedEffect(vite) { while (true) { delay(if (vite) 50 else 200); s += if (vite) .05f else .2f } }
    return clipToBounds().drawBehind { voile(ciel, nuit); nuages(ciel, nuit, nuage, s); chute(ciel, s); if (ciel == Ciel.ORAGE) eclair(s) }
}

private fun DrawScope.voile(c: Ciel, nuit: Boolean) {
    val (teinte, force) = when (c) {
        Ciel.VOILE -> return
        Ciel.COUVERT, Ciel.NEIGE, Ciel.BRUINE -> Color(0xFF8697A8) to .42f
        Ciel.BROUILLARD -> Color(0xFFDCE4EA) to .8f
        Ciel.ORAGE -> Color(0xFF38465A) to .62f
        else -> Color(0xFF66788C) to .5f
    }
    val f = if (nuit) force * .55f else force
    val fond = if (nuit) Color(0xFF26344C) else teinte
    if (c == Ciel.BROUILLARD) drawRect(Brush.verticalGradient(0f to fond.copy(alpha = f * .5f), .45f to fond.copy(alpha = f), 1f to fond.copy(alpha = f * .25f)))
    else drawRect(Brush.verticalGradient(0f to fond.copy(alpha = f), .4f to fond.copy(alpha = f * .7f), 1f to fond.copy(alpha = f * .12f)))
}

private val NUAGES = listOf(listOf(.60f, .02f, .34f), listOf(.04f, .10f, .30f), listOf(.34f, .13f, .24f), listOf(.86f, .15f, .30f), listOf(.18f, -.04f, .36f))

private fun DrawScope.nuages(c: Ciel, nuit: Boolean, image: ImageBitmap, s: Float) {
    if (c == Ciel.BROUILLARD) return
    val nombre = if (c == Ciel.VOILE) 2 else 5
    val force = (if (c == Ciel.VOILE) .9f else .75f) * if (nuit) .22f else 1f
    NUAGES.take(nombre).forEachIndexed { i, (x, y, l) ->
        val large = l * size.width
        // Un nuage traverse l'écran en une vingtaine de minutes.
        val tour = 1f + l
        val gauche = ((x + s * (.0008f + i * .0001f)) % tour) - l * .5f
        drawImage(image, dstOffset = IntOffset((gauche * size.width).toInt(), (y * size.height).toInt()), dstSize = IntSize(large.toInt(), (large * .42f).toInt()), alpha = force)
    }
}

private fun hasard(i: Int, n: Int): Float { val v = sin(i * 12.9898f + n * 78.233f) * 43758.547f; return v - kotlin.math.floor(v) }

private fun DrawScope.chute(c: Ciel, s: Float) {
    if (c == Ciel.NEIGE) repeat(70) { i ->
        val v = .05f + hasard(i, 1) * .06f
        val y = (hasard(i, 2) + s * v) % 1f
        val x = hasard(i, 3) + sin(s * .7f + i) * .012f
        drawCircle(Color.White, size.width * (.0018f + hasard(i, 4) * .0028f), Offset(x * size.width, y * size.height), .55f + hasard(i, 5) * .4f)
    } else if (c.mouille) {
        val n = when (c) { Ciel.BRUINE -> 35; Ciel.ORAGE -> 110; else -> 75 }
        val long = size.height * if (c == Ciel.BRUINE) .025f else .05f
        repeat(n) { i ->
            val y = (hasard(i, 2) + s * (.8f + hasard(i, 1) * .5f)) % 1.1f - .05f
            val a = Offset(hasard(i, 3) * 1.08f * size.width, y * size.height)
            drawLine(Color(0xFFE6F1FB), a, a + Offset(-long * .18f, long), size.width * .0016f, StrokeCap.Round, alpha = .5f)
        }
    }
}

/** Une lueur douce et rare, sans clignotement. */
private fun DrawScope.eclair(s: Float) {
    val t = s % 14f
    if (t < .9f) drawRect(Color.White, alpha = .22f * (1 - t / .9f))
}
