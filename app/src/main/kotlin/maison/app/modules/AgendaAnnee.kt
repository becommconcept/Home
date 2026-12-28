package maison.app.modules

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Espace
import maison.app.LocalNuit
import maison.app.Manrope
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.c
import maison.app.d
import maison.app.grand
import maison.app.t
import maison.regles.Conges
import maison.regles.Presences

private val MOIS = DateTimeFormatter.ofPattern("MMMM", Locale.FRENCH)
private val MOIS_ANNEE = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)
private val JOUR = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)

/** Ce que l'agenda montre d'un jour. `enfants` nul : leurs semaines ne sont pas réglées. */
class Jour(val enfants: Presences.Enfants?, val conge: String?, val occupe: Boolean) {
    /** En toutes lettres, pour ne jamais dépendre de la couleur seule. */
    val texte get() = listOfNotNull(
        enfants?.let { if (it.avant == it.apres) (if (it.apres) "enfants à la maison" else "enfants absents") else if (it.apres) "arrivée des enfants" else "départ des enfants" },
        conge?.replaceFirstChar { it.lowercase() },
    ).joinToString(", ")
}

/** Chaque jour n'est calculé qu'une fois, au moment où il s'affiche. */
class Jours(val aujourdhui: LocalDate, private val enfants: ((LocalDate) -> Presences.Enfants)?, private val conges: List<Conges.Periode>, private val occupes: Set<LocalDate>) {
    private val lus = HashMap<LocalDate, Jour>()
    val aEnfants get() = enfants != null
    val aConges get() = conges.isNotEmpty()
    operator fun get(date: LocalDate) = lus.getOrPut(date) { Jour(enfants?.invoke(date), conges.firstOrNull { date in it }?.nom, date in occupes) }
}

private class Teintes(val la: Color, val absent: Color, val conge: Color, val encre: Color)
private val teintes @Composable get() =
    if (LocalNuit.current) Teintes(Color(0xFF8A5A1E), Color(0xFF3A4C6B), Color(0xFFBDA3FF), c.encre)
    else Teintes(Color(0xFFFFC98A), Color(0xFFD9E2EA), Color(0xFF6A45C0), c.encre)

/** Case d'un jour : fond selon les enfants, coupé en deux le jour de l'échange, et trait des congés en bas. */
private fun DrawScope.case(o: Offset, taille: Size, j: Jour, x: Teintes, rayon: Float, trait: Float, force: Float = 1f) {
    val r = Rect(o, taille)
    clipPath(Path().apply { addRoundRect(RoundRect(r, CornerRadius(rayon))) }) {
        fun teinte(la: Boolean?) = if (la == true) x.la else x.absent
        drawRect(teinte(j.enfants?.avant), o, taille, force)
        if (j.enfants != null && j.enfants.avant != j.enfants.apres)
            drawPath(Path().apply { moveTo(r.right, r.top); lineTo(r.right, r.bottom); lineTo(r.left, r.bottom); close() }, teinte(j.enfants.apres), force)
        if (j.conge != null) drawRect(x.conge, Offset(r.left, r.bottom - trait), Size(r.width, trait), force)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LegendeAgenda(jours: Jours) {
    val x = teintes
    @Composable fun Cle(couleur: Color, texte: String, barre: Boolean = false, bord: Boolean = false) = Row(horizontalArrangement = Arrangement.spacedBy(d(10, 6)), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(d(30, 15), if (barre) d(8, 4) else d(24, 12)).clip(RoundedCornerShape(d(6, 3))).background(couleur).then(if (bord) Modifier.border(d(2, 1), c.discret.copy(alpha = .6f), RoundedCornerShape(d(6, 3))) else Modifier))
        Texte(texte, t(26, 12), graisse = 600, couleur = c.discret, lignes = 1)
    }
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(30, 10)), Arrangement.spacedBy(d(8, 4))) {
        if (jours.aEnfants) { Cle(x.la, "Enfants à la maison"); Cle(x.absent, "Absents", bord = true) }
        if (jours.aConges) Cle(x.conge, "Congés zone A", true)
    }
    if (!jours.aEnfants) Note("Pour voir les semaines des enfants en couleur, réglez-les dans Famille, Présences.")
}

