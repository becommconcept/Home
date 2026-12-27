package maison.app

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
import maison.app.modules.NavalApp
import maison.app.modules.degres
import maison.app.modules.enMs
import maison.regles.Alertes
import maison.regles.Ciel
import maison.regles.Meteos
import maison.regles.Naval
import maison.regles.PhaseNavale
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
    Onglet.JEUX -> Entree(name, "Jeux", R.drawable.ic_jeux)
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
        val geste by app.geste.collectAsState()
        val minutes = ReglagesMaison.veille(docs).minutes
        var veille by remember { mutableLongStateOf(0) }
        // Une partie lancée depuis un téléphone s'affiche d'elle-même, sauf si quelqu'un se sert de l'écran à cet instant.
        val lancees = remember(docs) { Naval.parties(docs).filter { it.phase == PhaseNavale.PLACEMENT }.map { "${it.id} ${it.version}" }.toSet() }
        var connues by remember { mutableStateOf(lancees) }
        LaunchedEffect(lancees) {
            val neuve = (lancees - connues).firstOrNull(); connues = lancees
            if (neuve != null && NavalApp.module.id !in coupes && System.nanoTime() - app.geste.value > 20_000_000_000L) { app.toucher(); app.avis.ouvrir("${NavalApp.module.id}/${neuve.substringBefore(' ')}") }
        }
        LaunchedEffect(geste, minutes) { veille = 0; if (minutes > 0) { delay(minutes * 60_000L); veille = System.currentTimeMillis() } }
        if (veille > 0) return CompositionLocalProvider(LocalTemps provides temps(x)) { Veille(x, veille) { app.toucher() } }
    }
    Navigation(x, modulesPour(role, coupes), lien, demande = demande, vue = app.avis::voir) { retour -> Reglages(app, x, coupes, retour) }
}

@Composable
fun Navigation(x: Contexte, modules: List<ModuleApp>, lien: Lien, depart: String = ACCUEIL, demande: String? = null, vue: (String) -> Unit = {}, reglages: @Composable (() -> Unit) -> Unit) =
    CompositionLocalProvider(LocalTemps provides temps(x)) { Pages(x, modules, lien, depart, demande, vue, reglages) }

/** Paysage du moment. La neige n'est montrée que si elle est vraiment là. */
fun temps(x: Contexte): Temps = Meteos.etat(x.docs, x.maintenant).let { Temps(Meteos.saison(x.aujourdhui), it?.neigeAuSol == true || it?.ciel == Ciel.NEIGE, it?.ciel) }

@Composable
private fun Pages(x: Contexte, modules: List<ModuleApp>, lien: Lien, depart: String, demande: String?, vue: (String) -> Unit, reglages: @Composable (() -> Unit) -> Unit) {
    var page by rememberSaveable { mutableStateOf(depart) }
    // Page demandée en touchant une notification.
    LaunchedEffect(demande) { if (demande == ACCUEIL || modules.any { it.module.id == demande?.substringBefore('/') }) page = demande!! }
    LaunchedEffect(page) { vue(page) }
    val module = modules.find { it.module.id == page.substringBefore('/') }
    val interieure = page.substringAfter('/', "").ifEmpty { null }
    val retour = { page = if (module != null && interieure != null) module.module.id else module?.let { m -> m.module.onglet.name.takeIf { o -> plusieurs(modules, o) } } ?: ACCUEIL }
    BackHandler(page != ACCUEIL) { retour() }
    if (page == REGLAGES) return reglages { page = ACCUEIL }
    val dedans = Interieure(interieure, retour, lien == Lien.CONNECTE) { page = "${module?.module?.id}/$it" }
    if (module?.pleinEcran == true) return CompositionLocalProvider(LocalInterieure provides dedans) { module.Ecran(x) }

    val onglet = module?.module?.onglet?.name ?: page
    Column(Modifier.fillMaxSize().background(c.fond).navigationBarsPadding().imePadding()) {
        val marge = Modifier.weight(1f).fillMaxWidth().padding(horizontal = d(48, 20)).padding(top = d(28, 16))
        when {
            module != null -> {
                Entete(module.titre(x, interieure), retour = retour)
                Hors(lien)
                Column(marge) { CompositionLocalProvider(LocalInterieure provides dedans) { module.Ecran(x) } }
            }
            page == ACCUEIL -> Accueil(x, modules, lien) { page = it }
            else -> {
                Entete(Onglet.valueOf(page).entree().nom)
                Hors(lien)
                Column(marge.verticalScroll(rememberScrollState())) { Tuiles(x, modules.filter { it.module.onglet.name == page }) { page = it } }
            }
        }
        val entrees = listOf(Entree(ACCUEIL, "Accueil", R.drawable.ic_maison)) +
            Onglet.entries.filter { o -> modules.any { it.module.onglet == o } }.map { it.entree() }
        Barre(entrees, onglet) { id ->
            // Un onglet qui ne contient qu'un module l'ouvre directement.
            page = modules.filter { it.module.onglet.name == id }.singleOrNull()?.module?.id ?: id
        }
    }
}

