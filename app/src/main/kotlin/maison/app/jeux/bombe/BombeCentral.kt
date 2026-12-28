package maison.app.jeux.bombe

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import maison.app.Bouton
import maison.app.Contexte
import maison.app.Icone
import maison.app.Note
import maison.app.R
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
import maison.app.jeux.commun.rememberSon
import maison.app.jeux.commun.reste
import maison.app.t
import maison.jeux.bombe.Bombe
import maison.jeux.bombe.Indice
import maison.jeux.bombe.PartieBombe
import maison.jeux.bombe.PhaseBombe
import maison.jeux.commun.Etape

/** Écran central (HostScreen) : le plan, les minuteries et les indices publics. Il ne sait dessiner que la partie masquée. */
@Composable
internal fun ColumnScope.PlanCentral(x: Contexte, p: PartieBombe) {
    val son = rememberSon(); GarderAllume(p); Ponctuer(p, son) { son(p) }
    BarreJeu("Qui a posé la Bombe ?", sousTitre(p), p.code) { BoutonSon(son); ActionsPartie(x, BombeApp, p) }
    if (p.etape == Etape.SALON) return Salon(x, BombeApp, p) { BombeApp.Reglages(x, p) }
    val noms = suspects(x, p)
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = d(40, 12)).padding(bottom = d(28, 12))) {
        val espace = Arrangement.spacedBy(d(22, 12)); val hauteur = maxHeight
        if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(d(34, 14))) {
            PlanBombe(p, Modifier.weight(1.5f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), espace) { Annonce(x, p, noms); Points(x, p, noms, Modifier.weight(1.1f).fillMaxWidth()); Indices(x, p, noms, Modifier.weight(1f).fillMaxWidth()) }
        } else Column(Modifier.fillMaxSize(), espace) {
            Annonce(x, p, noms)
            PlanBombe(p, Modifier.fillMaxWidth().height(hauteur * .55f))
            Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(d(24, 12))) { Points(x, p, noms, Modifier.weight(1f).fillMaxHeight()); Indices(x, p, noms, Modifier.weight(1.15f).fillMaxHeight()) }
        }
    }
}

internal fun son(p: PartieBombe) = when (p.phase) {
    PhaseBombe.SALON -> null
    PhaseBombe.ACTIONS -> SonJeu.TOUR
    PhaseBombe.RESOLUTION -> if (p.indices.any { it.indice == Indice.EXPLOSION }) SonJeu.EXPLOSION else SonJeu.INDICE
    PhaseBombe.VOTE -> SonJeu.SUSPENSE
    PhaseBombe.VERDICT -> SonJeu.INDICE
    PhaseBombe.FINIE -> SonJeu.VICTOIRE
}

internal fun sousTitre(p: PartieBombe) = when (p.phase) { PhaseBombe.SALON -> "En attente de joueurs"; PhaseBombe.FINIE -> "Partie terminée"; else -> "Manche ${p.manche} sur ${p.config.manches}" }

@Composable
private fun Annonce(x: Contexte, p: PartieBombe, noms: Map<String, ProfilJoueur>) {
    val couleur = when (p.phase) { PhaseBombe.VOTE -> Mer.FEU; PhaseBombe.VERDICT -> noms[p.verdict?.auteur]?.couleur ?: Mer.OR; PhaseBombe.RESOLUTION -> if (p.indices.any { it.indice == Indice.EXPLOSION }) Mer.FEU else Mer.CYAN; else -> Mer.CYAN }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(d(30, 16))).background(couleur.copy(alpha = .18f)).padding(d(28, 14), d(16, 8)), Arrangement.spacedBy(d(20, 10)), Alignment.CenterVertically) {
        val visage = p.verdict?.auteur?.takeIf { p.phase == PhaseBombe.VERDICT } ?: p.gagnants.singleOrNull()
        if (visage != null && visage != Bombe.INCONNU) Visage(x, visage, d(80, 40)) else if (p.phase == PhaseBombe.VOTE) Icone(R.drawable.ic_bombe, d(64, 34), couleur = Mer.FEU)
        Column(Modifier.weight(1f)) {
            Texte(when {
                p.phase == PhaseBombe.ACTIONS && p.prets.isEmpty() -> "Agissez en secret sur vos téléphones"
                p.phase == PhaseBombe.VOTE -> "Qui a posé la bombe ? ${p.zones[p.enquete!!].nom}"
                else -> BombeApp.etat(x, p)
            }, t(44, 21), graisse = 800, lignes = 1)
            when (p.phase) {
                PhaseBombe.ACTIONS -> Note(if (p.poseUtile) "Une bombe et un leurre se ressemblent" else "Il est trop tard pour poser un nouvel engin", couleur = c.encre)
                PhaseBombe.VOTE -> Note("Votez sur vos téléphones, ${p.prets.size} vote${if (p.prets.size > 1) "s" else ""} sur ${p.presents.size}", couleur = c.encre)
                PhaseBombe.VERDICT -> Note(jugement(p), couleur = c.encre)
                else -> Unit
            }
        }
        p.finTour?.takeIf { p.phase == PhaseBombe.ACTIONS || p.phase == PhaseBombe.VOTE }?.let { Mono(reste(it), t(56, 24), couleur = Mer.OR) }
        if (p.phase == PhaseBombe.FINIE) Bouton("Rejouer", fort = true) { Bombe.recommencer(x.noeud, p) }
    }
}

