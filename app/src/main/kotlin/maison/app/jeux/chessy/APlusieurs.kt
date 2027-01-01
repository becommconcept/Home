package maison.app.jeux.chessy

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import maison.app.Bouton
import maison.app.Contexte
import maison.app.Corps
import maison.app.LocalInterieure
import maison.app.Note
import maison.app.R
import maison.app.Titre
import maison.app.Visage
import maison.app.d
import maison.app.jeux.commun.Bandeau
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.Choix
import maison.app.jeux.commun.Mer
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.EtapePartie
import maison.jeux.chessy.GenrePartie
import maison.jeux.chessy.Heros
import maison.jeux.chessy.OrdrePartie
import maison.jeux.chessy.Partie
import maison.jeux.chessy.Parties
import maison.jeux.chessy.Pas
import maison.jeux.chessy.StatChessy
import maison.socle.Noeud
import maison.socle.nouvelId

/** Le combat commun vu d'un téléphone : ses pas arrivent par l'écran central, dans le même ordre pour tout le monde. */
internal class Commun(private val n: Noeud, val id: String, val moi: String) {
    private val partie get() = Parties.partie(n.docs.value, id)
    val chef get() = partie?.chef
    /** Rang de ce joueur parmi ceux encore là : ils ne relancent pas tous au même instant. */
    val rang get() = partie?.let { p -> p.joueurs.map { it.qui }.filter { it !in p.partis }.indexOf(moi) }?.coerceAtLeast(0) ?: 0
    fun pas(): List<Pas> = Parties.pas(n.docs.value, id)
    /** Attend le pas de ce rang. Nul si le combat s'est arrêté avant. */
    suspend fun attendre(rang: Int): Pas? = n.docs.map { d -> Parties.pas(d, id).getOrNull(rang)?.let { it to true } ?: (null to (Parties.partie(d, id)?.etape != EtapePartie.EN_COURS)) }.first { it.second }.first
    fun jouer(rang: Int, pas: Pas) = Parties.demander(n, OrdrePartie.Jouer(id, rang, pas.texte()))
    fun presser(rang: Int) = Parties.demander(n, OrdrePartie.Presser(id, rang))
    fun quitter() = Parties.demander(n, OrdrePartie.Quitter(id))
}

