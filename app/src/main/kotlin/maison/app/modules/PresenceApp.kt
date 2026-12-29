package maison.app.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import maison.app.defile
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Calendrier
import maison.app.Carte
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
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.ecrire

@OptIn(ExperimentalLayoutApi::class)
object PresenceApp : ModuleApp {
    override val module = Module("presence", "Présence", Onglet.FAMILLE, setOf(Presences.REGLE, Presences.SEMAINE, Presences.ABSENCE))
    override val icone = R.drawable.ic_presence

    private val court = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
    private fun enfants(x: Contexte) = x.profils.filter { it.oui("enfant") }

    override fun accueil(x: Contexte) = enfants(x).isNotEmpty() && Presences.reglee(x.docs) || Presences.absences(x.docs, x.aujourdhui).any { it.texte("du") <= "${x.aujourdhui}" }
    override fun nouveautes(x: Contexte) = x.profils.filter { !Presences.present(x.docs, it, x.aujourdhui) }.map { "absent ${it.id}" }.toSet() + if (enfants(x).isNotEmpty() && Presences.reglee(x.docs)) setOf(Presences.du(x.docs, x.aujourdhui).let { "${it.la} ${it.fin}" }) else emptySet()

    override fun resume(x: Contexte): Pair<String, String> {
        val absents = x.profils.filter { !Presences.present(x.docs, it, x.aujourdhui) }
        if (enfants(x).isEmpty() || !Presences.reglee(x.docs))
            return if (absents.isEmpty()) "Tout le monde est là" to "Régler les semaines" else "Absents : ${absents.joinToString { it.texte("nom") }}" to "Aujourd’hui"
        val p = Presences.du(x.docs, x.aujourdhui)
        val autres = absents.filter { !it.oui("enfant") }.joinToString { it.texte("nom") }
        return (if (p.la) "Enfants à la maison" else "Enfants absents") to "Jusqu’au ${court.format(p.fin)}${if (autres.isEmpty()) "" else ". Absents : $autres"}"
    }

    @Composable
    override fun Ecran(x: Contexte) {
        // Un enfant consulte le calendrier sans le changer.
        val modifie = x.moi?.let(x::profil)?.oui("enfant") != true
        Column(Modifier.defile(), Arrangement.spacedBy(d(18, 10))) {
            when {
                enfants(x).isEmpty() -> QuiSontLesEnfants(x)
                !Presences.reglee(x.docs) -> if (modifie) Premiere(x) else Vide("Le calendrier n’est pas encore réglé.")
                else -> Semaines(x, modifie)
            }
            Espace(24, 14)
            Absences(x, modifie)
            Espace(20, 12)
        }
    }

    @Composable
    private fun QuiSontLesEnfants(x: Contexte) {
        Titre("Qui sont les enfants ?")
        if (!x.configure) return Vide("Un administrateur doit d’abord les indiquer dans les réglages.")
        Note("Cochez-les pour ouvrir le calendrier des semaines.")
        // La liste disparaîtrait à la première coche : on valide l'ensemble.
        var choisis by rememberSaveable { mutableStateOf(listOf<String>()) }
        Column {
            x.profils.forEach { p ->
                Trait()
                Coche(p.id in choisis, { choisis = if (it) choisis + p.id else choisis - p.id }, Modifier.fillMaxWidth()) { Corps(p.texte("nom")) }
            }
        }
        Bouton("Continuer", Modifier.fillMaxWidth(), fort = true, actif = choisis.isNotEmpty()) { choisis.forEach { x.noeud.ecrire("profil", it, "enfant" to true) } }
    }

