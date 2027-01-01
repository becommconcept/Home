package maison.app.modules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.input.ImeAction
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import maison.app.Bouton
import maison.app.Calendrier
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
import maison.app.Trait
import maison.app.Vide
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.defile
import maison.app.t
import maison.regles.Activites
import maison.regles.Arrivees
import maison.regles.Presences
import maison.regles.Retours
import maison.regles.Rythme
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.supprimer

object ActivitesApp : ModuleApp {
    override val module = Module("activites", "Activités", Onglet.LOISIRS, setOf(Activites.TYPE, Retours.TYPE))
    override val icone = R.drawable.ic_activite

    private fun duJour(x: Contexte) = Activites.du(x.docs, x.aujourdhui).filter { s ->
        !s.annulee && (s.qui.isEmpty() || s.qui.any { q -> x.profil(q)?.let { Presences.present(x.docs, it, x.aujourdhui) } != false })
    }

    private fun horaire(s: Activites.Seance) = "${Arrivees.texte(s.debut)} – ${Arrivees.texte(s.fin)}"
    private fun noms(x: Contexte, qui: List<String>) = if (qui.isEmpty()) FAMILLE else qui.joinToString(transform = x::nom)

    override fun accueil(x: Contexte) = duJour(x).isNotEmpty()
    override fun nouveautes(x: Contexte) = duJour(x).map { "${x.aujourdhui} ${it.activite.id} ${it.debut}" }.toSet()

    override fun resume(x: Contexte): Pair<String, String> {
        val jour = duJour(x)
        if (jour.isEmpty()) return "Aucune aujourd’hui" to (Activites.toutes(x.docs).mapNotNull { a -> Activites.prochaines(a, x.aujourdhui).find { !it.annulee } }.minByOrNull { it.date }?.let { "${nomDate(it.date, x.aujourdhui)} : ${it.nom}" } ?: "Ajouter une activité")
        return jour.joinToString { "${noms(x, it.qui)}\u00A0: ${it.nom}" } to jour.joinToString { listOf(horaire(it), it.lieu).filter { t -> t.isNotBlank() }.joinToString(", ") }
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var page by rememberSaveable { mutableStateOf<String?>(null) }
        var dates by rememberSaveable { mutableStateOf<String?>(null) }
        var origine by rememberSaveable { mutableStateOf<String?>(null) }
        var choisies by rememberSaveable { mutableStateOf(emptyList<String>()) }
        val toutes = Activites.toutes(x.docs)
        page?.let { id -> return Edition(x, toutes.find { it.id == id }) { page = null } }
        dates?.let { id ->
            origine?.let { o -> return Seance(x, id, LocalDate.parse(o)) { origine = null } }
            val a = toutes.find { it.id == id } ?: return@let
            return Dates(x, a, { origine = "$it" }) { dates = null }
        }
        Column(Modifier.defile(), Arrangement.spacedBy(d(18, 10))) {
            if (toutes.isNotEmpty()) ChoixPersonnes(x, choisies, "Tout le monde") { choisies = it }
            Bouton("Ajouter une activité", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_plus) { page = "" }
            if (toutes.isEmpty()) Vide("Sport, musique, sortie en famille : notez l’activité, ses heures et son lieu. Elle revient chaque semaine, tous les 15 jours ou une fois par mois.")
            val prochaines = remember(x.docs, x.aujourdhui) { toutes.map { it to Activites.prochaines(it, x.aujourdhui).firstOrNull() } }
                .filter { (a, s) -> choisies.isEmpty() || (s?.qui ?: Activites.qui(a)).let { q -> q.isEmpty() || q.any(choisies::contains) } }
            prochaines.groupBy { it.second?.date }.toSortedMap(nullsLast()).forEach { (date, jour) ->
                Espace(10, 4)
                Titre(date?.let { nomDate(it, x.aujourdhui) } ?: "Terminées")
                jour.sortedBy { it.second?.debut }.forEach { (a, s) -> Fiche(x, a, s, { dates = a.id }) { page = a.id } }
            }
            Espace(20, 12)
        }
    }

