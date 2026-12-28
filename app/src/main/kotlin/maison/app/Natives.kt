package maison.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as RoleAcces
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import maison.services.Commandes
import maison.services.Service
import maison.socle.Role

/** Application d'origine d'un appareil, où se font les réglages et les départs. */
enum class AppliNative(val nom: String, val paquet: String, @DrawableRes val logo: Int) {
    IROBOT("iRobot", "com.irobot.home", R.drawable.logo_irobot),
    STIGA("STIGA.GO", "com.stiga.frontmowertractor", R.drawable.logo_stiga),
}

/**
 * Ouvre une application d'origine, puis relit l'appareil au retour. Sur l'écran central, la maison revient seule
 * après une minute sans toucher l'écran, si Android l'autorise à s'afficher par-dessus les autres applications.
 */
class Natives(private val app: Maison) {
    private val fil = Handler(Looper.getMainLooper())
    private var services = emptyList<String>()
    private var guetteur: View? = null
    private val rentrer = Runnable { revenir() }

    fun ouvrir(appli: AppliNative, services: List<String>, central: Boolean): Boolean {
        val intention = lancement(app, appli) ?: return false
        if (runCatching { app.startActivity(intention.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) return false
        this.services = services
        if (central) {
            if (appli == AppliNative.IROBOT) app.connexions?.laisserRobots(LAISSE)
            if (permis(app)) guetter()
        }
        return true
    }

    /** La maison est de nouveau affichée : l'appareil a pu être lancé ou arrêté entre-temps. */
    fun revenue() {
        arreter()
        if (services.isEmpty()) return
        app.connexions?.laisserRobots(0)
        app.toucher()
        app.noeud.value?.let { n -> services.forEach { Commandes.envoyer(n, it, Service.ACTUALISER, null, System.currentTimeMillis()) } }
        services = emptyList()
    }

    /** Un point invisible apprend qu'un doigt a touché l'écran, sans savoir où ni sur quoi. Il garde aussi l'écran allumé. */
    @SuppressLint("ClickableViewAccessibility")
    private fun guetter() {
        arreter()
        val vue = View(app).apply { setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE || e.action == MotionEvent.ACTION_DOWN) attendre(); false } }
        val place = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        if (runCatching { app.getSystemService(WindowManager::class.java).addView(vue, place) }.isFailure) return
        guetteur = vue
        attendre()
    }

    private fun attendre() { fil.removeCallbacks(rentrer); fil.postDelayed(rentrer, INACTIF) }

    private fun revenir() {
        // Le point reste jusqu'à l'affichage de la maison : c'est lui qui permet à Android de l'accepter.
        runCatching { app.startActivity(Intent(app, Principale::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        fil.postDelayed(::arreter, 10_000)
    }

    private fun arreter() {
        fil.removeCallbacksAndMessages(null)
        guetteur?.let { v -> runCatching { app.getSystemService(WindowManager::class.java).removeView(v) } }
        guetteur = null
    }

    companion object {
        const val INACTIF = 60_000L
        private const val LAISSE = 5 * 60_000L

        private fun lancement(c: Context, a: AppliNative): Intent? = c.packageManager.getLaunchIntentForPackage(a.paquet)
        fun installee(c: Context, a: AppliNative) = lancement(c, a) != null
        fun permis(c: Context) = Settings.canDrawOverlays(c)

        fun autoriser(c: Context) {
            listOf(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)).any { runCatching { c.startActivity(it) }.isSuccess }
        }

        fun installer(c: Context, a: AppliNative) {
            listOf("market://details?id=", "https://play.google.com/store/apps/details?id=").any { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it + a.paquet))) }.isSuccess }
        }
    }
}

/** Logo qui mène à l'application d'origine. `services` : ce qui est relu au retour. */
@Composable
fun LienNatif(x: Contexte, appli: AppliNative, services: List<String>) {
    val contexte = LocalContext.current
    var passage by remember { mutableIntStateOf(0) }
    // L'installation et l'autorisation se font hors de l'application : elles sont vérifiées à chaque retour.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { passage++ }
    val installee = remember(passage) { Natives.installee(contexte, appli) }
    val permis = remember(passage) { Natives.permis(contexte) }
    val central = x.role == Role.CENTRAL
    val action = "${if (installee) "Ouvrir" else "Installer"} ${appli.nom}"
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(14, 8))) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(24, 14)), Alignment.CenterVertically) {
            Image(
                painterResource(appli.logo), action,
                Modifier.size(d(150, 80)).clip(RoundedCornerShape(d(34, 18))).clickable(role = RoleAcces.Button) {
                    if (installee) (contexte.applicationContext as? Maison)?.natives?.ouvrir(appli, services, central) else Natives.installer(contexte, appli)
                },
            )
            when {
                !installee -> Note("L’application ${appli.nom} n’est pas sur cet appareil. Touchez le logo pour l’installer.", Modifier.weight(1f))
                central && permis -> Note("Retour ici après une minute sans toucher l’écran.", Modifier.weight(1f))
                central -> Note("Pour revenir ici tout seul après une minute, autorisez Maison à s’afficher par-dessus les autres applications.", Modifier.weight(1f))
            }
        }
        if (installee && central && !permis) Bouton("Autoriser le retour automatique", Modifier.fillMaxWidth()) { Natives.autoriser(contexte) }
    }
}
