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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Champ
import maison.app.Coche
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Titre
import maison.app.Trait
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.regles.Presences
import maison.regles.Taches
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

fun nomJour(jour: Int): String =
    DayOfWeek.of(jour).getDisplayName(TextStyle.FULL, Locale.FRENCH).replaceFirstChar { it.uppercase() }

object TachesApp : ModuleApp {
    override val module = Module("taches", "Tâches", Onglet.TACHES, setOf(Taches.TYPE))
    override val icone = R.drawable.ic_taches

    private fun qui(x: Contexte, id: String) = if (id.isEmpty()) "Pour tout le monde" else x.nom(id)

    override fun accueil(x: Contexte) = Taches.du(x.docs, x.aujourdhui).any { !Taches.faite(it, x.aujourdhui) }

    override fun resume(x: Contexte): Pair<String, String> {
        val jour = Taches.du(x.docs, x.aujourdhui)
        val reste = jour.filter { !Taches.faite(it, x.aujourdhui) }
        return when {
            jour.isEmpty() -> "Aucune aujourd’hui" to "Voir la semaine"
            reste.isEmpty() -> "Tout est fait" to if (jour.size == 1) "1 tâche aujourd’hui" else "${jour.size} tâches aujourd’hui"
            else -> "${reste.size} à faire" to reste.joinToString { it.texte("nom") }
        }
    }

    override fun attente(x: Contexte) = Taches.du(x.docs, x.aujourdhui)
        .filter { x.moi?.let(x::profil)?.let { p -> Presences.present(x.docs, p, x.aujourdhui) } != false }
        .filter { !Taches.faite(it, x.aujourdhui) && it.texte("qui").let { qui -> qui.isEmpty() || qui == x.moi } }
        .map { it.texte("nom") }

    @Composable
    override fun Ecran(x: Contexte) {
        var ajout by rememberSaveable { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Titre("Aujourd’hui")
            Espace(12, 6)
            val jour = Taches.du(x.docs, x.aujourdhui)
            if (jour.isEmpty()) Vide("Aucune tâche prévue aujourd’hui.")
            jour.forEach { t ->
                val faite = Taches.faite(t, x.aujourdhui)
                Trait()
                Coche(faite, { x.noeud.ecrire(Taches.TYPE, t.id, "fait" to if (it) x.aujourdhui else null) }, Modifier.fillMaxWidth()) {
                    Corps(t.texte("nom"), graisse = 700, couleur = if (faite) c.discret else c.encre)
                    Note(qui(x, t.texte("qui")))
                }
            }
            Espace(40, 24)
            Titre("Toute la semaine")
            Espace(12, 6)
            val toutes = x.docs.deType(Taches.TYPE).sortedWith(compareBy({ it.nombre("jour") }, { it.texte("nom").lowercase() }))
            if (toutes.isEmpty()) Vide("Ajoutez une première tâche : elle reviendra chaque semaine.")
            toutes.forEach { t ->
                Trait()
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(16, 8)), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Corps(t.texte("nom"))
                        Note("${nomJour(t.nombre("jour").toInt().coerceIn(1, 7))}, ${qui(x, t.texte("qui")).replaceFirstChar { if (t.texte("qui").isEmpty()) it.lowercase() else it.toString() }}")
                    }
                    BoutonRond(R.drawable.ic_moins, "Retirer ${t.texte("nom")}") { x.noeud.supprimer(Taches.TYPE, t.id) }
                }
                Espace(12, 6)
            }
            Espace(20, 12)
            if (ajout) Ajout(x) { ajout = false }
            else Bouton("Ajouter une tâche", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_plus) { ajout = true }
            Espace(30, 16)
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Ajout(x: Contexte, fermer: () -> Unit) {
        var nom by rememberSaveable { mutableStateOf("") }
        var jour by rememberSaveable { mutableIntStateOf(x.aujourdhui.dayOfWeek.value) }
        var qui by rememberSaveable { mutableStateOf("") }
        val espace = Arrangement.spacedBy(d(12, 8))
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12))) {
            Champ(nom, { nom = it }, "Nom de la tâche", Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                (1..7).forEach { Bouton(nomJour(it), fort = it == jour) { jour = it } }
            }
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                Bouton("Tout le monde", fort = qui.isEmpty()) { qui = "" }
                x.profils.forEach { p -> Bouton(p.texte("nom"), fort = qui == p.id) { qui = p.id } }
            }
            Row(horizontalArrangement = espace) {
                Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                Bouton("Ajouter", Modifier.weight(1f), fort = true, actif = nom.isNotBlank()) {
                    x.noeud.ecrire(Taches.TYPE, champs = arrayOf("nom" to nom.trim(), "jour" to jour, "qui" to qui))
                    fermer()
                }
            }
        }
    }
}
