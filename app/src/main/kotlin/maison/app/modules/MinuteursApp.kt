package maison.app.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Champ
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.c
import maison.app.d
import maison.app.t
import maison.regles.Minuteurs
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet

@OptIn(ExperimentalLayoutApi::class)
object MinuteursApp : ModuleApp {
    override val module = Module("minuteurs", "Minuteurs", Onglet.FAMILLE, setOf(Minuteurs.TYPE))
    override val icone = R.drawable.ic_minuteur

    override fun accueil(x: Contexte) = Minuteurs.tous(x.docs).isNotEmpty()

    /** L'accueil donne l'heure de fin : elle reste juste sans rafraîchir l'écran à chaque seconde. */
    override fun resume(x: Contexte): Pair<String, String> {
        val tous = Minuteurs.tous(x.docs)
        val m = tous.firstOrNull() ?: return "Aucun en cours" to "Lancer un minuteur"
        val autres = if (tous.size > 1) ", et ${tous.size - 1} de plus" else ""
        return m.texte("nom") to (if (m.a("reste")) "En pause" else "Prêt à ${heure(m.nombre("fin"))}") + autres
    }

    private fun heure(ms: Long) = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    @Composable
    override fun Ecran(x: Contexte) {
        val tous = Minuteurs.tous(x.docs)
        var nom by rememberSaveable { mutableStateOf("") }
        var minutes by rememberSaveable { mutableIntStateOf(10) }
        val espace = Arrangement.spacedBy(d(12, 8))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(20, 12))) {
            tous.forEach { Minuteur(x, it) }
            Titre(if (tous.isEmpty()) "Lancer un minuteur" else "Lancer un autre minuteur")
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                Minuteurs.PLATS.forEach { (plat, duree) -> Bouton(plat, fort = nom == plat) { nom = plat; minutes = duree } }
            }
            Champ(nom, { nom = it }, "Ou un autre nom", Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                BoutonRond(R.drawable.ic_enlever, "Une minute de moins") { minutes = (minutes - 1).coerceAtLeast(1) }
                Texte("$minutes min", t(64, 34), graisse = 800)
                BoutonRond(R.drawable.ic_plus, "Une minute de plus") { minutes = (minutes + 1).coerceAtMost(600) }
            }
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) { listOf(5, 10, 15, 30, 45, 60).forEach { n -> Bouton("$n min", fort = minutes == n) { minutes = n } } }
            Bouton("Démarrer", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_lire) {
                Minuteurs.lancer(x.noeud, nom.trim().ifEmpty { "Minuteur" }, minutes, x.moi, System.currentTimeMillis())
                nom = ""
            }
            Note(if (x.moi == null) "Il sonne sur cet écran." else "Il sonne sur ce téléphone et sur l’écran central.")
            Espace(20, 12)
        }
    }

    @Composable
    private fun Minuteur(x: Contexte, m: Doc) {
        var maintenant by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(m) { while (!m.a("reste")) { maintenant = System.currentTimeMillis(); delay(250) } }
        val sonne = Minuteurs.sonne(m, maintenant)
        Carte(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Corps(m.texte("nom"), graisse = 700)
                    Note(if (sonne) "Terminé" else if (m.a("reste")) "En pause" else "Prêt à ${heure(m.nombre("fin"))}")
                }
                Texte(if (sonne) "Prêt" else Minuteurs.texte(Minuteurs.reste(m, maintenant)), t(76, 38), graisse = 800, couleur = if (sonne) c.info else c.encre)
            }
            Espace(16, 10)
            Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) {
                fun now() = System.currentTimeMillis()
                Bouton("+1 min", Modifier.weight(1f)) { Minuteurs.prolonger(x.noeud, m, now()) }
                if (!sonne) Bouton(if (m.a("reste")) "Reprendre" else "Pause", Modifier.weight(1.45f)) { if (m.a("reste")) Minuteurs.reprendre(x.noeud, m, now()) else Minuteurs.pause(x.noeud, m, now()) }
                Bouton("Arrêter", Modifier.weight(1.1f), fort = sonne) { Minuteurs.arreter(x.noeud, m.id) }
            }
        }
    }
}
