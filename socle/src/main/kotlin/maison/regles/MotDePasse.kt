package maison.regles

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import maison.services.Coffre
import maison.socle.Secret

/** Empreinte lente d'un code ou d'un mot de passe : lui-même n'est gardé nulle part. */
internal fun empreinte(code: String, sel: ByteArray): ByteArray =
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(code.toCharArray(), sel, 120_000, 256)).encoded

/**
 * Mot de passe des préférences de l'écran central. Il ne quitte pas cet appareil et n'est partagé avec aucun téléphone.
 * Un code de secours, montré une seule fois, évite de tout réinstaller en cas d'oubli. Appels lents : hors du fil principal.
 */
class MotDePasse(private val coffre: Coffre, private val horloge: () -> Long = System::currentTimeMillis) {
    val defini get() = coffre.lire(MOT) != null

    /** Fin du blocage après cinq erreurs, ou 0. Gardée au redémarrage. */
    val bloque: Long get() = (coffre.lire(BLOQUE)?.toLongOrNull() ?: 0).takeIf { it > horloge() && it <= horloge() + BLOCAGE } ?: 0

    /** Rend le code de secours, à noter sur papier. */
    @Synchronized fun choisir(mot: String): String {
        require(valable(mot))
        val secours = Secret.code()
        poser(MOT, mot); poser(SECOURS, secours)
        coffre.garder(ERREURS, null); coffre.garder(BLOQUE, null)
        return secours.chunked(4).joinToString("-")
    }

    @Synchronized fun ouvrir(mot: String) = essayer { juste(MOT, mot) }
    @Synchronized fun secourir(code: String) = essayer { juste(SECOURS, Secret.normaliser(code)) }

    private fun essayer(bon: () -> Boolean): Boolean {
        if (bloque > 0) return false
        // L'essai est compté avant d'être jugé : fermer l'application entre-temps n'en donne pas un de plus.
        val n = (coffre.lire(ERREURS)?.toIntOrNull() ?: 0) + 1
        coffre.garder(ERREURS, "$n")
        if (bon()) { coffre.garder(ERREURS, null); return true }
        if (n >= ESSAIS) { coffre.garder(ERREURS, null); coffre.garder(BLOQUE, "${horloge() + BLOCAGE}") }
        return false
    }

    private fun poser(nom: String, mot: String) { val sel = Secret.octets(16); coffre.garder(nom, "${Secret.texte(sel)} ${Secret.texte(empreinte(mot, sel))}") }

    private fun juste(nom: String, mot: String): Boolean {
        val (sel, attendue) = coffre.lire(nom)?.split(' ')?.map(Secret::lire) ?: return false
        return MessageDigest.isEqual(empreinte(mot, sel), attendue)
    }

    companion object {
        const val MIN = 6
        fun valable(mot: String) = mot.length in MIN..64
        private const val ESSAIS = 5
        private const val BLOCAGE = 5 * 60_000L
        private const val MOT = "mot"; private const val SECOURS = "secours"; private const val ERREURS = "erreurs"; private const val BLOQUE = "bloque"
    }
}
