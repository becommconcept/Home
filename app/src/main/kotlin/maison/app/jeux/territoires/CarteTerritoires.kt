package maison.app.jeux.territoires

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import maison.app.Manrope
import maison.app.d
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.ProfilJoueur
import maison.jeux.territoires.Cartographe
import maison.jeux.territoires.Secteur

internal val NEUTRE = Color(0xFF8496AD)

/** Troupes en marche. `avance` de la carte dit où elles en sont. */
internal data class Fleche(val de: Int, val vers: Int, val troupes: Int, val couleur: Color)

/**
 * L'île. `choisi` : secteur entouré de blanc ; `cibles` : secteurs que l'on peut toucher ensuite ; `combats` : secteurs où l'on se bat.
 * `ajouts` : renforts secrets de ce joueur, ajoutés aux troupes affichées.
 */
@Composable
internal fun CarteTerritoires(
    secteurs: List<Secteur>, joueurs: Map<String, ProfilJoueur>, modifier: Modifier = Modifier, choisi: Int? = null, cibles: Set<Int> = emptySet(), ajouts: Map<Int, Int> = emptyMap(),
    fleches: List<Fleche> = emptyList(), avance: Float = 1f, combats: Set<Int> = emptySet(), eclat: Float = 0f, noms: Boolean = true, toucher: ((Int) -> Unit)? = null,
) {
    val mesure = rememberTextMeasurer(96); val clic by rememberUpdatedState(toucher)
    val contours = remember(secteurs.map { it.contour }) { secteurs.map { it.contour.chunked(2) { (x, y) -> Offset(x.toFloat(), y.toFloat()) } } }
    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val cote = maxWidth
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "Carte de ${secteurs.size} secteurs" }
                .then(if (toucher == null) Modifier else Modifier.pointerInput(contours) { detectTapGestures { o -> contours.indexOfFirst { dedans(it, o * (Cartographe.COTE / size.width.toFloat())) }.takeIf { it >= 0 }?.let { clic?.invoke(it) } } }),
        ) {
            val k = size.width / Cartographe.COTE
            val chemins = contours.map { c -> Path().apply { c.forEachIndexed { i, p -> if (i == 0) moveTo(p.x * k, p.y * k) else lineTo(p.x * k, p.y * k) }; close() } }
            // Hauts-fonds autour de l'île.
            chemins.forEach { drawPath(it, Color(0xFF17406A), style = Stroke(46 * k, join = StrokeJoin.Round)) }
            chemins.forEach { drawPath(it, Color(0xFF1E5C86), style = Stroke(20 * k, join = StrokeJoin.Round)) }
            secteurs.forEachIndexed { i, s ->
                val base = s.maitre?.let { joueurs[it]?.couleur } ?: NEUTRE; val o = Offset(s.x * k, s.y * k)
                val fond = lerp(Mer.FOND, base, if (s.maitre == null) .26f else .68f)
                drawPath(chemins[i], Brush.radialGradient(listOf(lerp(fond, Color.White, .10f), fond), o, 190 * k))
                drawPath(chemins[i], Mer.FOND, style = Stroke(7 * k, join = StrokeJoin.Round))
            }
            cibles.forEach { drawPath(chemins[it], Color.White.copy(alpha = .16f)); drawPath(chemins[it], Color.White.copy(alpha = .8f), style = Stroke(5 * k, join = StrokeJoin.Round)) }
            if (choisi != null) drawPath(chemins[choisi], Color.White, style = Stroke(11 * k, join = StrokeJoin.Round))
            combats.forEach { s ->
                val o = Offset(secteurs[s].x * k, secteurs[s].y * k)
                drawCircle(Mer.OR.copy(alpha = (1 - eclat).coerceIn(0f, 1f)), (50 + 90 * eclat) * k, o, style = Stroke(9 * k)); drawCircle(Mer.OR, 52 * k, o, style = Stroke(6 * k))
            }
            fleches.forEach { fleche(it, secteurs, k, avance) }
            secteurs.forEachIndexed { i, s -> effectif(mesure, s, s.maitre?.let { joueurs[it] }, ajouts[i] ?: 0, k, noms) }
            // Le nombre de troupes en marche reste au-dessus de tout.
            fleches.forEach { nombre(mesure, it, secteurs, k, avance) }
        }
        // Chaque secteur est aussi annoncé et touchable pour un lecteur d'écran ; le doigt, lui, touche la carte.
        if (toucher != null) secteurs.forEachIndexed { i, s ->
            val taille = d(90, 44); val qui = s.maitre?.let { joueurs[it]?.nom } ?: "neutre"
            Box(Modifier.offset(cote * (s.x / 1000f) - taille / 2, cote * (s.y / 1000f) - taille / 2).size(taille).semantics {
                contentDescription = "${s.nom}, $qui, ${s.troupes + (ajouts[i] ?: 0)} troupes"; role = Role.Button; onClick { clic?.invoke(i); true }
            })
        }
    }
}

