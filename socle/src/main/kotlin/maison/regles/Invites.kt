package maison.regles

import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ecrire

/** Réseau Wi-Fi donné aux invités. */
data class WifiInvite(val nom: String, val cle: String) {
    /** Texte que l'appareil photo d'un téléphone reconnaît pour se connecter. */
    val code get() = "WIFI:T:${if (cle.isEmpty()) "nopass" else "WPA"};S:${proteger(nom)};${if (cle.isEmpty()) "" else "P:${proteger(cle)};"};"
    private fun proteger(t: String) = t.replace(Regex("""([\\;,:"])""")) { "\\" + it.value }
}

object Invites {
    const val TYPE = "wifi-invite"
    private const val ID = "maison"

    fun reseau(docs: Map<Cle, Doc>): WifiInvite? = docs[Cle(TYPE, ID)]?.takeIf { it.texte("nom").isNotEmpty() }?.let { WifiInvite(it.texte("nom"), it.texte("cle")) }

    fun regler(n: Noeud, nom: String, cle: String) = n.ecrire(TYPE, ID, "nom" to nom.trim(), "cle" to cle.trim())

    /** Ce que dit le boîtier remplace la saisie, sauf un mot de passe qu'il ne montre pas. */
    fun recevoir(n: Noeud, nom: String, cle: String) {
        val avant = reseau(n.docs.value)
        val garde = if (cle.isEmpty() || cle.all { it == '*' }) avant?.cle.orEmpty() else cle
        if (nom.isNotEmpty() && avant != WifiInvite(nom, garde)) regler(n, nom, garde)
    }

    fun valable(nom: String, cle: String) = nom.isNotBlank() && nom.trim().toByteArray().size <= 32 && (cle.isBlank() || cle.trim().length in 8..63)
}
