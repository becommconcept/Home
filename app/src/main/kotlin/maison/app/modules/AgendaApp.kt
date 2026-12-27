package maison.app.modules

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import maison.app.Bouton
import maison.app.BoutonRond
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
    private const val JOURS = 30L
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
        var depart by rememberSaveable { mutableStateOf("${x.aujourdhui}") }
        val debut = maxOf(LocalDate.parse(depart), x.aujourdhui)
        var touche by remember { mutableIntStateOf(0) }
        if (x.role == Role.CENTRAL && profil != null) LaunchedEffect(profil, touche, page) { if (page == null) { delay(RETOUR); choisi = null } }
        val evenements = remember(x.docs) { Agendas.tous(x.docs) }
        if (page == PARTAGE) return ReglagesAgenda(x) { page = null }
        page?.let { id -> return Rendezvous(x, evenements.find { it.id == id }, profil) { page = null } }
        val visibles = visibles(x, evenements, profil)
        val contexte = LocalContext.current
        val agenda = (contexte.applicationContext as? Maison)?.agenda?.takeIf { x.role == Role.TELEPHONE }
        val dernier = x.aujourdhui.plusDays(Agendas.JOURS)
        Column(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touche++ } } }.verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(18, 10))) {
            OngletsProfils(x, profil) { choisi = it }
            Semaine(debut, x.aujourdhui, dernier, { jour(x, visibles, it, profil).isNotEmpty() }) { depart = "$it" }
            Bouton("Ajouter un rendez-vous", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_plus) { page = "" }
            if (x.role == Role.TELEPHONE && profil == x.moi) Bouton(if (Cle(Agendas.PARTAGE, profil.orEmpty()) in x.docs) "Réglages de mon agenda Google" else "Relier mon agenda Google", Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { page = PARTAGE }
            var vide = true
            (0 until JOURS).forEach { j ->
                val date = debut.plusDays(j)
                val jour = if (date < dernier) jour(x, visibles, date, profil) else emptyList()
                if (jour.isEmpty()) return@forEach
                vide = false
                Espace(10, 4)
                Titre(nomDate(date, x.aujourdhui))
                Carte(Modifier.fillMaxWidth()) {
                    jour.forEachIndexed { i, e ->
                        if (i > 0) Trait()
                        Ligne(x, e, date, if (e.id != null) ({ page = e.id }) else if (agenda != null && x.moi in e.qui) ({ agenda.ouvrir(contexte, e.debut) }) else null)
                    }
                }
            }
            if (vide) Vide("Rien de prévu dans les $JOURS jours qui suivent. " + when {
                profil == null -> "Ajoutez un rendez-vous pour toute la maison."
                profil == x.moi -> "Reliez votre agenda Google pour le retrouver ici."
                else -> "${x.nom(profil)} peut relier son agenda Google depuis l’application, sur son téléphone."
            })
            Espace(20, 12)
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

    /** Sept jours à partir du lundi. Un point marque les jours où il y a quelque chose. */
    @Composable
    private fun Semaine(debut: LocalDate, aujourdhui: LocalDate, dernier: LocalDate, occupe: (LocalDate) -> Boolean, choisir: (LocalDate) -> Unit) {
        val lundi = debut.minusDays(debut.dayOfWeek.value - 1L)
        Carte(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val avant = lundi > aujourdhui; val apres = lundi.plusDays(7) < dernier
                Box(Modifier.size(d(88, 48))) { if (avant) BoutonRond(R.drawable.ic_retour, "Semaine précédente") { choisir(maxOf(lundi.minusDays(7), aujourdhui)) } }
                Texte(MOIS.format(debut).replaceFirstChar { it.uppercase() }, t(32, 16), Modifier.weight(1f).wrapContentWidth(), graisse = 700)
                Box(Modifier.size(d(88, 48)).rotate(180f)) { if (apres) BoutonRond(R.drawable.ic_retour, "Semaine suivante") { choisir(lundi.plusDays(7)) } }
            }
            Espace(12, 6)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(8, 3))) {
                (0L..6L).forEach { j ->
                    val date = lundi.plusDays(j); val actif = date == debut; val libre = date in aujourdhui..dernier
                    val encre = when { actif -> c.surFort; !libre -> c.discret.copy(alpha = .5f); date == aujourdhui -> c.info; else -> c.encre }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(d(28, 14))).background(if (actif) c.fort else Color.Transparent)
                            .selectable(actif, libre, Onglets) { choisir(date) }.semantics { contentDescription = JOUR_LONG.format(date) }.padding(vertical = d(12, 7)),
                        Arrangement.spacedBy(d(4, 2)), Alignment.CenterHorizontally,
                    ) {
                        Texte(LETTRE.format(date).take(1).uppercase(), t(24, 12), graisse = 600, couleur = if (actif) encre else c.discret)
                        Texte("${date.dayOfMonth}", t(36, 17), graisse = 700, couleur = encre)
                        Box(Modifier.size(d(10, 5)).clip(CircleShape).background(if (libre && occupe(date)) (if (actif) c.surFort else c.info) else Color.Transparent))
                    }
                }
            }
        }
    }

    @Composable
    private fun Ligne(x: Contexte, e: Agendas.Evenement, date: LocalDate, ouvrir: (() -> Unit)?) = Row(
        Modifier.fillMaxWidth().then(if (ouvrir != null) Modifier.clickable(onClickLabel = if (e.id != null) "Modifier" else "Ouvrir dans l’agenda", role = androidx.compose.ui.semantics.Role.Button, onClick = ouvrir) else Modifier).padding(vertical = d(16, 9)),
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
    private fun Rendezvous(x: Contexte, e: Agendas.Evenement?, profil: String?, fermer: () -> Unit) {
        BackHandler(onBack = fermer)
        fun quand(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)
        val depart = LocalMaintenant.current.let { it.hour * 60 + 60 }.coerceAtMost(22 * 60)
        var titre by rememberSaveable { mutableStateOf(e?.titre.orEmpty()) }
        var lieu by rememberSaveable { mutableStateOf(e?.lieu.orEmpty()) }
        var qui by rememberSaveable { mutableStateOf(e?.qui ?: listOfNotNull(profil)) }
        var entier by rememberSaveable { mutableStateOf(e?.entier == true) }
        var jour by rememberSaveable { mutableStateOf("${e?.let { quand(it.debut).toLocalDate() } ?: x.aujourdhui}") }
        var debut by rememberSaveable { mutableIntStateOf(e?.takeIf { !it.entier }?.let { quand(it.debut).run { hour * 60 + minute } } ?: depart) }
        var fin by rememberSaveable { mutableIntStateOf(e?.takeIf { !it.entier }?.let { quand(it.fin).run { hour * 60 + minute } } ?: (depart + 60)) }
        var choix by rememberSaveable { mutableIntStateOf(0) }
        var retirer by rememberSaveable { mutableStateOf(false) }
        val agenda = (LocalContext.current.applicationContext as? Maison)?.agenda?.takeIf { x.role == Role.TELEPHONE }
        val google = remember { if (e == null) agenda?.ecriture() else null }
        var dansGoogle by rememberSaveable { mutableStateOf(true) }
        var echec by remember { mutableStateOf(false) }
        var suite by remember { mutableStateOf({}) }
        val accord = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) suite() else echec = true }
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
            if (google != null && qui == listOf(x.moi)) Coche(dansGoogle, { dansGoogle = it }, Modifier.fillMaxWidth()) { Corps("Dans mon agenda Google"); Note(google.compte) }
            if (echec) Note("L’agenda Google n’a pas accepté ce rendez-vous. Décochez la case pour le garder dans Maison.")
            Row(horizontalArrangement = espace) {
                Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                Bouton("Garder", Modifier.weight(1f), fort = true, actif = titre.isNotBlank()) {
                    val a = if (entier) ms(date, 0) else ms(date, debut)
                    val b = if (entier) ms(date.plusDays(1), 0) else ms(if (fin <= debut) date.plusDays(1) else date, fin)
                    fun garder() { if (google != null && dansGoogle && qui == listOf(x.moi)) { if (agenda!!.ajouter(google.id, titre, a, b, entier, lieu)) fermer() else echec = true } else { Agendas.creer(x.noeud, e?.id, titre, a, b, entier, lieu, qui); fermer() } }
                    if (google != null && dansGoogle && qui == listOf(x.moi) && !agenda!!.permisEcrire()) { suite = ::garder; accord.launch(Manifest.permission.WRITE_CALENDAR) } else garder()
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
    /** L'écran central ne laisse pas un agenda personnel affiché. */
    private const val RETOUR = 60_000L
    private val Onglets = androidx.compose.ui.semantics.Role.Tab
    private val MOIS = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)
    private val LETTRE = DateTimeFormatter.ofPattern("EEE", Locale.FRENCH)
}
