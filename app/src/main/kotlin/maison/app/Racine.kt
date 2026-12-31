package maison.app

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import maison.regles.Saints
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.semantics.Role as RoleAcces
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import maison.app.jeux.commun.AccueilJeux
import maison.app.jeux.commun.JEUX
import maison.app.jeux.commun.LocalModulesActifs
import maison.app.modules.TachesApp
import maison.app.modules.degres
import maison.app.modules.enMs
import maison.regles.Alarme
import maison.regles.Alertes
import maison.regles.ModeAlarme
import maison.regles.Ciel
import maison.regles.Meteos
import maison.jeux.commun.Etape
import maison.regles.Reglages as ReglagesMaison
import maison.socle.Central
import maison.socle.Lien
import maison.socle.Noeud
import maison.socle.Onglet
import maison.socle.Role
import maison.socle.Telephone

private data class Entree(val id: String, val nom: String, @DrawableRes val icone: Int)

private fun Onglet.entree() = when (this) {
    Onglet.MAISON -> Entree(name, "Maison", R.drawable.ic_reglages)
    Onglet.FAMILLE -> Entree(name, "Famille", R.drawable.ic_famille)
    Onglet.AGENDA -> Entree(name, "Agenda", R.drawable.ic_agenda)
    Onglet.TACHES -> Entree(name, "Tâches", R.drawable.ic_taches)
    Onglet.LOISIRS -> Entree(name, "Loisirs", R.drawable.ic_loisirs)
}

@Composable
fun Racine(app: Maison, noeud: Noeud) {
    val docs by noeud.docs.collectAsState()
    val moi by app.moi.collectAsState()
    val coupes by app.modulesCoupes.collectAsState()
    val lien by remember(noeud) { (noeud as? Telephone)?.lien ?: MutableStateFlow(Lien.CONNECTE) }.collectAsState()
    val role = if (noeud is Central) Role.CENTRAL else Role.TELEPHONE
    val x = Contexte(noeud, docs, role, moi, LocalMaintenant.current.toLocalDate(), LocalMaintenant.current.enMs())

    if (lien == Lien.OUBLIE) return LienPerdu(app::quitterFoyer)
    // Un téléphone sans profil, ou dont le profil a été retiré, demande d'abord qui l'utilise.
    if (role == Role.TELEPHONE && x.profils.none { it.id == moi }) {
        return ChoixProfil(x, lien == Lien.CONNECTE, app::choisirProfil)
    }
    val demande by app.avis.aOuvrir.collectAsState()
    if (role == Role.CENTRAL) {
        // Maison vide : l'écran ne montre rien de la famille et ne coupe l'alarme qu'avec le code.
        val alarme = Alarme.etat(docs)
        if (alarme.veille && alarme.mode == ModeAlarme.ABSENCE) return EcranGarde(x)
        val geste by app.geste.collectAsState()
        val minutes = ReglagesMaison.veille(docs).minutes
        var veille by remember { mutableLongStateOf(0) }
        // Une partie lancée depuis un téléphone s'affiche d'elle-même, sauf si quelqu'un se sert de l'écran à cet instant.
        val lancees = remember(docs, coupes) { JEUX.filter { it.module.id !in coupes }.flatMap { j -> j.jeu.parties(docs).filter { it.etape == Etape.EN_COURS }.map { "${j.module.id}/${it.id} ${it.version}" } }.toSet() }
        var connues by remember { mutableStateOf(lancees) }
        LaunchedEffect(lancees) {
            val neuve = (lancees - connues).firstOrNull(); connues = lancees
            if (neuve != null && System.nanoTime() - app.geste.value > 20_000_000_000L) { app.toucher(); app.avis.ouvrir(neuve.substringBefore(' ')) }
        }
        LaunchedEffect(geste, minutes) { veille = 0; if (minutes > 0) { delay(minutes * 60_000L); veille = System.currentTimeMillis() } }
        if (veille > 0) return CompositionLocalProvider(LocalTemps provides temps(x)) { Veille(x, veille, TachesApp.module.id !in coupes) { app.toucher() } }
    }
    CompositionLocalProvider(LocalEcartes provides app.ecartes) { Navigation(x, modulesPour(role, coupes), lien, demande = demande, vue = app.avis::voir) { retour -> Reglages(app, x, coupes, retour) } }
}

