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
import maison.socle.Central
import maison.socle.Telephone

class Principale : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val noeud by maison.noeud.collectAsState()
            Theme(central = noeud is Central) {
                when (val n = noeud) {
                    null -> Demarrage(maison)
                    else -> Racine(maison, n)
                }
            }
            val avis = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
            LaunchedEffect(noeud is Central) {
                if (noeud !is Central) return@LaunchedEffect
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                startForegroundService(Intent(this@Principale, ServiceCentral::class.java))
                if (Build.VERSION.SDK_INT >= 33) avis.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (maison.noeud.value as? Telephone)?.reessayer()
    }
}
