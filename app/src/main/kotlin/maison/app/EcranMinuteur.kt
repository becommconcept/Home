package maison.app

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import maison.socle.Central
import maison.socle.Doc

/** Minuteur terminé. S'affiche aussi téléphone verrouillé : on l'arrête sans déverrouiller, et sans rien voir du reste. */
class EcranMinuteur : ComponentActivity() {
    override fun onCreate(etat: Bundle?) {
        super.onCreate(etat)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        val central = maison.noeud.value is Central
        if (central) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val sonnants by maison.minuterie.sonnants.collectAsState()
            LaunchedEffect(sonnants.isEmpty()) { if (sonnants.isEmpty()) finish() }
            Theme(central = central) { MinuteursFinis(sonnants, { maison.minuterie.repondre(Minuterie.PROLONGER, it) }) { maison.minuterie.repondre(Minuterie.ARRETER, it) } }
        }
    }

    override fun onUserInteraction() { super.onUserInteraction(); maison.toucher() }
}

@Composable
fun MinuteursFinis(finis: List<Doc>, prolonger: (String) -> Unit, arreter: (String) -> Unit) =
    Column(
        Modifier.fillMaxSize().background(c.fond).systemBarsPadding().verticalScroll(rememberScrollState()).padding(d(60, 24)),
        Arrangement.spacedBy(d(40, 24), Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Icone(R.drawable.ic_minuteur, d(140, 72), couleur = c.info)
        finis.forEach { m ->
            Carte(Modifier.fillMaxWidth()) {
                Texte(m.texte("nom"), t(72, 34), graisse = 800, lignes = 2)
                Note("C’est prêt.")
                Espace(28, 18)
                Bouton("Arrêter", Modifier.fillMaxWidth(), fort = true) { arreter(m.id) }
                Espace(14, 10)
                Bouton("+1 min", Modifier.fillMaxWidth()) { prolonger(m.id) }
            }
        }
    }
