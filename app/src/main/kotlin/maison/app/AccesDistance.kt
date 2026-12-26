package maison.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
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

private const val TAILSCALE = "com.tailscale.ipn"

@Composable
fun AccesDistance(x: Contexte) {
    val contexte = LocalContext.current
    var actif by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { actif = Decouverte.adressePrivee() != null; onPauseOrDispose {} }
    val voie by remember(x.noeud) { (x.noeud as? Telephone)?.voie ?: MutableStateFlow<Adresse?>(null) }.collectAsState()
    EtatDistance(x.role, Distance.adresse(x.docs) != null, actif, voie?.let { Distance.privee(it.hote) }) { ouvrirTailscale(contexte) }
}

/** `connue` : l'écran central a partagé son adresse. `internet` : chemin actuel du téléphone, nul s'il n'est pas relié. */
@Composable
fun EtatDistance(role: Role, connue: Boolean, actif: Boolean, internet: Boolean?, ouvrir: () -> Unit) = Section("Accès à distance") {
    when {
        role == Role.CENTRAL && actif -> Corps("Prêt. Les téléphones reliés peuvent se connecter hors du Wi-Fi.")
        role == Role.CENTRAL -> Corps("Installez Tailscale sur cet appareil, connectez-vous et activez-le.")
        internet == true -> Corps("Relié par Internet.")
        !connue -> Corps("Commencez par activer Tailscale sur l’écran central.")
        actif -> Corps("Prêt. Ce téléphone peut se connecter hors du Wi-Fi.")
        else -> Corps("Installez Tailscale sur ce téléphone, avec le même compte que l’écran central, et activez-le.")
    }
    if (!actif && (role == Role.CENTRAL || connue)) Bouton("Ouvrir Tailscale", Modifier.fillMaxWidth(), fort = true, clic = ouvrir)
    else if (actif) Note("Tailscale doit rester actif sur l’écran central et sur le téléphone.")
}

/** Ouvre l'application si elle est là, sinon sa page dans le magasin. */
private fun ouvrirTailscale(c: Context) {
    val page = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$TAILSCALE"))
    runCatching { c.startActivity(c.packageManager.getLaunchIntentForPackage(TAILSCALE) ?: page) }
}
