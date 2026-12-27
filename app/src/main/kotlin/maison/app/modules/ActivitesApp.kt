package maison.app.modules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.input.ImeAction
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import maison.app.Bouton
import maison.app.Carte
import maison.app.Champ
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Horloge
import maison.app.Icone
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Titre
import maison.app.Vide
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.t
import maison.regles.Activites
import maison.regles.Arrivees
import maison.regles.Presences
import maison.regles.Retours
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.ecrire
import maison.socle.supprimer

object ActivitesApp : ModuleApp {
    override val module = Module("activites", "Activités", Onglet.LOISIRS, setOf(Activites.TYPE, Retours.TYPE))
    override val icone = R.drawable.ic_activite

    private fun duJour(x: Contexte) = Activites.du(x.docs, x.aujourdhui).filter { a -> !Activites.annulee(a, x.aujourdhui) && x.profil(a.texte("qui"))?.let { Presences.present(x.docs, it, x.aujourdhui) } != false }

    private fun horaire(a: Doc) = "${Arrivees.texte(a.nombre("debut").toInt())} – ${Arrivees.texte(a.nombre("fin").toInt())}"

    override fun accueil(x: Contexte) = duJour(x).isNotEmpty()

    override fun resume(x: Contexte): Pair<String, String> {
        val jour = duJour(x)
        if (jour.isEmpty()) return "Aucune aujourd’hui" to (Activites.toutes(x.docs).minByOrNull { Activites.prochaine(it, x.aujourdhui) }?.let { "${nomDate(Activites.prochaine(it, x.aujourdhui), x.aujourdhui)} : ${it.texte("nom")}" } ?: "Ajouter une activité")
        return jour.joinToString { "${x.nom(it.texte("qui"))}\u00A0: ${it.texte("nom")}" } to jour.joinToString { listOf(horaire(it), it.texte("lieu")).filter { t -> t.isNotBlank() }.joinToString(", ") }
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var page by rememberSaveable { mutableStateOf<String?>(null) }
        var choisies by rememberSaveable { mutableStateOf(emptyList<String>()) }
        val toutes = Activites.toutes(x.docs)
        page?.let { id -> return Edition(x, toutes.find { it.id == id }) { page = null } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(18, 10))) {
            if (toutes.isNotEmpty()) ChoixPersonnes(x, choisies, "Tout le monde") { choisies = it }
            Bouton("Ajouter une activité", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_plus) { page = "" }
            if (toutes.isEmpty()) Vide("Sport, musique, atelier : notez l’activité, son jour, ses heures et son lieu. Elle revient chaque semaine.")
            (1..7).forEach { j ->
                val jour = toutes.filter { it.nombre("jour").toInt() == j && (choisies.isEmpty() || it.texte("qui") in choisies) }
                if (jour.isEmpty()) return@forEach
                Espace(10, 4)
                Titre(nomJour(j))
                jour.forEach { a ->
                    val date = Activites.prochaine(a, x.aujourdhui)
                    val annulee = Activites.annulee(a, date)
                    Carte(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Modifier", role = androidx.compose.ui.semantics.Role.Button) { page = a.id }, Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
                            Visage(x, a.texte("qui"), d(84, 46))
                            Column(Modifier.weight(1f)) {
                                Corps(a.texte("nom"), graisse = 700, couleur = if (annulee) c.discret else c.encre)
                                Note("${x.nom(a.texte("qui"))}, ${horaire(a)}")
                                if (a.texte("lieu").isNotBlank()) Note(a.texte("lieu"))
                                if (annulee) Note("Annulée ${quand(date, x.aujourdhui)}", couleur = c.info)
                            }
                            Icone(R.drawable.ic_crayon, d(36, 20), couleur = c.discret)
                        }
                        Espace(14, 8)
                        Bouton(if (annulee) "Rétablir ${quand(date, x.aujourdhui)}" else "Annuler ${quand(date, x.aujourdhui)}", Modifier.fillMaxWidth()) { Activites.annuler(x.noeud, a, date, !annulee) }
                    }
                }
            }
            Espace(20, 12)
        }
    }

    private fun quand(date: LocalDate, aujourdhui: LocalDate) = when (date) {
        aujourdhui -> "aujourd’hui"
        aujourdhui.plusDays(1) -> "demain"
        else -> "le ${COURT.format(date)}"
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Edition(x: Contexte, a: Doc?, fermer: () -> Unit) {
        BackHandler(onBack = fermer)
        var nom by rememberSaveable { mutableStateOf(a?.texte("nom").orEmpty()) }
        var lieu by rememberSaveable { mutableStateOf(a?.texte("lieu").orEmpty()) }
        var qui by rememberSaveable { mutableStateOf(a?.texte("qui") ?: x.moi.orEmpty()) }
        var jour by rememberSaveable { mutableIntStateOf(a?.nombre("jour")?.toInt() ?: x.aujourdhui.dayOfWeek.value) }
        var debut by rememberSaveable { mutableIntStateOf(a?.nombre("debut")?.toInt() ?: (17 * 60)) }
        var fin by rememberSaveable { mutableIntStateOf(a?.nombre("fin")?.toInt() ?: (18 * 60)) }
        var horloge by rememberSaveable { mutableIntStateOf(0) }
        var retirer by rememberSaveable { mutableStateOf(false) }
        val espace = Arrangement.spacedBy(d(12, 8))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(20, 12))) {
            Titre(if (a == null) "Nouvelle activité" else "Modifier l’activité")
            Champ(nom, { nom = it }, "Nom de l’activité", Modifier.fillMaxWidth(), action = ImeAction.Next)
            Champ(lieu, { lieu = it }, "Lieu", Modifier.fillMaxWidth())
            Titre("Pour qui ?")
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) { x.profils.forEach { p -> Bouton(p.texte("nom"), fort = qui == p.id) { qui = p.id } } }
            Titre("Quel jour ?")
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) { (1..7).forEach { Bouton(nomJour(it), fort = it == jour) { jour = it } } }
            Row(horizontalArrangement = espace) {
                Bouton("De ${Arrivees.texte(debut)}", Modifier.weight(1f)) { horloge = 1 }
                Bouton("À ${Arrivees.texte(fin)}", Modifier.weight(1f)) { horloge = 2 }
            }
            if (fin <= debut) Note("L’heure de fin doit être après l’heure de début.")
            Row(horizontalArrangement = espace) {
                Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                Bouton("Garder", Modifier.weight(1f), fort = true, actif = nom.isNotBlank() && qui.isNotEmpty() && fin > debut) {
                    val champs = arrayOf("nom" to nom.trim(), "lieu" to lieu.trim(), "qui" to qui, "jour" to jour, "debut" to debut, "fin" to fin)
                    if (a == null) x.noeud.ecrire(Activites.TYPE, champs = champs) else x.noeud.ecrire(Activites.TYPE, a.id, *champs)
                    fermer()
                }
            }
            if (a != null) Bouton("Retirer cette activité", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { retirer = true }
            Espace(20, 12)
        }
        if (horloge > 0) Horloge(if (horloge == 1) debut else fin, { horloge = 0 }) {
            if (horloge == 1) { fin = (it + (fin - debut).coerceAtLeast(15)).coerceAtMost(23 * 60 + 59); debut = it } else fin = it
            horloge = 0
        }
        if (retirer && a != null) Confirmer("Retirer cette activité ?", "Elle disparaît de toutes les semaines.", "Retirer", { retirer = false }) { x.noeud.supprimer(Activites.TYPE, a.id); fermer() }
    }

    private val COURT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
}
