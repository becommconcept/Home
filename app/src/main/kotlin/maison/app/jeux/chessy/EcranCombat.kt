package maison.app.jeux.chessy

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role as Fonction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Interieure
import maison.app.LocalInterieure
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.jeux.commun.Bandeau
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.BoutonSon
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.rememberSon
import maison.app.t
import maison.jeux.chessy.Action
import maison.jeux.chessy.Affrontement
import maison.jeux.chessy.Arene
import maison.jeux.chessy.Conduite
import maison.jeux.chessy.Parties
import maison.jeux.chessy.Pas
import maison.jeux.chessy.Boss
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Combattant
import maison.jeux.chessy.Defense
import maison.jeux.chessy.Duel
import maison.jeux.chessy.Fait
import maison.jeux.chessy.Fait.Genre
import maison.jeux.chessy.GesteChessy
import maison.jeux.chessy.Heros
import maison.jeux.chessy.Objet
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.RoleChessy
import maison.jeux.chessy.StatChessy
import maison.jeux.chessy.Zombie
import maison.jeux.chessy.competence

// Places des personnages dans le décor, dessiné sur 390 × 660. Les premiers sont devant.
private const val LARGE = 390f
private const val HAUT = 660f
private const val PIED = 492f
private val HEROS = listOf(Offset(112f, 462f), Offset(152f, 392f), Offset(66f, 372f), Offset(112f, 322f))
private val ZOMBIES = listOf(Offset(286f, 446f), Offset(232f, 384f), Offset(318f, 362f), Offset(226f, 318f), Offset(292f, 300f), Offset(250f, 262f), Offset(318f, 256f), Offset(240f, 226f))
private val PEINTURES = listOf(Color(0xFFE23B3B), Color(0xFF2F6FE0), Color(0xFFF4C22B), Color(0xFF2FA866), Color(0xFFE86BB0))
/** À plus de cinq, tout le monde se serre. */
private val HEROS_FOULE = listOf(Offset(98f, 474f), Offset(146f, 410f), Offset(46f, 396f), Offset(100f, 340f))
private val ZOMBIES_FOULE = listOf(Offset(298f, 468f), Offset(228f, 424f), Offset(344f, 402f), Offset(274f, 372f), Offset(208f, 350f), Offset(326f, 334f), Offset(258f, 308f), Offset(202f, 288f))

/** Un personnage à l'écran. Ses PV suivent ce qui est montré, et non le combat, qui a toujours un temps d'avance. */
private class Figure(val c: Combattant, val pied: Offset, grossi: Float) {
    val taille = (88 + (pied.y - 240) * .36f) * grossi
    val pas = Animatable(Offset.Zero, Offset.VectorConverter)
    val choc = Animatable(0f)
    val presence = Animatable(if (c.vivant) 1f else 0f)
    var pv by mutableFloatStateOf(c.pv.toFloat())
    var role by mutableStateOf(c.role)
    var pvMax by mutableFloatStateOf(c.pvMax.toFloat())
    var etats by mutableStateOf(emptyList<String>())
    val coeur get() = Offset(pied.x, pied.y - taille * .45f)

    fun relire() {
        etats = buildList {
            if (c.charge) add("va frapper fort"); if (c.provoque > 0) add("provoque"); if (c.garde) add("en garde"); if (c.pret) add("prêt"); if (c.riposte) add("riposte"); if (c.forteresse) add("forteresse")
            if (c.rempart > 0) add("rempart"); if (c.marque > 0) add("marqué"); if (c.saigne > 0) add("saigne"); if (c.poison > 0) add("poison"); if (c.regenere > 0) add("régénère")
        }.take(2)
    }
}

private class Nombre(val texte: String, val couleur: Color, val lieu: Offset, val fort: Boolean)
private class Trait(val de: Offset, val vers: Offset, val couleur: Color, val fleche: Boolean) { val avance = Animatable(0f) }

