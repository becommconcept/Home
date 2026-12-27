package maison.app.modules

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Contexte
import maison.app.Corps
import maison.app.Maison
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.t
import maison.regles.Naval
import maison.regles.OrdreNaval
import maison.regles.PartieNavale
import maison.regles.PhaseNavale
import maison.regles.Tir

/** Écran central (HostScreen) : le plateau commun, sans aucun secret. En hauteur ou en largeur, selon la pose de l'écran. */
@Composable
internal fun ColumnScope.PlateauCentral(x: Contexte, p: PartieNavale) {
    val contexte = LocalContext.current
    val prefs = remember { contexte.getSharedPreferences("naval", Context.MODE_PRIVATE) }
    var son by remember { mutableStateOf(prefs.getBoolean("son", true)) }
    val e = evenement(p) { if (son) SonNaval.de(it).jouer() }
    // Le plateau reste affiché tant qu'on joue : la mise en veille reprend une demi-heure après le dernier événement.
    LaunchedEffect(p.version, p.phase, p.coup) {
        val maison = contexte.applicationContext as? Maison ?: return@LaunchedEffect
        if (p.phase == PhaseNavale.PLACEMENT || p.phase == PhaseNavale.COMBAT) repeat(60) { maison.toucher(); delay(30_000) } else maison.toucher()
    }
    val joueurs = joueursNavals(x, p)
    BarreNavale("Mer commune", sousTitre(p), p.code) {
        BoutonRond(if (son) R.drawable.ic_son else R.drawable.ic_son_moins, if (son) "Couper le son" else "Remettre le son", Modifier.alpha(if (son) 1f else .5f)) { son = !son; prefs.edit().putBoolean("son", son).apply() }
        ActionsPartie(x, p)
    }
    if (p.phase == PhaseNavale.SALON) return SalonCentral(x, p)
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = d(40, 12)).padding(bottom = d(28, 12))) {
        val espace = Arrangement.spacedBy(d(22, 12))
        if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(d(34, 14))) {
            Grille(p, joueurs, e, Modifier.fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), espace) { Tour(x, p, joueurs); Scores(x, p, joueurs, Modifier.weight(1.2f)); Historique(p, joueurs, Modifier.weight(1f)) }
        } else {
            val cote = minOf(maxWidth, maxHeight * if (p.joueurs.size > 4) .56f else .6f)
            Column(Modifier.fillMaxSize(), espace, Alignment.CenterHorizontally) {
                Tour(x, p, joueurs)
                Grille(p, joueurs, e, Modifier.size(cote))
                Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(d(24, 12))) { Scores(x, p, joueurs, Modifier.weight(1.25f).fillMaxHeight()); Historique(p, joueurs, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

@Composable
private fun sousTitre(p: PartieNavale) = when (p.phase) {
    PhaseNavale.SALON -> "En attente de joueurs"
    PhaseNavale.PLACEMENT -> "Placement des flottes"
    PhaseNavale.COMBAT -> "Manche ${p.manche}" + (reste(p)?.let { ", $it" } ?: "")
    PhaseNavale.FINIE -> "Partie terminée en ${p.tirs.size} tirs"
}

/** Temps restant d'une partie chronométrée. */
@Composable
internal fun reste(p: PartieNavale): String? {
    val fin = p.finPrevue?.takeIf { p.phase == PhaseNavale.COMBAT } ?: return null
    val secondes by produceState((fin - System.currentTimeMillis()) / 1000, fin) { while (true) { value = (fin - System.currentTimeMillis()) / 1000; delay(1_000) } }
    return "reste %d:%02d".format(secondes.coerceAtLeast(0) / 60, secondes.coerceAtLeast(0) % 60)
}

@Composable
private fun Grille(p: PartieNavale, joueurs: Map<String, ProfilJoueur>, e: Evenement?, modifier: Modifier) = GrilleNavale(p, joueurs, modifier, evenement = e, radar = p.phase != PhaseNavale.FINIE)

@Composable
private fun ColumnScope.SalonCentral(x: Contexte, p: PartieNavale) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = d(48, 20), vertical = d(20, 10)), Arrangement.spacedBy(d(26, 14))) {
        Titre("Joueurs, ${p.joueurs.size} sur ${PartieNavale.MAX}")
        Inscrits(x, p)
        Titre("Réglages")
        ReglagesPartie(x, p)
    }
    Bouton("Lancer la partie", Modifier.fillMaxWidth().padding(d(48, 20), d(24, 12)), fort = true, actif = p.joueurs.size >= 2) { Naval.demander(x.noeud, OrdreNaval.Lancer(p.id, p.version)) }
}

