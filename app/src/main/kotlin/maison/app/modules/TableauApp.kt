package maison.app.modules

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import maison.app.BoutonRond
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.ModuleApp
import maison.app.R
import maison.app.c
import maison.app.d
import maison.regles.Tableau
import maison.socle.Module
import maison.socle.Onglet

object TableauApp : ModuleApp {
    override val module = Module("tableau", "Tableau blanc", Onglet.LOISIRS, setOf(Tableau.TYPE))
    override val icone = R.drawable.ic_crayon
    override fun hauteurFixe(x: Contexte) = true

    private val COULEURS = listOf("Noir" to Color(0xFF122033), "Bleu" to Color(0xFF1D5FA8), "Rouge" to Color(0xFFC62F3B), "Vert" to Color(0xFF2E7D4F), "Orange" to Color(0xFFE08A1E), "Violet" to Color(0xFF7A4FB5))
    private val EPAISSEURS = listOf("Trait fin" to 5, "Trait moyen" to 11, "Trait épais" to 24)

    override fun accueil(x: Contexte) = Tableau.traits(x.docs).isNotEmpty()
    override fun nouveautes(x: Contexte) = Tableau.traits(x.docs).filter { x.moi == null || it.texte("auteur") != x.moi }.takeLast(50).map { it.id }.toSet()

    override fun resume(x: Contexte): Pair<String, String> {
        val dernier = Tableau.traits(x.docs).lastOrNull() ?: return "Tableau vide" to "Dessiner ensemble"
        return "Tableau de la famille" to "Dernier trait : ${x.nom(dernier.texte("auteur"))}"
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var couleur by rememberSaveable { mutableIntStateOf(0) }
        var epaisseur by rememberSaveable { mutableIntStateOf(1) }
        var gomme by rememberSaveable { mutableStateOf(false) }
        var vider by rememberSaveable { mutableStateOf(false) }
        val docs = Tableau.traits(x.docs)
        val traits = remember(docs) { docs.associateWith(Tableau::points) }
        val chemins = remember(traits) { traits.map { (t, p) -> Triple(chemin(p), t.nombre("couleur").toInt(), t.nombre("epaisseur").toFloat()) } }
        val enCours = remember { mutableStateListOf<Tableau.Point>() }
        val etat by rememberUpdatedState(traits)
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(d(20, 10)), Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                COULEURS.forEachIndexed { i, (nom, teinte) -> Rond(nom, i == couleur && !gomme, { couleur = i; gomme = false }) { Box(Modifier.size(d(56, 30)).clip(CircleShape).background(teinte)) } }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                EPAISSEURS.forEachIndexed { i, (nom, _) -> Rond(nom, i == epaisseur && !gomme, { epaisseur = i; gomme = false }) { Box(Modifier.size(d(14 + 14 * i, 7 + 7 * i)).clip(CircleShape).background(c.encre)) } }
                BoutonRond(R.drawable.ic_gomme, "Gomme", fort = gomme) { gomme = !gomme }
                val mien = docs.lastOrNull { it.texte("auteur") == x.moi.orEmpty() }
                BoutonRond(R.drawable.ic_annuler, "Annuler mon dernier trait", Modifier.alpha(if (mien == null) .4f else 1f)) { mien?.let { Tableau.effacer(x.noeud, listOf(it)) } }
                BoutonRond(R.drawable.ic_corbeille, "Tout effacer", Modifier.alpha(if (docs.isEmpty()) .4f else 1f)) { if (docs.isNotEmpty()) vider = true }
            }
            Box(Modifier.weight(1f).padding(bottom = d(10, 6)), Alignment.TopCenter) {
                Canvas(
                    Modifier.aspectRatio(Tableau.LARGEUR / Tableau.HAUTEUR).clip(RoundedCornerShape(d(36, 20))).background(Color.White)
                        .semantics { contentDescription = "Tableau blanc" }
                        .pointerInput(x.noeud, gomme, couleur, epaisseur) {
                            fun point(o: Offset) = Tableau.Point((o.x / size.width * Tableau.LARGEUR).coerceIn(0f, Tableau.LARGEUR), (o.y / size.height * Tableau.HAUTEUR).coerceIn(0f, Tableau.HAUTEUR))
                            fun gommer(o: Offset) = Tableau.effacer(x.noeud, Tableau.touches(etat, point(o)))
                            awaitEachGesture {
                                val doigt = awaitFirstDown()
                                doigt.consume()
                                enCours.clear()
                                if (gomme) gommer(doigt.position) else enCours += point(doigt.position)
                                while (true) {
                                    val e = awaitPointerEvent().changes.find { it.id == doigt.id } ?: break
                                    e.consume()
                                    if (gomme) gommer(e.position) else {
                                        // Points intermédiaires : un geste rapide reste arrondi.
                                        e.historical.forEach { enCours += point(it.position) }
                                        enCours += point(e.position)
                                    }
                                    if (!e.pressed) break
                                }
                                if (!gomme) Tableau.tracer(x.noeud, enCours.toList(), couleur, EPAISSEURS[epaisseur].second, x.moi, System.currentTimeMillis())
                                enCours.clear()
                            }
                        },
                ) {
                    scale(size.width / Tableau.LARGEUR, Offset.Zero) {
                        chemins.forEach { (p, teinte, large) -> trait(p, teinte, large) }
                        if (enCours.isNotEmpty()) trait(chemin(enCours), couleur, EPAISSEURS[epaisseur].second.toFloat())
                    }
                }
            }
        }
        if (vider) Confirmer("Effacer tout le tableau ?", "Il sera vide pour toute la famille.", "Tout effacer", { vider = false }) { Tableau.effacer(x.noeud, docs) }
    }

    private fun DrawScope.trait(p: Path, couleur: Int, large: Float) =
        drawPath(p, COULEURS[couleur.coerceIn(COULEURS.indices)].second, style = Stroke(large, cap = StrokeCap.Round, join = StrokeJoin.Round))

    private fun chemin(p: List<Tableau.Point>) = Path().apply {
        if (p.isEmpty()) return@apply
        moveTo(p[0].x, p[0].y)
        // Un simple point reste visible grâce aux bouts arrondis.
        if (p.size == 1) lineTo(p[0].x + .1f, p[0].y)
        for (i in 1 until p.size) lineTo(p[i].x, p[i].y)
    }

    @Composable
    private fun Rond(nom: String, choisi: Boolean, clic: () -> Unit, contenu: @Composable () -> Unit) = Box(
        Modifier.size(d(88, 48)).clip(CircleShape).background(if (choisi) c.doux else c.carte)
            .then(if (choisi) Modifier.border(d(5, 3), c.fort, CircleShape) else Modifier)
            .clickable(onClickLabel = nom, role = Role.RadioButton, onClick = clic).semantics { contentDescription = nom },
        Alignment.Center,
    ) { contenu() }
}
