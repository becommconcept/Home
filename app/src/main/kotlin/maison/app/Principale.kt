package maison.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import maison.regles.Reglages
import maison.socle.Central
import maison.socle.Telephone

class Principale : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val noeud by maison.noeud.collectAsState()
            val docs by remember(noeud) { noeud?.docs ?: MutableStateFlow(emptyMap()) }.collectAsState()
            Theme(central = noeud is Central, lieu = Reglages.lieu(docs)) {
                when (val n = noeud) {
                    null -> Demarrage(maison)
                    else -> Racine(maison, n)
                }
            }
            val accord = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { demanderFond() }
            LaunchedEffect(noeud) {
                if (noeud == null) return@LaunchedEffect
                if (noeud is Central) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                ServiceLiaison.demarrer(this@Principale)
                if (Build.VERSION.SDK_INT >= 33) accord.launch(Manifest.permission.POST_NOTIFICATIONS) else demanderFond()
            }
        }
        if (savedInstanceState == null) suivre(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); suivre(intent) }

    private fun suivre(intent: Intent) { intent.getStringExtra(Avis.PAGE)?.let(maison.avis::ouvrir) }

    /** Demandé une seule fois ; le réglage reste accessible ensuite. */
    private fun demanderFond() {
        val prefs = getSharedPreferences("appareil", MODE_PRIVATE)
        if (maison.noeud.value !is Telephone || prefs.getBoolean("fond", false) || Fond.permis(this)) return
        prefs.edit().putBoolean("fond", true).apply()
        Fond.demander(this)
    }

    override fun onUserInteraction() { super.onUserInteraction(); maison.toucher() }

    override fun onStart() { super.onStart(); maison.natives.revenue(); maison.devant = true; maison.avis.affichee(true); maison.garde?.affichee(); maison.misesAJour.reprendre() }

    override fun onStop() { maison.devant = false; maison.avis.affichee(false); super.onStop() }

    override fun onResume() {
        super.onResume()
        (maison.noeud.value as? Telephone)?.let { it.reessayer(); maison.agenda.actualiser() }
    }
}
