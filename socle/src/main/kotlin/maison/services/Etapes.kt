package maison.services

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Échec dont l'étape est connue. Le message se montre tel quel dans les réglages. */
class Panne(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Nomme l'étape en cours, pour que la personne sache où une liaison s'est arrêtée. */
fun <T> etape(quoi: String, faire: () -> T): T = try { faire() } catch (e: Exception) {
    throw if (e is Reconnexion || e is Panne) e else Panne("$quoi : ${expliquer(e)}", e)
}

internal fun expliquer(e: Throwable): String = when (e) {
    is UnknownHostException -> "adresse introuvable, vérifiez l’accès à Internet"
    is SocketTimeoutException -> "pas de réponse"
    is NoRouteToHostException -> "appareil absent de ce Wi-Fi"
    is ConnectException -> "l’appareil ou le service n’accepte pas la connexion"
    is SSLException -> "liaison chiffrée impossible" + detail(e)
    is Refus -> e.message!!.replaceFirstChar { it.lowercase() }
    else -> e.message?.lineSequence()?.first()?.take(90)?.replaceFirstChar { it.lowercase() } ?: e.javaClass.simpleName
}

private fun detail(e: Throwable) = e.message?.lineSequence()?.lastOrNull { it.isNotBlank() }?.take(110)?.let { " ($it)" }.orEmpty()
