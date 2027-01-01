package maison.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import maison.regles.Alertes
import maison.regles.Distance
import maison.socle.Central
import maison.socle.Role
import maison.socle.Telephone

/** Garde la liaison ouverte quand l'application n'est plus affichée ou que l'écran s'éteint. */
class ServiceLiaison : Service() {
    private var eveil: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var batterie: BroadcastReceiver? = null
    private var reseau: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val central = maison.role == Role.CENTRAL
        val canal = if (central) NotificationChannel("central", "Écran central", NotificationManager.IMPORTANCE_LOW)
        else NotificationChannel("liaison", "Liaison avec la maison", NotificationManager.IMPORTANCE_MIN)
        getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        val ouvrir = PendingIntent.getActivity(this, 0, Intent(this, Principale::class.java), PendingIntent.FLAG_IMMUTABLE)
        val avis = Notification.Builder(this, canal.id)
            .setSmallIcon(R.drawable.ic_maison)
            .setContentTitle(if (central) "Écran central actif" else "Relié à la maison")
            .setContentText(if (central) "Les téléphones de la maison peuvent se connecter." else "Permet de recevoir les messages dès leur arrivée.")
            .setContentIntent(ouvrir)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(this, 1, avis, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        when (maison.role) {
            Role.CENTRAL -> { resterEveille(); surveillerBatterie(); guetterReseau() }
            Role.TELEPHONE -> guetterReseau()
            null -> { stopSelf(); return START_NOT_STICKY }
        }
        return START_STICKY
    }

    private fun resterEveille() {
        if (eveil != null) return
        eveil = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maison:central").apply { acquire() }
        @Suppress("DEPRECATION")
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "maison:central").apply { acquire() }
    }

    private fun surveillerBatterie() {
        if (batterie != null) return
        val suivi = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val noeud = maison.noeud.value ?: return
                maison.garde?.secteur(i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0, i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true))
                val niveau = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1).takeIf { it >= 0 && i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) }
                Alertes.batterie(noeud, niveau, i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0, System.currentTimeMillis())
            }
        }
        registerReceiver(suivi, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        batterie = suivi
    }

    /**
     * Le téléphone ne reste pas éveillé : il se reconnecte à chaque changement de réseau.
     * L'écran central y publie son adresse d'accès à distance dès que le réseau privé est actif.
     */
    private fun guetterReseau() {
        if (reseau != null) return
        val rappel = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = change()
            override fun onLinkPropertiesChanged(network: Network, p: LinkProperties) = change()
            override fun onLost(network: Network) { maison.internet.reseauChange(); (maison.noeud.value as? Telephone)?.couper() }
        }
        val tous = NetworkRequest.Builder().removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        getSystemService(ConnectivityManager::class.java).registerNetworkCallback(tous, rappel)
        reseau = rappel
    }

    private fun change() {
        maison.internet.reseauChange()
        when (val n = maison.noeud.value) {
            is Telephone -> n.reessayer()
            is Central -> if (!maison.internet.etat.value.actif) Decouverte.adressePrivee()?.let { Distance.publier(n, it, n.port) }
            else -> Unit
        }
    }

    override fun onDestroy() {
        eveil?.release()
        wifi?.release()
        batterie?.let(::unregisterReceiver)
        reseau?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        super.onDestroy()
    }

    companion object {
        /** Android peut refuser le démarrage depuis l'arrière-plan : la prochaine ouverture de l'application le relancera. */
        fun demarrer(c: Context) { runCatching { c.startForegroundService(Intent(c, ServiceLiaison::class.java)) } }
        fun arreter(c: Context) { c.stopService(Intent(c, ServiceLiaison::class.java)) }
    }
}

/** Redémarrage de l'appareil, mise à jour de l'application et réveils réguliers des téléphones. */
class Reveil : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val app = c.maison
        if (app.noeud.value == null) return
        ServiceLiaison.demarrer(c)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) app.misesAJour.terminee()
        val telephone = app.noeud.value as? Telephone ?: return
        telephone.reessayer()
        app.agenda.actualiser()
        app.sauvegarde.suivre()
        // Quelques secondes pour retrouver l'écran central avant que le téléphone ne se rendorme.
        val suite = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({ app.avis.examiner(); app.avisAlarme.examiner(); suite.finish() }, 5_000)
    }
}
