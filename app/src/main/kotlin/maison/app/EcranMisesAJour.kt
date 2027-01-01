package maison.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import maison.regles.Alarme
import maison.regles.MisesAJour
import maison.regles.Proposition
import maison.socle.Arrivee
import maison.socle.Central
import maison.socle.Lien
import maison.socle.Role
import maison.socle.Telephone
import maison.socle.versionArbitre

private fun mo(octets: Long) = "${(octets + 500_000) / 1_000_000} Mo"
private val CODE = BuildConfig.VERSION_CODE.toLong()

/** Demande d'abord l'autorisation d'Android si elle manque, puis installe. */
@Composable
private fun rememberInstaller(maj: MisesAJourApp): (Proposition) -> Unit {
    val contexte = LocalContext.current
    var attend by remember { mutableStateOf<Proposition?>(null) }
    val autorisation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { attend?.let { if (MisesAJourApp.autorise(contexte)) maj.installer(it) }; attend = null }
    return { p -> if (MisesAJourApp.autorise(contexte)) maj.installer(p) else { attend = p; runCatching { autorisation.launch(MisesAJourApp.demandeAutorisation(contexte)) } } }
}

/** À l'ouverture : la nouvelle version, sa note, et le choix de l'installer ou non. */
@Composable
fun FenetreMaj(maj: MisesAJourApp, x: Contexte) {
    val etat by maj.etat.collectAsState()
    val report by maj.report.collectAsState()
    val arrivee by x.noeud.paquets.arrivee.collectAsState()
    val installer = rememberInstaller(maj)
    val contexte = LocalContext.current
    val p = MisesAJour.offre(x.docs, x.role == Role.CENTRAL, CODE) ?: return
    val repousse = report.first == p.id && x.maintenant - report.second < MisesAJour.REPORT
    // Sur l'écran central, l'alarme passe avant : la fenêtre attend qu'elle soit coupée.
    if (repousse && etat == EtatMaj() || x.role == Role.CENTRAL && Alarme.etat(x.docs).active) return
    FenetreNouvelleVersion(p, etat, arrivee, MisesAJourApp.autorise(contexte), { installer(p) }, { maj.plusTard(p) })
}

@Composable
fun FenetreNouvelleVersion(p: Proposition, etat: EtatMaj, arrivee: Arrivee?, autorise: Boolean, installer: () -> Unit, plusTard: () -> Unit) {
    val occupe = etat.demandee != null
    AlertDialog(
        { if (!occupe) plusTard() },
        title = { Titre("Nouvelle version disponible") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(18, 10))) {
                Note("Version ${p.version}, ${mo(p.taille)}")
                if (p.note.isNotEmpty()) Corps(p.note, graisse = 500)
                if (occupe) Avancee(etat, arrivee)
                else if (etat.erreur != null) Corps(etat.erreur)
                else if (!autorise) Note("La première fois, Android demande d’autoriser Maison à installer des applications. Activez l’option, puis revenez ici.")
                else Note("Maison se ferme quelques secondes pendant l’installation.")
            }
        },
        confirmButton = { if (!occupe) Bouton(if (etat.erreur != null) "Réessayer" else "Installer", fort = true, clic = installer) },
        dismissButton = { Bouton(if (occupe) "Annuler" else "Plus tard", clic = plusTard) },
    )
}

@Composable
private fun Avancee(etat: EtatMaj, arrivee: Arrivee?) = Column(verticalArrangement = Arrangement.spacedBy(d(12, 7))) {
    val part = if (etat.installation) 1f else arrivee?.let { it.recu.toFloat() / it.total } ?: 0f
    Corps(if (etat.installation) "Installation en cours…" else "Réception : ${(part * 100).toInt()} %")
    Box(Modifier.fillMaxWidth().height(d(16, 8)).clip(CircleShape).background(c.trait)) { Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(c.fort)) }
}

/** Page « Mises à jour » des réglages. Proposer une version et voir celles des appareils est réservé aux administrateurs. */
@Composable
fun EcranMisesAJour(maj: MisesAJourApp, x: Contexte, retour: () -> Unit) {
    BackHandler(onBack = retour)
    val portee = rememberCoroutineScope()
    val etat by maj.etat.collectAsState()
    val choisi by maj.choisi.collectAsState()
    val arrivee by x.noeud.paquets.arrivee.collectAsState()
    val telephone = x.noeud as? Telephone
    val versionCentrale by remember(telephone) { telephone?.versionCentrale ?: MutableStateFlow<Int?>(versionArbitre(MisesAJour.ORDRE)) }.collectAsState()
    val lien by remember(telephone) { telephone?.lien ?: MutableStateFlow(Lien.CONNECTE) }.collectAsState()
    var lecture by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    fun lire(action: () -> String?) { lecture = true; erreur = null; portee.launch { erreur = withContext(Dispatchers.IO) { action() }; lecture = false } }
    val fichier = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) lire { maj.choisir(uri) } }
    val installer = rememberInstaller(maj)
    PageMisesAJour(
        x, etat, arrivee, choisi, lecture, erreur, lien == Lien.CONNECTE, (versionCentrale ?: 0) >= versionArbitre(MisesAJour.ORDRE), retour, installer,
        // Certains gestionnaires de fichiers ne reconnaissent pas une application : tous les fichiers sont montrés, le contenu est vérifié ensuite.
        { fichier.launch(arrayOf("*/*")) }, { lire(maj::choisirLaMienne) }, maj::proposer, maj::oublierChoix, { MisesAJour.retirer(x.noeud) },
    )
}

