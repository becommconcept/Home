package maison.app.modules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import maison.app.Bouton
import maison.app.Carte
import maison.app.Champ
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Titre
import maison.app.c
import maison.app.d
import maison.regles.Repas
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.deType

private val JOUR = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
fun LocalDate.enToutesLettres(): String = JOUR.format(this).replaceFirstChar { it.uppercase() }

object MenuApp : ModuleApp {
    override val module = Module("menu", "Menu", Onglet.FAMILLE, setOf(Repas.TYPE))
    override val icone = R.drawable.ic_menu

    override fun accueil(x: Contexte) = Repas.prevus(x.docs, x.aujourdhui).isNotEmpty()

    override fun resume(x: Contexte): Pair<String, String> {
        val prevus = Repas.prevus(x.docs, x.aujourdhui)
        if (prevus.isEmpty()) return "Rien de prévu aujourd’hui" to "Préparer la semaine"
        return prevus.last().second to if (prevus.size == 2) "Ce soir. Ce midi : ${prevus[0].second}" else if (prevus[0].first == "Midi") "Ce midi" else "Ce soir"
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var semaine by rememberSaveable { mutableIntStateOf(0) }
        var ouvert by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
        val lundi = x.aujourdhui.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(semaine.toLong())
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(20, 12))) {
            Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) {
                Bouton("Cette semaine", Modifier.weight(1f), fort = semaine == 0) { semaine = 0 }
                Bouton("La suivante", Modifier.weight(1f), fort = semaine == 1) { semaine = 1 }
            }
            (0L..6).map(lundi::plusDays).filter { it >= x.aujourdhui }.forEach { jour ->
                Carte(Modifier.fillMaxWidth()) {
                    Titre(if (jour == x.aujourdhui) "Aujourd’hui" else jour.enToutesLettres())
                    Repas.MOMENTS.forEach { (id, nom) ->
                        val plat = Repas.du(x.docs, jour, id)
                        if (ouvert == "$jour" to id) Plat(x, jour, id, nom) { ouvert = null }
                        else Row(
                            Modifier.fillMaxWidth().heightIn(min = d(84, 48)).clickable(onClickLabel = "Modifier", role = Role.Button) { ouvert = "$jour" to id },
                            Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically,
                        ) {
                            Note(nom, Modifier.width(d(100, 48)))
                            if (plat.isEmpty()) Corps("Ajouter un plat", graisse = 500, couleur = c.discret) else Corps(plat, graisse = 700)
                        }
                    }
                }
            }
            Espace(20, 12)
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Plat(x: Contexte, jour: LocalDate, moment: String, nom: String, fermer: () -> Unit) {
        val avant = Repas.du(x.docs, jour, moment)
        var texte by rememberSaveable { mutableStateOf(avant) }
        fun garder(t: String) { Repas.ecrire(x.noeud, jour, moment, t); fermer() }
        // Les plats déjà notés se reprennent d'un geste.
        val connus = x.docs.deType(Repas.TYPE).sortedByDescending { it.id }.map { it.texte("texte") }.filter { it.isNotEmpty() && it != avant }.distinct().take(8)
        val espace = Arrangement.spacedBy(d(12, 8))
        Column(Modifier.padding(vertical = d(12, 8)), Arrangement.spacedBy(d(16, 10))) {
            Note(nom)
            Champ(texte, { texte = it }, "Plat prévu", Modifier.fillMaxWidth(), valider = { garder(texte) })
            if (connus.isNotEmpty()) Note("Déjà cuisinés")
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) { connus.forEach { Bouton(it, fort = it == texte) { texte = it } } }
            Row(horizontalArrangement = espace) {
                Bouton(if (avant.isEmpty()) "Annuler" else "Retirer", Modifier.weight(1f)) { garder("") }
                Bouton("Enregistrer", Modifier.weight(1.3f), fort = true) { garder(texte) }
            }
        }
    }
}
