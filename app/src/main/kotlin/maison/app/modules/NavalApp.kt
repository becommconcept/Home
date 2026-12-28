package maison.app.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Coche
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.LocalInterieure
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Vide
import maison.app.Visage
import maison.app.d
import maison.app.t
import maison.regles.ConfigNavale
import maison.regles.FinNavale
import maison.regles.Naval
import maison.regles.OrdreNaval
import maison.regles.PartieNavale
import maison.regles.PhaseNavale
import maison.regles.Superposition
import maison.socle.Cle
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role
import maison.socle.Telephone

/** Bataille navale « Mer commune » : la liste des parties, puis le plateau sur l'écran central ou le poste de tir sur un téléphone. */
object NavalApp : ModuleApp {
    override val module = Module("naval", "Bataille navale", Onglet.LOISIRS, Naval.types)
    override val icone = R.drawable.ic_naval
    override val pleinEcran = true

    /** Parties qui concernent cet appareil : toutes sur l'écran central ; sur un téléphone, les siennes et celles qu'il peut rejoindre. */
    private fun vives(x: Contexte) = Naval.parties(x.docs).filter { p -> p.phase != PhaseNavale.FINIE && (x.role == Role.CENTRAL || x.moi?.let(p::joueur) != null || p.phase == PhaseNavale.SALON) }
    override fun accueil(x: Contexte) = vives(x).isNotEmpty()

    override fun resume(x: Contexte): Pair<String, String> {
        val p = vives(x).let { l -> l.find { it.actif != null && it.actif == x.moi } ?: l.firstOrNull() } ?: return "Jouer à la bataille navale" to "De 2 à 6 joueurs, chacun sur son téléphone"
        return etat(x, p) to "Partie ${p.code} : ${p.joueurs.joinToString { x.nom(it.id) }.ifEmpty { "en attente de joueurs" }}"
    }

    internal fun etat(x: Contexte, p: PartieNavale) = when (p.phase) {
        PhaseNavale.SALON -> if (x.moi != null && p.joueur(x.moi) == null) "Une partie vous attend" else "En attente de joueurs"
        PhaseNavale.PLACEMENT -> if (x.moi != null && p.joueur(x.moi)?.pret == false) "Placez votre flotte" else "Placement des flottes"
        PhaseNavale.COMBAT -> if (x.moi != null && p.actif == x.moi) "À vous de tirer" else "À ${x.nom(p.actif.orEmpty())} de tirer"
        PhaseNavale.FINIE -> resultat(x, p)
    }

    internal fun resultat(x: Contexte, p: PartieNavale) = when {
        p.gagnants.isEmpty() -> "Partie nulle"
        p.gagnants.singleOrNull() == x.moi && x.moi != null -> "Victoire, la mer est à vous"
        p.gagnants.size == 1 -> "Victoire de ${x.nom(p.gagnants[0])}"
        else -> "Égalité : ${p.gagnants.joinToString(" et ") { x.nom(it) }}"
    }

    @Composable
    override fun Ecran(x: Contexte) = SalleDeCommandement {
        IconesClaires()
        val page = LocalInterieure.current
        var info by rememberSaveable { mutableStateOf<String?>(null) }
        Column(Modifier.fillMaxSize().background(Mer.FOND).navigationBarsPadding()) {
            val id = page.id
            if (id == null) Liste(x, info) { info = null; page.ouvrir(it) }
            else {
                val p = remember(x.docs, id) { Naval.partie(x.docs, id) }
                if (p == null) Absente(x, id) { info = it; page.retour() }
                else if (x.role == Role.CENTRAL) PlateauCentral(x, p) else PosteDeTir(x, p)
            }
        }
    }

    /** Partie pas encore créée par l'écran central, ou supprimée. */
    @Composable
    private fun Absente(x: Contexte, id: String, revenir: (String) -> Unit) {
        val enRoute = Naval.enRoute(x.docs, id)
        val supprimee = x.docs[Cle(Naval.TYPE, id)]?.supprime == true
        LaunchedEffect(enRoute, supprimee) { if (supprimee) revenir("Cette partie a été supprimée.") else if (!enRoute) { delay(2_000); revenir("Cette partie n’existe plus.") } }
        BarreNavale("Bataille navale", null)
        Column(Modifier.padding(d(48, 20)), Arrangement.spacedBy(d(20, 12))) { Titre("Préparation de la partie…"); AvisCentral(x) }
    }

