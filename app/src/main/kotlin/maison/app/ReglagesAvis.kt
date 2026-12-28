package maison.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import maison.regles.Arrivees
import maison.regles.ReglageAvis

@Composable
fun ReglagesAvis(avis: Avis) {
    val contexte = LocalContext.current
    val reglage by avis.reglage.collectAsState()
    var autorise by remember { mutableStateOf(true) }
    var libre by remember { mutableStateOf(true) }
    // Ces deux accords se donnent hors de l'application : on les relit à chaque retour.
    LifecycleResumeEffect(Unit) {
        autorise = NotificationManagerCompat.from(contexte).areNotificationsEnabled()
        libre = Fond.permis(contexte)
        onPauseOrDispose {}
    }
    ChoixAvis(reglage, avis::regler, autorise, libre, {
        contexte.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, contexte.packageName))
    }) { Fond.demander(contexte) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoixAvis(
    r: ReglageAvis, change: (ReglageAvis) -> Unit, autorise: Boolean, libre: Boolean, autoriser: () -> Unit, liberer: () -> Unit,
) = Section("Notifications") {
    var debut by remember { mutableStateOf<Boolean?>(null) }
    val espace = Arrangement.spacedBy(d(12, 8))
    if (!autorise) Carte(Modifier.fillMaxWidth()) {
        Corps("Les notifications sont bloquées sur ce téléphone.")
        Espace(16, 10)
        Bouton("Les autoriser", Modifier.fillMaxWidth(), fort = true, clic = autoriser)
    } else if (!libre) Carte(Modifier.fillMaxWidth()) {
        Corps("Android peut retarder les notifications pour économiser la batterie.")
        Espace(16, 10)
        Bouton("Autoriser en arrière-plan", Modifier.fillMaxWidth(), fort = true, clic = liberer)
    }
    Column {
        Trait()
        Coche(r.messages, { change(r.copy(messages = it)) }, Modifier.fillMaxWidth()) {
            Corps("Messages")
            Note("Une notification dès l’arrivée, sans rappel.")
        }
        Trait()
        Coche(r.alertes, { change(r.copy(alertes = it)) }, Modifier.fillMaxWidth()) {
            Corps("Problèmes sur un appareil")
            Note("Une notification dès le problème, sans rappel.")
        }
        Trait()
    }
    Corps("Rappel des tâches du jour")
    Note("Il revient jusqu’à ce qu’elles soient faites. Une tâche qui a une heure d’affichage est aussi annoncée à cette heure-là.")
    FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
        listOf(0 to "Jamais", 30 to "30 min", 60 to "1 h", 120 to "2 h", 240 to "4 h").forEach { (n, texte) ->
            Bouton(texte, fort = r.rappel == n) { change(r.copy(rappel = n)) }
        }
    }
    Column {
        Trait()
        Coche(r.silence, { change(r.copy(silence = it)) }, Modifier.fillMaxWidth()) {
            Corps("Heures de silence")
            Note("Notifications sans son, sauf problème grave. Les rappels attendent.")
        }
    }
    if (r.silence) Row(Modifier.fillMaxWidth(), espace, Alignment.CenterVertically) {
        Corps("De")
        Bouton(Arrivees.texte(r.silenceDe)) { debut = true }
        Corps("à")
        Bouton(Arrivees.texte(r.silenceA)) { debut = false }
    }
    debut?.let { de ->
        Horloge(if (de) r.silenceDe else r.silenceA, { debut = null }) { change(if (de) r.copy(silenceDe = it) else r.copy(silenceA = it)); debut = null }
    }
}

/** Autorisation d'Android pour rester relié téléphone en veille. */
object Fond {
    fun permis(c: Context) = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

    @SuppressLint("BatteryLife") // Application familiale installée à la main : la liaison locale est sa raison d'être.
    fun demander(c: Context) {
        runCatching { c.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}"))) }
    }
}
