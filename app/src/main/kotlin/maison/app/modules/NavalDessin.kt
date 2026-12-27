package maison.app.modules

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import maison.app.Contexte
import maison.app.Couleurs
import maison.app.Decor
import maison.app.LocalCouleurs
import maison.app.LocalNuit
import maison.app.d
import maison.app.t
import maison.regles.CouleursMessages
import maison.regles.Navire
import maison.regles.PartieNavale
import maison.regles.SignalNaval
import maison.regles.Tir

/** Couleurs de la salle de commandement. */
internal object Mer {
    val FOND = Color(0xFF0B192C)
    val ARDOISE = Color(0xFF112240)
    val CYAN = Color(0xFF00E5FF)
    val FEU = Color(0xFFFF5252)
    val OR = Color(0xFFFFB300)
    val PRET = Color(0xFF2FD98B)
    val EAU = Color(0xFFBFE9FF)
    val COULEURS = Couleurs(
        FOND, Color(0xFF1A3157), Color(0xFF142747), Color(0xFFE9F3FF), Color(0xFFA3BAD3),
        CYAN, FOND, Color(0xFF26436F), CYAN, Color(0xFF2B4670),
    )
}

/** Un joueur tel que le jeu le voit. Seul lien avec les profils de la maison : la photo vient de `Visage`. */
internal data class ProfilJoueur(val id: String, val nom: String, val couleur: Color)

private val SECOURS = listOf(0xFF5AA9FF, 0xFF7CE38B, 0xFFC79BFF, 0xFFFF9BC2, 0xFFF2D16B, 0xFF6FE3D6).map(::Color)

/** Chacun garde sa couleur de profil, éclaircie pour le fond sombre ; deux joueurs n'ont jamais la même. */
internal fun joueursNavals(x: Contexte, p: PartieNavale): Map<String, ProfilJoueur> {
    val siennes = p.joueurs.map { j -> CouleursMessages.de(x.profil(j.id))?.let { lerp(Color(it), Color.White, .42f) } }
    val libres = SECOURS.iterator(); val prises = HashSet<Color>()
    return p.joueurs.mapIndexed { i, j -> ProfilJoueur(j.id, x.nom(j.id), siennes[i]?.takeIf(prises::add) ?: libres.next()) }.associateBy { it.id }
}

/** Thème du jeu : les boutons et les cartes de l'application prennent ses couleurs. */
@Composable
internal fun SalleDeCommandement(contenu: @Composable () -> Unit) = MaterialTheme(darkColorScheme(primary = Mer.CYAN, surface = Mer.ARDOISE, onSurface = Color.White, surfaceContainerHigh = Mer.ARDOISE)) {
    CompositionLocalProvider(LocalCouleurs provides Mer.COULEURS, LocalNuit provides true, content = contenu)
}

/** Coordonnées et codes, en chasse fixe. */
@Composable
internal fun Mono(texte: String, taille: TextUnit, modifier: Modifier = Modifier, couleur: Color = Mer.CYAN, graisse: Int = 700) =
    Text(texte, modifier, couleur, fontSize = taille, fontWeight = FontWeight(graisse), fontFamily = FontFamily.Monospace, maxLines = 1)

/** Ce qui vient de se passer, pour l'animer une seule fois. */
internal class Evenement(val tir: Tir? = null, val signal: SignalNaval? = null)

/** Dernier tir ou signal arrivé depuis l'ouverture de l'écran. Ce qui était déjà là n'est pas rejoué. */
@Composable
internal fun evenement(p: PartieNavale, arrive: (Evenement) -> Unit = {}): Evenement? {
    var vu by remember(p.id, p.version) { mutableStateOf(p.tirs.size to p.signaux.size) }
    var actuel by remember(p.id, p.version) { mutableStateOf<Evenement?>(null) }
    val recevoir by rememberUpdatedState(arrive)
    LaunchedEffect(p.version, p.tirs.size, p.signaux.size) {
        val e = when { p.tirs.size > vu.first -> Evenement(p.tirs.last()); p.signaux.size > vu.second -> Evenement(signal = p.signaux.last()); else -> null }
        vu = p.tirs.size to p.signaux.size
        if (e != null) { actuel = e; recevoir(e); delay(DUREE); if (actuel === e) actuel = null }
    }
    return actuel
}

