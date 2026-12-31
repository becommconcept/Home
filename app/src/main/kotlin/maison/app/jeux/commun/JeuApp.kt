package maison.app.jeux.commun

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Icone
import maison.app.LocalInterieure
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Titre
import maison.app.Vide
import maison.app.Visage
import maison.app.d
import maison.app.jeux.bombe.BombeApp
import maison.app.jeux.territoires.TerritoiresApp
import maison.app.modules.NavalApp
import maison.app.t
import maison.jeux.commun.Etape
import maison.jeux.commun.Jeu
import maison.jeux.commun.Seance
import maison.socle.Cle
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

/** Jeux à plusieurs parties. Un nouveau jeu s'ajoute ici, dans `MODULES`, dans la rubrique « Jeux » et parmi les arbitres de `Maison.kt`. */
val JEUX: List<JeuApp<*>> get() = listOf(NavalApp, TerritoiresApp, BombeApp)

/** Modules actifs sur cet appareil : un jeu coupé n'apparaît pas dans la liste des parties. */
val LocalModulesActifs = compositionLocalOf<Set<String>?> { null }

/**
 * Un jeu dans l'application. La liste des parties, le salon et les actions communes sont ici ; chaque jeu apporte ses deux écrans :
 * `EcranCentral` (HostScreen, sans aucun secret) et `EcranTelephone` (PlayerScreen).
 */
abstract class JeuApp<P : Seance>(val jeu: Jeu<P>, nom: String, internal val sousTitre: String, @DrawableRes override val icone: Int, @DrawableRes override val logo: Int) : ModuleApp, JeuMontre {
    override val module = Module(jeu.type, nom, Onglet.LOISIRS, jeu.types)
    override val pleinEcran = true
    protected abstract val invitation: String

    /** Où en est la partie, en quelques mots, pour cette personne. */
    abstract fun etat(x: Contexte, p: P): String
    abstract fun enBref(p: P): String
    /** Ce que cette personne doit faire maintenant : une clé, différente à chaque tour, et la phrase de la notification. */
    abstract fun appel(x: Contexte, p: P, moi: String): Pair<String, String>?
    /** Nom de l'action qui avance sans attendre les absents, ou nul. */
    protected abstract fun passer(x: Contexte, p: P): String?
    /** Ce que perd un recommencement en cours de partie. */
    protected abstract val perte: String
    protected open fun depart(p: P, soi: Boolean) = if (soi) "Vous pourrez revenir tant que la partie n’a pas commencé." else "Cette personne ne jouera pas cette partie."
    @Composable abstract fun ColumnScope.EcranCentral(x: Contexte, p: P)
    @Composable abstract fun ColumnScope.EcranTelephone(x: Contexte, p: P)

    /** Parties qui concernent cet appareil : toutes sur l'écran central ; sur un téléphone, les siennes et celles qu'il peut rejoindre. */
    private fun vives(x: Contexte) = jeu.parties(x.docs).filter { p -> p.etape != Etape.FINIE && (x.role == Role.CENTRAL || x.moi in p.inscrits || p.etape == Etape.SALON) }
    override fun accueil(x: Contexte) = vives(x).isNotEmpty()
    override fun nouveautes(x: Contexte) = vives(x).map { p -> "${p.id} ${p.version} ${x.moi?.let { appel(x, p, it) }?.first ?: p.etape}" }.toSet()
    override fun resume(x: Contexte): Pair<String, String> {
        val p = vives(x).let { l -> l.find { p -> x.moi?.let { appel(x, p, it) } != null } ?: l.firstOrNull() } ?: return invitation to "De 2 à 6 joueurs, chacun sur son téléphone"
        return etat(x, p) to "Partie ${p.code} : ${p.inscrits.joinToString { x.nom(it) }.ifEmpty { "en attente de joueurs" }}"
    }

    override fun enCours(x: Contexte) = vives(x).map { p ->
        val moi = if (x.role == Role.CENTRAL) null else x.moi
        PartieMontree("${module.id}/${p.id}", p.quand, etat(x, p), p.inscrits, moi != null && appel(x, p, moi) != null, moi != null && p.entamee, if (p.peutSupprimer(moi)) ({ jeu.supprimer(x.noeud, p) }) else null)
    }