/** Bandeau du haut : qui joue, et l'ordre de passage. */
@Composable
private fun Tour(x: Contexte, p: PartieNavale, joueurs: Map<String, ProfilJoueur>) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(14, 8))) {
    val actif = p.actif?.let(joueurs::get)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(d(30, 16))).background((actif?.couleur ?: Mer.CYAN).copy(alpha = .2f)).padding(d(28, 14), d(16, 8)), Arrangement.spacedBy(d(20, 10)), Alignment.CenterVertically,
    ) {
        if (actif != null) Visage(x, actif.id, d(80, 40))
        Column(Modifier.weight(1f)) {
            Texte(if (p.phase == PhaseNavale.PLACEMENT) "Placez vos flottes sur vos téléphones" else NavalApp.etat(x, p), t(48, 22), graisse = 800, lignes = 1)
            if (p.phase == PhaseNavale.COMBAT) Note(if (p.serie == 0) "Premier tir du tour" else "Touché : un second et dernier tir")
        }
        if (p.phase == PhaseNavale.FINIE) Bouton("Rejouer", fort = true) { Naval.demander(x.noeud, OrdreNaval.Recommencer(p.id, p.version)) }
    }
    if (p.phase == PhaseNavale.COMBAT) Row(horizontalArrangement = Arrangement.spacedBy(d(12, 6)), verticalAlignment = Alignment.CenterVertically) {
        p.ordre.mapNotNull(joueurs::get).forEach { j ->
            val la = j.id == p.actif
            Box(
                Modifier.weight(1f, fill = false).alpha(if (p.elimine(j.id)) .4f else 1f).clip(CircleShape).background(if (la) j.couleur else j.couleur.copy(alpha = .16f)).padding(d(if (p.ordre.size > 4) 14 else 22, 10), d(8, 4)),
            ) { Texte(j.nom, t(if (p.ordre.size > 4) 25 else 28, 13), graisse = 700, couleur = if (la) Mer.FOND else Color.White, lignes = 1) }
        }
    }
}

@Composable
private fun Panneau(titre: String, modifier: Modifier, contenu: @Composable ColumnScope.() -> Unit) =
    Column(modifier.clip(RoundedCornerShape(d(26, 14))).background(Mer.ARDOISE).padding(d(24, 12), d(16, 10)), Arrangement.spacedBy(d(6, 6))) { Note(titre); contenu() }

@Composable
private fun Scores(x: Contexte, p: PartieNavale, joueurs: Map<String, ProfilJoueur>, modifier: Modifier) = Panneau(if (p.phase == PhaseNavale.PLACEMENT) "Joueurs" else "Navires à flot et score", modifier) {
    p.joueurs.forEach { j ->
        val la = p.actif == j.id; val qui = joueurs.getValue(j.id)
        Row(
            Modifier.fillMaxWidth().weight(1f, fill = false).then(if (la) Modifier.border(d(3, 2), qui.couleur, RoundedCornerShape(d(16, 8))) else Modifier).padding(horizontal = d(10, 5), vertical = d(1, 3)).alpha(if (p.elimine(j.id)) .5f else 1f),
            Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(d(22, 11)).clip(CircleShape).background(qui.couleur))
            Texte(qui.nom, t(if (p.joueurs.size > 4) 28 else 32, 15), Modifier.weight(1f), 700, lignes = 1)
            if (p.phase == PhaseNavale.PLACEMENT) Texte(if (j.pret) "Prêt" else "En cours…", t(28, 14), graisse = 700, couleur = if (j.pret) Mer.PRET else c.discret)
            else {
                Pions(p, j.id)
                Mono("${j.score}", t(if (p.joueurs.size > 4) 30 else 36, 17), couleur = if (la) qui.couleur else Color.White)
            }
        }
    }
}

/** Un trait par navire : plein à flot, creux s'il est coulé. */
@Composable
internal fun Pions(p: PartieNavale, joueur: String) {
    val reste = p.aFlot(joueur)
    Row(Modifier.semantics { contentDescription = "$reste navires à flot" }, Arrangement.spacedBy(d(6, 3))) {
        repeat(p.config.flotte.size) { i -> Box(Modifier.size(d(20, 9), d(12, 6)).clip(CircleShape).then(if (i < reste) Modifier.background(Mer.PRET) else Modifier.border(d(2, 1), Mer.FEU, CircleShape))) }
    }
}

@Composable
private fun Historique(p: PartieNavale, joueurs: Map<String, ProfilJoueur>, modifier: Modifier) = Panneau("Derniers tirs", modifier) {
    if (p.tirs.isEmpty()) Note(if (p.phase == PhaseNavale.PLACEMENT) "Le combat commence quand tout le monde est prêt." else "Aucun tir pour l’instant.")
    Column(Modifier.weight(1f).clip(RoundedCornerShape(d(4, 2))).verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(8, 5))) {
        p.tirs.takeLast(12).reversed().forEach { tir ->
            Row(horizontalArrangement = Arrangement.spacedBy(d(12, 7)), verticalAlignment = Alignment.CenterVertically) {
                Mono(p.nom(tir.case).padEnd(3), t(30, 15), couleur = teinte(tir))
                Column(Modifier.weight(1f)) { Texte(joueurs[tir.joueur]?.nom.orEmpty(), t(26, 13), graisse = 700, lignes = 1); Texte(effet(tir, joueurs), t(24, 12), couleur = teinte(tir), lignes = 2) }
            }
        }
    }
}

private fun teinte(t: Tir) = when { t.touches > 1 -> Mer.OR; t.touches == 1 -> Mer.FEU; else -> Mer.EAU }

/** Résultat d'un tir en quelques mots. */
internal fun effet(t: Tir, joueurs: Map<String, ProfilJoueur>): String {
    val base = when { t.touches > 1 -> "impact ×${t.touches}"; t.touches == 1 -> "touché"; else -> "à l’eau" }
    val a = t.a.map { joueurs[it]?.nom.orEmpty() }.takeIf { it.isNotEmpty() && t.coules.isEmpty() }?.joinToString(" et ")
    return if (t.coules.isNotEmpty()) "$base, coule ${t.coules.joinToString(" et ") { joueurs[it.joueur]?.nom.orEmpty() }}" else base + (a?.let { " : $it" } ?: "")
}
