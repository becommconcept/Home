package maison.app

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import maison.socle.Adresse
import maison.socle.CodeRefuse

/** Premier lancement : la même application devient l'écran central ou un téléphone. */
@Composable
fun Demarrage(app: Maison) {
    var telephone by rememberSaveable { mutableStateOf(false) }
    if (telephone) Rejoindre(app) { telephone = false } else ChoixRole(app::devenirCentral) { telephone = true }
}

@Composable
fun ChoixRole(central: () -> Unit, telephone: () -> Unit) = Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState())) {
    Entete("Maison", "Que devient cet appareil ?")
    Column(Modifier.padding(d(48, 20)).navigationBarsPadding(), Arrangement.spacedBy(d(24, 14))) {
        Carte(Modifier.fillMaxWidth(), central) {
            Icone(R.drawable.ic_maison, d(60, 34), couleur = c.info)
            Espace(10, 8)
            Titre("Écran central")
            Note("Un seul par maison. Il garde les données et reste allumé. Choisissez-le sur la tablette pour l’instant.")
        }
        Carte(Modifier.fillMaxWidth(), telephone) {
            Icone(R.drawable.ic_famille, d(60, 34), couleur = c.info)
            Espace(10, 8)
            Titre("Téléphone")
            Note("Il se relie à l’écran central avec un code, sur le même Wi-Fi.")
        }
    }
}

@Composable
private fun Rejoindre(app: Maison, retour: () -> Unit) {
    DisposableEffect(Unit) { app.decouverte.chercher(); onDispose { } }
    val trouve by app.decouverte.trouve.collectAsState()
    val portee = rememberCoroutineScope()
    var enCours by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = retour)
    FormulaireLiaison(trouve != null, enCours, erreur, retour) { code, ip ->
        val adresse = trouve ?: Adresse(ip.trim())
        enCours = true; erreur = null
        portee.launch {
            erreur = withContext(Dispatchers.IO) {
                try {
                    app.rejoindre(adresse, listOf(Build.MANUFACTURER, Build.MODEL).joinToString(" ") { m -> m.replaceFirstChar(Char::uppercase) }, code)
                    null
                } catch (e: CodeRefuse) {
                    "Code refusé. Affichez un nouveau code sur l’écran central, puis réessayez."
                } catch (e: Exception) {
                    "L’écran central ne répond pas. Vérifiez que les deux appareils sont sur le même Wi-Fi."
                }
            }
            enCours = false
        }
    }
}

@Composable
fun FormulaireLiaison(trouve: Boolean, enCours: Boolean, erreur: String?, retour: () -> Unit, relier: (String, String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    var ip by rememberSaveable { mutableStateOf("") }
    val pret = code.count { it.isLetterOrDigit() } == 8 && (trouve || ip.isNotBlank()) && !enCours
    Column(Modifier.fillMaxSize().background(c.fond).imePadding().verticalScroll(rememberScrollState())) {
        Entete("Relier ce téléphone", if (trouve) "Écran central trouvé" else "Recherche de l’écran central…", retour)
        Column(Modifier.padding(d(48, 20)).navigationBarsPadding(), Arrangement.spacedBy(d(24, 14))) {
            Corps("Sur l’écran central, ouvrez les réglages et touchez « Ajouter un téléphone ». Saisissez ici le code affiché.", graisse = 500)
            Champ(code, { code = it.uppercase().take(9) }, "Code, par exemple K7QF-2MXP", Modifier.fillMaxWidth(), KeyboardCapitalization.Characters)
            if (!trouve) {
                Champ(ip, { ip = it }, "Adresse affichée sous le code", Modifier.fillMaxWidth(), KeyboardCapitalization.None)
                Note("À remplir seulement si l’écran central n’est pas trouvé.")
            }
            if (erreur != null) Carte(Modifier.fillMaxWidth()) { Corps(erreur) }
            Bouton(if (enCours) "Liaison en cours…" else "Relier", Modifier.fillMaxWidth(), fort = true, actif = pret) { relier(code, ip) }
        }
    }
}