    @Composable override fun Ecran(x: Contexte) = PageJeux(x, this)

    /** Lignes de la liste commune, quel que soit le jeu. */
    internal fun lignes(x: Contexte) = jeu.parties(x.docs).map { p -> Ligne(p) { LignePartie(x, this, p, it) } }
    internal fun contient(x: Contexte, id: String) = jeu.partie(x.docs, id) != null
    internal fun trace(x: Contexte, id: String) = when { jeu.enRoute(x.docs, id) -> Trace.EN_ROUTE; x.docs[Cle(jeu.type, id)]?.supprime == true -> Trace.SUPPRIMEE; else -> null }
    @Composable internal fun ColumnScope.Montrer(x: Contexte, id: String) {
        val p = remember(x.docs, id) { jeu.partie(x.docs, id) } ?: return
        if (x.role == Role.CENTRAL) EcranCentral(x, p) else EcranTelephone(x, p)
    }

    /** Recommencer, supprimer, passer ou quitter, selon ce que cette personne a le droit de faire. */
    internal fun actions(x: Contexte, p: P): List<ActionPartie> = buildList {
        val moi = if (x.role == Role.CENTRAL) null else x.moi ?: return@buildList
        val dirige = p.dirige(moi); val n = x.noeud; val finie = p.etape == Etape.FINIE
        if (dirige && p.etape == Etape.EN_COURS) passer(x, p)?.let { add(ActionPartie(it) { jeu.passer(n, p) }) }
        if (p.peutRecommencer(moi) && jeu.jumelle(x.docs, p) == null) add(ActionPartie("Recommencer", perte.takeIf { !finie }?.let { if (moi != null && p.entamee) "$it Les autres joueurs voteront pour dire si c’est une défaite pour vous." else it }) { jeu.recommencer(n, p) })
        if (dirige && !finie) p.presents.filter { it != moi }.forEach { j -> add(ActionPartie("Retirer ${x.nom(j)}", depart(p, false)) { jeu.quitter(n, p, j) }) }
        if (p.joue(moi) && !finie) add(ActionPartie("Quitter la partie", depart(p, true)) { jeu.quitter(n, p) })
        if (p.peutSupprimer(moi)) add(ActionPartie("Supprimer la partie", avertirSuppression(moi != null && p.entamee)) { jeu.supprimer(n, p) })
    }
}

internal enum class Trace { EN_ROUTE, SUPPRIMEE }
internal class Ligne(val seance: Seance, val dessin: @Composable (ouvrir: (String) -> Unit) -> Unit)
/** `avertir` : question posée avant une action qui fait perdre quelque chose. */
internal class ActionPartie(val nom: String, val avertir: String? = null, val faire: () -> Unit)

/** Écran commun de gestion : toutes les parties de tous les jeux, puis la partie ouverte. */
@Composable
private fun PageJeux(x: Contexte, depart: JeuApp<*>) = SalleDeJeu {
    IconesClaires()
    QuestionVote(x)
    val page = LocalInterieure.current; val actifs = LocalModulesActifs.current
    val jeux = JEUX.filter { it == depart || actifs == null || it.module.id in actifs }
    var info by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(Mer.FOND).navigationBarsPadding()) {
        val id = page.id; val leJeu = id?.let { jeux.find { j -> j.contient(x, it) } }
        if (id == null) Liste(x, depart, jeux, info) { info = null; page.ouvrir(it) }
        else if (leJeu != null) with(leJeu) { Montrer(x, id) }
        else Absente(x, depart, jeux.firstNotNullOfOrNull { it.trace(x, id) }) { info = it; page.retour() }
    }
}

/** Partie pas encore créée par l'écran central, ou supprimée. */
@Composable
private fun Absente(x: Contexte, jeu: JeuApp<*>, trace: Trace?, revenir: (String) -> Unit) {
    LaunchedEffect(trace) { if (trace == Trace.SUPPRIMEE) revenir("Cette partie a été supprimée.") else if (trace == null) { delay(2_000); revenir("Cette partie n’existe plus.") } }
    BarreJeu(jeu.module.nom, null)
    Column(Modifier.padding(d(48, 20)), Arrangement.spacedBy(d(20, 12))) { Titre("Préparation de la partie…"); AvisCentral(x) }
}

