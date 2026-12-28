package maison.app.jeux.bombe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import maison.app.Decor
import maison.app.Icone
import maison.app.R
import maison.app.Texte
import maison.app.d
import maison.app.jeux.commun.Mer
import maison.app.t
import maison.jeux.bombe.Engin
import maison.jeux.bombe.Indice
import maison.jeux.bombe.PartieBombe
import maison.jeux.bombe.PhaseBombe
import maison.jeux.bombe.Zone

/** Plan des pièces, identique pour tous. `siens` : engins de ce joueur, sur son seul téléphone ; nul sur l'écran central. */
@Composable
internal fun PlanBombe(p: PartieBombe, modifier: Modifier, choisie: Int? = null, siens: List<Engin>? = null, toucher: ((Int) -> Unit)? = null) = Column(modifier, Arrangement.spacedBy(d(16, 8))) {
    p.zones.indices.chunked(p.colonnes).forEach { rang ->
        Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(d(16, 8))) {
            rang.forEach { i -> Piece(p, i, i == choisie, siens?.filter { it.zone == i }, Modifier.weight(1f).fillMaxHeight(), if (toucher != null && !p.zones[i].ruine) ({ toucher(i) }) else null) }
        }
    }
}

@Composable
private fun Piece(p: PartieBombe, i: Int, choisie: Boolean, siens: List<Engin>?, modifier: Modifier, clic: (() -> Unit)?) {
    val z = p.zones[i]; val forme = RoundedCornerShape(d(28, 14)); val jugee = p.enquete == i
    val recents = if (p.phase == PhaseBombe.RESOLUTION) p.indices.filter { it.zone == i }.map { it.indice } else emptyList()
    val bord = when { choisie -> Color.White; jugee || Indice.EXPLOSION in recents -> Mer.FEU; Indice.DESAMORCAGE in recents -> Mer.PRET; Indice.FAUSSE_ALERTE in recents -> Mer.OR; Indice.TEMOIN in recents -> Mer.CYAN; else -> Color(0xFF2B4670) }
    Box(
        modifier.clip(forme).background(if (z.ruine) Brush.verticalGradient(listOf(Color(0xFF2A1218), Color(0xFF14090E))) else Brush.verticalGradient(listOf(Color(0xFF1A3157), Mer.ARDOISE)))
            .border(if (choisie || recents.isNotEmpty() || jugee) d(6, 3) else d(2, 1), bord, forme)
            .then(if (clic != null) Modifier.clickable(role = Role.Button, onClick = clic) else Modifier).semantics(mergeDescendants = true) { contentDescription = dire(z, siens.orEmpty()) },
    ) {
        if (z.ruine) Gravats()
        Column(Modifier.fillMaxSize().padding(d(18, 7)).clearAndSetSemantics { }, if (siens == null) Arrangement.SpaceEvenly else Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            Texte(z.nom, t(if (p.colonnes > 3) 30 else 34, if (p.colonnes > 3) 12 else 15), graisse = 800, couleur = if (z.ruine) Color(0xFFD9A7A7) else Color.White, lignes = 1)
            when {
                z.ruine -> Texte("Détruite", t(28, 12), graisse = 700, couleur = Mer.FEU, lignes = 1)
                z.minuteries.isEmpty() -> Texte("Calme", t(26, 12), couleur = Color(0xFF8FA6C2), lignes = 1)
                else -> {
                    val taille = when { z.minuteries.size > 2 -> d(66, 24); z.minuteries.size == 2 || p.colonnes > 3 -> d(88, 30); else -> d(116, 38) }
                    Row(horizontalArrangement = Arrangement.spacedBy(d(8, 3)), verticalAlignment = Alignment.CenterVertically) { z.minuteries.take(4).forEach { Minuterie(it, p.config.meche, taille) }; if (z.minuteries.size > 4) Texte("+${z.minuteries.size - 4}", t(28, 12), graisse = 800) }
                }
            }
            // Repères de ce joueur, jamais transmis à l'écran central.
            if (siens != null) Row(Modifier.padding(bottom = d(2, 1)), Arrangement.spacedBy(d(6, 4))) { if (siens.isEmpty()) Box(Modifier.size(d(30, 15))); siens.take(3).forEach { Icone(if (it.bombe) R.drawable.ic_bombe else R.drawable.ic_leurre, d(30, 15), couleur = Mer.CYAN) } }
        }
        if (Indice.EXPLOSION in recents) Deflagration(p)
    }
}

private fun dire(z: Zone, siens: List<Engin>) = z.nom + when {
    z.ruine -> ", détruite"
    z.minuteries.isEmpty() -> ", calme"
    else -> ", ${z.minuteries.size} engin${if (z.minuteries.size > 1) "s" else ""}, manches restantes : ${z.minuteries.joinToString()}"
} + if (siens.isEmpty()) "" else ", dont ${siens.joinToString { if (it.bombe) "votre bombe" else "votre leurre" }}"

/** Manches avant l'explosion : le nombre, un anneau qui se vide, et une couleur de plus en plus chaude. */
@Composable
private fun Minuterie(reste: Int, meche: Int, taille: Dp) {
    val couleur = when (reste) { 1 -> Mer.FEU; 2 -> Mer.OR; else -> Color(0xFFFFE082) }
    Box(Modifier.size(taille), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val trait = size.width * .11f; val o = Offset(trait / 2, trait / 2); val s = Size(size.width - trait, size.height - trait)
            drawArc(couleur.copy(alpha = .22f), 0f, 360f, false, o, s, style = Stroke(trait)); drawArc(couleur, -90f, 360f * reste / meche.coerceAtLeast(reste), false, o, s, style = Stroke(trait, cap = StrokeCap.Round))
        }
        Texte("$reste", (taille.value * .5f).sp, graisse = 800, couleur = couleur, lignes = 1)
    }
}

@Composable
private fun Gravats() = Canvas(Modifier.fillMaxSize()) {
    val r = size.minDimension
    listOf(.18f to .3f, .8f to .26f, .72f to .78f, .24f to .8f).forEach { (x, y) ->
        val o = Offset(size.width * x, size.height * y)
        for (i in 0..2) { val a = i * 2.1 + x * 9; drawLine(Color(0x55FF5252), o, o + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * .16f), r * .012f, StrokeCap.Round) }
    }
}

@Composable
private fun Deflagration(p: PartieBombe) {
    val avance = remember(p.version, p.coup) { Animatable(if (Decor.anime) 0f else .55f) }
    var fini by remember(p.version, p.coup) { mutableStateOf(false) }
    LaunchedEffect(p.version, p.coup) { if (Decor.anime) { avance.animateTo(1f, tween(1_800)); fini = true } }
    if (!fini) Canvas(Modifier.fillMaxSize()) {
        val a = avance.value; val o = Offset(size.width / 2, size.height / 2); val r = size.maxDimension * (.2f + .6f * a)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF1C4), Mer.OR, Mer.FEU, Color.Transparent), o, r), r, o, alpha = (1 - a) * .9f)
        for (i in 0 until 12) { val angle = i * PI / 6; drawCircle(Mer.OR.copy(alpha = 1 - a), size.minDimension * .04f * (1 - a) + 1f, o + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * (r * .9f)) }
    }
}
