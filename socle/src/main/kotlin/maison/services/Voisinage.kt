package maison.services

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Appareils du même Wi-Fi. */
object Voisinage {
    /** Toutes les adresses possibles autour de celle de cet appareil, sans la sienne. */
    fun adresses(): List<String> = NetworkInterface.getNetworkInterfaces()?.asSequence().orEmpty()
        .filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint }.getOrDefault(false) }
        .flatMap { it.inetAddresses.asSequence() }.filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }
        .flatMap { autour(it.hostAddress.orEmpty()) }.distinct().toList()

    internal fun autour(moi: String): List<String> { val debut = moi.substringBeforeLast('.'); return (1..254).map { "$debut.$it" }.filter { it != moi } }

    /** Adresses où `verifier` rend vrai, parmi celles dont le port est ouvert. */
    fun trouver(port: Int, adresses: List<String> = adresses(), verifier: (String) -> Boolean): List<String> {
        val equipe = Executors.newFixedThreadPool(48)
        try {
            return equipe.invokeAll(adresses.map { a -> Callable {
                a.takeIf { runCatching { Socket().use { it.connect(InetSocketAddress(a, port), 900) }; verifier(a) }.getOrDefault(false) }
            } }).mapNotNull { it.get() }
        } finally { equipe.shutdownNow() }
    }
}
