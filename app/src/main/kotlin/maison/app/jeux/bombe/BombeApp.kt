package maison.app.jeux.bombe

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import maison.app.Contexte
import maison.app.Note
import maison.app.R
import maison.app.d
import maison.app.jeux.commun.Choix
import maison.app.jeux.commun.JeuApp
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.ProfilJoueur
import maison.app.jeux.commun.profilsJoueurs
import maison.app.jeux.territoires.enumerer
import maison.jeux.bombe.Bombe
import maison.jeux.bombe.ConfigBombe
import maison.jeux.bombe.Evenement
import maison.jeux.bombe.Geste
import maison.jeux.bombe.Indice
import maison.jeux.bombe.PartieBombe
import maison.jeux.bombe.PhaseBombe
import maison.socle.Role

/** Qui a posé la Bombe ? Le plan et les indices sur l'écran central, les actions secrètes et le vote sur les téléphones. */
object BombeApp : JeuApp<PartieBombe>(Bombe, "Qui a posé la Bombe ?", "Déduction et bluff, de 2 à 6 joueurs", R.drawable.ic_bombe, R.drawable.logo_bombe) {
    override val nomCourt = "Bombe"
    override val invitation = "Jouer à Qui a posé la Bombe ?"
    override val perte = "Les engins, les indices et les points seront effacés. Les joueurs restent inscrits."

    override fun etat(x: Contexte, p: PartieBombe): String {
        val moi = if (x.role == Role.CENTRAL) null else x.moi
        return when (p.phase) {
            PhaseBombe.SALON -> if (moi != null && moi !in p.inscrits) "Une partie vous attend" else "En attente de joueurs"
            PhaseBombe.ACTIONS -> if (moi in p.attendus) "Choisissez une action secrète" else "On attend ${enumerer(p.attendus.map(x::nom))}"
            PhaseBombe.RESOLUTION -> if (p.indices.any { it.indice == Indice.EXPLOSION }) "Explosion !" else "Indices de la manche ${p.manche}"
            PhaseBombe.VOTE -> if (moi in p.attendus) "Votez : qui a posé la bombe ?" else "Vote en cours, on attend ${enumerer(p.attendus.map(x::nom))}"
            PhaseBombe.VERDICT -> p.verdict?.let { "C’était ${nom(x, it.auteur)} !" }.orEmpty()
            PhaseBombe.FINIE -> when {
                p.gagnants.isEmpty() -> "Partie nulle"
                moi != null && p.gagnants == listOf(moi) -> "Victoire, bien joué"
                p.gagnants.size == 1 -> "Victoire de ${x.nom(p.gagnants[0])}"
                else -> "Égalité : ${enumerer(p.gagnants.map(x::nom))}"
            }
        }
    }

    override fun enBref(p: PartieBombe) = "${p.config.manches} manches, ${p.config.bombes} bombes chacun"
    override fun appel(x: Contexte, p: PartieBombe, moi: String) = if (moi !in p.attendus) null else "${p.version} ${p.coup}" to if (p.phase == PhaseBombe.VOTE) "Une bombe a explosé : votez." else "Manche ${p.manche} : choisissez votre action."
    override fun passer(x: Contexte, p: PartieBombe) = when (p.phase) { PhaseBombe.ACTIONS -> "Jouer la manche sans attendre"; PhaseBombe.VOTE -> "Clore le vote"; else -> "Continuer" }
    override fun depart(p: PartieBombe, soi: Boolean) = if (p.phase == PhaseBombe.SALON) super.depart(p, soi) else if (soi) "Vos engins resteront en place." else "Ses engins resteront en place."

    @Composable override fun ColumnScope.EcranCentral(x: Contexte, p: PartieBombe) = PlanCentral(x, p)
    @Composable override fun ColumnScope.EcranTelephone(x: Contexte, p: PartieBombe) = PosteSecret(x, p)

