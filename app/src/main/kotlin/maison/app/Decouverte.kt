package maison.app

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import maison.regles.Distance
import maison.socle.Adresse

/** Permet aux téléphones de trouver l'écran central sur le Wi-Fi sans saisir d'adresse. */
class Decouverte(contexte: Context) {
    private val nsd = contexte.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val _trouve = MutableStateFlow<Adresse?>(null)
    val trouve: StateFlow<Adresse?> = _trouve.asStateFlow()
    private var annonce: NsdManager.RegistrationListener? = null
    private var recherche: NsdManager.DiscoveryListener? = null

    fun annoncer(port: Int) {
        if (annonce != null) return
        val info = NsdServiceInfo().apply { serviceName = "Maison"; serviceType = TYPE; setPort(port) }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { annonce = null }
            override fun onServiceUnregistered(i: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) = Unit
        }
        annonce = l
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
    }

    fun chercher() {
        if (recherche != null) return
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) = Unit
            override fun onDiscoveryStopped(t: String) = Unit
            override fun onStartDiscoveryFailed(t: String, e: Int) { recherche = null }
            override fun onStopDiscoveryFailed(t: String, e: Int) = Unit
            override fun onServiceLost(i: NsdServiceInfo) { _trouve.value = null }
            override fun onServiceFound(i: NsdServiceInfo) = resoudre(i)
        }
        recherche = l
        nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l)
    }

    fun arreter() {
        recherche?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        recherche = null
        _trouve.value = null
    }

    @Suppress("DEPRECATION") // La méthode de remplacement n'existe qu'à partir d'Android 14.
    private fun resoudre(i: NsdServiceInfo) = nsd.resolveService(i, object : NsdManager.ResolveListener {
        override fun onResolveFailed(s: NsdServiceInfo, e: Int) = Unit
        override fun onServiceResolved(s: NsdServiceInfo) {
            s.host?.hostAddress?.let { _trouve.value = Adresse(it, s.port) }
        }
    })

    companion object {
        private const val TYPE = "_maison._tcp."

        /** Adresse de cet appareil sur le réseau local, à saisir si la recherche automatique échoue. */
        fun adresseLocale(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("tun") }
                .flatMap { it.inetAddresses.asSequence() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()

        /** Adresse de cet appareil dans le réseau privé, s'il est actif. */
        fun adressePrivee(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && it.name.startsWith("tun") }
                .flatMap { it.inetAddresses.asSequence() }
                .mapNotNull { it.hostAddress }.firstOrNull(Distance::privee)
        }.getOrNull()
    }
}