private const val DUREE = 2_600L

internal enum class Doigt { POSE, GLISSE, LEVE }

/** Géométrie de la grille : une marge pour les coordonnées, puis les cases. */
private class Plan(taille: Size, val n: Int) {
    val marge = taille.minDimension * .052f
    val case = (taille.minDimension - marge) / n
    fun coin(c: Int) = Offset(marge + c % n * case, marge + c / n * case)
    fun centre(c: Int) = coin(c) + Offset(case / 2, case / 2)
    fun a(o: Offset): Int? { val x = ((o.x - marge) / case).toInt(); val y = ((o.y - marge) / case).toInt(); return if (o.x >= marge && o.y >= marge && x in 0 until n && y in 0 until n) y * n + x else null }
    fun coque(cases: List<Int>, retrait: Float = .12f): Rect { val a = coin(cases.min()); val b = coin(cases.max()); return Rect(a.x + case * retrait, a.y + case * retrait, b.x + case * (1 - retrait), b.y + case * (1 - retrait)) }
}

/**
 * Grille commune. `miens` : navires de ce joueur, jamais donnés par l'écran central. `fautif` : navire à déplacer.
 * `glisser` reçoit la case sous le doigt.
 */
@Composable
internal fun GrilleNavale(
    p: PartieNavale, joueurs: Map<String, ProfilJoueur>, modifier: Modifier = Modifier, miens: List<Navire> = emptyList(), viseur: Int? = null, fautifs: Set<Int> = emptySet(),
    choisi: Int? = null, evenement: Evenement? = null, radar: Boolean = false, glisser: ((case: Int, geste: Doigt) -> Unit)? = null,
) {
    val mesure = rememberTextMeasurer(64)
    val geste by rememberUpdatedState(glisser)
    val couleurs = p.joueurs.map { joueurs[it.id]?.couleur ?: Mer.CYAN }
    val coulees = remember(p) { p.navires.filter { it.coule }.flatMap { it.cases }.toSet() }
    val impacts = remember(p) { p.tirs.groupBy { it.case }.mapValues { (_, t) -> t.sumOf { it.touches } } }
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(d(26, 14))).background(Mer.ARDOISE)
            .semantics { contentDescription = "Grille de ${p.taille} sur ${p.taille}, ${p.tirs.size} tirs" }
            .then(if (glisser == null) Modifier else Modifier.pointerInput(p.taille) {
                awaitEachGesture {
                    val plan = Plan(Size(size.width.toFloat(), size.height.toFloat()), p.taille)
                    val appui = awaitFirstDown(); var derniere = plan.a(appui.position) ?: return@awaitEachGesture
                    appui.consume(); geste?.invoke(derniere, Doigt.POSE)
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == appui.id } ?: break
                        if (!c.pressed) { c.consume(); geste?.invoke(derniere, Doigt.LEVE); break }
                        c.consume(); val ici = plan.a(c.position) ?: continue
                        if (ici != derniere) { derniere = ici; geste?.invoke(ici, Doigt.GLISSE) }
                    }
                }
            }),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val plan = Plan(size, p.taille)
            mer(plan, p, couleurs)
            coordonnees(plan, mesure, viseur)
            p.navires.forEach { coque(plan, it.cases, joueurs[it.joueur]?.couleur ?: Mer.CYAN, epave = it.coule) }
            miens.filter { m -> p.navires.none { it.joueur == m.joueur && it.numero == m.numero } }.forEach { coque(plan, it.cases, if (it.numero in fautifs) Mer.FEU else Mer.CYAN, choisi = it.numero == choisi) }
            impacts.forEach { (case, touches) -> marque(plan, mesure, case, touches, case in coulees) }
            p.signaux.filter { it.manche == p.manche && it.case != null }.forEach { drawCircle(joueurs[it.joueur]?.couleur ?: Mer.CYAN, plan.case * .2f, plan.centre(it.case!!), style = Stroke(plan.case * .07f)) }
            p.tirs.lastOrNull()?.let { val o = plan.coin(it.case); drawRoundRect(Color.White, o, Size(plan.case, plan.case), CornerRadius(plan.case * .18f), Stroke(plan.case * .06f)) }
            if (viseur != null) viseur(plan, viseur)
        }
        if (Decor.anime) Vivant(p, impacts.filterValues { it > 1 }.keys - coulees, radar)
        if (evenement != null) Effet(p, evenement, joueurs)
    }
}