/** Ce que le joueur a devant lui : la scène, et le panneau du bas qui change selon le moment. */
private class Scene(val a: Affrontement, val commun: Commun?, private val vibrer: (Boolean) -> Unit) {
    var figures by mutableStateOf(emptyList<Figure>()); private set
    val nombres = mutableStateListOf<Nombre>()
    var trait by mutableStateOf<Trait?>(null)
    var annonce by mutableStateOf<String?>(null)
    var vitesse by mutableIntStateOf(1)
    var auto by mutableStateOf(false)
    var cible by mutableIntStateOf(-1)
    var acteur by mutableStateOf<Combattant?>(null)
    /** Vague repoussée, avec l'objet trouvé : on attend que le joueur continue ou se retire. */
    var pause by mutableStateOf<Pause?>(null)
    var choix by mutableStateOf<CompletableDeferred<GesteChessy>?>(null)
    var tour by mutableIntStateOf(0)
    var titre by mutableStateOf(""); private set

    /** Le joueur dont on attend le geste, quand ce n'est pas celui de ce téléphone. */
    var attendu by mutableStateOf<String?>(null)
    /** Nombre de pas du combat commun déjà montrés. */
    private var rang = 0
    /** À l'arène, chacun voit son camp à gauche. */
    fun adverse(c: Combattant) = c.ennemi != a.moi.ennemi

    class Pause(val objet: Objet?, val suite: CompletableDeferred<Boolean>)

    fun installer() {
        val l = a.combat.tous; val foule = l.size > 5; val rangs = intArrayOf(0, 0)
        figures = l.map { c ->
            val loin = adverse(c); val place = if (a is Boss && loin) Offset(268f, 440f) else if (l.size == 2 && a !is Defense) if (loin) Offset(292f, 418f) else Offset(104f, 446f) else (if (loin) if (foule) ZOMBIES_FOULE else ZOMBIES else if (foule) HEROS_FOULE else HEROS)[rangs[if (loin) 1 else 0]++]
            Figure(c, place, (if (c.zombie == Zombie.COLOSSE) 1.65f else if (c.zombie == Zombie.PICAZOMBIE) 1.9f else 1f) * if (foule) .8f else 1f)
        }
        titre = when (a) { is Defense -> "Vague ${a.vagues + 1}"; is Boss -> "Picazombie"; is Duel, is Arene -> "Arène" }
    }

    private suspend fun attendre(ms: Int) = delay((ms / vitesse).toLong())
    private fun duree(ms: Int) = tween<Float>(ms / vitesse)
    private fun figure(place: Int) = figures.getOrNull(place)

    /** Retour dans un combat commun, ou retard sur les autres : ce qui est déjà joué n'est pas remontré. Faux si le combat s'est arrêté. */
    private fun rattraper(): Boolean {
        val pas = commun?.pas() ?: return true; if (pas.size - rang <= if (rang == 0) 0 else RETARD) return true
        val suite = Conduite(a); while (rang < pas.size) suite.poser(pas[rang++])
        cible = -1; installer(); return pas.last().encore
    }

    /** Le pas suivant du combat commun. `proposer` : ce que ce joueur a à décider, s'il en est chargé. Les autres relancent celui qui ne répond plus. */
    private suspend fun suivant(commun: Commun, proposer: (suspend () -> Pas)?): Pas? = coroutineScope {
        val r = rang
        val a = launch {
            if (proposer != null) commun.jouer(r, proposer())
            else { delay(Parties.PATIENCE + commun.rang * 2_000L); while (true) { commun.presser(r); delay(10_000) } }
        }
        commun.attendre(r).also { a.cancel(); choix = null; if (it != null) rang++ }
    }

