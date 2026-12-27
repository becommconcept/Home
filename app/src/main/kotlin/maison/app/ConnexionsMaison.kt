package maison.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import maison.services.RobotVu

/** `noms` : robots reliés. `vus` : robots trouvés sur le Wi-Fi, nul tant qu'aucune recherche n'a eu lieu. */
data class EtatRobots(val noms: List<String> = emptyList(), val attente: Boolean = false, val erreur: String? = null, val vus: List<RobotVu>? = null)

@Composable
fun ConnexionRobots(e: EtatRobots, relier: (String, String) -> Unit, chercher: () -> Unit, relierDirectement: (RobotVu) -> Unit, oublier: () -> Unit) = Section("Robots iRobot") {
    if (e.noms.isNotEmpty()) Corps("Reliés : ${e.noms.joinToString()}.")
    e.erreur?.let { Corps(it) }
    if (e.noms.isEmpty()) Compte("Les identifiants de votre application iRobot Home. Ils servent une fois et le mot de passe n’est pas gardé. Ensuite, les robots sont commandés par le Wi-Fi de la maison.", e.attente, relier)
    val restants = e.vus?.filter { it.nom !in e.noms }
    if (restants == null) Bouton(if (e.attente) "Recherche…" else if (e.noms.isEmpty()) "Relier sans compte" else "Chercher un autre robot", Modifier.fillMaxWidth(), actif = !e.attente, clic = chercher)
    else {
        if (restants.isEmpty()) Corps("Aucun autre robot trouvé sur le Wi-Fi.")
        else Note("Posez le robot sur sa base. Maintenez son bouton Home environ deux secondes, jusqu’au signal sonore, puis touchez « Relier ». Fermez l’application iRobot avant.")
        restants.forEach { r ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Corps(r.nom); Note(r.modele) }
                Bouton("Relier", fort = true, actif = !e.attente) { relierDirectement(r) }
            }
        }
        Bouton(if (e.attente) "Un instant…" else "Chercher de nouveau", Modifier.fillMaxWidth(), actif = !e.attente, clic = chercher)
    }
    if (e.noms.isNotEmpty()) Bouton("Retirer les robots", Modifier.fillMaxWidth(), clic = oublier)
}

@Composable
fun ConnexionStiga(e: EtatConnexion, relier: (String, String) -> Unit, oublier: () -> Unit) = Section("Tondeuse Stiga") {
    if (e.relie) {
        Corps("Compte relié.")
        e.probleme?.let { Corps("Lecture impossible : $it.") }
        Bouton("Retirer le compte", Modifier.fillMaxWidth(), clic = oublier)
    } else {
        e.erreur?.let { Corps(it) }
        Compte("Les identifiants de votre application STIGA.GO. Le mot de passe sert une fois et n’est pas gardé.", e.attente, relier)
    }
}

@Composable
fun ConnexionWifi(e: EtatConnexion, relier: (String, String) -> Unit, oublier: () -> Unit) = Section("Wi-Fi invité, boîtier TP-Link") {
    if (e.relie) {
        Corps("Boîtier relié.")
        e.probleme?.let { Corps("Lecture impossible : $it.") }
        Bouton("Retirer le boîtier", Modifier.fillMaxWidth(), clic = oublier)
        return@Section
    }
    var adresse by rememberSaveable { mutableStateOf("") }
    var motDePasse by remember { mutableStateOf("") }
    Note("Facultatif : pour allumer et éteindre le réseau invité depuis l’application. L’adresse du boîtier est dans l’application tpPLC. S’il y a plusieurs boîtiers, séparez les adresses par une virgule.")
    Champ(adresse, { adresse = it }, "Adresse, par exemple 192.168.1.20", Modifier.fillMaxWidth(), KeyboardCapitalization.None, ImeAction.Next)
    Champ(motDePasse, { motDePasse = it }, "Mot de passe du boîtier", Modifier.fillMaxWidth(), KeyboardCapitalization.None, secret = true)
    Note("Fermez l’application tpPLC avant de relier : le boîtier n’accepte qu’un appareil à la fois.")
    e.erreur?.let { Corps(it) }
    Bouton(if (e.attente) "Connexion…" else "Relier", Modifier.fillMaxWidth(), fort = true, actif = !e.attente && adresse.isNotBlank() && motDePasse.isNotEmpty()) { relier(adresse, motDePasse); motDePasse = "" }
}

/** Adresse et mot de passe d'un compte. Le mot de passe n'est volontairement pas conservé si l'écran se recrée. */
@Composable
internal fun Compte(note: String, attente: Boolean, relier: (String, String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var motDePasse by remember { mutableStateOf("") }
    Note(note)
    Champ(email, { email = it }, "Adresse e-mail", Modifier.fillMaxWidth(), KeyboardCapitalization.None, ImeAction.Next)
    Champ(motDePasse, { motDePasse = it }, "Mot de passe", Modifier.fillMaxWidth(), KeyboardCapitalization.None, secret = true)
    Bouton(if (attente) "Connexion…" else "Relier", Modifier.fillMaxWidth(), fort = true, actif = !attente && email.isNotBlank() && motDePasse.isNotEmpty()) { relier(email, motDePasse); motDePasse = "" }
}