private fun DrawScope.mer(plan: Plan, p: PartieNavale, couleurs: List<Color>) {
    val k = plan.case; val n = plan.n; val milieu = Offset(plan.marge + n * k / 2, plan.marge + n * k / 2)
    drawRect(Brush.radialGradient(listOf(Color(0xFF17335C), Mer.ARDOISE), milieu, n * k * .75f), Offset(plan.marge, plan.marge), Size(n * k, n * k))
    for (c in 0 until n * n) {
        val s = p.secteur(c)
        drawRect(if (s == null) Color.White.copy(alpha = .05f) else (couleurs.getOrNull(s) ?: Color.Transparent).copy(alpha = .13f), plan.coin(c), Size(k, k))
        // Frontière seulement entre deux secteurs différents.
        if (c % n < n - 1 && p.secteur(c + 1) != s) drawLine(TRAIT_FORT, plan.coin(c + 1), plan.coin(c + 1) + Offset(0f, k), k * .05f)
        if (c / n < n - 1 && p.secteur(c + n) != s) drawLine(TRAIT_FORT, plan.coin(c + n), plan.coin(c + n) + Offset(k, 0f), k * .05f)
    }
    for (i in 0..n) {
        val a = plan.marge + i * k; val fin = plan.marge + n * k
        drawLine(TRAIT, Offset(a, plan.marge), Offset(a, fin), k * .02f); drawLine(TRAIT, Offset(plan.marge, a), Offset(fin, a), k * .02f)
    }
    p.recifs.forEach { c ->
        val o = plan.centre(c)
        drawCircle(Color(0x5538C7D9), k * .5f, o); drawCircle(Color(0xFFC9B27C), k * .37f, o); drawCircle(Color(0xFF5E9B5B), k * .22f, o + Offset(-k * .04f, -k * .05f))
    }
}

private val TRAIT = Color(0x332FA8C9)
private val TRAIT_FORT = Color(0x779CC9E8)

private fun DrawScope.coordonnees(plan: Plan, mesure: TextMeasurer, viseur: Int?) {
    for (i in 0 until plan.n) for (haut in listOf(true, false)) {
        val vise = viseur != null && i == if (haut) viseur % plan.n else viseur / plan.n
        val style = TextStyle(if (vise) Mer.CYAN else Color(0xFFA3BAD3), (plan.marge * .58f).toSp(), FontWeight.Bold, fontFamily = FontFamily.Monospace)
        val texte = mesure.measure(if (haut) "${'A' + i}" else "${i + 1}", style, softWrap = false)
        val milieu = plan.marge + (i + .5f) * plan.case
        drawText(texte, topLeft = if (haut) Offset(milieu - texte.size.width / 2, (plan.marge - texte.size.height) / 2) else Offset((plan.marge - texte.size.width) / 2, milieu - texte.size.height / 2))
    }
}