    @Composable
    internal fun Reglages(x: Contexte, p: PartieBombe) {
        val c = p.config
        fun regler(n: ConfigBombe) = Bombe.regler(x.noeud, p, n)
        Column(verticalArrangement = Arrangement.spacedBy(d(22, 14))) {
            if (p.dirige(if (x.role == Role.CENTRAL) null else x.moi)) {
                Choix("Nombre de manches", listOf("6" to 6, "9" to 9, "12" to 12), c.manches) { regler(c.copy(manches = it)) }
                Choix("Bombes de chacun", listOf(1, 2, 3).map { "$it" to it }, c.bombes) { regler(c.copy(bombes = it)) }
                Choix("Leurres de chacun", listOf(1, 2, 3).map { "$it" to it }, c.leurres) { regler(c.copy(leurres = it)) }
                Choix("Manches avant l’explosion", listOf(2, 3, 4).map { "$it" to it }, c.meche) { regler(c.copy(meche = it)) }
                Choix("Temps laissé aux autres après le premier choix", listOf("30 s" to 30, "1 min" to 60, "2 min" to 120, "Sans limite" to 0), c.secondes) { regler(c.copy(secondes = it)) }
            }
            Note("Chaque manche, chacun choisit une action en secret. Une bombe et un leurre se ressemblent sur l’écran central : seul un scanner les distingue. Quand une bombe explose, tout le monde vote.")
            Note("Bombe non démasquée : ${Bombe.POINTS_BOMBE} points. Bonne accusation : ${Bombe.POINTS_ACCUSATION} points, mauvaise : ${-Bombe.POINTS_ERREUR} de moins. Bombe désamorcée : ${Bombe.POINTS_DESAMORCAGE} points, dévoilés à la fin. Pincer un leurre : ${-Bombe.POINTS_ERREUR} de moins, et ${Bombe.POINTS_PIEGE} pour son auteur.")
            if (p.inscrits.size == 2) Note("À deux, un Inconnu joue aussi, au hasard : vous ne saurez jamais d’avance qui accuser.")
        }
    }

    internal fun nom(x: Contexte, id: String) = if (id == Bombe.INCONNU) "l’Inconnu" else x.nom(id)
}

internal fun suspects(x: Contexte, p: PartieBombe): Map<String, ProfilJoueur> =
    profilsJoueurs(x, p.inscrits) + if (p.inconnu) mapOf(Bombe.INCONNU to ProfilJoueur(Bombe.INCONNU, "L’Inconnu", Color(0xFFB4C2D3))) else emptyMap()

internal val Geste.nom get() = when (this) { Geste.BOMBE -> "Bombe"; Geste.LEURRE -> "Leurre"; Geste.SCANNER -> "Scanner"; Geste.DESAMORCER -> "Pince"; Geste.OBSERVER -> "Observer" }
internal val Geste.icone @DrawableRes get() = when (this) { Geste.BOMBE -> R.drawable.ic_bombe; Geste.LEURRE -> R.drawable.ic_leurre; Geste.SCANNER -> R.drawable.ic_scanner; Geste.DESAMORCER -> R.drawable.ic_pince; Geste.OBSERVER -> R.drawable.ic_oeil }

/** Indice public, en une phrase et une couleur. */
internal fun phrase(x: Contexte, p: PartieBombe, e: Evenement): Pair<String, Color> {
    val lieu = e.zone?.let { p.zones[it].nom }.orEmpty()
    return when (e.indice) {
        Indice.EXPLOSION -> "$lieu : une bombe a explosé" to Mer.FEU
        Indice.LEURRE_ETEINT -> "$lieu : ce n’était qu’un leurre, il s’éteint" to Mer.EAU
        Indice.DESAMORCAGE -> "$lieu : une bombe a été désamorcée" to Mer.PRET
        Indice.FAUSSE_ALERTE -> "$lieu : fausse alerte, un leurre a été retiré" to Mer.OR
        Indice.TEMOIN -> "$lieu : un témoin a vu ${enumerer(e.suspects.map(x::nom), "ou")}" to Mer.CYAN
        Indice.SCANNERS -> (if (e.nombre > 1) "${e.nombre} scanners utilisés" else "Un scanner utilisé") to Mer.EAU
    }
}