    /** Une activité et sa prochaine date. */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Fiche(x: Contexte, a: Doc, s: Activites.Seance?, dates: () -> Unit, modifier: () -> Unit) = Carte(Modifier.fillMaxWidth()) {
        val qui = s?.qui ?: Activites.qui(a)
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Modifier", role = androidx.compose.ui.semantics.Role.Button, onClick = modifier), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
            if (qui.isEmpty()) Box(Modifier.size(d(84, 46)), Alignment.Center) { Icone(R.drawable.ic_maison, d(52, 28), couleur = c.discret) } else Visage(x, qui.first(), d(84, 46))
            Column(Modifier.weight(1f)) {
                Corps(a.texte("nom"), graisse = 700, couleur = if (s?.annulee != false) c.discret else c.encre)
                Note(listOfNotNull(noms(x, qui), s?.let(::horaire)).joinToString())
                (s?.lieu ?: a.texte("lieu")).takeIf { it.isNotBlank() }?.let { Note(it) }
                Note(Activites.decrire(a))
                if (s != null) etat(s)?.let { Note("$it ${quand(s.date, x.aujourdhui)}", couleur = c.info) }
            }
            Icone(R.drawable.ic_crayon, d(36, 20), couleur = c.discret)
        }
        if (s == null) return@Carte
        Espace(14, 8)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(d(12, 8)), verticalArrangement = Arrangement.spacedBy(d(12, 8))) {
            Bouton(if (s.annulee) "Rétablir ${quand(s.date, x.aujourdhui)}" else "Annuler ${quand(s.date, x.aujourdhui)}", petit = true) { Activites.annuler(x.noeud, s, !s.annulee, x.aujourdhui) }
            Bouton("Changer une date", petit = true, icone = R.drawable.ic_agenda, clic = dates)
        }
    }

    private fun etat(s: Activites.Seance) = if (s.annulee) "Annulée" else if (s.modifiee) "Modifiée" else null

    /** Les prochaines dates d'une activité, à changer une par une. */
    @Composable
    private fun Dates(x: Contexte, a: Doc, choisir: (LocalDate) -> Unit, fermer: () -> Unit) {
        BackHandler(onBack = fermer)
        val liste = remember(a, x.aujourdhui) { Activites.prochaines(a, x.aujourdhui).let { l -> l.filterIndexed { i, s -> i < DATES || s.modifiee } } }
        Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
            Titre(a.texte("nom"))
            Note("${Activites.decrire(a)}. Touchez une date pour la changer ou l’annuler, sans toucher aux autres.")
            if (liste.isEmpty()) Vide("Aucune date à venir.")
            else Carte(Modifier.fillMaxWidth()) {
                liste.forEachIndexed { i, s ->
                    if (i > 0) Trait()
                    Row(
                        Modifier.fillMaxWidth().clickable(onClickLabel = "Changer cette date", role = androidx.compose.ui.semantics.Role.Button) { choisir(s.origine) }.padding(vertical = d(16, 9)),
                        Arrangement.spacedBy(d(18, 10)), Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Corps(nomDate(s.date, x.aujourdhui), graisse = 700, couleur = if (s.annulee) c.discret else c.encre)
                            Note(listOf(horaire(s), s.lieu).filter { it.isNotBlank() }.joinToString())
                            etat(s)?.let { Note(it, couleur = c.info) }
                        }
                        Icone(R.drawable.ic_crayon, d(36, 20), couleur = c.discret)
                    }
                }
            }
            Bouton("Retour", Modifier.fillMaxWidth(), clic = fermer)
            Espace(20, 12)
        }
    }

    /** Change une seule date, aussi depuis l'agenda. */
    @Composable
    fun Seance(x: Contexte, id: String, origine: LocalDate, fermer: () -> Unit) {
        // Retirée entre-temps par quelqu'un d'autre.
        val s = Activites.trouver(x.docs, id, origine) ?: return LaunchedEffect(Unit) { fermer() }
        var toutes by rememberSaveable { mutableStateOf(false) }
        if (toutes || !s.modifiee && Rythme.de(s.activite) == Rythme.UNE_FOIS) return Edition(x, s.activite, fermer)
        BackHandler(onBack = fermer)
        var jour by rememberSaveable { mutableStateOf("${s.date}") }
        var debut by rememberSaveable { mutableIntStateOf(s.debut) }
        var fin by rememberSaveable { mutableIntStateOf(s.fin) }
        var lieu by rememberSaveable { mutableStateOf(s.lieu) }
        var qui by rememberSaveable { mutableStateOf(s.qui) }
        var choix by rememberSaveable { mutableIntStateOf(0) }
        val date = LocalDate.parse(jour)
        val espace = Arrangement.spacedBy(d(12, 8))
        Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
            Titre("${s.nom}, cette date seulement")
            Note("Les autres dates ne changent pas.")
            Bouton(nomDate(date, x.aujourdhui), Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { choix = 3 }
            Heures(debut, fin) { choix = it }
            Champ(lieu, { lieu = it }, "Lieu", Modifier.fillMaxWidth())
            Titre("Pour qui ?")
            ChoixPersonnes(x, qui, FAMILLE) { qui = it }
            Row(horizontalArrangement = espace) {
                Bouton("Retour", Modifier.weight(1f), clic = fermer)
                Bouton("Garder", Modifier.weight(1f), fort = true, actif = fin > debut) {
                    if (date != s.date || debut != s.debut || fin != s.fin || lieu.trim() != s.lieu || qui != s.qui) Activites.modifier(x.noeud, s, date, debut, fin, lieu, qui, x.aujourdhui)
                    fermer()
                }
            }
            Bouton(if (s.annulee) "Rétablir cette date" else "Annuler cette date", Modifier.fillMaxWidth()) { Activites.annuler(x.noeud, s, !s.annulee, x.aujourdhui); fermer() }
            if (s.modifiee && Activites.prevue(s.activite, s.origine)) Bouton("Remettre comme d’habitude", Modifier.fillMaxWidth()) { Activites.retablir(x.noeud, s, x.aujourdhui); fermer() }
            Bouton("Modifier toute l’activité", Modifier.fillMaxWidth(), icone = R.drawable.ic_crayon) { toutes = true }
            Espace(20, 12)
        }
        if (choix == 3) Calendrier(date, { choix = 0 }) { jour = "$it"; choix = 0 }
        else ChoixHeure(choix, debut, fin, { choix = 0 }) { a, b -> debut = a; fin = b }
    }

    @Composable
    private fun Heures(debut: Int, fin: Int, choisir: (Int) -> Unit) {
        Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) {
            Bouton("De ${Arrivees.texte(debut)}", Modifier.weight(1f)) { choisir(1) }
            Bouton("À ${Arrivees.texte(fin)}", Modifier.weight(1f)) { choisir(2) }
        }
        if (fin <= debut) Note("L’heure de fin doit être après l’heure de début.")
    }

    /** `choix` : 1 pour le début, qui emmène la fin avec lui, 2 pour la fin. */
    @Composable
    private fun ChoixHeure(choix: Int, debut: Int, fin: Int, fermer: () -> Unit, change: (Int, Int) -> Unit) {
        if (choix == 1 || choix == 2) Horloge(if (choix == 1) debut else fin, fermer) {
            if (choix == 1) change(it, (it + (fin - debut).coerceAtLeast(15)).coerceAtMost(23 * 60 + 59)) else change(debut, it)
            fermer()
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
        var qui by rememberSaveable { mutableStateOf(a?.let(Activites::qui) ?: listOfNotNull(x.moi)) }
        var rythme by rememberSaveable { mutableStateOf(a?.let(Rythme::de) ?: Rythme.SEMAINE) }
        var jour by rememberSaveable { mutableIntStateOf(a?.nombre("jour")?.toInt() ?: x.aujourdhui.dayOfWeek.value) }
        var premiere by rememberSaveable { mutableStateOf(a?.let(Activites::depuis)?.toString()) }
        var debut by rememberSaveable { mutableIntStateOf(a?.nombre("debut")?.toInt() ?: (17 * 60)) }
        var fin by rememberSaveable { mutableIntStateOf(a?.nombre("fin")?.toInt() ?: (18 * 60)) }
        var choix by rememberSaveable { mutableIntStateOf(0) }
        var retirer by rememberSaveable { mutableStateOf(false) }
        var arreter by rememberSaveable { mutableStateOf(false) }
        val espace = Arrangement.spacedBy(d(12, 8))
        // Sans date choisie, la première est le prochain jour habituel.
        val depuis = premiere?.let(LocalDate::parse) ?: x.aujourdhui.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(jour)))
        val modifiees = remember(a, x.aujourdhui) { a?.let { Activites.prochaines(it, x.aujourdhui) }.orEmpty().filter { it.modifiee && !it.annulee } }
        fun choisir(r: Rythme) {
            if (r == rythme) return
            if (r == Rythme.SEMAINE) { jour = depuis.dayOfWeek.value; premiere = null }
            // Une activité qui ne revient plus garde sa prochaine date, pas la première.
            else if (r == Rythme.UNE_FOIS && a != null && depuis < x.aujourdhui) premiere = "${Activites.prochaines(a, x.aujourdhui).firstOrNull { !it.modifiee }?.date ?: x.aujourdhui}"
            rythme = r
        }
        Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
            Titre(if (a == null) "Nouvelle activité" else "Modifier l’activité")
            Champ(nom, { nom = it }, "Nom de l’activité", Modifier.fillMaxWidth(), action = ImeAction.Next)
            Champ(lieu, { lieu = it }, "Lieu", Modifier.fillMaxWidth())
            Titre("Pour qui ?")
            ChoixPersonnes(x, qui, FAMILLE) { qui = it }
            Titre("Quand revient-elle ?")
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                listOf(Rythme.SEMAINE to "Chaque semaine", Rythme.QUINZAINE to "Tous les 15 jours", Rythme.MOIS to "Une fois par mois", Rythme.UNE_FOIS to "Une seule fois").forEach { (r, texte) ->
                    val actif = rythme == r || r == Rythme.MOIS && rythme == Rythme.MOIS_DATE
                    Bouton(texte, fort = actif) { if (!actif) choisir(r) }
                }
            }
            when (rythme) {
                Rythme.ARRETE -> Note("La répétition est supprimée. Seules restent les dates modifiées une à une.")
                Rythme.SEMAINE -> {
                    Titre("Quel jour ?")
                    FlowRow(horizontalArrangement = espace, verticalArrangement = espace) { (1..7).forEach { Bouton(nomJour(it), fort = it == jour) { jour = it } } }
                }
                else -> {
                    Titre(if (rythme == Rythme.UNE_FOIS) "Quel jour ?" else "À partir de quelle date ?")
                    Bouton(nomDate(depuis, x.aujourdhui), Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { choix = 3 }
                    if (rythme == Rythme.MOIS || rythme == Rythme.MOIS_DATE) FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                        listOf(Rythme.MOIS, Rythme.MOIS_DATE).forEach { r -> Bouton(Activites.decrire(r, jour, depuis), fort = rythme == r) { rythme = r } }
                    } else if (rythme == Rythme.QUINZAINE) Note("${Activites.decrire(rythme, jour, depuis)}, puis le ${COURT.format(depuis.plusDays(14))}, le ${COURT.format(depuis.plusDays(28))}…")
                }
            }
            Heures(debut, fin) { choix = it }
            if (modifiees.isNotEmpty()) Note("Les dates déjà modifiées une à une ne changent pas : ${modifiees.joinToString { COURT.format(it.date) }}.")
            Row(horizontalArrangement = espace) {
                Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                Bouton("Garder", Modifier.weight(1f), fort = true, actif = nom.isNotBlank() && fin > debut) {
                    Activites.noter(x.noeud, a?.id, nom, lieu, qui, rythme, jour, depuis, debut, fin)
                    fermer()
                }
            }
            if (a != null && modifiees.isNotEmpty() && Rythme.de(a) != Rythme.ARRETE) Bouton("Supprimer la répétition", Modifier.fillMaxWidth()) { arreter = true }
            if (a != null) Bouton("Retirer cette activité", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { retirer = true }
            Espace(20, 12)
        }
        if (choix == 3) Calendrier(depuis, { choix = 0 }) { premiere = "$it"; choix = 0 }
        else ChoixHeure(choix, debut, fin, { choix = 0 }) { de, a2 -> debut = de; fin = a2 }
        if (arreter && a != null) Confirmer("Supprimer la répétition ?", "L’activité ne revient plus. Les dates modifiées une à une restent.", "Supprimer", { arreter = false }) { Activites.arreter(x.noeud, a); fermer() }
        if (retirer && a != null) Confirmer("Retirer cette activité ?", "Toutes ses dates disparaissent, même celles modifiées une à une.", "Retirer", { retirer = false }) { x.noeud.supprimer(Activites.TYPE, a.id); fermer() }
    }

    private const val FAMILLE = "Toute la famille"
    /** Dates proposées à la fois. */
    private const val DATES = 12
    private val COURT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
}