    /** Joue le combat jusqu'à sa fin ou jusqu'à la retraite. Reprend où il en était si l'écran a été recréé. */
    suspend fun derouler() {
        installer(); if (!rattraper()) return; annoncer(titre, 700); attendre(500)
        while (true) {
            if (!rattraper()) break
            val issue = a.combat.issue
            if (issue == false || issue == true && a !is Defense) break
            if (issue == true) {
                val d = a as Defense; val objet = d.gagner(); figures.forEach { it.pv = it.c.pv.toFloat(); it.relire(); if (it.c.vivant) it.presence.snapTo(1f) }
                acteur = null; val p = Pause(objet, CompletableDeferred()); pause = p
                val encore = if (commun != null) suivant(commun, if (commun.chef == commun.moi) ({ Pas(null, if (auto) true else p.suite.await()) }) else null)?.encore == true
                else if (auto) { annoncer("Vague ${d.vagues} repoussée", 900); attendre(900); true } else p.suite.await()
                pause = null; if (!encore) break
                d.continuer(); installer(); annoncer(titre, 700); attendre(500); continue
            }
            val debut = mutableListOf<Fait>(); val c = a.prochain(debut); montrer(debut); if (c == null) continue
            acteur = c; tour++
            suspend fun choisir(): GesteChessy {
                if (a.combat.cibles(c).none { it.place == cible }) cible = a.combat.plusFaible(c).place
                val g = if (auto) { attendre(260); a.combat.conseil(c) } else CompletableDeferred<GesteChessy>().let { choix = it; it.await() }
                choix = null; return g
            }
            val qui = a.joueur(c)
            val faits = if (commun != null && qui != null) {
                attendu = qui.nom.takeIf { c !== a.moi }
                val g = suivant(commun, if (c === a.moi) ({ Pas(choisir()) }) else null)?.geste; attendu = null
                a.jouer(g ?: break, c)
            } else if (c === a.moi) a.jouer(choisir()) else { attendre(220); a.laisserJouer(c) }
            montrer(faits); attendre(120)
        }
        acteur = null; attendre(500)
    }
    private companion object { const val RETARD = 6 }

    private fun annoncer(texte: String, ms: Int) { annonce = texte; finAnnonce = System.currentTimeMillis() + ms / vitesse }
    private var finAnnonce = 0L
    suspend fun effacerAnnonce() { while (annonce != null) { delay(max(30L, finAnnonce - System.currentTimeMillis())); if (System.currentTimeMillis() >= finAnnonce) annonce = null } }

    private fun nombre(place: Int, texte: String, couleur: Color, fort: Boolean = false) { figure(place)?.let { nombres += Nombre(texte, couleur, it.coeur + Offset(Random.nextInt(-12, 13).toFloat(), -it.taille * .3f), fort) } }

    /** Le coup part : une flèche ou une lueur traverse la scène, ou l'attaquant s'élance. */
    private suspend fun CoroutineScope.partir(f: Fait) {
        val de = figure(f.de) ?: return; val vers = figure(f.vers) ?: return
        if (f.tir) {
            val zombie = de.c.zombie != null; val soigneur = de.c.soin > 0
            val t = Trait(de.coeur, vers.coeur, if (de.c.zombie == Zombie.PICAZOMBIE) PEINTURES.random() else if (zombie) Color(0xFFA8E23A) else if (soigneur) Color(0xFF8FF5D2) else Color(0xFFF1E4BE), !zombie && !soigneur); trait = t
            t.avance.animateTo(1f, duree(230)); trait = null
        } else {
            launch { de.pas.animateTo((vers.pied - de.pied) * .62f, tween(190 / vitesse)); de.pas.animateTo(Offset.Zero, tween(220 / vitesse)) }
            attendre(190)
        }
    }

