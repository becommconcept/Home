package maison.services

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Principal
import java.security.Provider
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/** Ouvre une liaison directe vers un appareil. */
fun interface Prise { fun ouvrir(hote: String, port: Int): Socket }

/** Liaison simple, pour un appareil du réseau de la maison. */
val PriseLocale = Prise { hote, port -> Socket().apply { connect(InetSocketAddress(hote, port), 8_000); soTimeout = 15_000 } }

/**
 * Liaison chiffrée vers un appareil qui signe lui-même son certificat. La première clé vue est retenue sous `nom` ;
 * une autre clé est ensuite refusée, sauf si une autorité connue la garantit.
 * `parHote` : une clé par serveur, quand un même compte en a plusieurs.
 * `ancien` : accepte aussi les chiffrements qu'Android ne connaît plus, pour les robots.
 */
class PriseChiffree(private val coffre: Coffre, private val nom: String, private val identite: Array<KeyManager>? = null, private val parHote: Boolean = false, private val ancien: Boolean = false, private val fournisseur: Provider? = null) : Prise {
    override fun ouvrir(hote: String, port: Int): Socket = try { actuelle(hote, port) } catch (e: SSLException) {
        if (!ancien) throw e
        val s = PriseLocale.ouvrir(hote, port)
        try { PriseAncienne(s) { c -> retenir(hote, (CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(c)))) } }
        catch (autre: Exception) {
            runCatching { s.close() }
            // La raison de fond peut être enveloppée par la bibliothèque.
            throw generateSequence<Throwable>(autre) { it.cause }.firstOrNull { it is Reconnexion } ?: SSLException("${e.message?.lineSequence()?.first()} / ${autre.message}")
        }
    }

    private fun retenir(hote: String, c: Certificate) {
        val cle = MessageDigest.getInstance("SHA-256").digest(c.publicKey.encoded).joinToString("") { "%02x".format(it) }
        val note = NOTE + if (parHote) "$nom-$hote" else nom
        val connue = coffre.lire(note)
        if (connue == null) coffre.garder(note, cle) else if (connue != cle) throw Reconnexion("L’appareil a changé d’identité")
    }

    private fun actuelle(hote: String, port: Int): Socket {
        var garanti = false
        val juge = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, t: String) = throw CertificateException()
            // La décision est prise plus bas, avec le nom du serveur et la clé retenue.
            override fun checkServerTrusted(c: Array<X509Certificate>, t: String) { garanti = runCatching { SYSTEME.checkServerTrusted(c, t) }.isSuccess }
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        val usine = (fournisseur?.let { SSLContext.getInstance("TLS", it) } ?: SSLContext.getInstance("TLS")).apply { init(identite, arrayOf(juge), null) }.socketFactory
        val s = usine.createSocket(PriseLocale.ouvrir(hote, port), hote, port, true) as SSLSocket
        try {
            // Les anciens robots ne connaissent que d'anciens chiffrements.
            s.enabledCipherSuites = s.supportedCipherSuites.filter { "NULL" !in it && "anon" !in it && "EXPORT" !in it && "FALLBACK" !in it }.toTypedArray()
            s.startHandshake()
            if (!(garanti && HttpsURLConnection.getDefaultHostnameVerifier().verify(hote, s.session))) retenir(hote, s.session.peerCertificates[0])
            return s
        } catch (e: Exception) { runCatching { s.close() }; throw if (e is IOException) e else IOException(e) }
    }

    companion object {
        private const val NOTE = "cle-"
        private val SYSTEME by lazy { TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first() }
        fun oublier(coffre: Coffre, nom: String) = coffre.garder(NOTE + nom, null)
        fun oublier(coffre: Coffre, nom: String, hote: String) = coffre.garder("$NOTE$nom-$hote", null)
    }
}

/**
 * Présente toujours le même certificat. Le choix habituel d'Android n'envoie rien quand le serveur annonce une autre autorité
 * que celle du certificat, ce que font certains serveurs de tondeuses, et la liaison est alors refusée.
 */
internal class IdentiteFixe(private val certificat: X509Certificate, private val cle: PrivateKey) : X509ExtendedKeyManager() {
    override fun getClientAliases(genre: String?, autorites: Array<Principal>?) = arrayOf(NOM)
    override fun chooseClientAlias(genres: Array<String>?, autorites: Array<Principal>?, s: Socket?) = NOM
    override fun chooseEngineClientAlias(genres: Array<String>?, autorites: Array<Principal>?, e: SSLEngine?) = NOM
    override fun getServerAliases(genre: String?, autorites: Array<Principal>?): Array<String>? = null
    override fun chooseServerAlias(genre: String?, autorites: Array<Principal>?, s: Socket?): String? = null
    override fun getCertificateChain(nom: String?) = arrayOf(certificat)
    override fun getPrivateKey(nom: String?) = cle
    private companion object { const val NOM = "maison" }
}
