package maison.socle

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Seuls messages en clair : ils ne portent aucune donnée du foyer. */
@Serializable
data class Bonjour(val appareil: String, val alea: String, val invitation: Boolean)

@Serializable
data class Reponse(val alea: String = "", val refus: String? = null)

@Serializable
sealed interface Message {
    /** Première liaison : l'appareil transmet sa clé, chiffrée avec le code affiché sur l'écran central. */
    @Serializable @SerialName("inscription") data class Inscription(val nom: String, val cle: String) : Message
    @Serializable @SerialName("accueil") data class Accueil(val foyer: String, val version: Int = 1) : Message
    /** `profil` : personne qui utilise l'appareil. L'écran central ne lui remet que les données privées de cette personne. */
    @Serializable @SerialName("depuis") data class Depuis(val foyer: String?, val rev: Long, val version: Int = 1, val profil: String? = null) : Message
    /** `complet` : l'appareil remplace tout ce qu'il connaît. */
    @Serializable @SerialName("lot") data class Lot(val docs: List<Doc>, val rev: Long, val complet: Boolean = false) : Message
    @Serializable @SerialName("modif") data class Envoi(val modif: Modif) : Message
    @Serializable @SerialName("recu") data class Recu(val op: String) : Message
    /** Morceau d'une photo ou d'un son, dans l'ordre. À partir de la version 2 de l'écran central. */
    @Serializable @SerialName("piece") data class Piece(val id: String, val debut: Int, val total: Int, val donnees: String) : Message
    @Serializable @SerialName("fichier") data class FichierRecu(val id: String) : Message
    @Serializable @SerialName("demande") data class Demande(val id: String) : Message
    /** Réclame un morceau de fichier d'installation, puis le suivant une fois reçu. À partir de la version 11 des deux côtés. */
    @Serializable @SerialName("demande_paquet") data class DemandePaquet(val id: String, val debut: Long) : Message
    /** Morceau vide : l'appareil n'a pas ce fichier. */
    @Serializable @SerialName("paquet") data class Paquet(val id: String, val debut: Long, val donnees: String) : Message
    /** Passage direct d'un appareil à un autre, ou à tous si `vers` est nul. Rien n'en est gardé. À partir de la version 3 des deux côtés. */
    @Serializable @SerialName("direct") data class Direct(val de: String, val vers: String?, val contenu: String) : Message
    @Serializable @SerialName("signe") data object Signe : Message
}

internal object Secret {
    private val hasard = SecureRandom()
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

    fun octets(n: Int) = ByteArray(n).also(hasard::nextBytes)
    fun texte(o: ByteArray): String = Base64.getEncoder().encodeToString(o)
    fun lire(s: String): ByteArray = Base64.getDecoder().decode(s)
    fun code() = (1..8).map { ALPHABET[hasard.nextInt(ALPHABET.length)] }.joinToString("")
    fun normaliser(code: String) = code.uppercase().filter { it in ALPHABET }

    fun depuisCode(code: String, sel: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(normaliser(code).toCharArray(), sel, 150_000, 256)).encoded

    fun deriver(cle: ByteArray, vararg parts: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(cle, "HmacSHA256")); parts.forEach(::update); doFinal() }
}

/** Échange chiffré (AES-GCM), une clé par sens et par connexion. Un message rejoué ou déplacé est refusé. */
internal class Canal(private val prise: Socket, cle: ByteArray, aleaAppareil: ByteArray, aleaCentral: ByteArray, central: Boolean) {
    private val entree = DataInputStream(prise.getInputStream().buffered())
    private val sortie = DataOutputStream(prise.getOutputStream().buffered())
    private val montante = SecretKeySpec(Secret.deriver(cle, "appareil".toByteArray(), aleaAppareil, aleaCentral), "AES")
    private val descendante = SecretKeySpec(Secret.deriver(cle, "central".toByteArray(), aleaAppareil, aleaCentral), "AES")
    private val cleEnvoi = if (central) descendante else montante
    private val cleLecture = if (central) montante else descendante
    private var envoyes = 0L
    private var lus = 0L

    @Synchronized
    fun envoyer(m: Message) {
        val c = chiffre(Cipher.ENCRYPT_MODE, cleEnvoi, envoyes++).doFinal(json.encodeToString(Message.serializer(), m).toByteArray())
        sortie.writeInt(c.size); sortie.write(c); sortie.flush()
    }

    fun lire(): Message {
        val clair = try {
            chiffre(Cipher.DECRYPT_MODE, cleLecture, lus++).doFinal(entree.bloc(MAX))
        } catch (e: java.security.GeneralSecurityException) {
            throw CleRefusee()
        }
        return json.decodeFromString(Message.serializer(), clair.decodeToString())
    }

    fun fermer() = runCatching { prise.close() }

    private fun chiffre(mode: Int, cle: SecretKeySpec, n: Long) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, cle, GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(n).array()))
    }

    private companion object { const val MAX = 16 shl 20 }
}

internal class CleRefusee : IOException("Clé refusée")

internal fun DataInputStream.bloc(max: Int): ByteArray {
    val n = readInt()
    if (n !in 0..max) throw IOException("Message trop long")
    return ByteArray(n).also(::readFully)
}

/** Les deux premiers messages sont lus octet par octet, sans tampon, pour ne rien prendre au canal chiffré. */
internal fun Socket.lireClair(): String = DataInputStream(getInputStream()).bloc(4096).decodeToString()
internal fun Socket.ecrireClair(s: String) {
    val o = s.toByteArray()
    getOutputStream().write(ByteBuffer.allocate(4 + o.size).putInt(o.size).put(o).array())
}
