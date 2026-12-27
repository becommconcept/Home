package maison.app

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import maison.services.RobotVu

/** `noms` : robots reliés. `vus` : robots trouvés sur le Wi-Fi, nul tant qu'aucune recherche n'a eu lieu. */
data class EtatRobots(val noms: List<String> = emptyList(), val attente: Boolean = false, val erreur: String? = null, val vus: List<RobotVu>? = null, val problemes: Map<String, String> = emptyMap(), val info: String? = null, val essai: List<String>? = null)

@Composable
fun ConnexionRobots(e: EtatRobots, relier: (String, String) -> Unit, chercher: () -> Unit, relierDirectement: (RobotVu) -> Unit, relire: () -> Unit = {}, email: MutableState<String> = saisie(), mail: (String) -> Unit = {}, essayer: () -> Unit = {}, oublier: () -> Unit) = Bloc {
    if (e.noms.isNotEmpty()) Corps("Reliés : ${e.noms.joinToString()}.")
    e.problemes.values.forEach { Corps("Lecture impossible. $it.") }
    if (e.problemes.isNotEmpty()) Bouton("Réessayer la lecture", Modifier.fillMaxWidth(), fort = true, actif = !e.attente, clic = relire)
    e.erreur?.let { Corps(it) }
    if (e.noms.isEmpty()) Compte("Les identifiants de votre application iRobot Home. Ils servent une fois et le mot de passe n’est pas gardé. Ensuite, les robots sont commandés par le Wi-Fi de la maison.", e.attente, email, e.info, mail, relier)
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
    if (e.noms.isNotEmpty()) Essai(e.essai, e.attente, essayer)
    if (e.noms.isNotEmpty()) Bouton("Retirer les robots", Modifier.fillMaxWidth(), clic = oublier)
}

@Composable
fun ConnexionStiga(e: EtatConnexion, relier: (String, String) -> Unit, relire: () -> Unit = {}, email: MutableState<String> = saisie(), mail: (String) -> Unit = {}, essayer: () -> Unit = {}, oublier: () -> Unit) = Bloc {
    if (e.relie) {
        Corps("Compte relié.")
        LectureImpossible(e, relire)
        Essai(e.essai, e.attente, essayer)
        Bouton("Retirer le compte", Modifier.fillMaxWidth(), clic = oublier)
    } else {
        e.erreur?.let { Corps(it) }
        Compte("Les identifiants de votre application STIGA.GO. Le mot de passe sert une fois et n’est pas gardé.", e.attente, email, e.info, mail, relier)
    }
}

@Composable
fun ConnexionWifi(e: EtatConnexion, relier: (String, String) -> Unit, relire: () -> Unit = {}, oublier: () -> Unit) = Bloc {
    if (e.relie) {
        Corps("Boîtier relié.")
        LectureImpossible(e, relire)
        Bouton("Retirer le boîtier", Modifier.fillMaxWidth(), clic = oublier)
        return@Bloc
    }
    var adresse by rememberSaveable { mutableStateOf("") }
    var motDePasse by remember { mutableStateOf("") }
    Note("Facultatif : pour allumer et éteindre le réseau invité depuis l’application. L’application cherche le boîtier sur le Wi-Fi : son mot de passe suffit.")
    Champ(adresse, { adresse = it }, "Adresse du boîtier, facultative", Modifier.fillMaxWidth(), KeyboardCapitalization.None, ImeAction.Next)
    Champ(motDePasse, { motDePasse = it }, "Mot de passe du boîtier", Modifier.fillMaxWidth(), KeyboardCapitalization.None, secret = true)
    Note("Ce mot de passe a été choisi à la première ouverture de tpPLC ou de la page de réglage. Celui du Wi-Fi ne convient pas.")
    Note("Fermez l’application tpPLC avant de relier : le boîtier n’accepte qu’un appareil à la fois.")
    e.erreur?.let { Corps(it) }
    Bouton(if (!e.attente) "Relier" else if (adresse.isBlank()) "Recherche du boîtier…" else "Connexion…", Modifier.fillMaxWidth(), fort = true, actif = !e.attente && motDePasse.isNotEmpty()) { relier(adresse, motDePasse); motDePasse = "" }
}

