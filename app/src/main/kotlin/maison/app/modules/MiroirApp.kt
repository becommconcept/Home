package maison.app.modules

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Contexte
import maison.app.Corps
import maison.app.EtatMiroir
import maison.app.LocalInterieure
import maison.app.Maison
import maison.app.ModuleApp
import maison.app.MoteurWebRtc
import maison.app.R
import maison.app.Reflet
import maison.app.d
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

/** Se voir dans l'écran, comme dans une glace. Rien n'est partagé avec les autres appareils. */
object MiroirApp : ModuleApp {
    override val module = Module("miroir", "Miroir", Onglet.LOISIRS, emptySet())
    override val icone = R.drawable.ic_miroir
    override val pleinEcran = true
    /** Un miroir oublié ne laisse ni la caméra ni l'écran allumés. */
    private const val DUREE = 15 * 60_000L

    override fun accueil(x: Contexte) = false
    override fun resume(x: Contexte) = "Se voir en direct" to "Rien n’est enregistré"

    @Composable
    override fun Ecran(x: Contexte) {
        val contexte = LocalContext.current
        val app = contexte.applicationContext as? Maison
        val fermer by rememberUpdatedState(LocalInterieure.current.retour)
        val appel by remember(app) { app?.telephonie?.etat ?: MutableStateFlow(null) }.collectAsState()
        fun permis() = ContextCompat.checkSelfPermission(contexte, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        var accorde by remember { mutableStateOf(permis()) }
        var refuse by remember { mutableStateOf(false) }
        var devant by remember { mutableStateOf(false) }
        var essai by remember { mutableIntStateOf(0) }
        var etat by remember { mutableStateOf(EtatMiroir.OUVERTURE) }
        val accord = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { accorde = it; refuse = !it }
        // Application quittée ou écran éteint : la caméra se ferme aussitôt.
        LifecycleStartEffect(Unit) { devant = true; accorde = permis(); onStopOrDispose { devant = false } }
        LaunchedEffect(devant) {
            if (!devant) return@LaunchedEffect
            // L'écran central ne passe pas en veille pendant qu'on se regarde.
            repeat((DUREE / PAS).toInt()) { app?.toucher(); delay(PAS) }
            fermer()
        }
        val occupe = appel?.actif == true
        val aCamera = remember(essai, accorde) { MoteurWebRtc.camera(contexte) }
        Glace(
            message = when {
                occupe -> "Un appel est en cours : la caméra est occupée."
                !aCamera -> if (x.role == Role.CENTRAL) "Aucune caméra sur cet écran. Branchez une webcam USB, puis réessayez." else "Aucune caméra sur cet appareil."
                !accorde -> if (refuse) "Android n’a pas accordé la caméra. Elle s’autorise dans les paramètres de l’appareil, Applications, Maison, Autorisations." else "Le miroir a besoin de la caméra. L’image reste sur cet appareil et n’est pas enregistrée."
                etat == EtatMiroir.PANNE -> "La caméra ne répond pas. Une autre application s’en sert peut-être."
                etat == EtatMiroir.OUVERTURE -> "Ouverture de la caméra…"
                else -> null
            },
            action = when {
                occupe -> null
                !aCamera || accorde && etat == EtatMiroir.PANNE -> "Réessayer" to { etat = EtatMiroir.OUVERTURE; essai++ }
                !accorde -> "Autoriser la caméra" to { accord.launch(Manifest.permission.CAMERA) }
                else -> null
            },
            fermer = { fermer() },
        ) {
            if (devant && accorde && aCamera && !occupe && etat != EtatMiroir.PANNE) {
                val reflet = remember(essai) { Reflet(contexte.applicationContext, { etat = it }) { app?.miroir?.compareAndSet(it, null) } }
                DisposableEffect(reflet) {
                    app?.miroir?.value = reflet
                    reflet.ouvrir()
                    onDispose { reflet.fermer(); if (etat == EtatMiroir.MONTRE) etat = EtatMiroir.OUVERTURE }
                }
                AndroidView({ reflet.vue }, Modifier.fillMaxSize())
            }
        }
    }

    private const val PAS = 30_000L
}

/** Tout l'écran sert de glace : seul le bouton pour fermer est posé dessus. */
@Composable
fun Glace(message: String?, action: Pair<String, () -> Unit>?, fermer: () -> Unit, image: @Composable () -> Unit) = Box(Modifier.fillMaxSize().background(Color(0xFF0B1322))) {
    image()
    if (message != null) Column(Modifier.align(Alignment.Center).padding(d(90, 32)), Arrangement.spacedBy(d(36, 20)), Alignment.CenterHorizontally) {
        Corps(message, couleur = Color(0xFFF1F5FA))
        action?.let { (nom, faire) -> Bouton(nom, fort = true, clic = faire) }
    }
    BoutonRond(R.drawable.ic_fermer, "Fermer le miroir", Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(d(36, 16)), clic = fermer)
}