    @Composable
    private fun ColumnScope.Liste(x: Contexte, info: String?, ouvrir: (String) -> Unit) {
        val parties = remember(x.docs) { Naval.parties(x.docs) }
        BarreNavale("Bataille navale", "Mer commune, de 2 à 6 joueurs")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = d(48, 20)), Arrangement.spacedBy(d(20, 12))) {
            AvisCentral(x)
            if (info != null) Bandeau(info, Mer.OR)
            if (parties.isEmpty()) Vide("Aucune partie pour l’instant. Créez-en une : elle apparaîtra chez tout le monde.")
            listOf(
                "En cours" to parties.filter { it.phase == PhaseNavale.COMBAT || it.phase == PhaseNavale.PLACEMENT },
                "En attente de joueurs" to parties.filter { it.phase == PhaseNavale.SALON },
                "Terminées" to parties.filter { it.phase == PhaseNavale.FINIE },
            ).forEach { (titre, liste) -> if (liste.isNotEmpty()) { Titre(titre); liste.forEach { LignePartie(x, it, ouvrir) } } }
            Espace(12, 8)
        }
        Bouton("Nouvelle partie", Modifier.fillMaxWidth().padding(d(48, 20), d(24, 12)), fort = true, icone = R.drawable.ic_plus) { ouvrir(Naval.creer(x.noeud, ConfigNavale())) }
    }

    @Composable
    private fun LignePartie(x: Contexte, p: PartieNavale, ouvrir: (String) -> Unit) = Carte(Modifier.fillMaxWidth(), { ouvrir(p.id) }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
            Mono(p.code, t(44, 21))
            Column(Modifier.weight(1f)) { Corps(etat(x, p), graisse = 800); Note(reglesEnBref(p.config)) }
            ActionsPartie(x, p)
        }
        if (p.joueurs.isNotEmpty()) { Espace(14, 8); Row(horizontalArrangement = Arrangement.spacedBy(d(10, 6))) { p.joueurs.forEach { Visage(x, it.id, d(60, 34)) } } }
        if (x.moi != null && p.phase == PhaseNavale.SALON && p.joueur(x.moi) == null && p.joueurs.size < PartieNavale.MAX) {
            Espace(16, 10); Bouton("Rejoindre", Modifier.fillMaxWidth(), fort = true) { Naval.demander(x.noeud, OrdreNaval.Rejoindre(p.id)); ouvrir(p.id) }
        }
    }
}

/** L'heure et la batterie restent lisibles sur le fond sombre, même si Android est en thème clair. */
@Composable
private fun IconesClaires() {
    val vue = LocalView.current
    DisposableEffect(vue) {
        val fenetre = (vue.context as? android.app.Activity)?.window ?: return@DisposableEffect onDispose {}
        val barres = WindowCompat.getInsetsController(fenetre, vue); val haut = barres.isAppearanceLightStatusBars; val bas = barres.isAppearanceLightNavigationBars
        barres.isAppearanceLightStatusBars = false; barres.isAppearanceLightNavigationBars = false
        onDispose { barres.isAppearanceLightStatusBars = haut; barres.isAppearanceLightNavigationBars = bas }
    }
}

@Composable
internal fun BarreNavale(titre: String, sousTitre: String?, code: String? = null, droite: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = d(40, 14), vertical = d(20, 8)), Arrangement.spacedBy(d(20, 10)), Alignment.CenterVertically,
) {
    BoutonRond(R.drawable.ic_retour, "Retour", clic = LocalInterieure.current.retour)
    Column(Modifier.weight(1f)) {
        Texte(titre, t(46, 21), Modifier.semantics { heading() }, 800, lignes = 1)
        if (sousTitre != null) Texte(sousTitre, t(28, 14), couleur = maison.app.c.discret, lignes = 1)
    }
    if (code != null) Mono(code, t(60, 22))
    droite()
}

@Composable
internal fun Bandeau(texte: String, couleur: Color, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(d(28, 14))).background(couleur.copy(alpha = .16f)).padding(d(26, 13), d(18, 10)), Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically,
) { Box(Modifier.size(d(16, 9)).clip(CircleShape).background(couleur)); Corps(texte, Modifier.weight(1f), graisse = 700) }

/** Ce qui empêche une demande d'aboutir : liaison coupée, ou écran central à mettre à jour. */
@Composable
internal fun AvisCentral(x: Contexte) {
    val tel = x.noeud as? Telephone
    val version = tel?.versionCentrale?.collectAsState()?.value
    if (version != null && version < 5) Bandeau("Installez d’abord la même version sur l’écran central : c’est lui qui arbitre la partie.", Mer.OR)
    else if (!LocalInterieure.current.relie) Bandeau("Écran central injoignable. Votre action partira à la reconnexion.", Mer.OR)
}