    private suspend fun montrer(faits: List<Fait>) = coroutineScope {
        for (f in faits) when (f.genre) {
            Genre.ROLE -> { figure(f.vers)?.let { g -> g.role = f.role; g.pvMax = g.c.pvMax.toFloat(); g.pv = f.pv.toFloat(); launch { g.choc.snapTo(1f); g.choc.animateTo(0f, duree(300)) } }; nombre(f.vers, f.texte, Mer.CYAN, true); vibrer(false); attendre(350) }
            Genre.ACTION -> { annoncer(f.texte, 800); attendre(330) }
            Genre.ANNONCE -> { annoncer(f.texte, 1500); figure(f.de)?.relire(); vibrer(true); attendre(850) }
            Genre.ETAT -> { nombre(f.vers, f.texte, Mer.EAU); figure(f.vers)?.relire(); attendre(380) }
            Genre.COUP, Genre.SAIGNEMENT, Genre.POISON -> {
                if (f.genre == Genre.COUP) partir(f)
                val g = figure(f.vers) ?: continue
                nombre(f.vers, (if (f.critique) "Critique " else "") + "−${f.valeur}" + if (f.bloque) " bloqué" else "", when { f.genre == Genre.POISON -> Color(0xFFC6F55A); f.genre == Genre.SAIGNEMENT -> Color(0xFFFF9A8A); f.critique -> Mer.OR; else -> Color.White }, f.critique)
                g.pv = f.pv.toFloat(); if (g.c === a.moi || f.critique) vibrer(f.mort)
                launch { g.choc.snapTo(1f); g.choc.animateTo(0f, duree(240)) }
                if (f.mort) { launch { g.presence.animateTo(0f, duree(420)) }; attendre(170) }
                attendre(250)
            }
            Genre.SOIN -> { nombre(f.vers, "+${f.valeur}", Mer.PRET); figure(f.vers)?.let { it.pv = f.pv.toFloat(); if (it.presence.value < 1f) launch { it.presence.animateTo(1f, duree(250)) } }; attendre(320) }
            Genre.ESQUIVE -> { partir(f); nombre(f.vers, "Esquive", Mer.EAU); figure(f.vers)?.let { g -> launch { g.pas.animateTo(Offset(if (adverse(g.c)) 22f else -22f, 0f), tween(140 / vitesse)); g.pas.animateTo(Offset.Zero, tween(140 / vitesse)) } }; attendre(300) }
            Genre.PARADE, Genre.MUR -> { partir(f); nombre(f.vers, if (f.genre == Genre.PARADE) "Paré !" else "Bloqué !", Mer.OR); attendre(300) }
        }
        figures.forEach { it.relire() }
    }
}

/** Le combat, puis son bilan. `fermer(vrai)` ouvre ensuite la fiche du héros. */
@Composable
internal fun ColumnScope.EcranCombat(x: Contexte, h: Heros, a: Affrontement, commun: Commun?, fermer: (Boolean) -> Unit) {
    val son = rememberSon("chessy"); val vue = LocalView.current
    val s = remember(a) { Scene(a, commun) { fort -> if (son.actif) vue.performHapticFeedback(if (fort) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP) } }
    var quitter by rememberSaveable { mutableStateOf(false) }
    // Le héros d'avant et celui d'après : la demande est partie, le bilan ne dépend plus d'elle.
    var bilan by remember(a) { mutableStateOf<Pair<Heros, Heros>?>(null) }
    fun finir() {
        // À plusieurs, la part de chacun se prend une fois que l'écran central a constaté la fin.
        if (commun != null) return fermer(false)
        if (bilan != null) return
        val jour = x.aujourdhui.toEpochDay(); val d = a.depart
        val ordre = when (a) {
            is Defense -> OrdreChessy.Defendre(d.version, jour, a.foyer, a.allies, a.gestes, a.vagues, a.debut, a.effets)
            is Boss -> OrdreChessy.Combattre(d.version, jour, a.foyer, a.allies, a.gestes, a.debut, a.effets)
            is Duel -> OrdreChessy.Affronter(d.version, jour, a.foyer, a.adversaire, a.stat, a.gestes, a.debut, a.effets)
            is Arene -> return
        }
        Chessy.demander(x.noeud, ordre); bilan = d to (Chessy.appliquer(d, ordre, x.moi.orEmpty()) ?: h)
    }
    LaunchedEffect(a, bilan == null) { if (bilan == null) { s.derouler(); finir() } }
    LaunchedEffect(s.annonce) { s.effacerAnnonce() }
    bilan?.let { (avant, apres) -> BackHandler { fermer(false) }; return Bilan(a, avant, apres, fermer) }

    BackHandler { quitter = true }
    CompositionLocalProvider(LocalInterieure provides Interieure(retour = { quitter = true })) {
        val nombre = a.combat.tous.count(s::adverse)
        BarreJeu(s.titre, (when (a) { is Duel -> "Contre ${a.adversaire.nom}"; is Arene -> contre(a); is Boss -> "Niveau ${a.foyer.niveau}"; is Defense -> "${pluriel(nombre, "zombie")}, niveau ${a.foyer.niveau}" }) + if (a.galette) ", galette +10 %" else "", retour = false) {
            Bouton("×${s.vitesse}", petit = true) { s.vitesse = if (s.vitesse == 4) 1 else s.vitesse * 2 }
            Bouton("Auto", petit = true, fort = s.auto) {
                s.auto = !s.auto
                // Le combat attend peut-être déjà le joueur : l'application répond alors à sa place.
                if (s.auto) { s.acteur?.takeIf { it === a.moi }?.let { s.choix?.complete(a.combat.conseil(it)) }; s.pause?.suite?.complete(true) }
            }
            BoutonSon(son)
        }
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(), Alignment.TopCenter) { Plateau(s, maxWidth, maxHeight) }
    Column(Modifier.fillMaxWidth().background(Mer.ARDOISE).padding(12.dp, 10.dp), Arrangement.spacedBy(8.dp)) {
        val p = s.pause
        if (p != null && !s.auto) EntreVagues(x, a as Defense, p, commun) else Commandes(s) { quitter = true }
    }
    if (quitter) Confirmer("Quitter le combat ?", if (commun != null) "L’application jouera pour vous. Vous aurez votre part à la fin du combat." else when (a) { is Duel, is Arene -> "Un duel abandonné ne rapporte rien."; is Boss -> "Mme Picazombie ne reviendra que demain, et vous ne gagnerez rien."; is Defense -> "Les vagues déjà repoussées comptent. Celle-ci sera perdue." }, "Quitter", { quitter = false }) { quitter = false; commun?.quitter(); finir() }
}