@Composable
fun Navigation(x: Contexte, modules: List<ModuleApp>, lien: Lien, depart: String = ACCUEIL, demande: String? = null, vue: (String) -> Unit = {}, reglages: @Composable (() -> Unit) -> Unit) =
    CompositionLocalProvider(LocalTemps provides temps(x), LocalModulesActifs provides modules.map { it.module.id }.toSet()) { Pages(x, modules, lien, depart, demande, vue, reglages) }

/** Paysage du moment. La neige n'est montrée que si elle est vraiment là. */
fun temps(x: Contexte): Temps = Meteos.etat(x.docs, x.maintenant).let { Temps(Meteos.saison(x.aujourdhui), it?.neigeAuSol == true || it?.ciel == Ciel.NEIGE, it?.ciel) }

@Composable
private fun Pages(x: Contexte, modules: List<ModuleApp>, lien: Lien, depart: String, demande: String?, vue: (String) -> Unit, reglages: @Composable (() -> Unit) -> Unit) {
    var page by rememberSaveable { mutableStateOf(depart) }
    // Page demandée en touchant une notification.
    LaunchedEffect(demande) { if (demande == ACCUEIL || modules.any { it.module.id == demande?.substringBefore('/') }) page = demande!! }
    LaunchedEffect(page) { vue(page) }
    // Module à montrer dans sa rubrique, quand on vient de l'accueil ou d'une notification.
    var ancre by rememberSaveable { mutableStateOf(demande?.takeIf { it == page }) }
    LaunchedEffect(demande) { if (demande != null) ancre = demande }
    // Toucher de nouveau une rubrique la ramène à son début et ferme ce qui y était ouvert.
    var tour by rememberSaveable { mutableIntStateOf(0) }
    val module = modules.find { it.module.id == page.substringBefore('/') }
    val interieure = page.substringAfter('/', "").ifEmpty { null }
    fun presents(r: Rubrique) = r.modules.filter { it in modules }
    val rubrique = if (module != null) RUBRIQUES.first { module in it.modules } else RUBRIQUES.find { it.page == page && presents(it).isNotEmpty() }
    fun entree(r: Rubrique) = r.page ?: presents(r).let { l -> l.firstOrNull { !it.pleinEcran } ?: l.first() }.module.id
    val retour = {
        page = when {
            module != null && interieure != null -> module.module.id
            module != null && (module.pleinEcran || rubrique!!.page != null) -> entree(rubrique!!).takeIf { it != page } ?: ACCUEIL
            else -> ACCUEIL
        }
        // Un module en plein écran se referme sur sa tuile, pas sur le module voisin.
        ancre = if (module?.pleinEcran == true) module.module.id else page
    }
    BackHandler(page != ACCUEIL) { retour() }
    if (page == REGLAGES) return reglages { page = ACCUEIL }
    if (page == VUE3D) return Maison3D(x, modules, retour) { page = it; ancre = it }
    fun dedans(m: ModuleApp, id: String?) = Interieure(id, retour, lien == Lien.CONNECTE) { page = "${m.module.id}/$it" }
    if (module?.pleinEcran == true) return CompositionLocalProvider(LocalInterieure provides dedans(module, interieure)) { module.Ecran(x) }

    Column(Modifier.fillMaxSize().background(c.fond).navigationBarsPadding().imePadding()) {
        val marge = Modifier.weight(1f).fillMaxWidth().padding(horizontal = d(48, 20)).padding(top = d(28, 16))
        val voisines = RUBRIQUES.filter { it.onglet == rubrique?.onglet && presents(it).isNotEmpty() }
        when {
            rubrique == null -> Accueil(x, modules, lien) { page = it; ancre = it }
            module == null -> {
                Entete(rubrique.nom, rubrique.onglet.entree().nom)
                Hors(lien)
                key(tour) { AccueilJeux(x, marge) { page = it } }
            }
            interieure == null && rubrique.page != null -> {
                Entete(module.module.nom, retour = retour)
                Hors(lien)
                Column(marge) { CompositionLocalProvider(LocalInterieure provides dedans(module, null)) { module.Ecran(x) } }
            }
            interieure != null -> {
                Entete(module.titre(x, interieure), retour = retour)
                Hors(lien)
                Column(marge) { CompositionLocalProvider(LocalInterieure provides dedans(module, interieure)) { module.Ecran(x) } }
            }
            else -> {
                val pile = remember(rubrique, tour) { Pile() }
                val section = rubrique.onglet.entree().nom
                Entete(pile.seul?.let { id -> modules.find { it.module.id == id }?.module?.nom } ?: rubrique.nom, section.takeIf { it != rubrique.nom })
                Hors(lien)
                key(rubrique, tour) { PageRubrique(x, presents(rubrique), pile, ancre, marge, { page = it }) { dedans(it, null) } }
            }
        }
        if (voisines.size > 1) SousMenu(voisines, rubrique) { page = entree(it); ancre = null; tour++ }
        val entrees = listOf(Entree(ACCUEIL, "Accueil", R.drawable.ic_maison)) +
            Onglet.entries.filter { o -> modules.any { it.module.onglet == o } }.map { it.entree() }
        Barre(entrees, rubrique?.onglet?.name ?: page) { id ->
            page = RUBRIQUES.firstOrNull { it.onglet.name == id && presents(it).isNotEmpty() }?.let { entree(it) } ?: ACCUEIL
            ancre = null; tour++
        }
    }
}

