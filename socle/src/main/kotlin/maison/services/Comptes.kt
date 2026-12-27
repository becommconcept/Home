package maison.services

/**
 * Entrée dans un service qui confie ses comptes à Firebase, comme Ohme et Stiga.
 * La connexion par Google n'y est pas possible : Google ne rend la réponse qu'aux adresses déclarées par la marque.
 * La personne peut par contre se créer un mot de passe par e-mail.
 */
internal class ComptesFirebase(private val reseau: Reseau, private val cle: String, private val nom: String) {
    fun entrer(email: String, motDePasse: String): Reponse {
        val r = appeler("Connexion au compte $nom", "verifyPassword", "email" to email.trim(), "password" to motDePasse, "returnSecureToken" to "true")
        return if (r.bon) r else throw refus(r)
    }

    fun motDePasseParMail(email: String) {
        val r = appeler("Demande d’e-mail à $nom", "getOobConfirmationCode", "requestType" to "PASSWORD_RESET", "email" to email.trim())
        if (!r.bon) throw refus(r)
    }

    private fun appeler(quoi: String, action: String, vararg champs: Pair<String, String>) = etape(quoi) {
        reseau.appeler(formulaire("https://www.googleapis.com/identitytoolkit/v3/relyingparty/$action?key=$cle", *champs).let { it.copy(entetes = it.entetes + ("X-Firebase-Locale" to "fr")) })
    }

    private fun refus(r: Reponse): Exception {
        val motif = runCatching { r.objet()["error"]["message"].chaine }.getOrNull().orEmpty()
        return when {
            "EMAIL_NOT_FOUND" in motif || "INVALID_EMAIL" in motif -> Reconnexion("$nom ne connaît pas cette adresse e-mail")
            "TOO_MANY" in motif || "EXCEED_LIMIT" in motif -> Reconnexion("Trop d’essais : $nom bloque le compte un moment. Réessayez dans une heure")
            "PASSWORD" in motif || "CREDENTIALS" in motif -> Reconnexion("$nom refuse ce mot de passe")
            r.code in 400..403 -> Reconnexion("$nom refuse la demande" + if (motif.isEmpty()) "" else " (${motif.take(60)})")
            else -> Panne("Compte $nom : ${expliquer(Refus(r.code, r.texte))}")
        }
    }
}
