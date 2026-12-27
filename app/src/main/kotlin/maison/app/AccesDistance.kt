package maison.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.flow.MutableStateFlow
import maison.regles.Distance
import maison.socle.Adresse
import maison.socle.Role
import maison.socle.Telephone

@Composable
fun AccesDistance(internet: Internet, x: Contexte, titre: Boolean = true) {
    val contexte = LocalContext.current
    val etat by internet.etat.collectAsState()
    val voie by remember(x.noeud) { (x.noeud as? Telephone)?.voie ?: MutableStateFlow<Adresse?>(null) }.collectAsState()
    var demande by remember { mutableStateOf(false) }
    var ancienne by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        ancienne = contexte.packageManager.getLaunchIntentForPackage("com.tailscale.ipn") != null
        onPauseOrDispose {}
    }
    // La page de connexion met quelques secondes à être prête : elle s'ouvre alors d'elle-même.
    LaunchedEffect(etat.connexion, demande) {
        val page = etat.connexion
        if (demande && page != null) { demande = false; ouvrir(contexte, page) }
    }
    EtatDistance(
        x.role, etat, Distance.adresse(x.docs) != null, voie?.let { it.hote == Internet.LOCAL || Distance.privee(it.hote) } == true, ancienne,
        { demande = true; if (!etat.actif || etat.erreur) internet.activer() }, titre, internet::desactiver,
    )
}

/** `connue` : l'écran central a partagé son adresse. `ancienne` : l'application Tailscale séparée est encore installée. */
@Composable
fun EtatDistance(
    role: Role, e: EtatInternet, connue: Boolean, parInternet: Boolean, ancienne: Boolean, connecter: () -> Unit, titre: Boolean = true, desactiver: () -> Unit,
) = Bloc(if (titre) "Accès à distance" else null) {
    val central = role == Role.CENTRAL
    when {
        e.erreur -> {
            Corps("L’accès à distance n’a pas pu démarrer sur cet appareil.")
            Bouton("Réessayer", Modifier.fillMaxWidth(), fort = true, clic = connecter)
        }
        !e.actif && !central && !connue -> Corps("Commencez par l’activer sur l’écran central.")
        !e.actif -> {
            Corps(if (central) "Permet aux téléphones de joindre l’écran central hors du Wi-Fi." else "Permet de joindre l’écran central hors du Wi-Fi.")
            Note(if (central) "Un compte Tailscale gratuit suffit pour toute la maison." else "Utilisez le même compte Tailscale que sur l’écran central.")
            Bouton("Activer", Modifier.fillMaxWidth(), fort = true, clic = connecter)
        }
        e.connexion != null -> {
            Corps("Identifiez-vous dans le navigateur, puis revenez ici.")
            Bouton("Ouvrir la page de connexion", Modifier.fillMaxWidth(), fort = true, clic = connecter)
        }
        !e.identifie || central && e.ip == null -> Corps("Connexion en cours…")
        parInternet -> Corps("Relié par Internet.")
        else -> Corps(if (central) "Prêt. Les téléphones peuvent se connecter hors du Wi-Fi." else "Prêt. Hors du Wi-Fi, ce téléphone passera seul par Internet.")
    }
    if (e.identifie && e.connexion == null && !e.erreur && ancienne) Note("L’application Tailscale n’est plus nécessaire sur cet appareil : vous pouvez la désinstaller.")
    if (e.actif) Bouton("Désactiver", Modifier.fillMaxWidth(), clic = desactiver)
}

private fun ouvrir(c: Context, page: String) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page))) } }
