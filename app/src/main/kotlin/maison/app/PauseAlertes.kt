package maison.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import maison.app.modules.heureDe
import maison.regles.Pauses
import maison.services.Service
import maison.services.ServiceRobot
import maison.services.ServiceTondeuse

private fun robots(x: Contexte) = ServiceRobot.tous(x.docs).map { it.id } + listOfNotNull(ServiceTondeuse.ID.takeIf { Service.etat(x.docs, it) != null })

/** « 18:30 », ou « demain à 08:00 ». */
internal fun finPause(x: Contexte, fin: Long) = (if (Instant.ofEpochMilli(fin).atZone(ZoneId.systemDefault()).toLocalDate() == x.aujourdhui) "" else "demain à ") + heureDe(fin)
internal fun pauseDe(x: Contexte, appareil: String): String? = Pauses.fin(x.docs, appareil, x.maintenant)?.let { "Alertes en pause jusqu’à ${finPause(x, it)}" }

/** Neutralise les alertes d'un appareil sur tous les écrans, de 1 à 24 heures, ou les rétablit. */
@Composable
fun FenetrePause(x: Contexte, appareil: String, nom: String, fermer: () -> Unit) {
    val autres = robots(x).filter { it != appareil }
    var heures by rememberSaveable { mutableIntStateOf(2) }
    var tous by rememberSaveable { mutableStateOf(false) }
    val pause = pauseDe(x, appareil)
    AlertDialog(
        fermer,
        title = { Titre("Alertes de $nom") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(18, 10))) {
                if (pause != null) Corps("$pause, pour toute la maison.")
                Texte(if (heures == 1) "1 heure" else "$heures heures", t(46, 24), graisse = 800)
                Slider(
                    heures.toFloat(), { heures = it.roundToInt() }, Modifier.semantics { contentDescription = "Durée de la pause" }, valueRange = 1f..Pauses.HEURES.toFloat(), steps = Pauses.HEURES - 2,
                    colors = SliderDefaults.colors(thumbColor = c.fort, activeTrackColor = c.fort, inactiveTrackColor = c.doux),
                )
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(12, 6))) { listOf(1, 4, 12, 24).forEach { h -> Bouton("$h h", Modifier.weight(1f), fort = heures == h, petit = true) { heures = h } } }
                Note("Plus de notification ni de bandeau, sur tous les appareils, jusqu’à ${finPause(x, x.maintenant + heures * 3_600_000L)}. Si le problème est encore là ensuite, l’alerte revient.")
                if (autres.isNotEmpty() && appareil in robots(x)) Coche(tous, { tous = it }, Modifier.fillMaxWidth(), petite = true) { Corps("Tous les robots et la tondeuse", graisse = 600) }
                if (pause != null) Bouton("Rétablir les alertes", Modifier.fillMaxWidth()) { Pauses.lever(x.noeud, appareil); fermer() }
            }
        },
        confirmButton = { Bouton("Neutraliser", fort = true) { Pauses.poser(x.noeud, if (tous) autres + appareil else listOf(appareil), heures, x.moi, System.currentTimeMillis()); fermer() } },
        dismissButton = { Bouton("Annuler", clic = fermer) },
    )
}

/** Cloche d'un appareil : barrée pendant la pause. */
@Composable
fun BoutonPause(x: Contexte, appareil: String, nom: String, modifier: Modifier = Modifier) {
    var ouvert by rememberSaveable { mutableStateOf(false) }
    val pause = Pauses.fin(x.docs, appareil, x.maintenant) != null
    BoutonRond(if (pause) R.drawable.ic_cloche_non else R.drawable.ic_cloche, "Alertes de $nom" + if (pause) ", en pause" else "", modifier) { ouvert = true }
    if (ouvert) FenetrePause(x, appareil, nom) { ouvert = false }
}