private fun DrawScope.coque(plan: Plan, cases: List<Int>, couleur: Color, epave: Boolean = false, choisi: Boolean = false) {
    val r = plan.coque(cases); val rond = CornerRadius(plan.case * .36f)
    drawRoundRect(couleur.copy(alpha = if (epave) .22f else if (choisi) .55f else .34f), r.topLeft, r.size, rond)
    drawRoundRect(if (choisi) Color.White else couleur, r.topLeft, r.size, rond, Stroke(plan.case * if (choisi) .09f else .07f))
    if (!epave) cases.forEach { drawCircle(couleur, plan.case * .1f, plan.centre(it)) }
}

/** Quatre signes différents par la forme et pas seulement par la couleur : anneau, croix, double anneau numéroté, croix sur fond sombre. */
private fun DrawScope.marque(plan: Plan, mesure: TextMeasurer, case: Int, touches: Int, coulee: Boolean) {
    val o = plan.centre(case); val k = plan.case
    fun croix(couleur: Color, r: Float, trait: Float) { drawLine(couleur, o + Offset(-r, -r), o + Offset(r, r), trait, StrokeCap.Round); drawLine(couleur, o + Offset(r, -r), o + Offset(-r, r), trait, StrokeCap.Round) }
    if (touches == 0) { drawCircle(Mer.EAU, k * .22f, o, style = Stroke(k * .07f)); drawCircle(Mer.EAU, k * .07f, o); return }
    if (coulee) drawCircle(Color(0xFF4A0F18), k * .36f, o) else drawCircle(Brush.radialGradient(listOf(Color(0xFFFFC36B), Mer.FEU, Color(0xFFC62838)), o, k * .36f), k * .34f, o)
    if (touches == 1) croix(if (coulee) Mer.FEU else Color.White, k * .13f, k * .08f)
    else {
        drawCircle(Mer.OR, k * .42f, o, style = Stroke(k * .09f))
        val texte = mesure.measure("×$touches", TextStyle(if (coulee) Mer.OR else Mer.FOND, (k * .4f).toSp(), FontWeight.Black, fontFamily = FontFamily.Monospace), softWrap = false)
        drawText(texte, topLeft = o - Offset(texte.size.width / 2f, texte.size.height / 2f))
    }
}

private fun DrawScope.viseur(plan: Plan, case: Int) {
    val o = plan.coin(case); val k = plan.case; val fin = plan.marge + plan.n * k
    drawRect(Mer.CYAN.copy(alpha = .12f), Offset(plan.marge, o.y), Size(fin - plan.marge, k)); drawRect(Mer.CYAN.copy(alpha = .12f), Offset(o.x, plan.marge), Size(k, fin - plan.marge))
    drawRoundRect(Mer.CYAN, o, Size(k, k), CornerRadius(k * .16f), Stroke(k * .11f)); drawCircle(Mer.CYAN, k * .1f, plan.centre(case))
}

/** Balayage du radar et anneaux des impacts multiples, sur leur propre calque : la grille n'est pas redessinée à chaque image. */
@Composable
private fun Vivant(p: PartieNavale, multiples: Set<Int>, radar: Boolean) {
    if (!radar && multiples.isEmpty()) return
    val temps = rememberInfiniteTransition("mer")
    val angle by temps.animateFloat(0f, 360f, infiniteRepeatable(tween(9_000, easing = LinearEasing)), "radar")
    val pouls by temps.animateFloat(.42f, .56f, infiniteRepeatable(tween(900), RepeatMode.Reverse), "pouls")
    Canvas(Modifier.fillMaxSize()) {
        val plan = Plan(size, p.taille)
        if (radar) {
            val rayon = plan.n * plan.case / 2; val milieu = Offset(plan.marge + rayon, plan.marge + rayon)
            (1..3).forEach { drawCircle(Mer.CYAN.copy(alpha = .07f), rayon * it / 3, milieu, style = Stroke(plan.case * .03f)) }
            rotate(angle, milieu) { drawCircle(Brush.sweepGradient(0f to Color.Transparent, .8f to Color.Transparent, 1f to Mer.CYAN.copy(alpha = .16f), center = milieu), rayon, milieu) }
        }
        multiples.forEach { drawCircle(Mer.OR.copy(alpha = .7f), plan.case * pouls, plan.centre(it), style = Stroke(plan.case * .06f)) }
    }
}

