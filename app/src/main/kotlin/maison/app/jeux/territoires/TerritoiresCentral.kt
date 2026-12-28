package maison.app.jeux.territoires

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import maison.app.Bouton
import maison.app.Contexte
import maison.app.Decor
import maison.app.Note
import maison.app.Texte
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.grand
import maison.app.jeux.commun.ActionsPartie
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.NomEtat
import maison.app.jeux.commun.BoutonSon
import maison.app.jeux.commun.GarderAllume
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.Mono
import maison.app.jeux.commun.Panneau
import maison.app.jeux.commun.Ponctuer
import maison.app.jeux.commun.ProfilJoueur
import maison.app.jeux.commun.Salon
import maison.app.jeux.commun.SonJeu
import maison.app.jeux.commun.profilsJoueurs
import maison.app.jeux.commun.rememberSon
import maison.app.jeux.commun.reste
import maison.app.t
import maison.jeux.commun.Etape
import maison.jeux.territoires.FinTerritoires
import maison.jeux.territoires.PartieTerritoires
import maison.jeux.territoires.PhaseTerritoires
import maison.jeux.territoires.Territoires

/** Écran central (HostScreen) : la carte et les combats, sans aucun ordre avant qu'il soit joué. En hauteur ou en largeur, selon la pose de l'écran. */
@Composable
internal fun ColumnScope.CarteCentrale(x: Contexte, p: PartieTerritoires) {
    val son = rememberSon(); GarderAllume(p)
    Ponctuer(p, son) { when (p.phase) { PhaseTerritoires.ORDRES -> SonJeu.TOUR; PhaseTerritoires.RESOLUTION -> if (p.rapport?.batailles?.isNotEmpty() == true) SonJeu.ASSAUT else SonJeu.INDICE; PhaseTerritoires.FINIE -> SonJeu.VICTOIRE; else -> null } }
    BarreJeu("Guerre de Territoires", sousTitre(p), p.code) { BoutonSon(son); ActionsPartie(x, TerritoiresApp, p) }
    if (p.etape == Etape.SALON) return Salon(x, TerritoiresApp, p) { TerritoiresApp.Reglages(x, p) }
    val joueurs = profilsJoueurs(x, p.inscrits); val a = marche(p); val attente = enMarche(p, a); val q = if (attente) avant(p) else p
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = d(40, 12)).padding(bottom = d(28, 12))) {
        val espace = Arrangement.spacedBy(d(22, 12)); val hauteur = maxHeight; val largeur = maxWidth
        if (largeur > hauteur) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(d(34, 14))) {
            CarteAnimee(p, joueurs, a, Modifier.size(minOf(hauteur, largeur * .6f)))
            Column(Modifier.weight(1f).fillMaxHeight(), espace) { Annonce(x, p, attente); Scores(q, joueurs, Modifier.weight(1.2f).fillMaxWidth()); Recit(x, p, joueurs, attente, Modifier.weight(1f).fillMaxWidth()) }
        } else Column(Modifier.fillMaxSize(), espace, Alignment.CenterHorizontally) {
            Annonce(x, p, attente)
            CarteAnimee(p, joueurs, a, Modifier.size(minOf(largeur, hauteur * .6f)))
            Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(d(24, 12))) { Scores(q, joueurs, Modifier.weight(1f).fillMaxHeight()); Recit(x, p, joueurs, attente, Modifier.weight(1.15f).fillMaxHeight()) }
        }
    }
}

@Composable
internal fun sousTitre(p: PartieTerritoires): String = when (p.phase) {
    PhaseTerritoires.SALON -> "En attente de joueurs"
    PhaseTerritoires.FINIE -> "Partie terminée en ${p.tour} tours"
    else -> "Tour ${p.tour}" + (if (p.config.fin == FinTerritoires.MAJORITE) " sur ${p.config.tours}" else "") + (p.finPartie?.let { ", reste ${reste(it)}" } ?: "")
}

/** Avancement des combats : les troupes marchent sur la carte d'avant, puis le résultat apparaît. Un tour déjà joué à l'ouverture de l'écran n'est pas rejoué. */
@Composable
internal fun marche(p: PartieTerritoires): Float {
    val cle = p.version to p.rapport?.tour
    var vu by remember(p.id) { mutableStateOf(cle) }
    val marche = remember(cle) { Animatable(if (cle == vu || !Decor.anime) 1f else 0f) }
    LaunchedEffect(cle) { vu = cle; marche.animateTo(1f, tween(4_200, easing = LinearEasing)) }
    return marche.value
}

/** Tant que les troupes marchent, rien à l'écran ne dit qui l'emporte. */
internal fun enMarche(p: PartieTerritoires, a: Float) = p.rapport != null && p.phase != PhaseTerritoires.ORDRES && a < .6f