@Composable
private fun ColumnScope.Liste(x: Contexte, depart: JeuApp<*>, jeux: List<JeuApp<*>>, info: String?, ouvrir: (String) -> Unit) {
    var choisi by rememberSaveable { mutableStateOf(depart.module.id) }
    val jeu = jeux.find { it.module.id == choisi } ?: depart
    val lignes = remember(x.docs, jeux) { jeux.flatMap { it.lignes(x) }.sortedByDescending { it.seance.quand } }
    BarreJeu(jeu.module.nom, jeu.sousTitre)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = d(48, 20)), Arrangement.spacedBy(d(20, 12))) {
        AvisCentral(x)
        if (info != null) Bandeau(info, Mer.OR)
        if (jeux.size > 1) Choix("Jeu de la nouvelle partie", jeux.map { it.nomCourt to it.module.id }, jeu.module.id) { choisi = it }
        if (lignes.isEmpty()) Vide("Aucune partie pour l’instant. Créez-en une : elle apparaîtra chez tout le monde.")
        listOf("En cours" to Etape.EN_COURS, "En attente de joueurs" to Etape.SALON, "Terminées" to Etape.FINIE).forEach { (titre, etape) ->
            val liste = lignes.filter { it.seance.etape == etape }
            if (liste.isNotEmpty()) { Titre(titre); liste.forEach { it.dessin(ouvrir) } }
        }
        Espace(12, 8)
    }
    Bouton("Nouvelle partie", Modifier.fillMaxWidth().padding(d(48, 20), d(24, 12)), fort = true, icone = R.drawable.ic_plus) {
        // Une partie qui attend encore des joueurs sert au lieu d'en ouvrir une seconde.
        ouvrir(jeu.jeu.enAttente(x.docs, if (x.role == Role.CENTRAL) null else x.moi)?.id ?: jeu.jeu.creer(x.noeud))
    }
}

@Composable
private fun <P : Seance> LignePartie(x: Contexte, j: JeuApp<P>, p: P, ouvrir: (String) -> Unit) = Carte(Modifier.fillMaxWidth(), { ouvrir(p.id) }) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Icone(j.icone, d(48, 26), couleur = Mer.CYAN); Mono(p.code, t(36, 17)) }
        Column(Modifier.weight(1f)) { Corps(j.etat(x, p), graisse = 800); Note("${j.nomCourt}, ${j.enBref(p)}") }
        ActionsPartie(x, j, p)
    }
    if (p.inscrits.isNotEmpty()) { Espace(14, 8); Row(horizontalArrangement = Arrangement.spacedBy(d(10, 6))) { p.inscrits.forEach { Visage(x, it, d(60, 34)) } } }
    if (x.moi != null && p.etape == Etape.SALON && x.moi !in p.inscrits && p.inscrits.size < Seance.MAX) {
        Espace(16, 10); Bouton("Rejoindre", Modifier.fillMaxWidth(), fort = true) { j.jeu.rejoindre(x.noeud, p); ouvrir(p.id) }
    }
}

@Composable
internal fun <P : Seance> ActionsPartie(x: Contexte, j: JeuApp<P>, p: P) {
    val actions = j.actions(x, p)
    if (actions.isEmpty()) return
    var ouvert by remember { mutableStateOf(false) }
    var choix by remember { mutableStateOf<ActionPartie?>(null) }
    BoutonRond(R.drawable.ic_options, "Actions de la partie ${p.code}") { ouvert = true }
    if (ouvert) AlertDialog({ ouvert = false }, confirmButton = { Bouton("Fermer") { ouvert = false } }, title = { Titre("Partie ${p.code}") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(14, 8))) {
            actions.forEach { a -> Bouton(a.nom, Modifier.fillMaxWidth()) { ouvert = false; if (a.avertir == null) a.faire() else choix = a } }
        }
    })
    choix?.let { a -> Confirmer("${a.nom} ?", a.avertir!!, a.nom.substringBefore(" "), { choix = null }, a.faire) }
}
