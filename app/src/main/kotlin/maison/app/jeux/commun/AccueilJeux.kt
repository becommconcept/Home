package maison.app.jeux.commun

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.ModuleApp
import maison.app.Note
import maison.app.PAGE_JEUX
import maison.app.R
import maison.app.RUBRIQUES
import maison.app.Texte
import maison.app.Titre
import maison.app.Trait
import maison.app.Vide
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.t
import maison.jeux.commun.LigneScore
import maison.jeux.commun.Scores
import maison.jeux.commun.VoteDefaite
import maison.jeux.commun.Votes
import maison.socle.Role as RoleAppareil

/** Jeu qui a sa place sur la page « Jeux ». */
interface JeuMontre { fun enCours(x: Contexte): List<PartieMontree> }

/** `page` : ce qu'il faut ouvrir pour y jouer. `supprimer` est nul pour qui n'en a pas le droit. */
class PartieMontree(val page: String, val quand: Long, val etat: String, val joueurs: List<String>, val aMoi: Boolean, val perdue: Boolean, val supprimer: (() -> Unit)?)

/** `perdue` : la suppression compte comme une défaite pour cette personne. */
fun avertirSuppression(perdue: Boolean) = "Elle disparaîtra de tous les appareils" + if (perdue) ", et ce sera une défaite pour vous." else ". Les scores ne changeront pas."

/** Page « Jeux » : les jeux en icônes, les parties à finir et le tableau des scores de la semaine. */
@Composable
fun AccueilJeux(x: Contexte, modifier: Modifier, ouvrir: (String) -> Unit) {
    val actifs = LocalModulesActifs.current
    val jeux = RUBRIQUES.first { it.page == PAGE_JEUX }.modules.filter { actifs == null || it.module.id in actifs }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(24, 14))) {
        Row(Modifier.fillMaxWidth()) { jeux.forEach { IconeJeu(it, Modifier.weight(1f)) { ouvrir(it.module.id) } } }
        val parties = jeux.flatMap { j -> (j as? JeuMontre)?.enCours(x).orEmpty().map { j to it } }.sortedWith(compareBy({ !it.second.aMoi }, { -it.second.quand }))
        if (parties.isNotEmpty()) { Titre("Parties en cours"); parties.forEach { (j, p) -> LigneEnCours(x, j, p) { ouvrir(p.page) } } }
        Votes.ouverts(x.docs, x.maintenant).filter { x.role == RoleAppareil.CENTRAL || it.concerne(x.moi) }.forEach { CarteVote(x, it) }
        TableauScores(x)
        Espace(24, 14)
    }
}

private fun question(x: Contexte, v: VoteDefaite) = "${x.nom(v.auteur)} a recommencé la partie ${v.code}"
private fun precision(x: Contexte, v: VoteDefaite) = "${JEUX.find { it.module.id == v.jeu }?.nomCourt ?: "Jeu"}. Est-ce une défaite pour ${x.nom(v.auteur)} ?"

/** Pose la question par-dessus la partie, à qui n'a pas encore répondu. Fermée sans réponse, elle reste sur la page « Jeux ». */
@Composable
internal fun QuestionVote(x: Contexte) {
    if (x.role == RoleAppareil.CENTRAL) return
    var vus by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val v = Votes.ouverts(x.docs, x.maintenant).find { it.attend(x.moi) && it.id !in vus } ?: return
    AlertDialog(
        { vus = vus + v.id }, title = { Titre(question(x, v)) }, text = { Corps(precision(x, v), graisse = 500) },
        confirmButton = { Bouton("Oui, une défaite", fort = true) { Votes.repondre(x.noeud, v, true); vus = vus + v.id } },
        dismissButton = { Bouton("Non") { Votes.repondre(x.noeud, v, false); vus = vus + v.id } },
    )
}

@Composable
private fun CarteVote(x: Contexte, v: VoteDefaite) = Carte(Modifier.fillMaxWidth()) {
    Corps(question(x, v), graisse = 800)
    Note(precision(x, v))
    Espace(14, 10)
    if (v.attend(x.moi)) Row(horizontalArrangement = Arrangement.spacedBy(d(14, 8))) {
        Bouton("Oui, une défaite", fort = true) { Votes.repondre(x.noeud, v, true) }
        Bouton("Non") { Votes.repondre(x.noeud, v, false) }
    } else Note("Vote en cours, ${v.pour.size + v.contre.size} sur ${v.votants.size}. Sans majorité, rien n’est compté.", couleur = c.encre)
}

/** Logo en couleur d'un jeu. */
@Composable
private fun Logo(@DrawableRes logo: Int, taille: Dp) = Image(painterResource(logo), null, Modifier.size(taille).clip(CircleShape))