/** Recommencer, supprimer, passer le tour ou quitter, selon ce que cette personne a le droit de faire. */
@Composable
internal fun ActionsPartie(x: Contexte, p: PartieNavale) {
    val moi = if (x.role == Role.CENTRAL) null else x.moi ?: return
    val joue = moi != null && p.joueur(moi)?.parti == false
    val dirige = p.dirige(moi)
    fun demander(o: OrdreNaval) = Naval.demander(x.noeud, o)
    val actions = buildList<Triple<String, String?, () -> Unit>> {
        if (dirige && p.phase == PhaseNavale.COMBAT) add(Triple("Passer le tour de ${x.nom(p.actif.orEmpty())}", null) { demander(OrdreNaval.Passer(p.id, p.version, p.coup)) })
        if (p.peutRecommencer(moi)) add(Triple("Recommencer", if (p.phase == PhaseNavale.FINIE) null else "Tous les tirs et les navires placés seront effacés. Les joueurs restent inscrits.") { demander(OrdreNaval.Recommencer(p.id, p.version)) })
        if (dirige && p.phase != PhaseNavale.FINIE) p.joueurs.filter { it.id != moi && !it.parti }.forEach { j -> add(Triple("Retirer ${x.nom(j.id)}", if (p.phase == PhaseNavale.COMBAT) "Sa flotte sera coulée." else "Cette personne ne jouera pas cette partie.") { demander(OrdreNaval.Quitter(p.id, p.version, j.id)) }) }
        if (joue && p.phase != PhaseNavale.FINIE) add(Triple("Quitter la partie", if (p.phase == PhaseNavale.COMBAT) "Votre flotte sera coulée." else "Vous pourrez revenir tant que la partie n’a pas commencé.") { demander(OrdreNaval.Quitter(p.id, p.version)) })
        if (dirige) add(Triple("Supprimer la partie", "La partie ${p.code} disparaîtra de tous les appareils.") { demander(OrdreNaval.Supprimer(p.id)) })
    }
    if (actions.isEmpty()) return
    var ouvert by remember { mutableStateOf(false) }
    var choix by remember { mutableStateOf<Triple<String, String?, () -> Unit>?>(null) }
    BoutonRond(R.drawable.ic_options, "Actions de la partie ${p.code}") { ouvert = true }
    if (ouvert) AlertDialog({ ouvert = false }, confirmButton = { Bouton("Fermer") { ouvert = false } }, title = { Titre("Partie ${p.code}") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(14, 8))) {
            actions.forEach { a -> Bouton(a.first, Modifier.fillMaxWidth()) { ouvert = false; if (a.second == null) a.third() else choix = a } }
        }
    })
    choix?.let { a -> Confirmer("${a.first} ?", a.second!!, a.first.substringBefore(" "), { choix = null }, a.third) }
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
    @Composable fun <T> Choix(titre: String, valeurs: List<Pair<String, T>>, actuel: T, choisir: (T) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(d(12, 7))) {
        Note(titre)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(d(12, 8)), verticalArrangement = Arrangement.spacedBy(d(12, 8))) { valeurs.forEach { (nom, v) -> Bouton(nom, fort = v == actuel) { choisir(v) } } }
    }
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

/** Personnes inscrites, avec leur couleur. */
@Composable
internal fun Inscrits(x: Contexte, p: PartieNavale) = Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
    val joueurs = joueursNavals(x, p)
    p.joueurs.forEach { j ->
        Row(horizontalArrangement = Arrangement.spacedBy(d(18, 12)), verticalAlignment = Alignment.CenterVertically) {
            Visage(x, j.id, d(72, 42)); Box(Modifier.size(d(22, 12)).clip(CircleShape).background(joueurs.getValue(j.id).couleur))
            Corps(x.nom(j.id), Modifier.weight(1f), graisse = 700)
            if (p.phase == PhaseNavale.PLACEMENT) Texte(if (j.pret) "Prêt" else "Place sa flotte…", t(30, 15), graisse = 700, couleur = if (j.pret) Mer.PRET else maison.app.c.discret)
            else if (j.id == p.createur) Note("Créateur")
        }
    }
    if (p.joueurs.isEmpty()) Vide("Rejoignez la partie depuis vos téléphones : onglet Jeux, Bataille navale.")
}
