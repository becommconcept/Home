package maison.services

import java.io.IOException
import java.net.Socket
import java.security.SecureRandom
import org.bouncycastle.tls.CipherSuite
import org.bouncycastle.tls.DefaultTlsClient
import org.bouncycastle.tls.ProtocolVersion
import org.bouncycastle.tls.ServerOnlyTlsAuthentication
import org.bouncycastle.tls.TlsClientProtocol
import org.bouncycastle.tls.TlsServerCertificate
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto

/**
 * Liaison chiffrée pour les robots anciens. Android a retiré les seuls chiffrements qu'ils acceptent
 * (AES128-SHA256 et la famille DHE) ; cette bibliothèque les connaît encore.
 * `juger` reçoit le certificat du robot et lève une erreur s'il ne convient pas.
 */
internal class PriseAncienne(private val s: Socket, juger: (ByteArray) -> Unit) : Socket() {
    private val liaison = TlsClientProtocol(s.getInputStream(), s.getOutputStream())

    init {
        val crypto = BcTlsCrypto(SecureRandom())
        liaison.connect(object : DefaultTlsClient(crypto) {
            override fun getSupportedVersions(): Array<ProtocolVersion> = ProtocolVersion.TLSv12.downTo(ProtocolVersion.TLSv10)
            override fun getSupportedCipherSuites(): IntArray = org.bouncycastle.tls.TlsUtils.getSupportedCipherSuites(crypto, CHIFFREMENTS)
            override fun getHandshakeTimeoutMillis() = 20_000
            override fun getAuthentication() = object : ServerOnlyTlsAuthentication() {
                override fun notifyServerCertificate(c: TlsServerCertificate) {
                    if (c.certificate.isEmpty) throw IOException("Certificat absent")
                    juger(c.certificate.getCertificateAt(0).encoded)
                }
            }
        })
    }

    override fun getInputStream() = liaison.inputStream
    override fun getOutputStream() = liaison.outputStream
    override fun setSoTimeout(delai: Int) { s.soTimeout = delai }
    override fun getSoTimeout() = s.soTimeout
    override fun close() { runCatching { liaison.close() }; s.close() }

    private companion object {
        val CHIFFREMENTS = intArrayOf(
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA256, CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA384,
            CipherSuite.TLS_DHE_RSA_WITH_AES_128_GCM_SHA256, CipherSuite.TLS_DHE_RSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_DHE_RSA_WITH_AES_128_CBC_SHA256, CipherSuite.TLS_DHE_RSA_WITH_AES_256_CBC_SHA256,
            CipherSuite.TLS_DHE_RSA_WITH_AES_128_CBC_SHA, CipherSuite.TLS_DHE_RSA_WITH_AES_256_CBC_SHA,
            CipherSuite.TLS_RSA_WITH_AES_128_CBC_SHA256, CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA256,
            CipherSuite.TLS_RSA_WITH_AES_128_CBC_SHA, CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA,
        )
    }
}
