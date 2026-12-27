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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import maison.app.Bouton
import maison.app.Calendrier
import maison.app.Carte
import maison.app.Champ
import maison.app.Coche
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Horloge
import maison.app.Icone
import maison.app.LocalMaintenant
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.ReglagesAgenda
import maison.app.Titre
import maison.app.Trait
import maison.app.Vide
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.regles.Agendas
import maison.regles.Arrivees
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

private val JOUR_LONG = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)

fun nomDate(date: LocalDate, aujourdhui: LocalDate): String = when (date) {
    aujourdhui -> "Aujourd’hui"
    aujourdhui.plusDays(1) -> "Demain"
    else -> JOUR_LONG.format(date).replaceFirstChar { it.uppercase() }
}

/** Choix d'une ou de plusieurs personnes. Aucune : toute la maison. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoixPersonnes(x: Contexte, choisies: List<String>, tous: String, change: (List<String>) -> Unit) {
    val espace = Arrangement.spacedBy(d(12, 8))
    FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
        Bouton(tous, fort = choisies.isEmpty()) { change(emptyList()) }
        x.profils.forEach { p -> Bouton(p.texte("nom"), fort = p.id in choisies) { change(if (p.id in choisies) choisies - p.id else choisies + p.id) } }
    }
}

object AgendaApp : ModuleApp {
    override val module = Module("agenda", "Agenda", Onglet.FAMILLE, setOf(Agendas.PARTAGE, Agendas.COMMUN))
    override val icone = R.drawable.ic_agenda
    private const val JOURS = 30L
    private val zone get() = ZoneId.systemDefault()

    private fun qui(x: Contexte, e: Agendas.Evenement) = if (e.qui.isEmpty()) "Toute la maison" else e.qui.joinToString(transform = x::nom)

    /** Ce qui reste aujourd'hui, sinon le prochain jour occupé de la semaine. */
    private fun prochains(x: Contexte): Pair<LocalDate, List<Agendas.Evenement>>? {
        val tous = Agendas.tous(x.docs)
        return (0L..7L).firstNotNullOfOrNull { j ->
            val date = x.aujourdhui.plusDays(j)
            Agendas.journee(x.docs, tous, date, zone).filter { j > 0 || it.entier || it.fin > x.maintenant }.takeIf { it.isNotEmpty() }?.let { date to it }
        }
    }

    override fun accueil(x: Contexte) = prochains(x) != null

    override fun resume(x: Contexte): Pair<String, String> {
        val (date, liste) = prochains(x) ?: return "Rien de prévu" to "Ajouter un rendez-vous"
        val e = liste.first()
        val heure = if (e.entier) "" else Agendas.horaire(e, date, zone).substringBefore(" –") + "\u00A0: "
        val suite = if (liste.size == 1) qui(x, e) else "${qui(x, e)}, puis ${liste.size - 1} autre${if (liste.size > 2) "s" else ""}"
        return "$heure${e.titre}" to if (date == x.aujourdhui) suite else "${nomDate(date, x.aujourdhui)}, $suite"
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var page by rememberSaveable { mutableStateOf<String?>(null) }
        var choisies by rememberSaveable { mutableStateOf(emptyList<String>()) }
        val evenements = remember(x.docs) { Agendas.tous(x.docs) }
        if (page == PARTAGE) return ReglagesAgenda(x) { page = null }
        page?.let { id -> return Rendezvous(x, evenements.find { it.id == id }) { page = null } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(18, 10))) {
            ChoixPersonnes(x, choisies, "Tout le monde") { choisies = it }
            Bouton("Ajouter un rendez-vous", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_plus) { page = "" }
            if (x.role == Role.TELEPHONE) Bouton("Partager l’agenda de ce téléphone", Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { page = PARTAGE }
            var vide = true
            (0 until JOURS).forEach { j ->
                val date = x.aujourdhui.plusDays(j)
                val jour = Agendas.journee(x.docs, evenements, date, zone).filter { e -> choisies.isEmpty() || e.qui.isEmpty() || e.qui.any { it in choisies } }
                if (jour.isEmpty()) return@forEach
                vide = false
                Espace(10, 4)
                Titre(nomDate(date, x.aujourdhui))
                Carte(Modifier.fillMaxWidth()) {
                    jour.forEachIndexed { i, e ->
                        if (i > 0) Trait()
                        Ligne(x, e, date) { page = e.id }
                    }
                }
            }
            if (vide) Vide(if (x.role == Role.TELEPHONE) "Rien de prévu pour les $JOURS prochains jours. Partagez l’agenda de ce téléphone pour le retrouver ici." else "Rien de prévu pour les $JOURS prochains jours. Chacun peut partager l’agenda de son téléphone depuis l’application.")
            Espace(20, 12)
        }
    }

    @Composable
    private fun Ligne(x: Contexte, e: Agendas.Evenement, date: LocalDate, ouvrir: () -> Unit) = Row(
        Modifier.fillMaxWidth().then(if (e.id != null) Modifier.clickable(onClickLabel = "Modifier", role = androidx.compose.ui.semantics.Role.Button, onClick = ouvrir) else Modifier).padding(vertical = d(16, 9)),
        Arrangement.spacedBy(d(18, 10)), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Note(Agendas.horaire(e, date, zone), couleur = c.info)
            Corps(e.titre.ifBlank { "Sans titre" }, graisse = 700)
            Note(listOf(qui(x, e), e.lieu).filter { it.isNotBlank() }.joinToString(", "))
        }
        e.qui.take(3).forEach { Visage(x, it, d(64, 34)) }
        if (e.id != null) Icone(R.drawable.ic_crayon, d(36, 20), couleur = c.discret)
    }

    @Composable
    private fun Rendezvous(x: Contexte, e: Agendas.Evenement?, fermer: () -> Unit) {
        BackHandler(onBack = fermer)
        fun quand(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)
        val depart = LocalMaintenant.current.let { it.hour * 60 + 60 }.coerceAtMost(22 * 60)
        var titre by rememberSaveable { mutableStateOf(e?.titre.orEmpty()) }
        var lieu by rememberSaveable { mutableStateOf(e?.lieu.orEmpty()) }
        var qui by rememberSaveable { mutableStateOf(e?.qui ?: listOfNotNull(x.moi)) }
        var entier by rememberSaveable { mutableStateOf(e?.entier == true) }
        var jour by rememberSaveable { mutableStateOf("${e?.let { quand(it.debut).toLocalDate() } ?: x.aujourdhui}") }
        var debut by rememberSaveable { mutableIntStateOf(e?.takeIf { !it.entier }?.let { quand(it.debut).run { hour * 60 + minute } } ?: depart) }
        var fin by rememberSaveable { mutableIntStateOf(e?.takeIf { !it.entier }?.let { quand(it.fin).run { hour * 60 + minute } } ?: (depart + 60)) }
        var choix by rememberSaveable { mutableIntStateOf(0) }
        var retirer by rememberSaveable { mutableStateOf(false) }
        val date = LocalDate.parse(jour)
        val espace = Arrangement.spacedBy(d(12, 8))
        fun ms(d: LocalDate, m: Int) = d.atTime(m / 60, m % 60).atZone(zone).toInstant().toEpochMilli()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(20, 12))) {
            Titre(if (e == null) "Nouveau rendez-vous" else "Modifier le rendez-vous")
            Champ(titre, { titre = it }, "Titre", Modifier.fillMaxWidth(), action = ImeAction.Next)
            Bouton(JOUR_LONG.format(date).replaceFirstChar { it.uppercase() }, Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { choix = 1 }
            Coche(entier, { entier = it }, Modifier.fillMaxWidth()) { Corps("Toute la journée") }
            if (!entier) Row(horizontalArrangement = espace) {
                Bouton("De ${Arrivees.texte(debut)}", Modifier.weight(1f)) { choix = 2 }
                Bouton("À ${Arrivees.texte(fin)}", Modifier.weight(1f)) { choix = 3 }
            }
            if (!entier && fin <= debut) Note("Se termine le lendemain.")
            Champ(lieu, { lieu = it }, "Lieu", Modifier.fillMaxWidth())
            Titre("Pour qui ?")
            ChoixPersonnes(x, qui, "Toute la maison") { qui = it }
            Row(horizontalArrangement = espace) {
                Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                Bouton("Garder", Modifier.weight(1f), fort = true, actif = titre.isNotBlank()) {
                    val a = if (entier) ms(date, 0) else ms(date, debut)
                    val b = if (entier) ms(date.plusDays(1), 0) else ms(if (fin <= debut) date.plusDays(1) else date, fin)
                    Agendas.creer(x.noeud, e?.id, titre, a, b, entier, lieu, qui); fermer()
                }
            }
            e?.id?.let { Bouton("Retirer ce rendez-vous", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { retirer = true } }
            Espace(20, 12)
        }
        when (choix) {
            1 -> Calendrier(date, { choix = 0 }) { jour = "$it"; choix = 0 }
            2 -> Horloge(debut, { choix = 0 }) { val duree = Math.floorMod(fin - debut, 1440); debut = it; fin = (it + duree) % 1440; choix = 0 }
            3 -> Horloge(fin % 1440, { choix = 0 }) { fin = it; choix = 0 }
        }
        if (retirer) Confirmer("Retirer ce rendez-vous ?", "Il disparaît de tous les appareils.", "Retirer", { retirer = false }) { e?.id?.let { Agendas.retirer(x.noeud, it) }; fermer() }
    }

    private const val PARTAGE = "partage"
}
