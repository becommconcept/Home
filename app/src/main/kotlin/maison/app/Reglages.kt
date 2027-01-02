package maison.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import maison.app.modules.ChoixLieu
import maison.regles.Alarme
import maison.socle.Appareil
import maison.socle.Central
import maison.socle.Invitation
import maison.socle.Role
import maison.socle.supprimer

@Composable
fun Reglages(app: Maison, x: Contexte, coupes: Set<String>, retour: () -> Unit) {
    // Ajouter un téléphone ici suffirait à couper l'alarme.
    if (x.role == Role.CENTRAL && Alarme.etat(x.docs).active) return Column(Modifier.fillMaxSize().background(c.fond)) { Entete("Réglages", "Écran central", retour); Column(Modifier.padding(d(48, 20))) { Vide("Les réglages s’ouvrent quand l’alarme est coupée.") } }
    // L'écran central est commun : ses préférences demandent le mot de passe à chaque ouverture.
    var ouvert by remember { mutableStateOf(x.role == Role.TELEPHONE) }
    if (!ouvert) return Column(Modifier.fillMaxSize().background(c.fond).imePadding().verticalScroll(rememberScrollState())) {
        Entete("Réglages", "Écran central", retour) { VersionApp() }
        Column(Modifier.padding(d(48, 20))) { PorteMotDePasse(x, app.motDePasse) { ouvert = true } }
    }
    var majOuverte by rememberSaveable { mutableStateOf(false) }
    if (majOuverte) return EcranMisesAJour(app.misesAJour, x) { majOuverte = false }
    var aConfirmer by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }
    Column(Modifier.fillMaxSize().background(c.fond).imePadding().verticalScroll(rememberScrollState())) {
        Entete("Réglages", if (x.role == Role.CENTRAL) "Écran central" else "Ce téléphone", retour) { VersionApp() }
        Column(Modifier.padding(d(48, 20)).navigationBarsPadding(), Arrangement.spacedBy(d(44, 26))) {
            (x.noeud as? Central)?.let { central ->
                val invitation by central.invitation.collectAsState()
                val appareils by central.appareils.collectAsState()
                val connectes by central.connectes.collectAsState()
                Appareils(appareils, connectes, invitation, remember(invitation) { Decouverte.adresseLocale() }, central::inviter, central::annulerInvitation) { a ->
                    aConfirmer = Triple("Retirer ${a.nom} ?", "Ce téléphone devra être relié avec un nouveau code.") { central.oublier(a.id) }
                }
            }
            if (x.role == Role.TELEPHONE) x.moi?.let(x::profil)?.let { MonProfil(x, it) { app.choisirProfil(null) } }
            if (x.role == Role.CENTRAL || x.configure) Personnes(x) { id, nom ->
                aConfirmer = Triple("Retirer $nom ?", "La personne disparaît des arrivées et des tâches, sur tous les appareils.") { x.noeud.supprimer("profil", id) }
            }
            if (x.role == Role.CENTRAL || x.configure) { NomsPieces(x); GenreRobots(x) }
            if (x.role == Role.CENTRAL) { ChoixLieu(x); ReglagesVeille(x) }
            (x.noeud as? Central)?.let { AccesSerrure(x, it); AccesCamera(x, it); ReglageMotDePasse(app.motDePasse) }
            app.connexions?.let { ReglagesComptes(it, app.internet, x) } ?: run {
                Section("Comptes et appareils") { Note("Les robots, la tondeuse, la borne et la voiture se relient une seule fois, dans les réglages de l’écran central.") }
                AccesDistance(app.internet, x)
            }
            if (x.role == Role.TELEPHONE) ReglagesAvis(app.avis)
            Bouton("Mises à jour de l’application", Modifier.fillMaxWidth(), icone = R.drawable.ic_actualiser) { majOuverte = true }
            ModulesActifs(x.role, coupes, app::activer)
        }
    }
    aConfirmer?.let { (titre, texte, action) ->
        AlertDialog(
            { aConfirmer = null },
            confirmButton = { Bouton("Retirer", fort = true) { action(); aConfirmer = null } },
            dismissButton = { Bouton("Annuler") { aConfirmer = null } },
            title = { Titre(titre) }, text = { Corps(texte, graisse = 500) },
        )
    }
}

/** Petit « i » en haut à droite : le numéro de version, sans quitter la page. */
@Composable
fun VersionApp() {
    var ouvert by remember { mutableStateOf(false) }
    BoutonRond(R.drawable.ic_info, "Version de l’application") { ouvert = true }
    if (ouvert) AlertDialog({ ouvert = false }, confirmButton = { Bouton("Fermer") { ouvert = false } }, title = { Titre("Version ${BuildConfig.VERSION_NAME}") }, text = { Corps("Installée sur cet appareil.", graisse = 500) })
}

@Composable
fun Section(titre: String, contenu: @Composable () -> Unit) = Bloc(titre, contenu)

@Composable
fun Bloc(titre: String? = null, contenu: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) { titre?.let { Titre(it) }; contenu() }

@Composable
fun Appareils(
    appareils: List<Appareil>, connectes: Set<String>, invitation: Invitation?, adresse: String?,
    inviter: () -> Unit, annuler: () -> Unit, retirer: (Appareil) -> Unit,
) = Section("Téléphones") {
    if (appareils.isEmpty() && invitation == null) Vide("Aucun téléphone relié pour l’instant.")
    appareils.forEach { a ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Corps(a.nom)
                val la = a.id in connectes
                Note(if (la) "Connecté" else "Non connecté", couleur = if (la) c.info else c.discret)
            }
            Bouton("Retirer") { retirer(a) }
        }
    }
    if (invitation != null) Carte(Modifier.fillMaxWidth()) {
        Note("Code à saisir sur le téléphone, valable 10 minutes")
        Texte(invitation.affiche, t(92, 38), graisse = 800)
        if (adresse != null) Note("Si l’écran central n’est pas trouvé, adresse : $adresse")
        Espace(16, 10)
        Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) {
            Bouton("Nouveau code", clic = inviter)
            Bouton("Fermer", clic = annuler)
        }
    } else Bouton("Ajouter un téléphone", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_plus, clic = inviter)
}

@Composable
fun ModulesActifs(role: Role, coupes: Set<String>, change: (String, Boolean) -> Unit) = Section("Modules sur cet appareil") {
    Note("Un module décoché disparaît seulement ici. Ses données restent partagées.")
    val parRang = if (grand) 3 else 2
    Column {
        modulesPour(role, emptySet()).chunked(parRang).forEach { rang ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
                rang.forEach { m -> Coche(m.module.id !in coupes, { change(m.module.id, it) }, Modifier.weight(1f), petite = true) { Texte(m.module.nom, t(27, 14), graisse = 600, lignes = 2) } }
                repeat(parRang - rang.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