@Composable
private fun IconeJeu(m: ModuleApp, modifier: Modifier, ouvrir: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(d(24, 14))).clickable(role = Role.Button, onClickLabel = m.module.nom, onClick = ouvrir).padding(vertical = d(12, 8)), Arrangement.spacedBy(d(12, 7)), Alignment.CenterHorizontally,
) {
    Logo(m.logo ?: m.icone, d(120, 60))
    Texte(m.nomCourt, t(28, 13), graisse = 700, lignes = 1)
}

@Composable
private fun LigneEnCours(x: Contexte, j: ModuleApp, p: PartieMontree, ouvrir: () -> Unit) {
    var supprimer by remember { mutableStateOf(false) }
    Carte(Modifier.fillMaxWidth(), ouvrir, d(24, 12)) {
        Row(horizontalArrangement = Arrangement.spacedBy(d(20, 12)), verticalAlignment = Alignment.CenterVertically) {
            Logo(j.logo ?: j.icone, d(72, 40))
            Column(Modifier.weight(1f)) {
                Corps(p.etat, graisse = 800)
                Note(if (p.joueurs.isEmpty()) j.module.nom else p.joueurs.joinToString { x.nom(it) })
            }
            if (p.supprimer != null) BoutonRond(R.drawable.ic_corbeille, "Supprimer la partie de ${j.nomCourt}") { supprimer = true }
        }
    }
    if (supprimer) Confirmer("Supprimer la partie ?", avertirSuppression(p.perdue), "Supprimer", { supprimer = false }) { p.supprimer?.invoke() }
}

/** Points de chacun, du lundi au dimanche, avec les semaines passées. */
@Composable
private fun TableauScores(x: Contexte) {
    var recul by rememberSaveable { mutableIntStateOf(0) }
    val lundi = Scores.lundi(x.aujourdhui).minusWeeks(recul.toLong())
    val lignes = remember(x.docs, lundi) { Scores.semaine(x.docs, lundi, ZoneId.systemDefault()) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(16, 8)), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Titre("Tableau des scores"); Note(nomSemaine(lundi, recul)) }
        BoutonRond(R.drawable.ic_retour, "Semaine précédente") { recul++ }
        if (recul > 0) BoutonRond(R.drawable.ic_avancer, "Semaine suivante") { recul-- }
    }
    Carte(Modifier.fillMaxWidth()) {
        if (lignes.isEmpty()) Vide(if (recul == 0) "Aucune partie finie cette semaine. La première victoire rapporte ${Scores.VICTOIRE} points." else "Aucune partie finie cette semaine-là.")
        lignes.forEachIndexed { i, l -> if (i > 0) Trait(); LigneTableau(x, l) }
        Espace(14, 8)
        Note("Tous jeux confondus : victoire ${Scores.VICTOIRE} points, nul ${Scores.NUL} point, défaite 0.")
    }
}

@Composable
private fun LigneTableau(x: Contexte, l: LigneScore) = Row(Modifier.fillMaxWidth().padding(vertical = d(16, 9)), Arrangement.spacedBy(d(20, 11)), Alignment.CenterVertically) {
    val medaille = MEDAILLES.getOrNull(l.rang - 1)
    Box(Modifier.size(d(52, 28)).clip(CircleShape).background(medaille ?: Color.Transparent), Alignment.Center) { Texte("${l.rang}", t(28, 14), graisse = 800, couleur = if (medaille != null) Color(0xFF1B2433) else c.discret) }
    Visage(x, l.joueur, d(68, 38))
    Column(Modifier.weight(1f)) {
        Corps(x.nom(l.joueur), graisse = 700)
        Note(listOf("victoire" to l.victoires, "nul" to l.nuls, "défaite" to l.defaites).filter { it.second > 0 }.joinToString { (nom, n) -> "$n $nom${if (n > 1) "s" else ""}" })
    }
    Texte("${l.points} pt${if (l.points > 1) "s" else ""}", t(42, 20), graisse = 800, lignes = 1)
}

private val MEDAILLES = listOf(Color(0xFFFFC93C), Color(0xFFC9D3DE), Color(0xFFE39A5B))

private fun nomSemaine(lundi: LocalDate, recul: Int): String {
    val dimanche = lundi.plusDays(6); val jour = DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH)
    val dates = "du ${if (lundi.month == dimanche.month) "${lundi.dayOfMonth}" else jour.format(lundi)} au ${jour.format(dimanche)}"
    return if (recul == 0) "Cette semaine, $dates" else dates.replaceFirstChar { it.uppercase() }
}
