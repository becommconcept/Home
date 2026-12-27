package maison.services

import java.io.IOException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

data class EtatBorne(
    val etat: String, val enLigne: Boolean, val watts: Int, val batterie: Int?, val objectif: Int?, val heure: Int?,
    val creneaux: List<LongRange>,
)

/**
 * Borne Ohme, par l'interface de son application. Elle n'est pas publique : elle peut changer sans prévenir.
 * Le mot de passe sert une seule fois ; seul le jeton de renouvellement est gardé.
 */
class Ohme(private val coffre: Coffre, private val reseau: Reseau, private val cle: String, private val horloge: () -> Long = System::currentTimeMillis) {
    private var jeton: String? = null
    private var recu = 0L
    private var serie: String? = null
    private var session: JsonElement? = null
    private var suivante: JsonElement? = null

    val relie get() = coffre.lire(RENOUVELLEMENT) != null

    fun relier(email: String, motDePasse: String) {
        val r = reseau.appeler(formulaire("https://www.googleapis.com/identitytoolkit/v3/relyingparty/verifyPassword?key=$cle", "email" to email.trim(), "password" to motDePasse, "returnSecureToken" to "true"))
        if (r.code in 400..403) throw Reconnexion("Adresse ou mot de passe refusé")
        if (!r.bon) throw Refus(r.code, r.texte)
        retenir(r.objet()["idToken"].chaine, r.objet()["refreshToken"].chaine)
    }

    fun oublier() { coffre.garder(RENOUVELLEMENT, null); jeton = null; serie = null; session = null; suivante = null }

    fun lire(): EtatBorne {
        if (serie == null) serie = api("GET", "/v1/users/me/account").objet()["chargeDevices"].premier["id"].chaine ?: throw IOException("Aucune borne sur ce compte")
        val s = api("GET", "/v1/chargeSessions").objet().premier ?: throw IOException("Réponse vide")
        session = s
        suivante = api("GET", "/v1/chargeSessions/nextSessionInfo").objet()["rule"]
        val mode = s["mode"].chaine.orEmpty()
        val watts = s["power"]["watt"].entier ?: 0
        val etat = when (mode) {
            "DISCONNECTED" -> DEBRANCHEE
            "PENDING_APPROVAL" -> A_APPROUVER
            "STOPPED" -> PAUSE
            "FINISHED_CHARGE" -> FINIE
            "MAX_CHARGE" -> MAX
            else -> if (watts > 0) CHARGE else ATTENTE
        }
        val regle = if (etat == PAUSE) s["suspendedRule"].takeIf { it["targetPercent"] != null } ?: suivante else if (enSession(etat)) s["appliedRule"] else suivante
        val creneaux = s["allSessionSlots"].elements.mapNotNull { c -> val a = c["startTimeMs"].long; val b = c["endTimeMs"].long; if (a != null && b != null && b > horloge()) a..b else null }
        return EtatBorne(
            etat, s["chargerStatus"]["online"].chaine == "true", watts,
            // Zéro veut dire que la voiture ne donne pas son niveau.
            (s["car"]["batterySoc"]["percent"].entier ?: s["batterySoc"]["percent"].entier)?.takeIf { it > 0 && etat != DEBRANCHEE },
            regle["targetPercent"].entier?.takeIf { it > 0 }, regle["targetTime"].entier?.let { it / 60 }, joindre(creneaux),
        )
    }

    /** L'état doit avoir été lu : les demandes visent la recharge en cours. */
    fun commander(action: String, valeur: Int?) {
        if (serie == null) lire()
        val id = session["sessionId"].chaine ?: serie
        when (action) {
            "pause" -> api("POST", "/v1/chargeSessions/$id/stop")
            "reprendre" -> api("POST", "/v1/chargeSessions/$id/resume")
            "approuver" -> api("PUT", "/v1/chargeSessions/$id/approve?approve=true")
            "max" -> api("PUT", "/v2/charge-devices/$serie/charge-sessions/active/$serie/max-charge?enabled=${valeur == 1}")
            "objectif", "heure" -> regler(action, valeur ?: return)
        }
    }

    /** Comme l'application Ohme : le changement ne dure que si le compte a des règles modifiables et que la règle ne vient pas d'une routine. */
    private fun regler(quoi: String, valeur: Int) {
        val regle = session["appliedRule"].takeIf { it["id"].chaine != null } ?: suivante
        val id = regle["id"].chaine ?: throw IOException("Aucune règle de recharge dans l'application Ohme")
        val reglages = api("GET", "/v1/users/me/settings").objet()
        val modifiable = reglages["chargeRuleConfigTypeOverride"].chaine == "CHARGE_RULES_MANDATORY" || reglages["chargeRuleConfigType"].chaine == "CHARGE_RULES_SETTABLE"
        val garder = modifiable && regle["ruleNameDisplay"].chaine.let { it == null || it == "DISPLAY_NOTHING" }
        val recalcul = !garder || session["mode"].chaine != "DISCONNECTED"
        val corps = buildJsonObject { if (quoi == "objectif") put("targetPercent", JsonPrimitive(valeur)) else put("targetTime", JsonPrimitive(valeur * 60)) }
        api("PATCH", "/v2/users/me/charge-rules/$id?persist=$garder&recalculateSession=$recalcul", corps.toString())
    }

    private fun api(methode: String, chemin: String, corps: String? = null): Reponse {
        repeat(2) { essai ->
            val r = reseau.appeler(Requete(methode, "https://api.ohme.io$chemin", mapOf("Authorization" to "Firebase ${jeton()}", "Content-Type" to "application/json"), corps))
            if (r.code == 401 && essai == 0) jeton = null else return if (r.bon) r else throw Refus(r.code, r.texte)
        }
        error("impossible")
    }

    private fun jeton(): String {
        jeton?.takeIf { horloge() - recu < 45 * 60_000 }?.let { return it }
        val ancien = coffre.lire(RENOUVELLEMENT) ?: throw Reconnexion("Compte non relié")
        val r = reseau.appeler(formulaire("https://securetoken.googleapis.com/v1/token?key=$cle", "grantType" to "refresh_token", "refreshToken" to ancien))
        if (r.code in 400..403) throw Reconnexion("Le compte Ohme doit être relié de nouveau")
        if (!r.bon) throw Refus(r.code, r.texte)
        return retenir(r.objet()["id_token"].chaine, r.objet()["refresh_token"].chaine)
    }

    private fun retenir(neuf: String?, renouvellement: String?): String {
        if (neuf == null || renouvellement == null) throw IOException("Réponse incomplète")
        coffre.garder(RENOUVELLEMENT, renouvellement)
        jeton = neuf; recu = horloge()
        return neuf
    }

    private fun enSession(etat: String) = etat != DEBRANCHEE && etat != A_APPROUVER

    /** Les créneaux qui se suivent n'en font qu'un. */
    private fun joindre(c: List<LongRange>) = c.sortedBy { it.first }.fold(emptyList<LongRange>()) { faits, x ->
        val d = faits.lastOrNull()
        if (d != null && x.first <= d.last + 60_000) faits.dropLast(1) + listOf(d.first..maxOf(d.last, x.last)) else faits + listOf(x)
    }

    companion object {
        const val DEBRANCHEE = "debranchee"
        const val A_APPROUVER = "approuver"
        const val PAUSE = "pause"
        const val FINIE = "finie"
        const val MAX = "max"
        const val CHARGE = "charge"
        const val ATTENTE = "attente"
        private const val RENOUVELLEMENT = "ohme"
    }
}