@Composable
fun PageMisesAJour(
    x: Contexte, etat: EtatMaj, arrivee: Arrivee?, choisi: Choisi?, lecture: Boolean, erreur: String?, relie: Boolean, centralPret: Boolean,
    retour: () -> Unit, installer: (Proposition) -> Unit, choisir: () -> Unit, laMienne: () -> Unit, proposer: (String) -> Unit, oublier: () -> Unit, retirer: () -> Unit,
) = Column(Modifier.fillMaxSize().background(c.fond).imePadding().verticalScroll(rememberScrollState())) {
    val central = x.role == Role.CENTRAL
    val p = MisesAJour.courante(x.docs)
    Entete("Mises à jour", if (central) "Écran central" else "Ce téléphone", retour)
    Column(Modifier.padding(d(48, 20)).navigationBarsPadding(), Arrangement.spacedBy(d(44, 26))) {
        Section("Cet appareil") {
            val offre = MisesAJour.offre(x.docs, central, CODE)
            Corps("Version ${BuildConfig.VERSION_NAME}")
            when {
                offre == null -> Note("Aucune mise à jour à installer.")
                etat.demandee != null -> Avancee(etat, arrivee)
                else -> { etat.erreur?.let { Corps(it) }; Bouton("Installer la version ${offre.version}", Modifier.fillMaxWidth(), fort = true) { installer(offre) } }
            }
            val contexte = LocalContext.current
            if (central && !Natives.permis(contexte)) {
                Note("Pour que l’écran central se rouvre tout seul après une mise à jour, autorisez Maison à s’afficher par-dessus les autres applications.")
                Bouton("Autoriser le retour automatique", Modifier.fillMaxWidth()) { Natives.autoriser(contexte) }
            }
        }
        if (!central && !x.configure) return@Column
        Section("Proposer une version") {
            when {
                !relie -> Vide("L’écran central est injoignable pour l’instant.")
                !centralPret -> Vide("Installez d’abord la version ${BuildConfig.VERSION_NAME} sur l’écran central, à la main.")
                lecture -> Vide("Lecture du fichier…")
                choisi != null -> Carte(Modifier.fillMaxWidth()) {
                    var note by rememberSaveable(choisi.fichier) { mutableStateOf("") }
                    Titre("Version ${choisi.version}"); Note(mo(choisi.taille)); Espace(20, 12)
                    Champ(note, { note = it.take(300) }, "Ce qui change", Modifier.fillMaxWidth()); Espace(20, 12)
                    Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) { Bouton("Proposer à tous", fort = true) { proposer(note) }; Bouton("Annuler", clic = oublier) }
                }
                else -> {
                    Note("Chacun la verra en ouvrant Maison, avec votre note. L’écran central l’installe en premier.")
                    erreur?.let { Corps(it) }
                    Bouton("Choisir un fichier", Modifier.fillMaxWidth(), fort = true, clic = choisir)
                    if (CODE >= MisesAJour.codeCentral(x.docs) && p?.code != CODE) Bouton("Proposer la version de cet appareil", Modifier.fillMaxWidth(), clic = laMienne)
                }
            }
        }
        if (p != null) Section("Version proposée") {
            Carte(Modifier.fillMaxWidth()) {
                Titre("Version ${p.version}")
                if (p.note.isNotEmpty()) Corps(p.note, graisse = 500)
                Note(
                    when {
                        p.refus != null -> p.refus!!
                        !p.prete -> if (central && arrivee != null) "Réception du fichier : ${arrivee.recu * 100 / arrivee.total} %" else if (p.source == x.noeud.appareil) "L’écran central reçoit le fichier. Gardez ce téléphone à la maison jusqu’à la fin." else "L’écran central reçoit le fichier."
                        MisesAJour.codeCentral(x.docs) < p.code -> "À installer d’abord sur l’écran central. Les téléphones la verront ensuite."
                        else -> "Proposée sur tous les téléphones."
                    },
                )
                Espace(16, 10)
                Bouton("Retirer", clic = retirer)
            }
        }
        Section("Versions installées") {
            val derniere = maxOf(MisesAJour.codeCentral(x.docs), p?.takeIf { it.refus == null }?.code ?: 0)
            MisesAJour.installees(x.docs).forEach { i ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Corps(i.profil?.let(x::profil)?.texte("nom") ?: i.nom)
                        if (i.appareil != Central.ID && i.profil?.let(x::profil) != null) Note(i.nom)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Corps(if (i.code == null) "Inconnue" else i.version)
                        Note(if (i.code != null && i.code!! >= derniere) "À jour" else "À mettre à jour", couleur = if (i.code != null && i.code!! >= derniere) c.info else c.discret)
                    }
                }
            }
            Note("Un téléphone s’affiche avec sa version à partir de la 0.127.")
        }
    }
}