/** Douze mois ensemble. Toucher un jour l'ouvre dans son mois ; toucher ailleurs ouvre le mois. */
@Composable
fun Mosaique(jours: Jours, ouvrir: (LocalDate) -> Unit) {
    val mesure = rememberTextMeasurer()
    val style = TextStyle(fontSize = t(21, 12), fontFamily = Manrope, fontWeight = FontWeight(700))
    val nombres = remember(style, mesure) { (1..31).map { mesure.measure("$it", style) } }
    // Les douze mois tiennent d'un coup sur l'écran central, même sur une tablette, moins haute.
    val colonnes = if (grand) 4 else 2
    val haut = if (LocalConfiguration.current.run { screenHeightDp < screenWidthDp * 1.7f }) d(29, 22) else d(38, 22)
    val premier = jours.aujourdhui.withDayOfMonth(1)
    Column(verticalArrangement = Arrangement.spacedBy(d(18, 10))) {
        (0L..11L).map(premier::plusMonths).chunked(colonnes).forEach { rang ->
            val lignes = rang.maxOf(::semaines)
            Row(horizontalArrangement = Arrangement.spacedBy(d(18, 10))) { rang.forEach { Mini(it, lignes, haut, jours, nombres, Modifier.weight(1f), ouvrir) } }
        }
    }
}

private fun decalage(mois: LocalDate) = mois.dayOfWeek.value - 1
private fun semaines(mois: LocalDate) = (decalage(mois) + mois.lengthOfMonth() + 6) / 7

@Composable
private fun Mini(mois: LocalDate, lignes: Int, haut: Dp, jours: Jours, nombres: List<TextLayoutResult>, modifier: Modifier, ouvrir: (LocalDate) -> Unit) {
    val x = teintes
    val ecart = d(3, 2)
    val rayon = d(8, 4); val trait = d(5, 3); val point = d(8, 5); val cadre = d(4, 2)
    val courant by rememberUpdatedState(ouvrir)
    val titre = (if (mois.monthValue == 1 || mois.year == jours.aujourdhui.year && mois.month == jours.aujourdhui.month) MOIS_ANNEE else MOIS).format(mois).replaceFirstChar { it.uppercase() }
    Column(
        modifier.clip(RoundedCornerShape(d(26, 14))).background(Brush.verticalGradient(listOf(c.carte, c.carteBas)))
            .clickable(onClickLabel = "Ouvrir le mois", role = Role.Button) { ouvrir(maxOf(mois, jours.aujourdhui)) }.padding(d(14, 8)),
        Arrangement.spacedBy(d(8, 5)),
    ) {
        Texte(titre, t(25, 15), graisse = 800, lignes = 1)
        Canvas(
            Modifier.fillMaxWidth().height(haut * lignes + ecart * (lignes - 1)).pointerInput(mois) {
                detectTapGestures { p ->
                    val n = (p.y / (haut + ecart).toPx()).toInt() * 7 + (p.x * 7 / size.width).toInt().coerceIn(0, 6) - decalage(mois)
                    courant(if (n in 0 until mois.lengthOfMonth()) mois.plusDays(n.toLong()) else maxOf(mois, jours.aujourdhui))
                }
            },
        ) {
            val e = ecart.toPx(); val taille = Size((size.width - 6 * e) / 7, haut.toPx())
            repeat(mois.lengthOfMonth()) { i ->
                val date = mois.plusDays(i.toLong()); val j = jours[date]
                val place = i + decalage(mois)
                val o = Offset(place % 7 * (taille.width + e), place / 7 * (taille.height + e))
                val force = if (date < jours.aujourdhui) .4f else 1f
                case(o, taille, j, x, rayon.toPx(), trait.toPx(), force)
                val texte = nombres[i]
                drawText(texte, x.encre, o + Offset((taille.width - texte.size.width) / 2, (taille.height - texte.size.height) / 2), force)
                if (j.occupe) drawCircle(x.encre, point.toPx() / 2, o + Offset(taille.width - point.toPx() * .8f, point.toPx() * .8f), force)
                if (date == jours.aujourdhui) drawRoundRect(x.encre, o, taille, CornerRadius(rayon.toPx()), Stroke(cadre.toPx()))
            }
        }
    }
}

