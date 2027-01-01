package maison.app.modules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import maison.app.defile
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
import maison.app.Maison
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.ReglagesAgenda
import maison.app.Texte
import maison.app.Titre
import maison.app.Trait
import maison.app.Vide
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.t
import maison.regles.Agendas
import maison.regles.Arrivees
import maison.regles.Conges
import maison.regles.Presences
import maison.socle.Cle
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
    override val module = Module("agenda", "Agenda", Onglet.AGENDA, setOf(Agendas.PARTAGE, Agendas.COMMUN))
    override val icone = R.drawable.ic_agenda
    private val zone get() = ZoneId.systemDefault()

    private fun qui(x: Contexte, e: Agendas.Evenement) = if (e.qui.isEmpty()) "Toute la maison" else e.qui.joinToString(transform = x::nom)

    /** `profil` nul : agenda commun. L'écran central est vu de tous, il n'y montre pas les rendez-vous personnels. */
    private fun visibles(x: Contexte, tous: List<Agendas.Evenement>, profil: String?) = if (profil == null && x.role == Role.CENTRAL) Agendas.communs(tous) else tous
    private fun jour(x: Contexte, visibles: List<Agendas.Evenement>, date: LocalDate, profil: String?) = Agendas.journee(x.docs, visibles, date, zone).filter { profil == null || Agendas.concerne(it, profil) }

    /** Ce qui reste aujourd'hui, sinon le prochain jour occupé de la semaine. */
    private fun prochains(x: Contexte): Pair<LocalDate, List<Agendas.Evenement>>? {
        val tous = visibles(x, Agendas.tous(x.docs), x.moi)
        return (0L..7L).firstNotNullOfOrNull { j ->
            val date = x.aujourdhui.plusDays(j)
            jour(x, tous, date, x.moi).filter { j > 0 || it.entier || it.fin > x.maintenant }.takeIf { it.isNotEmpty() }?.let { date to it }
        }
    }

    override fun accueil(x: Contexte) = prochains(x) != null
    override fun nouveautes(x: Contexte) = prochains(x)?.let { (date, l) -> l.map { "$date ${it.id ?: it.titre} ${it.debut}" }.toSet() }.orEmpty()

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
        // Chaque téléphone s'ouvre sur l'agenda de sa personne, l'écran central sur celui de la maison.
        var choisi by rememberSaveable { mutableStateOf(x.moi) }
        val profil = choisi?.takeIf { x.profil(it) != null }
        var enMois by rememberSaveable { mutableStateOf(false) }
        // Sans choix, le jour affiché reste aujourd'hui, même après minuit.
        var depart by rememberSaveable { mutableStateOf<String?>(null) }
        val debut = maxOf(depart?.let(LocalDate::parse) ?: x.aujourdhui, x.aujourdhui.withDayOfMonth(1))
        var touche by remember { mutableIntStateOf(0) }
        if (x.role == Role.CENTRAL && profil != null) LaunchedEffect(profil, touche, page) { if (page == null) { delay(RETOUR); choisi = null } }
        val evenements = remember(x.docs) { Agendas.tous(x.docs) }
        if (page == PARTAGE) return ReglagesAgenda(x) { page = null }
        page?.takeIf { it.startsWith(ACTIVITE) }?.let { p ->
            val (id, origine) = p.removePrefix(ACTIVITE).split(' ')
            return ActivitesApp.Seance(x, id, LocalDate.parse(origine)) { page = null }
        }
        page?.let { id -> return Rendezvous(x, evenements.find { it.id == id }, profil, if (enMois) maxOf(debut, x.aujourdhui) else x.aujourdhui) { page = null } }
        val visibles = visibles(x, evenements, profil)
        val contexte = LocalContext.current
        val agenda = (contexte.applicationContext as? Maison)?.agenda?.takeIf { x.role == Role.TELEPHONE }
        val dernier = x.aujourdhui.plusDays(Agendas.JOURS)
        val jours = remember(x.docs, profil, x.aujourdhui) {
            val premier = x.aujourdhui.withDayOfMonth(1)
            // Un enfant voit ses propres semaines, les autres celles des enfants ensemble.
            val enfants = x.profils.filter { it.id == profil && it.oui("enfant") }.ifEmpty { x.profils }
            Jours(x.aujourdhui, Presences.enfants(x.docs, enfants), Conges.periodes(x.docs), Agendas.occupes(visibles.filter { profil == null || Agendas.concerne(it, profil) }, premier, premier.plusMonths(13), zone))
        }
        val relie = Cle(Agendas.PARTAGE, profil.orEmpty()) in x.docs
        val google: @Composable () -> Unit = { if (x.role == Role.TELEPHONE && profil == x.moi) Bouton(if (relie) "Réglages de mon agenda Google" else "Relier mon agenda Google", Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { page = PARTAGE } }
        val defilement = rememberScrollState()
        LaunchedEffect(enMois) { defilement.scrollTo(0) }
        BackHandler(enMois) { enMois = false }
        Column(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touche++ } } }.verticalScroll(defilement), Arrangement.spacedBy(d(18, 10))) {
            OngletsProfils(x, profil) { choisi = it }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                AnneeOuMois(enMois) { enMois = it; depart = null }
                Bouton("Ajouter", icone = R.drawable.ic_plus) { page = "" }
            }
            LegendeAgenda(jours)
            if (!relie) google()
            if (!enMois) Mosaique(jours) { depart = "$it"; enMois = true }
            else {
                GrandMois(jours, debut, dernier) { depart = "$it" }
                // Le jour choisi, puis les autres jours occupés jusqu'à la fin du mois.
                generateSequence(debut) { it.plusDays(1) }.takeWhile { it.month == debut.month }.forEach { date ->
                    val jour = jour(x, visibles, date, profil)
                    if (jour.isEmpty() && date != debut) return@forEach
                    Espace(10, 4)
                    Titre(nomDate(date, x.aujourdhui))
                    jours[date].texte.takeIf { it.isNotEmpty() }?.let { Note(it.replaceFirstChar { l -> l.uppercase() }) }
                    if (jour.isEmpty()) Vide("Rien de prévu ce jour-là.")
                    else Carte(Modifier.fillMaxWidth()) {
                        jour.forEachIndexed { i, e ->
                            if (i > 0) Trait()
                            Ligne(x, e, date, if (e.id != null) ({ page = e.id }) else if (e.activite != null) ({ page = "$ACTIVITE${e.activite} ${e.origine}" }) else if (agenda != null && x.moi in e.qui) ({ agenda.ouvrir(contexte, e.debut) }) else null)
                        }
                    }
                }
            }
            if (relie) google()
            else if (profil != null && profil != x.moi) Note("${x.nom(profil)} peut relier son agenda Google depuis l’application, sur son téléphone.")
            Espace(20, 12)
        }
    }

    @Composable
    private fun AnneeOuMois(mois: Boolean, change: (Boolean) -> Unit) = Row(Modifier.clip(CircleShape).background(c.carte).padding(d(6, 3))) {
        listOf("Année" to false, "Mois" to true).forEach { (nom, valeur) ->
            val actif = mois == valeur
            Box(
                Modifier.heightIn(min = d(76, 44)).clip(CircleShape).background(if (actif) c.fort else Color.Transparent).selectable(actif, role = Onglets) { if (!actif) change(valeur) }.padding(horizontal = d(36, 20)),
                Alignment.Center,
            ) { Texte(nom, t(30, 16), graisse = 700, couleur = if (actif) c.surFort else c.discret) }
        }
    }

    /** Un onglet par personne. Sur un téléphone, celui de sa personne vient en premier. */
    @Composable
    private fun OngletsProfils(x: Contexte, choisi: String?, choisir: (String?) -> Unit) {
        val commun: Pair<String?, String> = null to if (x.role == Role.CENTRAL) "Maison" else "Tous"
        val personnes = x.profils.sortedByDescending { it.id == x.moi }.map { it.id to it.texte("nom") }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(d(14, 8))) {
            (if (x.moi == null) listOf(commun) + personnes else personnes + commun).forEach { (id, nom) ->
                val actif = id == choisi
                Column(
                    Modifier.widthIn(min = d(150, 76)).clip(RoundedCornerShape(d(34, 18))).background(if (actif) c.fort else c.carte).selectable(actif, role = Onglets) { choisir(id) }.padding(d(18, 10)),
                    Arrangement.spacedBy(d(8, 5)), Alignment.CenterHorizontally,
                ) {
                    if (id == null) Box(Modifier.size(d(76, 42)), Alignment.Center) { Icone(R.drawable.ic_maison, d(48, 26), couleur = if (actif) c.surFort else c.discret) } else Visage(x, id, d(76, 42))
                    Texte(nom, t(28, 14), graisse = 700, couleur = if (actif) c.surFort else c.encre, lignes = 1)
                }
            }
        }
    }

    @Composable
    private fun Ligne(x: Contexte, e: Agendas.Evenement, date: LocalDate, ouvrir: (() -> Unit)?) = Row(
        Modifier.fillMaxWidth().then(if (ouvrir != null) Modifier.clickable(onClickLabel = if (e.id != null || e.activite != null) "Modifier" else "Ouvrir dans l’agenda", role = androidx.compose.ui.semantics.Role.Button, onClick = ouvrir) else Modifier).padding(vertical = d(16, 9)),
        Arrangement.spacedBy(d(18, 10)), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Note(Agendas.horaire(e, date, zone), couleur = c.info)
            Corps(e.titre.ifBlank { "Sans titre" }, graisse = 700)
            Note(listOf(qui(x, e), e.lieu).filter { it.isNotBlank() }.joinToString(", "))
        }
        e.qui.take(3).forEach { Visage(x, it, d(64, 34)) }
        if (e.id != null || e.activite != null) Icone(R.drawable.ic_crayon, d(36, 20), couleur = c.discret)
    }

    @Composable
    private fun Rendezvous(x: Contexte, e: Agendas.Evenement?, profil: String?, propose: LocalDate, fermer: () -> Unit) {
        BackHandler(onBack = fermer)
        fun quand(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)
        val depart = LocalMaintenant.current.let { it.hour * 60 + 60 }.coerceAtMost(22 * 60)
        var titre by rememberSaveable { mutableStateOf(e?.titre.orEmpty()) }
        var lieu by rememberSaveable { mutableStateOf(e?.lieu.orEmpty()) }
        var qui by rememberSaveable { mutableStateOf(e?.qui ?: listOfNotNull(profil)) }
        var entier by rememberSaveable { mutableStateOf(e?.entier == true) }
        var jour by rememberSaveable { mutableStateOf("${e?.let { quand(it.debut).toLocalDate() } ?: propose}") }
        var debut by rememberSaveable { mutableIntStateOf(e?.takeIf { !it.entier }?.let { quand(it.debut).run { hour * 60 + minute } } ?: depart) }
        var fin by rememberSaveable { mutableIntStateOf(e?.takeIf { !it.entier }?.let { quand(it.fin).run { hour * 60 + minute } } ?: (depart + 60)) }
        var choix by rememberSaveable { mutableIntStateOf(0) }
        var retirer by rememberSaveable { mutableStateOf(false) }
        val agenda = (LocalContext.current.applicationContext as? Maison)?.agenda?.takeIf { x.role == Role.TELEPHONE }
        val google = remember { if (e == null) agenda?.ecriture() else null }
        val date = LocalDate.parse(jour)
        val espace = Arrangement.spacedBy(d(12, 8))
        fun ms(d: LocalDate, m: Int) = d.atTime(m / 60, m % 60).atZone(zone).toInstant().toEpochMilli()
        Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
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
            val personnes = x.profils.filter { qui.isEmpty() || it.id in qui }
            val (relies, sans) = personnes.partition { Agendas.relie(x.docs, it.id) || google != null && it.id == x.moi }
            if (relies.isNotEmpty()) Note("Ajouté aussi à l’agenda Google de ${relies.joinToString { it.texte("nom") }}.")
            if (sans.isNotEmpty()) Note("Dans Maison seulement pour ${sans.joinToString { it.texte("nom") }} : agenda Google pas encore relié sur son téléphone.")
            Row(horizontalArrangement = espace) {
                Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                Bouton("Garder", Modifier.weight(1f), fort = true, actif = titre.isNotBlank()) {
                    val a = if (entier) ms(date, 0) else ms(date, debut)
                    val b = if (entier) ms(date.plusDays(1), 0) else ms(if (fin <= debut) date.plusDays(1) else date, fin)
                    // Un rendez-vous pour soi seul va droit dans Google, où il reste modifiable. Les autres passent par Maison, et chaque téléphone les reporte.
                    val direct = google != null && qui == listOf(x.moi) && agenda!!.permisEcrire() && agenda.ajouter(google.id, titre, a, b, entier, lieu)
                    if (!direct) Agendas.creer(x.noeud, e?.id, titre, a, b, entier, lieu, qui)
                    fermer()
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
    private const val ACTIVITE = "activite "
    /** L'écran central ne laisse pas un agenda personnel affiché. */
    private const val RETOUR = 60_000L
    private val Onglets = androidx.compose.ui.semantics.Role.Tab
}
