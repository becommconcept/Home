package maison.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat

/** Garde l'écran central joignable quand l'application n'est plus affichée ou que l'écran s'éteint. */
class ServiceCentral : Service() {
    private var reveil: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val canal = NotificationChannel(CANAL, "Écran central", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        val ouvrir = PendingIntent.getActivity(this, 0, Intent(this, Principale::class.java), PendingIntent.FLAG_IMMUTABLE)
        val avis = Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_maison)
            .setContentTitle("Écran central actif")
            .setContentText("Les téléphones de la maison peuvent se connecter.")
            .setContentIntent(ouvrir)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(this, 1, avis, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (reveil == null) {
            reveil = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maison:central").apply { acquire() }
            @Suppress("DEPRECATION")
            wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "maison:central").apply { acquire() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        reveil?.release()
        wifi?.release()
        super.onDestroy()
    }

    private companion object { const val CANAL = "central" }
}