@Composable
private fun Plateau(s: Scene, large: Dp, haut: Dp) {
    val u = min(large.value, 480f) / LARGE; val monte = min(0f, haut.value - PIED * u)
    Box(Modifier.requiredSize((LARGE * u).dp, haut)) {
        Image(painterResource(if (s.a is Duel || s.a is Arene) R.drawable.chessy_arene else R.drawable.chessy_defense), null, Modifier.align(Alignment.TopStart).offset(y = monte.dp).wrapContentHeight(Alignment.Top, unbounded = true).size((LARGE * u).dp, (HAUT * u).dp), contentScale = ContentScale.FillBounds)
        s.figures.forEach { f -> key(f) { Personnage(s, f, u, monte) } }
        s.trait?.let { t -> Canvas(Modifier.fillMaxSize().zIndex(100f)) {
            fun lieu(o: Offset) = Offset(o.x * u, o.y * u + monte) * density
            val de = lieu(t.de); val ici = de + (lieu(t.vers) - de) * t.avance.value
            if (t.fleche) { val l = (lieu(t.vers) - de).let { it / max(1f, it.getDistance()) } * (34f * density); drawLine(t.couleur, ici - l, ici, 3.dp.toPx(), StrokeCap.Round); drawCircle(Color.White, 3.5.dp.toPx(), ici) }
            else { drawCircle(t.couleur.copy(alpha = .35f), 13.dp.toPx(), ici); drawCircle(t.couleur, 7.dp.toPx(), ici) }
        } }
        s.nombres.forEach { n -> key(n) { Envol(n, u, monte) { s.nombres.remove(n) } } }
        s.annonce?.let { Box(Modifier.align(Alignment.TopCenter).padding(top = 18.dp).zIndex(120f).clip(RoundedCornerShape(16.dp)).background(Mer.FOND.copy(alpha = .92f)).semantics { liveRegion = LiveRegionMode.Polite }.padding(18.dp, 9.dp)) { Texte(it, t(40, 20), graisse = 800, lignes = 1) } }
    }
}

