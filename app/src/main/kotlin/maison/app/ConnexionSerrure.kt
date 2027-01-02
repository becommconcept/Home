package maison.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import maison.regles.Serrure
import maison.socle.Appareil
import maison.socle.Central
import maison.socle.Doc
import maison.socle.deType

/** Jusqu'à Android 11, chercher un appareil Bluetooth demande l'accès à la position. Maison ne la lit pas. */
private val ACCES_BLUETOOTH = if (Build.VERSION.SDK_INT >= 31) arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT) else arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
internal fun bluetoothPermis(c: Context) = ACCES_BLUETOOTH.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

@Composable
fun ConnexionSerrure(e: EtatConnexion, lue: Doc?, relier: (String, String) -> Unit, tester: () -> Unit = {}, oublier: () -> Unit) = Bloc {
    val contexte = LocalContext.current
    var refuse by remember { mutableStateOf(false) }
    var suite by remember { mutableStateOf<() -> Unit>({}) }
    val accord = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refuse = !bluetoothPermis(contexte); if (!refuse) suite() }
    fun avecBluetooth(faire: () -> Unit) { if (bluetoothPermis(contexte)) faire() else { suite = faire; accord.launch(ACCES_BLUETOOTH) } }

    if (e.relie) {
        Corps("Compte relié.")
        if (!e.attente) e.probleme?.let { Corps("Serrure non jointe. $it.") } ?: lue?.let { Corps("Serrure jointe en Bluetooth. ${signal(it.nombre("signal").toInt())} Piles à ${it.nombre("batterie")}\u00A0%.") }
        Bouton(if (e.attente) "Test en cours…" else "Tester la liaison sans ouvrir", Modifier.fillMaxWidth(), fort = e.probleme != null, actif = !e.attente) { avecBluetooth(tester) }
        Note("Fermez l’application WELOCK pendant le test : la serrure ne parle qu’à un appareil à la fois.")
        Note("Choisissez plus bas, dans « Ouverture de la porte », les téléphones qui peuvent déverrouiller.")
        if (refuse) Corps(REFUS)
        return@Bloc Bouton("Retirer la serrure", Modifier.fillMaxWidth(), clic = oublier)
    }
    var email by rememberSaveable { mutableStateOf("") }
    var motDePasse by remember { mutableStateOf("") }
    Note("Ajoutez d’abord la serrure dans l’application WELOCK, puis saisissez ici le même compte. L’écran central doit rester à portée de Bluetooth de la porte.")
    e.erreur?.let { Corps(it) }
    Champ(email, { email = it }, "Adresse e-mail", Modifier.fillMaxWidth(), KeyboardCapitalization.None, ImeAction.Next)
    Champ(motDePasse, { motDePasse = it }, "Mot de passe", Modifier.fillMaxWidth(), KeyboardCapitalization.None, secret = true)
    Bouton(if (e.attente) "Un instant…" else "Relier", Modifier.fillMaxWidth(), fort = true, actif = !e.attente && email.isNotBlank() && motDePasse.isNotEmpty()) { avecBluetooth { relier(email, motDePasse); motDePasse = "" } }
    if (refuse) Corps(REFUS)
    Note("Le mot de passe est gardé chiffré sur cet écran : chaque ouverture passe par votre compte. WELOCK peut alors déconnecter son application sur votre téléphone, il suffit de s’y reconnecter.")
}

private const val REFUS = "Autorisez les appareils à proximité pour Maison, dans les réglages d’Android."
private fun signal(dbm: Int) = when { dbm >= -70 -> "Signal bon."; dbm >= -85 -> "Signal moyen."; else -> "Signal faible : rapprochez l’écran central de la porte." }

/** Personnes qui peuvent déverrouiller la porte, chacune sur un téléphone précis. Réglable seulement sur l'écran central. */
@Composable
fun AccesSerrure(x: Contexte, central: Central) {
    val appareils by central.appareils.collectAsState()
    val profils by central.profils.collectAsState()
    ChoixOuvreurs(x, appareils, profils) { Serrure.habiliter(central, it) }
}

@Composable
fun ChoixOuvreurs(x: Contexte, appareils: List<Appareil>, profils: Map<String, String>, change: (Map<String, String>) -> Unit) = ChoixTelephones(
    x, "Ouverture de la porte", "Personnes qui peuvent déverrouiller la porte, chacune depuis un seul téléphone.", x.docs.deType("profil").filter { !it.oui("enfant") }.sortedBy { it.texte("nom").lowercase() },
    "Ajoutez d’abord une personne dans les profils.", Serrure.acces(x.docs), appareils, profils, change,
)