/** Gerbe d'eau, explosion, double impact, naufrage ou écho de sonar, avec son annonce. */
@Composable
private fun Effet(p: PartieNavale, e: Evenement, joueurs: Map<String, ProfilJoueur>) {
    val avance = remember(e) { Animatable(if (Decor.anime) 0f else .5f) }
    LaunchedEffect(e) { if (Decor.anime) avance.animateTo(1f, tween(1_700, easing = LinearEasing)) }
    val case = e.tir?.case ?: e.signal?.case
    val touches = e.tir?.touches ?: 0
    if (case != null) Canvas(Modifier.fillMaxSize()) {
        val plan = Plan(size, p.taille); val o = plan.centre(case); val a = avance.value; val k = plan.case; val reste = (1 - a).coerceIn(0f, 1f)
        val teinte = when { e.signal != null -> joueurs[e.signal.joueur]?.couleur ?: Mer.CYAN; touches == 0 -> Mer.EAU; touches > 1 -> Mer.OR; else -> Mer.FEU }
        val portee = if (touches > 1 || e.tir?.coules?.isNotEmpty() == true) 3.6f else if (touches == 1) 2.4f else 1.9f
        if (touches > 0) drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF1C4), teinte, Color.Transparent), o, (k * (.6f + a * portee)).coerceAtLeast(1f)), k * (.6f + a * portee), o, alpha = reste * reste)
        for (i in 0 until if (touches > 1) 4 else 3) { val f = (a * 1.5f - i * .18f).coerceIn(0f, 1f); if (f > 0) drawCircle(teinte.copy(alpha = 1 - f), k * (.3f + f * portee), o, style = Stroke(k * .1f)) }
        val eclats = if (e.signal != null) 0 else if (touches == 0) 8 else 14 * touches.coerceAtMost(2)
        for (i in 0 until eclats) {
            val angle = i * 2 * PI / eclats + i % 3 * .2; val loin = k * a * (portee * .55f + i % 4 * .3f)
            drawCircle((if (i % 2 == 0) teinte else Color.White).copy(alpha = reste), k * .1f * reste + 1f, o + Offset((cos(angle) * loin).toFloat(), (sin(angle) * loin).toFloat()))
        }
    }
    val coules = e.tir?.coules.orEmpty()
    val annonce = when { touches == 2 -> "DOUBLE IMPACT !" to Mer.OR; touches > 2 -> "TRIPLE IMPACT !" to Mer.OR; coules.isNotEmpty() -> "COULÉ !" to Mer.FEU; e.signal?.reaction != null -> e.signal.reaction!! to Mer.CYAN; else -> return }
    val detail = if (e.signal != null) joueurs[e.signal.joueur]?.nom.orEmpty() else coules.joinToString("\n") { "Navire de ${it.cases.size} cases coulé : ${joueurs[it.joueur]?.nom.orEmpty()}" }
    // L'annonce laisse voir la case touchée : elle se place dans l'autre moitié de la grille.
    Box(Modifier.fillMaxSize().padding(d(40, 14)), if (case != null && case / p.taille < p.taille / 2) Alignment.BottomCenter else Alignment.TopCenter) {
        Column(Modifier.clip(RoundedCornerShape(d(30, 16))).background(Mer.FOND.copy(alpha = .93f)).padding(d(44, 18), d(22, 10)), Arrangement.spacedBy(d(6, 3)), Alignment.CenterHorizontally) {
            Mono(annonce.first, t(68, 25), couleur = annonce.second, graisse = 900)
            if (detail.isNotEmpty()) Text(detail, color = Color.White, fontSize = t(32, 15), fontFamily = maison.app.Manrope, fontWeight = FontWeight(700), textAlign = TextAlign.Center)
        }
    }
}