@Composable
private fun BoxScope.Personnage(s: Scene, f: Figure, u: Float, monte: Float) {
    val taille = f.taille * u; val loin = s.adverse(f.c); val cible = loin && s.choix != null && s.cible == f.c.place; val joue = s.acteur === f.c
    val vivant = f.pv > 0; val miroir = loin && f.c.role != null
    Box(
        Modifier.offset((f.pied.x * u - taille / 2).dp, (f.pied.y * u - taille * .89f + monte).dp).size(taille.dp).zIndex(f.pied.y / 10)
            .then(if (loin && vivant) Modifier.clickable(role = Fonction.Button, onClickLabel = "Viser") { s.cible = f.c.place } else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = "${f.c.nom}, ${Math.round(f.pv)} PV sur ${Math.round(f.pvMax)}" + (if (cible) ", visé" else "") + f.etats.joinToString("") { ", $it" } },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val o = Offset(size.width * .22f, size.height * .84f); val z = Size(size.width * .56f, size.height * .11f)
            if (vivant) { drawOval(Color.Black.copy(alpha = .42f), o, z); if (cible || joue) { val c = if (cible) Mer.OR else Mer.CYAN; drawOval(c.copy(alpha = .4f), o, z); drawOval(c, o, z, style = Stroke(3.dp.toPx())) } }
        }
        Image(painterResource(image(f.c, f.role)), null, Modifier.fillMaxSize().graphicsLayer {
            translationX = f.pas.value.x * u * density + f.choc.value * 7 * density; translationY = f.pas.value.y * u * density
            transformOrigin = TransformOrigin(.5f, .89f); rotationZ = (1 - f.presence.value) * if (loin) 70f else -70f; alpha = f.presence.value; if (miroir) scaleX = -1f
        }, colorFilter = if (f.choc.value > .02f) (f.choc.value * .6f).let { ColorFilter.lighting(Color.White, Color(it, it, it)) } else null)
        if (vivant) Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            // À plusieurs, on doit savoir qui est qui.
            if (s.commun != null) s.a.joueur(f.c)?.let { Texte(if (f.c === s.a.moi) "Vous" else it.nom, t(24, 12), graisse = 800, couleur = if (f.c === s.a.moi) Mer.CYAN else Color.White, lignes = 1) }
            Texte(f.etats.joinToString(), t(24, 12), graisse = 800, couleur = Color.White, lignes = 1)
            Box(Modifier.width((taille * .5f).dp).height(8.dp).clip(CircleShape).background(Mer.FOND).padding(1.5.dp)) {
                Box(Modifier.fillMaxWidth((f.pv / f.pvMax).coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(if (loin) Color(0xFFFF7A5C) else Mer.PRET))
            }
        }
    }
}

/** Dégâts et soins, qui montent et s'effacent. */
@Composable
private fun Envol(n: Nombre, u: Float, monte: Float, fini: () -> Unit) {
    val v = remember { Animatable(0f) }
    LaunchedEffect(Unit) { v.animateTo(1f, tween(850)); fini() }
    Box(Modifier.offset((n.lieu.x.coerceIn(60f, LARGE - 60f) * u - 80).dp, (n.lieu.y * u + monte - 14 - 42 * v.value).dp).width(160.dp).zIndex(110f).alpha(min(1f, 2.2f * (1 - v.value))), Alignment.Center) {
        // Un double sombre décalé garde le nombre lisible sur tous les décors.
        Texte(n.texte, if (n.fort) t(56, 27) else t(48, 22), Modifier.offset(1.5.dp, 2.dp), 800, Mer.FOND, 1); Texte(n.texte, if (n.fort) t(56, 27) else t(48, 22), Modifier, 800, n.couleur, 1)
    }
}

