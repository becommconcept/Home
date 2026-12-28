package maison.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import maison.regles.Alarme
import maison.regles.OrdreAlarme
import maison.regles.PhaseAlarme

/** Écran central pendant une absence : presque noir, pour ne pas éclairer la pièce, et sans rien de la famille. */
@Composable
fun EcranGarde(x: Contexte) {
    BackHandler {}
    val m = LocalMaintenant.current
    val e = Alarme.etat(x.docs)
    val alerte = e.phase != PhaseAlarme.ACTIVE
    var saisie by remember { mutableStateOf(false) }
    LaunchedEffect(alerte) { if (alerte) saisie = true }
    Box(Modifier.fillMaxSize().background(if (e.phase == PhaseAlarme.SIRENE) Color(0xFF6B0F12) else Color(0xFF05080F)).systemBarsPadding(), Alignment.Center) {
        // L'heure bouge un peu chaque minute : une image fixe marquerait l'écran à la longue.
        Column(Modifier.padding(d(60, 20)).offset(d(m.minute % 5 * 8, 0), d(m.minute % 7 * 8, 0)), Arrangement.spacedBy(d(26, 14)), Alignment.CenterHorizontally) {
            Texte(DateTimeFormatter.ofPattern("HH:mm").format(m), t(130, 60), graisse = 700, couleur = Color(0xFF8FA0B5))
            Icone(R.drawable.ic_alarme, d(90, 46), couleur = Color.White)
            Texte(when (e.phase) { PhaseAlarme.SIRENE -> "Alarme déclenchée"; PhaseAlarme.ALERTE -> "Alarme : téléphones prévenus"; else -> "Alarme active" }, t(56, 26), graisse = 800, couleur = Color.White)
            Texte("Image et son enregistrés en cas d’intrusion.", t(32, 15), couleur = Color(0xFFB4C2D3))
            if (!e.code) Texte("À couper depuis un téléphone de la maison.", t(32, 15), couleur = Color(0xFFB4C2D3))
            else if (saisie) Pave { Alarme.demander(x.noeud, OrdreAlarme.Couper(it), System.currentTimeMillis()) }
            else Bouton("Couper avec le code") { saisie = true }
        }
    }
}

/** Clavier à chiffres. L'écran central juge lui-même le code : s'il est bon, cet écran disparaît. */
@Composable
fun Pave(modifier: Modifier = Modifier, valider: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    var refus by remember { mutableStateOf(false) }
    var essais by remember { mutableStateOf(0) }
    LaunchedEffect(essais) { if (essais > 0) { delay(1_200); refus = true } }
    Column(modifier, Arrangement.spacedBy(d(16, 9)), Alignment.CenterHorizontally) {
        Texte(if (code.isNotEmpty()) "•".repeat(code.length) else if (refus) "Code faux" else "Code", t(52, 25), Modifier.semantics { contentDescription = "${code.length} chiffres saisis" }, 800, Color.White)
        listOf("123", "456", "789", "x0v").forEach { rang ->
            Row(horizontalArrangement = Arrangement.spacedBy(d(20, 12))) {
                rang.forEach { k ->
                    when (k) {
                        'x' -> BoutonRond(R.drawable.ic_gomme, "Effacer") { code = code.dropLast(1) }
                        'v' -> BoutonRond(R.drawable.ic_coche, "Valider", fort = true) { if (Alarme.codeValable(code)) { valider(code); code = ""; refus = false; essais++ } }
                        else -> Bouton("$k") { if (code.length < 8) { code += k; refus = false } }
                    }
                }
            }
        }
    }
}