/** Tout le contenu d'une rubrique, à faire défiler d'un seul geste. Seul dans sa rubrique, un module garde toute la page. */
@Composable
private fun PageRubrique(x: Contexte, modules: List<ModuleApp>, pile: Pile, ancre: String?, marge: Modifier, ouvrir: (String) -> Unit, dedans: (ModuleApp) -> Interieure) {
    modules.singleOrNull()?.let { m -> return Column(marge) { CompositionLocalProvider(LocalInterieure provides dedans(m)) { m.Ecran(x) } } }
    val positions = remember { mutableStateMapOf<String, Int>() }
    val paires = if (grand) modules.mapNotNull { m -> m.aDroite?.takeIf { it in modules }?.let { m to it } }.toMap() else emptyMap()
    val rangs = modules - paires.values.toSet()
    LaunchedEffect(ancre) {
        if (ancre != null && rangs.drop(1).any { it.module.id == ancre }) pile.defilement.scrollTo(snapshotFlow { positions[ancre] }.filterNotNull().first())
    }
    LaunchedEffect(pile.seul) { if (pile.seul != null) pile.defilement.scrollTo(0) else pile.reprendre() }
    BoxWithConstraints(marge) {
        val hauteur = maxHeight * .78f // La suite dépasse en bas : on voit qu’il y en a une.
        Column(Modifier.fillMaxSize().verticalScroll(pile.defilement)) {
            rangs.forEachIndexed { i, m ->
                val id = m.module.id
                val voisin = paires[m]
                if (voisin != null) Row(Modifier.fillMaxWidth().padding(top = if (i > 0) d(34, 20) else 0.dp), Arrangement.spacedBy(d(30, 16))) {
                    listOf(m to 1.3f, voisin to 1f).forEach { (v, part) ->
                        Column(Modifier.weight(part)) {
                            Titre(v.module.nom); Espace(20, 12)
                            CompositionLocalProvider(LocalInterieure provides dedans(v), LocalPlace provides Place(pile, v.module.id)) { v.Ecran(x) }
                        }
                    }
                } else if (pile.seul == null || pile.seul == id) key(id) {
                    Column(Modifier.fillMaxWidth().onGloballyPositioned { positions[id] = it.positionInParent().y.toInt() }) {
                        if (pile.seul == null) {
                            if (i > 0) Espace(34, 20)
                            if (!m.pleinEcran) { Titre(m.module.nom); Espace(20, 12) }
                        }
                        when {
                            m.pleinEcran -> Tuiles(x, listOf(m), ouvrir, 1)
                            m.hauteurFixe(x) -> Column(Modifier.height(hauteur)) { CompositionLocalProvider(LocalInterieure provides dedans(m)) { m.Ecran(x) } }
                            else -> CompositionLocalProvider(LocalInterieure provides dedans(m), LocalPlace provides Place(pile, id)) { m.Ecran(x) }
                        }
                    }
                }
            }
            Espace(24, 14)
        }
    }
}