@Composable
private fun Commandes(s: Scene, quitter: () -> Unit) {
    val a = s.a; val moi = a.moi; val attend = s.choix != null
    val ordre = remember(s.tour, s.figures) { listOfNotNull(s.acteur) + a.combat.ordre(4) }.take(5)
    var changer by remember(s.tour) { mutableStateOf(false) }
    Row(Modifier.semantics { contentDescription = "Ordre des tours : ${ordre.joinToString { it.nom }}" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        ordre.take(4).forEachIndexed { i, c ->
            Box(Modifier.size(if (i == 0) 44.dp else 36.dp).clip(CircleShape).background(if (i == 0) Mer.CYAN else if (s.adverse(c)) Color(0xFF5E7A48) else Color(0xFF3E6096)), Alignment.TopCenter) { Image(painterResource(image(c)), null, Modifier.requiredSize(86.dp).offset(y = 16.dp)) }
        }
        Spacer(Modifier.weight(1f))
        val repos = remember(s.tour, attend) { moi.bascule }
        Bouton(if (repos > 0) "Rôle, dans $repos" else "Rôle", petit = true, actif = attend && repos == 0) { changer = true }
        BoutonRond(R.drawable.ic_fermer, "Quitter le combat", clic = quitter)
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Corps(if (attend) "À vous de jouer" else s.attendu?.let { "$it réfléchit" } ?: s.acteur?.let { if (it === moi) "À vous" else "${it.nom} joue" } ?: "…", graisse = 800)
            val vise = s.figures.find { it.c.place == s.cible && s.adverse(it.c) }
            Note("${entier((s.figures.find { it.c === moi }?.pv ?: 0f).toDouble())} PV sur ${entier(moi.pvMax)}" + if (attend && vise != null) ", vous visez ${vise.c.nom}" else "")
        }
        val energie = remember(s.tour, attend) { moi.energie }
        Row(Modifier.semantics { contentDescription = "Énergie : $energie sur 5" }, Arrangement.spacedBy(4.dp)) { for (i in 1..5) Box(Modifier.size(11.dp, 19.dp).clip(RoundedCornerShape(4.dp)).background(if (i <= energie) Mer.OR else Mer.COULEURS.doux)) }
        if (a !is Duel && a !is Arene) Bouton("Potion", petit = true, actif = attend && a.combat.peut(moi, Action.POTION)) { s.choix?.complete(GesteChessy(Action.POTION)) }
    }
    listOf(listOf(Action.ATTAQUE, Action.GARDE, Action.ESQUIVER), listOf(Action.SIGNATURE, Action.AVANCEE, Action.ULTIME)).forEach { rang ->
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { rang.forEach { g ->
            val c = moi.role?.let { competence(it, g) }
            val (nom, effet) = when {
                c != null -> c.nom to if (!moi.sait(g)) "à apprendre" else "${c.energie} énergies"
                g == Action.ATTAQUE -> "Attaque" to "env. ${a.combat.estimer(moi)}, +1 én."
                g == Action.GARDE -> "Garde" to "blocage +30"
                else -> "Esquiver" to "esquive +20"
            }
            BoutonGeste(nom, effet, c != null, attend && a.combat.peut(moi, g), Modifier.weight(1f)) { s.choix?.complete(GesteChessy(g, s.cible)) }
        } }
    }
    if (changer && attend) AlertDialog({ changer = false }, confirmButton = { Bouton("Annuler") { changer = false } }, title = { Titre("Changer de rôle") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { RoleChessy.entries.forEach { r -> Portrait(r, moi.avatar, r.nom, r == moi.role, Modifier.weight(1f)) { if (a.combat.peutChanger(moi, r)) { changer = false; s.choix?.complete(GesteChessy(Action.CHANGER, role = r)) } } } }
            Note("Vous gardez votre tour et gagnez 1 énergie. Il faudra ensuite attendre votre troisième tour pour changer encore.")
        }
    })
}

@Composable
private fun BoutonGeste(nom: String, effet: String, competence: Boolean, actif: Boolean, modifier: Modifier, clic: () -> Unit) = Column(
    modifier.heightIn(min = 58.dp).clip(RoundedCornerShape(14.dp)).background(if (!actif) Mer.COULEURS.carteBas else if (competence) Color(0xFFC8372E) else Mer.COULEURS.trait).clickable(actif, role = Fonction.Button, onClick = clic).padding(10.dp, 8.dp), Arrangement.Center,
) {
    Texte(nom, t(30, 15), graisse = 800, couleur = if (actif) Color.White else Mer.COULEURS.discret, lignes = 1)
    Texte(effet, t(24, 12), graisse = 700, couleur = if (actif) Color.White else Mer.COULEURS.discret, lignes = 1)
}

@Composable
private fun EntreVagues(x: Contexte, d: Defense, p: Scene.Pause, commun: Commun?) {
    Titre("Vague ${d.vagues} repoussée")
    p.objet?.let { LigneObjet(d.depart, it, false) }
    Corps("Vous reprenez des forces : ${entier(d.moi.pv)} PV sur ${entier(d.moi.pvMax)}." + if (d.comptee) " ${entier(d.gains.pieces.toDouble())} pièces gagnées." else "")
    // L'hôte décide. S'il part, le joueur suivant prend le relais.
    val chef = commun?.let { Parties.partie(x.docs, it.id)?.chef }
    if (commun != null && chef != null && chef != commun.moi) return Note("${x.nom(chef)} décide de la suite.")
    Bouton("Tenir la vague ${d.vagues + 1}", Modifier.fillMaxWidth(), fort = true) { p.suite.complete(true) }
    Bouton("Se retirer avec les gains", Modifier.fillMaxWidth()) { p.suite.complete(false) }
}