@Composable
internal fun CarteAnimee(p: PartieTerritoires, joueurs: Map<String, ProfilJoueur>, a: Float, modifier: Modifier) {
    val r = p.rapport?.takeIf { p.phase != PhaseTerritoires.ORDRES }; val enMarche = enMarche(p, a)
    CarteTerritoires(
        if (enMarche) avant(p).secteurs else p.secteurs, joueurs, modifier,
        fleches = r?.mouvements.orEmpty().map { Fleche(it.de, it.vers, it.troupes, joueurs[it.joueur]?.couleur ?: NEUTRE) }.takeIf { enMarche || p.phase == PhaseTerritoires.RESOLUTION }.orEmpty(),
        avance = a / .55f, combats = if (r != null && !enMarche) r.batailles.map { it.secteur }.toSet() else emptySet(), eclat = ((a - .6f) / .4f).coerceIn(0f, 1f),
    )
}

/** La partie telle qu'elle était quand les troupes sont parties. */
internal fun avant(p: PartieTerritoires) = p.rapport?.let { r -> p.copy(secteurs = p.secteurs.mapIndexed { i, s -> s.copy(maitre = r.maitres[i], troupes = r.avant[i]) }) } ?: p

@Composable
private fun Annonce(x: Contexte, p: PartieTerritoires, attente: Boolean) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(d(30, 16))).background(Mer.CYAN.copy(alpha = .16f)).padding(d(28, 14), d(16, 8)), Arrangement.spacedBy(d(20, 10)), Alignment.CenterVertically,
) {
    p.gagnants.singleOrNull()?.takeIf { !attente }?.let { Visage(x, it, d(80, 40)) }
    Column(Modifier.weight(1f)) {
        Texte(if (attente) "Les troupes sont en marche" else if (p.phase == PhaseTerritoires.ORDRES && p.prets.isEmpty()) "Donnez vos ordres sur vos téléphones" else TerritoiresApp.etat(x, p), t(44, 21), graisse = 800, lignes = 1)
        if (p.phase == PhaseTerritoires.ORDRES) Note("Tous les ordres seront joués en même temps")
    }
    p.finTour?.takeIf { p.phase == PhaseTerritoires.ORDRES }?.let { Mono(reste(it), t(56, 24), couleur = Mer.OR) }
    if (p.phase == PhaseTerritoires.FINIE) Bouton("Rejouer", fort = true) { Territoires.recommencer(x.noeud, p) }
}

@Composable
internal fun Scores(p: PartieTerritoires, joueurs: Map<String, ProfilJoueur>, modifier: Modifier) = Panneau(if (p.config.fin == FinTerritoires.MAJORITE) "Secteurs, sur ${p.majorite} pour gagner" else "Secteurs et troupes", modifier) {
    val serre = grand && p.inscrits.size > 4
    p.inscrits.sortedByDescending { p.siens(it).size * 1000 + p.troupes(it) }.forEach { id ->
        val j = joueurs.getValue(id); val dehors = p.elimine(id)
        Row(Modifier.fillMaxWidth().weight(1f, fill = false).padding(vertical = d(3, 3)).alpha(if (dehors) .55f else 1f), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
            Box(Modifier.size(d(24, 12)).clip(CircleShape).background(j.couleur))
            val etat = when { id in p.partis -> "Parti"; dehors -> "En soutien"; p.phase != PhaseTerritoires.ORDRES -> null; id in p.prets -> "Ordres donnés"; else -> "Réfléchit…" }
            // À cinq ou six, la place manque : seuls ceux qui ont fini sont signalés.
            NomEtat(j.nom, if (serre && etat == "Réfléchit…") null else if (serre && etat == "Ordres donnés") "Prêt" else etat, id in p.prets, serre, Modifier.weight(1f))
            Mono("${p.siens(id).size}", t(44, 20), couleur = j.couleur)
            Note("${p.troupes(id)} tr.")
        }
    }
}

@Composable
internal fun Recit(x: Contexte, p: PartieTerritoires, joueurs: Map<String, ProfilJoueur>, attente: Boolean, modifier: Modifier, qui: String? = null) = Panneau(p.rapport?.let { "Tour ${it.tour}" } ?: "Combats", modifier) {
    val lignes = p.rapport?.let { recit(x, p, it, qui) }
    if (attente) Note("Les combats vont commencer…")
    else if (lignes.isNullOrEmpty()) Note(if (lignes == null) "Les combats du premier tour s’afficheront ici." else "Aucun combat pendant ce tour.")
    else Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(10, 6))) {
        lignes.forEach { (texte, j) ->
            Row(horizontalArrangement = Arrangement.spacedBy(d(12, 7))) {
                Box(Modifier.padding(top = d(10, 5)).size(d(14, 7)).clip(CircleShape).background(j?.let { joueurs[it]?.couleur } ?: Color.White))
                Texte(texte, t(27, 13), graisse = 600)
            }
        }
    }
}
