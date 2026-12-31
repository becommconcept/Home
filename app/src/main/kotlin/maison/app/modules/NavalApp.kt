package maison.app.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import maison.app.Coche
import maison.app.Contexte
import maison.app.Corps
import maison.app.Note
import maison.app.R
import maison.app.d
import maison.app.jeux.commun.Choix
import maison.app.jeux.commun.Inscrits
import maison.app.jeux.commun.JeuApp
import maison.app.jeux.commun.Mer
import maison.regles.ConfigNavale
import maison.regles.FinNavale
import maison.regles.Naval
import maison.regles.OrdreNaval
import maison.regles.PartieNavale
import maison.regles.PhaseNavale
import maison.regles.Superposition
import maison.socle.Role

/** Bataille navale « Mer commune » : le plateau sur l'écran central, le poste de tir sur un téléphone. */
object NavalApp : JeuApp<PartieNavale>(Naval, "Bataille navale", "Mer commune, de 2 à 6 joueurs", R.drawable.ic_naval, R.drawable.logo_naval) {
    override val invitation = "Jouer à la bataille navale"

    override fun etat(x: Contexte, p: PartieNavale) = when (p.phase) {
        PhaseNavale.SALON -> if (x.moi != null && p.joueur(x.moi) == null) "Une partie vous attend" else "En attente de joueurs"
        PhaseNavale.PLACEMENT -> if (x.moi != null && p.joueur(x.moi)?.pret == false) "Placez votre flotte" else "Placement des flottes"
        PhaseNavale.COMBAT -> if (x.moi != null && p.actif == x.moi) "À vous de tirer" else "À ${x.nom(p.actif.orEmpty())} de tirer"
        PhaseNavale.FINIE -> resultat(x, p)
    }

    override fun enBref(p: PartieNavale) = reglesEnBref(p.config)
    override fun appel(x: Contexte, p: PartieNavale, moi: String) = when {
        p.phase == PhaseNavale.PLACEMENT && p.joueur(moi)?.pret == false -> "${p.version}" to "Placez votre flotte."
        p.actif == moi -> "${p.version} ${p.manche}" to "À vous de tirer."
        else -> null
    }
    override fun passer(x: Contexte, p: PartieNavale) = p.actif?.let { "Passer le tour de ${x.nom(it)}" }
    override val perte = "Tous les tirs et les navires placés seront effacés. Les joueurs restent inscrits."
    override fun depart(p: PartieNavale, soi: Boolean) = if (p.phase == PhaseNavale.COMBAT) (if (soi) "Votre flotte sera coulée." else "Sa flotte sera coulée.") else super.depart(p, soi)

    @Composable override fun ColumnScope.EcranCentral(x: Contexte, p: PartieNavale) = PlateauCentral(x, p)
    @Composable override fun ColumnScope.EcranTelephone(x: Contexte, p: PartieNavale) = PosteDeTir(x, p)

    internal fun resultat(x: Contexte, p: PartieNavale) = when {
        p.gagnants.isEmpty() -> "Partie nulle"
        p.gagnants.singleOrNull() == x.moi && x.moi != null -> "Victoire, la mer est à vous"
        p.gagnants.size == 1 -> "Victoire de ${x.nom(p.gagnants[0])}"
        else -> "Égalité : ${p.gagnants.joinToString(" et ") { x.nom(it) }}"
    }
}

private val FLOTTES = listOf("Rapide" to listOf(3, 2, 2), "Classique" to listOf(4, 3, 2, 2), "Grande" to listOf(5, 4, 3, 3, 2))

internal fun reglesEnBref(c: ConfigNavale) = listOf(
    "${c.flotte.size} navires",
    when (c.fin) { FinNavale.DERNIER_A_FLOT -> "dernier à flot"; FinNavale.SCORE -> "score en ${c.manches} manches"; FinNavale.CHRONO -> "score en ${c.minutes} min" },
).joinToString(", ")

/** Réglages de la partie, modifiables dans le salon par qui la dirige. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReglagesPartie(x: Contexte, p: PartieNavale) {
    val c = p.config; val libre = p.dirige(if (x.role == Role.CENTRAL) null else x.moi)
    fun regler(n: ConfigNavale) = Naval.demander(x.noeud, OrdreNaval.Regler(p.id, n))
    if (!libre) return Note("${reglesEnBref(c).replaceFirstChar { it.uppercase() }}. ${if (c.couches == 1) "Pas de superposition." else "Jusqu’à ${c.couches} navires par case."} ${if (c.brouillard) "Un simple « touché » ne dit pas à qui est le navire." else "Le propriétaire touché est annoncé."}")
    Column(verticalArrangement = Arrangement.spacedBy(d(22, 14))) {
        Choix("Flotte de chacun : navires de ${c.flotte.joinToString(", ")} cases", FLOTTES, c.flotte) { regler(c.copy(flotte = it)) }
        Choix("Fin de la partie", listOf("Dernier à flot" to FinNavale.DERNIER_A_FLOT, "Score, ${c.manches} manches" to FinNavale.SCORE, "Chrono, ${c.minutes} min" to FinNavale.CHRONO), c.fin) { regler(c.copy(fin = it)) }
        if (c.fin == FinNavale.SCORE) Choix("Nombre de manches", listOf(8, 12, 20).map { "$it" to it }, c.manches) { regler(c.copy(manches = it)) }
        if (c.fin == FinNavale.CHRONO) Choix("Durée en minutes", listOf(10, 15, 30).map { "$it" to it }, c.minutes) { regler(c.copy(minutes = it)) }
        Choix("Navires au plus sur une même case", listOf(1, 2, 3).map { "$it" to it }, c.couches) { regler(c.copy(couches = it)) }
        if (c.couches > 1) Choix("Un tir sur des navires superposés touche", listOf("Tous les navires" to Superposition.ONDE_DE_CHOC, "Le premier placé" to Superposition.ANCIENNETE), c.superposition) { regler(c.copy(superposition = it)) }
        Coche(c.brouillard, { regler(c.copy(brouillard = it)) }, Modifier.fillMaxWidth()) { Corps("Brouillard de guerre"); Note("Le propriétaire n’est révélé que lorsque le navire coule") }
    }
}

/** Personnes inscrites, et qui a déjà placé sa flotte. */
@Composable
internal fun Inscrits(x: Contexte, p: PartieNavale) = Inscrits(x, p) { id ->
    if (p.phase != PhaseNavale.PLACEMENT) null else if (p.joueur(id)?.pret == true) "Prêt" to Mer.PRET else "Place sa flotte…" to null
}