private fun contre(a: Arene) = "Contre " + a.combat.tous.filter { it.ennemi != a.moi.ennemi }.joinToString { it.nom }

@Composable
internal fun ColumnScope.Bilan(a: Affrontement, avant: Heros, apres: Heros, fermer: (Boolean) -> Unit) {
    val butin = when (a) { is Defense -> a.gains.butin; is Boss -> if (a.combat.issue == true) listOf(a.butin) else emptyList(); is Duel, is Arene -> emptyList() }; val comptee = when (a) { is Defense -> a.comptee; is Duel -> a.comptee; is Arene -> a.comptee; is Boss -> avant.boss != apres.boss }
    val titre = when { a is Defense -> if (a.combat.issue == false) "La maison est envahie" else "Retraite réussie"; a is Boss -> if (a.combat.issue == true) "Mme Picazombie est vaincue" else if (a.combat.issue == false) "Elle a repeint la maison" else "Combat abandonné"; a.gagne == true -> if (a is Arene) "Combat gagné" else "Duel gagné"; a.gagne == false -> if (a is Arene) "Combat perdu" else "Duel perdu"; else -> if (a is Arene) "Combat arrêté" else "Duel abandonné" }
    CompositionLocalProvider(LocalInterieure provides Interieure(retour = { fermer(false) })) { BarreJeu(titre, when (a) { is Defense -> "${pluriel(a.vagues, "vague")} ${if (a.vagues > 1) "repoussées" else "repoussée"}"; is Duel -> "Contre ${a.adversaire.nom}"; is Arene -> contre(a); is Boss -> if (a.combat.issue == true) "${pluriel(apres.tableaux, "victoire")} contre elle" else "Elle reviendra demain" }) }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp)) {
        Image(painterResource(if (a is Boss && a.combat.issue != true) R.drawable.chessy_picazombie else image(apres.role, apres.avatar)), null, Modifier.align(Alignment.CenterHorizontally).size(170.dp))
        if (apres.niveau > avant.niveau) Bandeau("Niveau ${apres.niveau} atteint", Mer.OR)
        if (apres.pointsLibres > avant.pointsLibres) Bandeau("${pluriel(apres.pointsLibres, "point")} de talent à placer", Mer.OR)
        if (a is Defense && a.vagues > avant.record) Bandeau("Nouveau record : ${pluriel(a.vagues, "vague")}", Mer.PRET)
        if (!comptee) Note("Combat libre : il ne rapporte ni expérience, ni pièces, ni équipement.")
        StatChessy.entries.forEach { st ->
            val m = avant.maitrises.getValue(st); val n = apres.maitrises.getValue(st)
            if (m != n) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Corps(st.nom, graisse = 700); Corps(if (n.rang > m.rang) "rang ${n.rang}, +${n.rang - m.rang}" else "${entier(n.xp)} sur ${entier(n.cout)} vers le rang ${n.rang + 1}", couleur = if (n.rang > m.rang) Mer.PRET else Mer.COULEURS.discret) }
        }
        if (apres.pieces > avant.pieces) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Corps("Pièces", graisse = 700); Corps("+${entier((apres.pieces - avant.pieces).toDouble())}") }
        if (butin.isNotEmpty()) { Titre("Trouvé"); butin.forEach { LigneObjet(avant, it, true) } }
        Espace(12, 8)
    }
    Column(Modifier.fillMaxWidth().padding(14.dp, 10.dp), Arrangement.spacedBy(8.dp)) {
        if (butin.isNotEmpty()) Bouton("Voir mon équipement", Modifier.fillMaxWidth(), fort = true) { fermer(true) }
        Bouton("Rentrer à la maison", Modifier.fillMaxWidth(), fort = butin.isEmpty()) { fermer(false) }
    }
}
