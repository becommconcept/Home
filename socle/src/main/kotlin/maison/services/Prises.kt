package maison.services

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** Ouvre une liaison directe vers un appareil. */
fun interface Prise { fun ouvrir(hote: String, port: Int): Socket }

/** Liaison simple, pour un appareil du réseau de la maison. */
val PriseLocale = Prise { hote, port -> Socket().apply { connect(InetSocketAddress(hote, port), 8_000); soTimeout = 15_000 } }

/**
 * Liaison chiffrée vers un appareil qui signe lui-même son certificat. La première clé vue est retenue sous `nom` ;
 * une autre clé est ensuite refusée, sauf si une autorité connue la garantit.
 */
class PriseChiffree(private val coffre: Coffre, private val nom: String, private val identite: Array<KeyManager>? = null) : Prise {
    override fun ouvrir(hote: String, port: Int): Socket {
        var garanti = false
        val juge = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, t: String) = throw CertificateException()
            // La décision est prise plus bas, avec le nom du serveur et la clé retenue.
            override fun checkServerTrusted(c: Array<X509Certificate>, t: String) { garanti = runCatching { SYSTEME.checkServerTrusted(c, t) }.isSuccess }
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        val usine = SSLContext.getInstance("TLS").apply { init(identite, arrayOf(juge), null) }.socketFactory
        val s = usine.createSocket(PriseLocale.ouvrir(hote, port), hote, port, true) as SSLSocket
        try {
            // Les anciens robots ne connaissent que d'anciens chiffrements.
            s.enabledCipherSuites = s.supportedCipherSuites.filter { "NULL" !in it && "anon" !in it && "EXPORT" !in it && "FALLBACK" !in it }.toTypedArray()
            s.startHandshake()
            val cle = MessageDigest.getInstance("SHA-256").digest(s.session.peerCertificates[0].publicKey.encoded).joinToString("") { "%02x".format(it) }
            if (!(garanti && HttpsURLConnection.getDefaultHostnameVerifier().verify(hote, s.session))) {
                val connue = coffre.lire(NOTE + nom)
                if (connue == null) coffre.garder(NOTE + nom, cle) else if (connue != cle) throw Reconnexion("L’appareil a changé d’identité")
            }
            return s
        } catch (e: Exception) { runCatching { s.close() }; throw if (e is IOException) e else IOException(e) }
    }

    companion object {
        private const val NOTE = "cle-"
        private val SYSTEME by lazy { TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first() }
        fun oublier(coffre: Coffre, nom: String) = coffre.garder(NOTE + nom, null)
    }
}