    @Composable
    private fun Premiere(x: Contexte) {
        Titre("Les enfants sont-ils à la maison en ce moment ?")
        Note("L’application remplit ensuite une semaine sur deux, avec un échange le vendredi. Tout se change après.")
        Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) {
            Bouton("Oui", Modifier.weight(1f), fort = true) { Presences.creer(x.noeud, x.aujourdhui, true) }
            Bouton("Non", Modifier.weight(1f), fort = true) { Presences.creer(x.noeud, x.aujourdhui, false) }
        }
    }

    @Composable
    private fun Semaines(x: Contexte, modifie: Boolean) {
        var change by rememberSaveable { mutableStateOf<String?>(null) }
        var jour by rememberSaveable { mutableStateOf<String?>(null) }
        val periodes = Presences.suivantes(x.docs, x.aujourdhui, 10)
        Titre("Semaines des enfants à la maison")
        Note(enfants(x).joinToString { it.texte("nom") })
        Column {
            periodes.forEachIndexed { i, p ->
                Trait()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Coche(p.la, { if (modifie) change = "${p.lundi}" }, Modifier.weight(1f)) {
                        Corps("${court.format(p.debut)} au ${court.format(p.fin)}".replaceFirstChar { it.uppercase() }, graisse = 700)
                        Note((if (i == 0) "En ce moment, " else "") + (if (p.la) "à la maison" else "absents") + if (p.exception) ", changé pour cette semaine" else "", couleur = if (p.la) c.info else c.discret)
                    }
                    if (modifie && i > 0) BoutonRond(R.drawable.ic_heure, "Changer le jour d’échange du ${court.format(p.debut)}") { jour = "${p.lundi}" }
                }
            }
        }
        val habituel = nomJour(Presences.jour(x.docs)).lowercase()
        if (modifie) Bouton("Échange le $habituel : changer", Modifier.fillMaxWidth()) { jour = "" } else Note("Échange le $habituel")

        change?.let { l ->
            val p = Presences.periode(x.docs, LocalDate.parse(l))
            fun faire(suite: Boolean) { Presences.changer(x.noeud, p.lundi, !p.la, suite); change = null }
            AlertDialog(
                { change = null }, confirmButton = {}, dismissButton = { Bouton("Annuler") { change = null } },
                title = { Titre(if (p.la) "Enfants absents cette semaine-là ?" else "Enfants à la maison cette semaine-là ?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
                        Bouton("Cette semaine seulement", Modifier.fillMaxWidth(), fort = true) { faire(false) }
                        Bouton("Inverser aussi la suite", Modifier.fillMaxWidth()) { faire(true) }
                    }
                },
            )
        }
        jour?.let { l -> JourEchange(x, l.takeIf { it.isNotEmpty() }?.let(LocalDate::parse)) { jour = null } }
    }

    /** Sans `lundi`, le jour change pour toutes les semaines. */
    @Composable
    private fun JourEchange(x: Contexte, lundi: LocalDate?, fermer: () -> Unit) {
        val actuel = lundi?.let { Presences.periode(x.docs, it).debut.dayOfWeek.value } ?: Presences.jour(x.docs)
        val espace = Arrangement.spacedBy(d(12, 8))
        AlertDialog(
            fermer, confirmButton = {}, dismissButton = { Bouton("Annuler", clic = fermer) },
            title = { Titre(if (lundi == null) "Jour d’échange habituel" else "Jour d’échange de cette semaine") },
            text = {
                FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                    (1..7).forEach { j ->
                        val nom = nomJour(j) + (lundi?.let { " ${it.plusDays(j - 1L).dayOfMonth}" } ?: "")
                        Bouton(nom, fort = j == actuel) { Presences.changerJour(x.noeud, lundi, j); fermer() }
                    }
                }
            },
        )
    }

    @Composable
    private fun Absences(x: Contexte, modifie: Boolean) {
        var ajout by rememberSaveable { mutableStateOf(false) }
        val liste = Presences.absences(x.docs, x.aujourdhui)
        Titre("Autres absences")
        if (liste.isEmpty() && !ajout) Vide("Voyage, vacances, nuit ailleurs : notez-les ici pour prévenir la maison.")
        liste.forEach { a ->
            Trait()
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(16, 8)), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Corps(x.nom(a.texte("qui")), graisse = 700)
                    val du = LocalDate.parse(a.texte("du")); val au = LocalDate.parse(a.texte("au"))
                    Note(if (du == au) "Le ${court.format(du)}" else "Du ${court.format(du)} au ${court.format(au)} inclus")
                }
                if (x.moi == null || x.moi == a.texte("qui") || modifie) BoutonRond(R.drawable.ic_moins, "Retirer cette absence") { Presences.oublierAbsence(x.noeud, a.id) }
            }
        }
        if (ajout) NouvelleAbsence(x, modifie) { ajout = false }
        else Bouton("Noter une absence", Modifier.fillMaxWidth(), icone = R.drawable.ic_plus) { ajout = true }
    }

    @Composable
    private fun NouvelleAbsence(x: Contexte, modifie: Boolean, fermer: () -> Unit) {
        var qui by rememberSaveable { mutableStateOf(x.moi.orEmpty()) }
        var du by rememberSaveable { mutableStateOf("${x.aujourdhui}") }
        var au by rememberSaveable { mutableStateOf("${x.aujourdhui}") }
        var calendrier by rememberSaveable { mutableIntStateOf(0) }
        val espace = Arrangement.spacedBy(d(12, 8))
        Carte(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(d(20, 12))) {
                if (modifie) FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                    x.profils.forEach { p -> Bouton(p.texte("nom"), Modifier, fort = qui == p.id) { qui = p.id } }
                }
                Bouton("Du ${court.format(LocalDate.parse(du))}", Modifier.fillMaxWidth(), icone = R.drawable.ic_presence) { calendrier = 1 }
                Bouton("Au ${court.format(LocalDate.parse(au))} inclus", Modifier.fillMaxWidth(), icone = R.drawable.ic_presence) { calendrier = 2 }
                Row(horizontalArrangement = espace) {
                    Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                    Bouton("Noter", Modifier.weight(1f), fort = true, actif = qui.isNotEmpty()) { Presences.noterAbsence(x.noeud, qui, LocalDate.parse(du), LocalDate.parse(au)); fermer() }
                }
            }
        }
        if (calendrier > 0) Calendrier(LocalDate.parse(if (calendrier == 1) du else au), { calendrier = 0 }) {
            if (calendrier == 1) { du = "$it"; if (au < du) au = du } else { au = "$it"; if (au < du) du = au }
            calendrier = 0
        }
    }
}