/** Page où plusieurs modules se suivent. `seul` : module qui a ouvert une partie ou une saisie et cache les autres. */
class Pile {
    val defilement = ScrollState(0)
    var seul by mutableStateOf<String?>(null)
        private set
    private var avant = 0
    fun isoler(id: String) { if (seul == null) avant = defilement.value; seul = id }
    fun rendre(id: String) { if (seul == id) seul = null }
    /** Revient là où la page était avant d'isoler un module. */
    suspend fun reprendre() { if (avant > 0) { val y = avant; avant = 0; withTimeoutOrNull(500) { snapshotFlow { defilement.maxValue }.first { it >= y } }; defilement.scrollTo(y) } }
}
data class Place(val pile: Pile, val id: String)
/** Nul quand le module a toute la page pour lui. */
val LocalPlace = compositionLocalOf<Place?> { null }

/** Fait défiler le module, sauf si la page qu'il partage défile déjà. */
@Composable
fun Modifier.defile(): Modifier = if (LocalPlace.current != null) fillMaxWidth() else fillMaxSize().verticalScroll(rememberScrollState())

/** À appeler par une saisie ou une partie ouverte sur place : les autres modules de la page se cachent. */
@Composable
fun SeulEnPage() {
    val place = LocalPlace.current ?: return
    DisposableEffect(place) { place.pile.isoler(place.id); onDispose { place.pile.rendre(place.id) } }
}

/** Rubriques de la section ouverte, juste au-dessus de la barre des sections. */
@Composable
private fun SousMenu(rubriques: List<Rubrique>, choisie: Rubrique?, ouvrir: (Rubrique) -> Unit) = Box(Modifier.fillMaxWidth().padding(horizontal = d(40, 14)), Alignment.BottomCenter) {
    Box(Modifier.fillMaxWidth().height(d(3, 2)).background(c.trait))
    Row(Modifier.fillMaxWidth()) {
        rubriques.forEach { r ->
            val actif = r == choisie
            Column(Modifier.weight(r.nom.length + 4f).heightIn(min = d(96, 50)).selectable(actif, role = RoleAcces.Tab) { ouvrir(r) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.heightIn(min = d(88, 46)), Alignment.Center) { Texte(r.nom, t(32, 15), graisse = if (actif) 800 else 600, couleur = if (actif) c.encre else c.discret, lignes = 1) }
                Box(Modifier.fillMaxWidth().height(d(8, 4)).background(if (actif) c.fort else Color.Transparent))
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Accueil(x: Contexte, modules: List<ModuleApp>, lien: Lien, ouvrir: (String) -> Unit) {
    val m = LocalMaintenant.current
    val date = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH).format(m).replaceFirstChar { it.uppercase() }
    val heure = DateTimeFormatter.ofPattern("HH:mm").format(m)
    val ecartes = LocalEcartes.current
    var annulable by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    fun ecarter(nom: String, paves: Map<String, Set<String>>) { annulable = nom to ecartes.ecarter(paves) }
    if (grand) {
        val temps = Meteos.etat(x.docs, x.maintenant)
        Entete(heure, date, maison = true, coin = Saints.du(x.aujourdhui), reperes = modules.flatMap { it.reperes(x, ouvrir) }, pieces = x.docs, dessous = { if (temps != null) Texte("${degres(temps.temperature)}, ${temps.ciel.nom.lowercase()}", t(34, 16), graisse = 600, couleur = if (LocalNuit.current) Color.White else Color(0xFF122033)) }) { BoutonRond(R.drawable.ic_reglages, "Réglages") { ouvrir(REGLAGES) } }
    } else {
        Entete(date, "${if (m.hour in 5..17) "Bonjour" else "Bonsoir"} ${x.moi?.let(x::nom).orEmpty()}", coin = Saints.du(x.aujourdhui)) { BoutonRond(R.drawable.ic_reglages, "Réglages") { ouvrir(REGLAGES) } }
    }
    Hors(lien)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = d(48, 20)).padding(top = d(20, 16))) {
        Alertes.actives(x.docs).forEach { Alerte(it.texte("texte")); Espace(20, 12) }
        if (TachesApp in modules) TachesApp.Bandeaux(x, ouvrir)
        if (!grand) { Bouton("Voir la maison en 3D", Modifier.fillMaxWidth(), icone = R.drawable.ic_tourner) { ouvrir(VUE3D) }; Espace(20, 14) }
        val moment = Moment.de(m.hour)
        val carte = duMoment(x, modules, moment)
        val montres = modules.associate { it.module.id to if (it.accueil(x)) it.nouveautes(x) else null }
        LaunchedEffect(montres, carte?.nouveautes) { ecartes.ranger(montres + listOfNotNull(carte?.let { it.id to it.nouveautes })) }
        val carteVisible = carte?.takeIf { !ecartes.cache(it.id, it.nouveautes) }
        // Les modules de la carte partent avec elle : ils ne reviennent pas en tuiles quand le moment change.
        if (carteVisible != null) key(carteVisible.id) { carteVisible.dessin(Modifier.ecartable { ecarter(carteVisible.nom, mapOf(carteVisible.id to carteVisible.nouveautes) + montres.filterKeys { it in carteVisible.modules }.mapNotNull { (id, l) -> l?.let { id to it } }) }, ouvrir); Espace(24, 12) }
        // Un module écarté n'a plus ni tuile ni icône jusqu'à la prochaine nouveauté. Il reste dans son onglet.
        val (pleins, vides) = modules.filter { m ->
            m.module.id !in carteVisible?.modules.orEmpty() && !(m.ecartable(x) && ecartes.cache(m.module.id, montres[m.module.id].orEmpty()))
        }.partition { montres[it.module.id] != null }
        if (pleins.isNotEmpty() || modules.isEmpty()) Tuiles(x, moment.ordonner(pleins).sortedByDescending { it.prioritaire(x) }, ouvrir) { m -> ecarter(m.module.nom, mapOf(m.module.id to m.nouveautes(x))) }
        if (vides.isNotEmpty()) { if (pleins.isNotEmpty() || carteVisible != null) Espace(30, 16); Raccourcis(vides, ouvrir) }
        Espace(24, 14)
    }
    annulable?.let { (nom, annuler) ->
        LaunchedEffect(annuler) { delay(6_000); annulable = null }
        Row(Modifier.fillMaxWidth().padding(horizontal = d(48, 20)).padding(top = d(12, 8)).clip(RoundedCornerShape(d(30, 16))).background(c.doux).padding(d(24, 12)), Arrangement.spacedBy(d(20, 10)), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Corps(nom, graisse = 700); Note("De retour à la prochaine nouveauté", couleur = c.encre) }
            Bouton("Annuler", fort = true) { annuler(); annulable = null }
        }
    }
}