/** Un mois en grand. On change de mois par les flèches ou en glissant. */
@Composable
fun GrandMois(jours: Jours, choisi: LocalDate, dernier: LocalDate, choisir: (LocalDate) -> Unit) {
    val x = teintes
    val mois = choisi.withDayOfMonth(1)
    val premier = jours.aujourdhui.withDayOfMonth(1)
    fun ouvrir(m: LocalDate) { if (m in premier..dernier) choisir(if (m == premier) jours.aujourdhui else m) }
    val glisser by rememberUpdatedState { sens: Long -> ouvrir(mois.plusMonths(sens)) }
    val seuil = d(120, 60); val rayon = d(18, 10); val trait = d(8, 4); val cadre = d(5, 3)
    Carte(Modifier.fillMaxWidth().pointerInput(Unit) {
        var total = 0f
        detectHorizontalDragGestures({ total = 0f }, { if (abs(total) > seuil.toPx()) glisser(if (total < 0) 1 else -1) }) { _, dx -> total += dx }
    }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(d(88, 48))) { if (mois > premier) BoutonRond(R.drawable.ic_retour, "Mois précédent") { ouvrir(mois.minusMonths(1)) } }
            Texte(MOIS_ANNEE.format(mois).replaceFirstChar { it.uppercase() }, t(38, 18), Modifier.weight(1f).wrapContentWidth(), graisse = 800)
            Box(Modifier.size(d(88, 48)).rotate(180f)) { if (mois.plusMonths(1) <= dernier) BoutonRond(R.drawable.ic_retour, "Mois suivant") { ouvrir(mois.plusMonths(1)) } }
        }
        Espace(12, 6)
        Column(verticalArrangement = Arrangement.spacedBy(d(8, 4))) {
            Row(horizontalArrangement = Arrangement.spacedBy(d(8, 4))) { "LMMJVSD".forEach { Texte("$it", t(26, 13), Modifier.weight(1f).wrapContentWidth(), 700, c.discret) } }
            repeat(semaines(mois)) { s ->
                Row(horizontalArrangement = Arrangement.spacedBy(d(8, 4))) {
                    repeat(7) { k ->
                        val n = s * 7 + k - decalage(mois)
                        if (n !in 0 until mois.lengthOfMonth()) Box(Modifier.weight(1f)) else {
                            val date = mois.plusDays(n.toLong()); val j = jours[date]; val actif = date == choisi
                            Box(
                                Modifier.weight(1f).height(d(86, 44)).alpha(if (date < jours.aujourdhui && !actif) .45f else 1f).clip(RoundedCornerShape(rayon))
                                    .drawBehind {
                                        case(Offset.Zero, size, j, x, rayon.toPx(), trait.toPx())
                                        if (actif) drawRoundRect(x.encre, cornerRadius = CornerRadius(rayon.toPx()), style = Stroke(cadre.toPx() * 2))
                                    }
                                    .selectable(actif, role = Role.Tab) { choisir(date) }
                                    .semantics { contentDescription = listOf(JOUR.format(date), j.texte, if (j.occupe) "rendez-vous" else "").filter { it.isNotEmpty() }.joinToString(", ") },
                                Alignment.Center,
                            ) {
                                Texte("${date.dayOfMonth}", t(34, 17), graisse = if (date == jours.aujourdhui) 800 else 700, couleur = x.encre)
                                if (j.occupe) Box(Modifier.fillMaxSize().padding(bottom = d(13, 6)), Alignment.BottomCenter) { Box(Modifier.size(d(10, 5)).clip(CircleShape).background(x.encre)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
