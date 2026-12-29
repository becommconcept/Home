package maison.services

import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/** Appareils du même Wi-Fi. */
object Voisinage {
    /** Toutes les adresses possibles autour de celle de cet appareil, sans la sienne. */
    fun adresses(): List<String> = NetworkInterface.getNetworkInterfaces()?.asSequence().orEmpty()
        .filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint }.getOrDefault(false) }
        .flatMap { it.inetAddresses.asSequence() }.filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }
        .flatMap { autour(it.hostAddress.orEmpty()) }.distinct().toList()

    /**
     * Vrai si un appareil est encore à cette adresse. Un téléphone endormi ne tient plus sa liaison, mais son Wi-Fi répond :
     * à l'appel simple, ou en refusant une connexion sur une porte que rien n'écoute.
     */
    fun repond(adresse: String): Boolean {
        val a = runCatching { InetAddress.getByName(adresse) }.getOrNull() ?: return false
        if (runCatching { a.isReachable(1_500) }.getOrDefault(false)) return true
        return try { Socket().use { it.connect(InetSocketAddress(a, FERMEE), 1_500) }; true } catch (e: ConnectException) { e.message.orEmpty().contains("refused", ignoreCase = true) } catch (_: Exception) { false }
    }

    private const val FERMEE = 9

    internal fun autour(moi: String): List<String> { val debut = moi.substringBeforeLast('.'); return (1..254).map { "$debut.$it" }.filter { it != moi } }
}