/** Modules qui n'ont rien à montrer : une petite icône suffit pour les ouvrir. */
@Composable
private fun Raccourcis(modules: List<ModuleApp>, ouvrir: (String) -> Unit) {
    val parRang = if (grand) 8 else 5
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(18, 10))) {
        modules.chunked(parRang).forEach { rang ->
            Row(Modifier.fillMaxWidth()) {
                rang.forEach { m ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(d(24, 14))).clickable(role = RoleAcces.Button) { ouvrir(m.module.id) }.padding(vertical = d(8, 5)), Arrangement.spacedBy(d(8, 4)), Alignment.CenterHorizontally) {
                        Box(Modifier.size(d(76, 44)).clip(CircleShape).background(c.carte.copy(alpha = .7f)), Alignment.Center) { Icone(m.icone, d(34, 20), couleur = c.discret) }
                        Texte(m.nomCourt, t(22, 11), graisse = 600, couleur = c.discret, lignes = 1)
                    }
                }
                repeat(parRang - rang.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Deux colonnes sur l'écran central, une seule sur un téléphone. */
@Composable
private fun Tuiles(x: Contexte, modules: List<ModuleApp>, ouvrir: (String) -> Unit, colonnes: Int = if (grand) 2 else 1, ecarter: ((ModuleApp) -> Unit)? = null) =
    Column(verticalArrangement = Arrangement.spacedBy(d(24, 12))) {
        if (modules.isEmpty()) Vide("Aucun module actif. Activez-les dans les réglages.")
        modules.chunked(colonnes).forEach { rang ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(d(24, 12))) {
                rang.forEach { m -> key(m.module.id) {
                    val (titre, note) = m.resume(x)
                    Carte((if (ecarter != null && m.ecartable(x)) Modifier.ecartable { ecarter(m) } else Modifier).weight(1f).fillMaxHeight().heightIn(min = if (colonnes > 1) d(250, 0) else 0.dp), { ouvrir(m.module.id) }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(d(14, 8)), verticalAlignment = Alignment.CenterVertically) {
                            Icone(m.icone, d(38, 21), couleur = c.discret)
                            Note(m.module.nom)
                        }
                        Espace(18, 6)
                        Texte(titre, t(42, 20), graisse = 800, lignes = 2)
                        Texte(note, t(28, 14), couleur = c.discret, lignes = 2)
                    }
                } }
                if (rang.size < colonnes) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            }
        }
    }