private fun dedans(c: List<Offset>, o: Offset): Boolean {
    var dans = false; var j = c.lastIndex
    for (i in c.indices) { val a = c[i]; val b = c[j]; if ((a.y > o.y) != (b.y > o.y) && o.x < (b.x - a.x) * (o.y - a.y) / (b.y - a.y) + a.x) dans = !dans; j = i }
    return dans
}

private fun DrawScope.effectif(mesure: TextMeasurer, s: Secteur, j: ProfilJoueur?, ajout: Int, k: Float, noms: Boolean) {
    val o = Offset(s.x * k, s.y * k); val couleur = j?.couleur ?: NEUTRE
    drawCircle(Mer.FOND, 37 * k, o); drawCircle(couleur, 37 * k, o, style = Stroke(5 * k))
    val n = mesure.measure("${s.troupes + ajout}", TextStyle(if (ajout > 0) Mer.PRET else Color.White, (if (s.troupes + ajout > 99) 28 else 40).times(k).toSp(), FontWeight.Black, fontFamily = Manrope), softWrap = false)
    drawText(n, topLeft = o - Offset(n.size.width / 2f, n.size.height / 2f))
    if (noms) { val t = mesure.measure(s.nom, TextStyle(Color.White, (23 * k).toSp(), FontWeight.Bold, fontFamily = Manrope), softWrap = false); drawText(t, topLeft = o + Offset(-t.size.width / 2f, 38 * k)) }
}

private class Trajet(f: Fleche, secteurs: List<Secteur>, k: Float) {
    private val a = Offset(secteurs[f.de].x * k, secteurs[f.de].y * k); private val b = Offset(secteurs[f.vers].x * k, secteurs[f.vers].y * k)
    private val angle = atan2(b.y - a.y, b.x - a.x)
    // Deux armées qui se croisent marchent côte à côte.
    private val ecart = Offset(-sin(angle), cos(angle)) * (13 * k)
    private val sens = Offset(cos(angle), sin(angle))
    val depart = a + sens * (40 * k) + ecart
    private val fin = b - sens * (46 * k) + ecart
    val normale = Offset(-sin(angle), cos(angle)); val direction = sens
    fun pointe(avance: Float) = depart + (fin - depart) * avance.coerceIn(.05f, 1f)
}

private fun DrawScope.fleche(f: Fleche, secteurs: List<Secteur>, k: Float, avance: Float) {
    val t = Trajet(f, secteurs, k); val p = t.pointe(avance); val r = 24 * k
    val tete = Path().apply { moveTo(p.x, p.y); (p - t.direction * r * 1.2f + t.normale * r * .8f).let { lineTo(it.x, it.y) }; (p - t.direction * r * 1.2f - t.normale * r * .8f).let { lineTo(it.x, it.y) }; close() }
    listOf(Mer.FOND to 24 * k, Color.White to 15 * k, f.couleur to 9 * k).forEach { (c, l) ->
        drawLine(c, t.depart, p - t.direction * r, l, StrokeCap.Round); drawPath(tete, c, style = Stroke((l - 6 * k).coerceAtLeast(1f), join = StrokeJoin.Round)); drawPath(tete, c)
    }
}

private fun DrawScope.nombre(mesure: TextMeasurer, f: Fleche, secteurs: List<Secteur>, k: Float, avance: Float) {
    val t = Trajet(f, secteurs, k); val o = t.depart + (t.pointe(avance) - t.depart) * .42f
    drawCircle(Mer.FOND, 23 * k, o); drawCircle(f.couleur, 23 * k, o, style = Stroke(4 * k))
    val n = mesure.measure("${f.troupes}", TextStyle(Color.White, (26 * k).toSp(), FontWeight.Black, fontFamily = Manrope), softWrap = false)
    drawText(n, topLeft = o - Offset(n.size.width / 2f, n.size.height / 2f))
}