/** Un combat n'existe que si l'écran central en a accepté l'invitation : sans liaison, on joue seul. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Inviter(x: Contexte, moi: String, choisis: List<String>, changer: (List<String>) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val autres = Chessy.heros(x.docs).filter { (q, a) -> q != moi && x.profil(q) != null && a.avatar != null }
    val relie = LocalInterieure.current.relie
    Corps("Jouer avec la famille, en temps réel", graisse = 800)
    if (autres.isEmpty()) Note("Personne d’autre n’a encore de héros.")
    else if (!relie) Note("Il faut être relié à l’écran central pour inviter.", couleur = Mer.OR)
    else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            autres.forEach { (q, a) -> val dedans = q in choisis; Bouton(x.nom(q), fort = dedans, petit = true, actif = a.expedition == null && (dedans || choisis.size < Parties.JOUEURS - 1)) { changer(if (dedans) choisis - q else choisis + q) } }
        }
        val dehors = autres.filterValues { it.expedition != null }.keys
        if (dehors.isNotEmpty()) Note("En expédition : ${dehors.joinToString { x.nom(it) }}.")
        if (choisis.isNotEmpty()) Note("Chacun reçoit une invitation et joue son héros sur son téléphone.")
    }
}

internal fun inviter(x: Contexte, genre: GenrePartie, invites: List<String>, renforts: Boolean = true, contre: Boolean = false, stat: StatChessy = StatChessy.PV) =
    Parties.demander(x.noeud, OrdrePartie.Creer(nouvelId(), genre, invites, renforts, contre, stat))

@Composable
internal fun ChoixStat(h: Heros, stat: StatChessy, choisir: (StatChessy) -> Unit) =
    Choix("Stat à travailler", listOf(StatChessy.PV, h.arme, StatChessy.CRITIQUE, StatChessy.ESQUIVE, StatChessy.BLOCAGE, StatChessy.VITESSE).map { it.nom to it }, stat, choisir)

private fun regle(p: Partie) = when { p.genre == GenrePartie.BOSS -> "Ce combat compte comme votre essai du jour contre elle."; p.genre == GenrePartie.DEFENSE -> "Vague après vague, tous ensemble au portail."; p.contre -> "Deux camps : les uns contre les autres, à puissance égale."; else -> "Tous ensemble contre des héros joués par l’application, à puissance égale." }

/** Invitation reçue. Fermer la fenêtre la laisse en attente : elle revient au prochain passage dans le jeu. */
@Composable
internal fun Invitation(x: Contexte, h: Heros, jour: Long, id: String, p: Partie, fermer: () -> Unit) {
    var stat by rememberSaveable(id) { mutableStateOf(StatChessy.PV) }
    androidx.compose.material3.AlertDialog(fermer, title = { Titre("${x.nom(p.hote)} vous invite") },
        confirmButton = { Bouton("Rejoindre", fort = true) { Parties.demander(x.noeud, OrdrePartie.Repondre(id, true, stat)); fermer() } },
        dismissButton = { Bouton("Refuser") { Parties.demander(x.noeud, OrdrePartie.Repondre(id, false)); fermer() } },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Corps(p.genre.nom, graisse = 800); Corps(regle(p))
            if (p.genre == GenrePartie.ARENE) ChoixStat(h, stat) { stat = it }
            val compte = when (p.genre) { GenrePartie.DEFENSE -> h.defenses > 0; GenrePartie.ARENE -> h.duels > 0; GenrePartie.BOSS -> h.bossLe(jour) }
            if (!compte) Note("Vous avez déjà joué les vôtres aujourd’hui : vous pouvez aider, sans gain.", couleur = Mer.OR)
        } })
}

/** En attendant que tout le monde réponde. */
@Composable
internal fun ColumnScope.PagePartie(x: Contexte, moi: String, id: String, p: Partie) {
    val hote = p.hote == moi; val heros = Chessy.heros(x.docs)
    BarreJeu(p.genre.nom, if (hote) "Vos invités" else "${x.nom(p.hote)} vous attend", retour = false)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(14.dp)) {
        Corps(regle(p))
        (listOf(p.hote) + p.invites).forEach { q -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Visage(x, q, d(76, 42))
            Column(Modifier.weight(1f)) { Corps(x.nom(q), graisse = 800); Note(when (q) { in p.presents -> if (q == p.hote) "Lance le combat" else "Prêt à jouer"; in p.refus -> "Ne vient pas"; else -> "Pas encore répondu" }, couleur = if (q in p.presents) Mer.PRET else Mer.COULEURS.discret) }
            heros[q]?.let { Image(painterResource(image(it.role, it.avatar)), it.role.nom, Modifier.size(56.dp)) }
        } }
        if (!LocalInterieure.current.relie) Bandeau("La liaison avec l’écran central est coupée.", Mer.OR)
        if (p.genre == GenrePartie.BOSS || p.genre == GenrePartie.DEFENSE && p.renforts) Note("L’application joue les places libres, pour une équipe de quatre.")
        if (p.genre == GenrePartie.ARENE && p.contre) Note("Si les camps ne sont pas égaux, l’application complète le plus petit.")
    }
    Column(Modifier.fillMaxWidth().padding(14.dp, 10.dp), Arrangement.spacedBy(8.dp)) {
        if (hote) Bouton(if (p.presents.size < 2) "En attente des réponses" else "Lancer le combat à ${p.presents.size}", Modifier.fillMaxWidth(), fort = true, actif = p.presents.size >= 2) { Parties.demander(x.noeud, OrdrePartie.Lancer(id)) }
        Bouton(if (hote) "Annuler l’invitation" else "Ne plus participer", Modifier.fillMaxWidth()) { Parties.demander(x.noeud, OrdrePartie.Quitter(id)) }
    }
}