@Composable
private fun Hors(lien: Lien) {
    if (lien == Lien.CONNECTE) return
    Column(Modifier.fillMaxWidth().padding(horizontal = d(48, 20)).padding(top = d(12, 10)).clip(RoundedCornerShape(d(30, 16))).background(c.doux).padding(d(24, 12))) {
        Note("Écran central injoignable. Vos changements partiront à la reconnexion.", couleur = c.encre)
    }
}

@Composable
private fun Alerte(texte: String) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(d(30, 16))).background(Color(0xFFFFDDB5)).padding(d(28, 14))) { Corps(texte, graisse = 700, couleur = Color(0xFF4A2600)) }

@Composable
private fun Barre(entrees: List<Entree>, choisi: String, ouvrir: (String) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = d(40, 14), vertical = d(18, 10)).clip(RoundedCornerShape(d(50, 24))).background(c.carte.copy(alpha = .6f)).padding(d(8, 5)),
    Arrangement.spacedBy(d(6, if (entrees.size > 6) 1 else 4)),
) {
    // Au-delà de six onglets, le nom passe sous l'icône sur l'écran central et rétrécit sur un téléphone.
    val serre = entrees.size > 6
    entrees.forEach { e ->
        val actif = e.id == choisi
        val encre = if (actif) c.surFort else c.discret
        val forme = if (grand) CircleShape else RoundedCornerShape(d(42, 18))
        val base = Modifier.weight(1f).heightIn(min = d(88, 54)).clip(forme).background(if (actif) c.fort else Color.Transparent)
            .selectable(actif, role = RoleAcces.Tab) { ouvrir(e.id) }
        if (grand && !serre) Row(base, Arrangement.spacedBy(d(12, 0), Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Icone(e.icone, d(36, 0), couleur = encre); Texte(e.nom, t(28, 0), graisse = 700, couleur = encre, lignes = 1)
        } else Column(base, Arrangement.Center, Alignment.CenterHorizontally) {
            Icone(e.icone, d(34, 22), couleur = encre); Texte(e.nom, t(25, if (serre) 11 else 13), graisse = 700, couleur = encre, lignes = 1)
        }
    }
}

@Composable
fun ChoixProfil(x: Contexte, relie: Boolean, choisir: (String) -> Unit) {
    var nom by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(c.fond).imePadding().verticalScroll(rememberScrollState())) {
        Entete("Qui êtes-vous ?", "Ce téléphone vous sera attribué")
        Column(Modifier.padding(d(48, 20)).navigationBarsPadding(), Arrangement.spacedBy(d(20, 12))) {
            if (!relie && x.profils.isEmpty()) Vide("Connexion à l’écran central…")
            x.profils.forEach { p ->
                Carte(Modifier.fillMaxWidth(), { choisir(p.id) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(d(20, 14)), verticalAlignment = Alignment.CenterVertically) {
                        Visage(x, p.id, d(76, 44)); Corps(p.texte("nom"), graisse = 700)
                    }
                }
            }
            if (relie) {
                Espace(10, 6)
                Titre(if (x.profils.isEmpty()) "Votre prénom" else "Vous n’êtes pas dans la liste ?")
                Champ(nom, { nom = it }, "Prénom", Modifier.fillMaxWidth(), KeyboardCapitalizationMots)
                Bouton("Continuer", Modifier.fillMaxWidth(), fort = true, actif = nom.isNotBlank()) { choisir(x.noeud.creerProfil(nom)) }
            }
        }
    }
}

val KeyboardCapitalizationMots = androidx.compose.ui.text.input.KeyboardCapitalization.Words

@Composable
private fun LienPerdu(relier: () -> Unit) = Column(Modifier.fillMaxSize().background(c.fond)) {
    Entete("Téléphone retiré")
    Column(Modifier.padding(d(48, 20)), Arrangement.spacedBy(d(24, 14))) {
        Corps("Ce téléphone a été retiré de l’écran central. Pour l’utiliser à nouveau, reliez-le avec un code.", graisse = 500)
        Bouton("Relier ce téléphone", Modifier.fillMaxWidth(), fort = true, clic = relier)
    }
}

const val ACCUEIL = "accueil"
const val REGLAGES = "reglages"
const val VUE3D = "maison-3d"
const val PAGE_JEUX = "jeux"
