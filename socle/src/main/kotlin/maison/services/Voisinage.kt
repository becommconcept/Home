package maison.services

import java.net.Inet4Address
import java.net.NetworkInterface

/** Appareils du même Wi-Fi. */
object Voisinage {
    /** Toutes les adresses possibles autour de celle de cet appareil, sans la sienne. */
    fun adresses(): List<String> = NetworkInterface.getNetworkInterfaces()?.asSequence().orEmpty()
        .filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint }.getOrDefault(false) }
        .flatMap { it.inetAddresses.asSequence() }.filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }
        .flatMap { autour(it.hostAddress.orEmpty()) }.distinct().toList()

    internal fun autour(moi: String): List<String> { val debut = moi.substringBeforeLast('.'); return (1..254).map { "$debut.$it" }.filter { it != moi } }
}