private fun plusieurs(modules: List<ModuleApp>, onglet: String) = modules.count { it.module.onglet.name == onglet } > 1

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Accueil(x: Contexte, modules: List<ModuleApp>, lien: Lien, ouvrir: (String) -> Unit) {
    val m = LocalMaintenant.current
    val date = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH).format(m).replaceFirstChar { it.uppercase() }
    val heure = DateTimeFormatter.ofPattern("HH:mm").format(m)
    if (grand) {
        val temps = Meteos.etat(x.docs, x.maintenant)
        Entete(heure, date, maison = true, coin = Saints.du(x.aujourdhui), dessous = { if (temps != null) Texte("${degres(temps.temperature)}, ${temps.ciel.nom.lowercase()}", t(34, 16), graisse = 600, couleur = if (LocalNuit.current) Color.White else Color(0xFF122033)) }) { BoutonRond(R.drawable.ic_reglages, "Réglages") { ouvrir(REGLAGES) } }
    } else {
        Entete(date, "${if (m.hour in 5..17) "Bonjour" else "Bonsoir"} ${x.moi?.let(x::nom).orEmpty()}", coin = Saints.du(x.aujourdhui)) { BoutonRond(R.drawable.ic_reglages, "Réglages") { ouvrir(REGLAGES) } }
    }
    Hors(lien)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = d(48, 20)).padding(top = d(20, 16))) {
        Alertes.actives(x.docs).forEach { Alerte(it.texte("texte")); Espace(20, 12) }
        val moment = Moment.de(m.hour)
        val carte = duMoment(x, modules, moment)
        carte?.second?.let { it(ouvrir); Espace(24, 12) }
        val (pleins, vides) = modules.filter { it.module.id !in carte?.first.orEmpty() }.partition { it.accueil(x) }
        if (pleins.isNotEmpty() || modules.isEmpty()) Tuiles(x, moment.ordonner(pleins), ouvrir)
        if (vides.isNotEmpty()) { if (pleins.isNotEmpty() || carte != null) Espace(30, 16); Raccourcis(vides, ouvrir) }
        Espace(24, 14)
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
private fun Tuiles(x: Contexte, modules: List<ModuleApp>, ouvrir: (String) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(d(24, 12))) {
        if (modules.isEmpty()) Vide("Aucun module actif. Activez-les dans les réglages.")
        modules.chunked(if (grand) 2 else 1).forEach { rang ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(d(24, 12))) {
                rang.forEach { m ->
                    val (titre, note) = m.resume(x)
                    Carte(Modifier.weight(1f).fillMaxHeight().heightIn(min = d(250, 0)), { ouvrir(m.module.id) }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(d(14, 8)), verticalAlignment = Alignment.CenterVertically) {
                            Icone(m.icone, d(38, 21), couleur = c.discret)
                            Note(m.module.nom)
                        }
                        Espace(18, 6)
                        Texte(titre, t(42, 20), graisse = 800, lignes = 2)
                        Texte(note, t(28, 14), couleur = c.discret, lignes = 2)
                    }
                }
                if (grand && rang.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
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
