package maison.app

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlin.math.roundToInt

private const val PAQUET = "de.bmw.connected.mobile20.row"
private const val HOTE = 4711
/** Agrandissement du widget, textes et boutons compris. */
internal const val AGRANDI = 1.3f

/**
 * Montre une vue `AGRANDI` fois plus grande. Un widget ne grossit pas ses textes quand on lui donne plus de place :
 * il est donc dessiné à sa taille, puis agrandi. Android corrige lui-même la position des touchers.
 */
internal class Loupe(contexte: Context, val vue: View) : ViewGroup(contexte) {
    init { addView(vue); vue.pivotX = 0f; vue.pivotY = 0f; vue.scaleX = AGRANDI; vue.scaleY = AGRANDI }
    override fun onMeasure(l: Int, h: Int) {
        val (large, haut) = MeasureSpec.getSize(l) to MeasureSpec.getSize(h)
        fun exact(n: Int) = MeasureSpec.makeMeasureSpec((n / AGRANDI).roundToInt(), MeasureSpec.EXACTLY)
        vue.measure(exact(large), exact(haut))
        setMeasuredDimension(large, haut)
    }
    override fun onLayout(change: Boolean, g: Int, h: Int, d: Int, b: Int) = vue.layout(0, 0, vue.measuredWidth, vue.measuredHeight)
}

/** Widget de l'application My BMW, choisi une fois sur cet appareil. BMW n'offre aucun autre moyen de commander la voiture. */
@Composable
fun WidgetBmw() = Section("Commandes de la voiture") {
    val contexte = LocalContext.current
    val activite = LocalActivity.current
    val gestion = remember { AppWidgetManager.getInstance(contexte) }
    val hote = remember { AppWidgetHost(contexte.applicationContext, HOTE) }
    val prefs = remember { contexte.getSharedPreferences("widget", Context.MODE_PRIVATE) }
    var pose by remember { mutableIntStateOf(prefs.getInt("bmw", 0)) }
    var enCours by rememberSaveable { mutableIntStateOf(0) }
    var offerts by remember { mutableStateOf(emptyList<AppWidgetProviderInfo>()) }
    var installee by remember { mutableStateOf(false) }

    fun poser(id: Int) {
        prefs.edit().putInt("bmw", id).apply(); pose = id
        // Certains widgets demandent de choisir la voiture.
        if (gestion?.getAppWidgetInfo(id)?.configure != null && activite != null) runCatching { hote.startAppWidgetConfigureActivityForResult(activite, id, 0, HOTE, null) }
    }
    val accord = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) poser(enCours) else hote.deleteAppWidgetId(enCours)
    }
    fun ajouter(w: AppWidgetProviderInfo) {
        val id = hote.allocateAppWidgetId()
        if (gestion?.bindAppWidgetIdIfAllowed(id, w.provider) == true) return poser(id)
        enCours = id
        runCatching {
            accord.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, w.provider))
        }
    }
    LifecycleStartEffect(Unit) {
        installee = contexte.packageManager.getLaunchIntentForPackage(PAQUET) != null
        offerts = runCatching { gestion?.installedProviders?.filter { it.provider.packageName == PAQUET } }.getOrNull().orEmpty()
        runCatching { hote.startListening() }
        onStopOrDispose { runCatching { hote.stopListening() } }
    }

    val info = if (pose != 0) runCatching { gestion?.getAppWidgetInfo(pose) }.getOrNull() else null
    when {
        info != null -> {
            val densite = LocalDensity.current.density
            val hauteur = (info.minHeight / densite).coerceIn(110f, 420f).dp * 1.2f * AGRANDI
            AndroidView(
                { Loupe(it, hote.createView(it.applicationContext, pose, info)) }, Modifier.fillMaxWidth().height(hauteur),
                update = { loupe ->
                    val v = loupe.vue as AppWidgetHostView
                    loupe.post {
                        val l = (v.width / densite).toInt(); val h = (v.height / densite).toInt()
                        @Suppress("DEPRECATION") if (l > 0) runCatching { v.updateAppWidgetSize(Bundle(), l, h, l, h) }
                    }
                },
            )
            Bouton("Retirer le widget", Modifier.fillMaxWidth()) { hote.deleteAppWidgetId(pose); prefs.edit().remove("bmw").apply(); pose = 0 }
        }
        !installee -> Note("Installez l’application My BMW sur cet appareil et connectez-vous. Son widget pourra ensuite être posé ici.")
        offerts.isEmpty() -> Note("L’application My BMW de cet appareil ne propose pas de widget.")
        else -> {
            Note("Posez ici un widget My BMW pour commander la voiture depuis cet écran.")
            offerts.forEach { w -> Bouton(w.loadLabel(contexte.packageManager), Modifier.fillMaxWidth(), icone = R.drawable.ic_plus) { ajouter(w) } }
        }
    }
    if (installee) Bouton("Ouvrir My BMW", Modifier.fillMaxWidth()) { contexte.packageManager.getLaunchIntentForPackage(PAQUET)?.let { runCatching { contexte.startActivity(it) } } }
}