internal fun jugement(p: PartieBombe) = p.verdict?.let { "Bombe de la zone ${p.zones[it.zone].nom} : " + when { it.demasque -> "démasqué, aucun point"; it.auteur == Bombe.INCONNU -> "il s’en tire"; else -> "pas démasqué, ${Bombe.POINTS_BOMBE} points" } }.orEmpty()

@Composable
internal fun Points(x: Contexte, p: PartieBombe, noms: Map<String, ProfilJoueur>, modifier: Modifier) = Panneau(if (p.phase == PhaseBombe.FINIE) "Score final" else "Points connus", modifier) {
    val v = p.verdict?.takeIf { p.phase == PhaseBombe.VERDICT }
    p.suspects.sortedByDescending { p.points[it] ?: -99 }.forEach { id ->
        val j = noms.getValue(id)
        Row(Modifier.fillMaxWidth().weight(1f, fill = false).padding(vertical = d(3, 3)).alpha(if (id in p.partis) .5f else 1f), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
            Box(Modifier.size(d(24, 12)).clip(CircleShape).background(j.couleur))
            val (etat, fort) = when {
                id in p.partis -> "Parti" to false
                v != null && id == v.auteur -> "A posé la bombe" to true
                v != null -> (v.votes[id]?.let { "Accuse ${BombeApp.nom(x, it)}" } ?: "S’abstient") to (v.votes[id] == v.auteur)
                id == Bombe.INCONNU -> "Joue au hasard" to false
                p.phase == PhaseBombe.ACTIONS || p.phase == PhaseBombe.VOTE -> if (id in p.prets) (if (p.phase == PhaseBombe.VOTE) "A voté" else "Prêt") to true else "Réfléchit…" to false
                else -> null to false
            }
            NomEtat(j.nom, etat, fort, grand && p.suspects.size > 4, Modifier.weight(1f))
            p.points[id]?.let { Mono("$it", t(44, 20), couleur = j.couleur) }
        }
    }
}

/** Indices de la dernière manche ; à la fin, tous les engins et leur auteur. */
@Composable
internal fun Indices(x: Contexte, p: PartieBombe, noms: Map<String, ProfilJoueur>, modifier: Modifier) = Panneau(if (p.phase == PhaseBombe.FINIE) "Qui avait posé quoi" else "Indices", modifier) {
    val lignes = if (p.phase == PhaseBombe.FINIE) p.bilan.map { "Manche ${it.manche}, ${p.zones[it.zone].nom} : ${if (it.bombe) "bombe" else "leurre"} de ${BombeApp.nom(x, it.auteur)}" to (noms[it.auteur]?.couleur ?: Mer.EAU) } else p.indices.map { phrase(x, p, it) }
    if (lignes.isEmpty()) Note(if (p.phase == PhaseBombe.FINIE) "Personne n’a rien posé." else if (p.manche <= 1) "Les premiers indices viendront après la première manche." else "Rien à signaler pour la dernière manche.")
    else Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(12, 7))) {
        lignes.forEach { (texte, couleur) -> Row(horizontalArrangement = Arrangement.spacedBy(d(12, 7))) { Box(Modifier.padding(top = d(10, 5)).size(d(14, 8)).clip(CircleShape).background(couleur)); Texte(texte, t(28, 14), graisse = 600) } }
    }
}