@Composable
internal fun saisie(): MutableState<String> = rememberSaveable { mutableStateOf("") }

/** Adresse et mot de passe d'un compte. Le mot de passe n'est volontairement pas conservé si l'écran se recrée. */
@Composable
internal fun Compte(note: String, attente: Boolean, email: MutableState<String>, info: String?, mail: (String) -> Unit, relier: (String, String) -> Unit) {
    var motDePasse by remember { mutableStateOf("") }
    var aide by rememberSaveable { mutableStateOf(false) }
    Note(note)
    Champ(email.value, { email.value = it }, "Adresse e-mail", Modifier.fillMaxWidth(), KeyboardCapitalization.None, ImeAction.Next)
    Champ(motDePasse, { motDePasse = it }, "Mot de passe", Modifier.fillMaxWidth(), KeyboardCapitalization.None, secret = true)
    Bouton(if (attente) "Un instant…" else "Relier", Modifier.fillMaxWidth(), fort = true, actif = !attente && email.value.isNotBlank() && motDePasse.isNotEmpty()) { relier(email.value, motDePasse); motDePasse = "" }
    if (!aide && info == null) Bouton("Je me connecte avec Google", Modifier.fillMaxWidth()) { aide = true }
    else {
        info?.let { Corps(it) } ?: Corps("Ce service réserve le bouton Google à sa propre application. Saisissez votre adresse Google ci-dessus : il vous enverra un e-mail pour créer un mot de passe, à utiliser ici.")
        Bouton("Recevoir l’e-mail", Modifier.fillMaxWidth(), actif = !attente && '@' in email.value) { mail(email.value) }
    }
}

@Composable
fun ConnexionOhme(e: EtatConnexion, relier: (String, String) -> Unit, relire: () -> Unit = {}, email: MutableState<String> = saisie(), mail: (String) -> Unit = {}, oublier: () -> Unit) = Bloc {
    if (e.relie) {
        Corps("Compte relié.")
        LectureImpossible(e, relire)
        Bouton("Retirer le compte", Modifier.fillMaxWidth(), clic = oublier)
    } else {
        e.erreur?.let { Corps(it) }
        Compte("Les identifiants de votre application Ohme. Le mot de passe sert une fois et n’est pas gardé.", e.attente, email, e.info, mail, relier)
    }
}

/** Chaque étape de la liaison, essayée devant la personne. Le résultat ne contient ni adresse ni identifiant : il peut être envoyé. */
@Composable
private fun Essai(resultat: List<String>?, attente: Boolean, essayer: () -> Unit) {
    val contexte = LocalContext.current
    resultat?.forEach { Corps(it) }
    Bouton(if (attente) "Un instant…" else "Tester la liaison", Modifier.fillMaxWidth(), actif = !attente, clic = essayer)
    if (attente) Note("Le test peut durer une minute.")
    if (!resultat.isNullOrEmpty()) Bouton("Partager le résultat", Modifier.fillMaxWidth()) {
        runCatching { contexte.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Maison ${BuildConfig.VERSION_NAME}\n" + resultat.joinToString("\n")), null)) }
    }
}

/** Le compte est accepté, mais l'appareil n'a pas pu être lu : la raison et un nouvel essai. */
@Composable
private fun LectureImpossible(e: EtatConnexion, relire: () -> Unit) {
    val raison = e.probleme ?: return
    Corps("Lecture impossible. $raison.")
    Bouton(if (e.attente) "Lecture en cours…" else "Réessayer la lecture", Modifier.fillMaxWidth(), fort = true, actif = !e.attente, clic = relire)
}
