package maison.app.modules

import java.time.Instant
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import maison.app.defile
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Calendrier
import maison.app.Coche
import maison.app.Carte
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Horloge
import maison.app.LocalMaintenant
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Trait
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.app.t
import maison.regles.Arrivees
import maison.regles.Presences
import maison.regles.Retours
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet

object ArriveesApp : ModuleApp {
    override val module = Module("arrivees", "Arrivées", Onglet.FAMILLE, setOf(Arrivees.HORAIRE, Arrivees.JOUR, Arrivees.NEUTRE))
    override val icone = R.drawable.ic_heure

    /** Heures d'arrivée du jour. Une personne reste attendue cinq minutes après son heure. */
    private fun prevues(x: Contexte) = x.profils.filter { Presences.present(x.docs, it, x.aujourdhui) }.mapNotNull { p -> Arrivees.du(x.docs, p.id, x.aujourdhui).heure?.let { p.texte("nom") to it } }.sortedBy { it.second }
    private fun attendues(x: Contexte): List<Pair<String, Int>> { val t = Instant.ofEpochMilli(x.maintenant).atZone(ZoneId.systemDefault()); return prevues(x).filter { it.second >= t.hour * 60 + t.minute - 5 } }
    override fun accueil(x: Contexte) = attendues(x).isNotEmpty()
    override fun nouveautes(x: Contexte) = attendues(x).map { (nom, h) -> "${x.aujourdhui} $nom $h" }.toSet()

    override fun resume(x: Contexte): Pair<String, String> {
        val prevues = attendues(x).ifEmpty { prevues(x) }
        if (prevues.isEmpty()) return "Aucune heure prévue" to "Régler la semaine"
        return prevues.joinToString { (nom, h) -> "$nom\u00A0${Arrivees.texte(h)}" } to "Aujourd’hui"
    }

    @Composable
    override fun Ecran(x: Contexte) {
        // Sur l'écran central, on choisit la personne ; sur un téléphone, chacun ne règle que ses heures.
        var choisi by rememberSaveable { mutableStateOf<String?>(null) }
        val profil = x.profils.find { it.id == (x.moi ?: choisi) }
        Column(Modifier.defile(), Arrangement.spacedBy(d(18, 10))) {
            x.profils.filter { x.moi == null || it.id == x.moi }.forEach { p ->
                Retours.suggestion(x.docs, p.id, x.maintenant, ZoneId.systemDefault())?.let { Suggestion(x, p, it) }
            }
            Titre("Aujourd’hui")
            if (x.profils.isEmpty()) Vide("Ajoutez d’abord les personnes de la maison dans les réglages.")
            x.profils.forEach { p -> Personne(x, p, x.moi == null, p.id == profil?.id) { choisi = if (choisi == p.id) null else p.id } }
            if (profil != null) {
                Espace(16, 8)
                Decalage(x, profil)
                Espace(16, 8)
                Semaine(x, profil)
                Espace(16, 8)
                Neutres(x, profil)
            }
            Espace(20, 12)
        }
    }

    @Composable
    private fun Suggestion(x: Contexte, p: Doc, s: Retours.Suggestion) = Carte(Modifier.fillMaxWidth()) {
        val nom = p.texte("nom")
        fun repondre(oui: Boolean) = Retours.repondre(x.noeud, p.id, nom, s, oui, System.currentTimeMillis(), ZoneId.systemDefault())
        Corps(if (x.moi == p.id) "Rentrer plutôt à ${Arrivees.texte(s.heure)} ?" else "$nom : arrivée à ${Arrivees.texte(s.heure)} ?", graisse = 800)
        Note("« ${s.motif} » finit à ${Arrivees.texte(s.fin)}. Si vous acceptez, la famille est prévenue.")
        Espace(16, 10)
        Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) {
            Bouton("Non merci", Modifier.weight(1f)) { repondre(false) }
            Bouton("Accepter", Modifier.weight(1f), fort = true) { repondre(true) }
        }
    }

    @Composable
    private fun Personne(x: Contexte, p: Doc, choix: Boolean, ouvert: Boolean, clic: () -> Unit) {
        val a = Arrivees.du(x.docs, p.id, x.aujourdhui)
        Carte(Modifier.fillMaxWidth(), if (choix) clic else null) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Corps(p.texte("nom"), graisse = 700)
                    val prevue = a.prevue
                    if (!Presences.present(x.docs, p, x.aujourdhui)) Note("Pas à la maison aujourd’hui")
                    else if (a.motif != null) Note(if (a.heure == null) "${a.motif}, pas d’heure d’arrivée" else a.motif!!)
                    else if (a.decalee && prevue != null) Note("Prévu à ${Arrivees.texte(prevue)}")
                    else if (choix && !ouvert) Note("Toucher pour changer")
                }
                Texte(a.heure?.takeIf { Presences.present(x.docs, p, x.aujourdhui) }?.let(Arrivees::texte) ?: "–", t(52, 26), graisse = 700, couleur = if (a.decalee) c.info else c.encre)
            }
        }
    }

    @Composable
    private fun Decalage(x: Contexte, p: Doc) {
        val a = Arrivees.du(x.docs, p.id, x.aujourdhui)
        val nom = p.texte("nom")
        var horloge by rememberSaveable(p.id) { mutableStateOf(false) }
        fun changer(minutes: Int?) {
            // Choisir soi-même son heure répond aussi à la suggestion en cours.
            Retours.suggestion(x.docs, p.id, x.maintenant, ZoneId.systemDefault())?.let { Retours.repondre(x.noeud, p.id, nom, it, false, x.maintenant, ZoneId.systemDefault()) }
            Arrivees.decaler(x.noeud, p.id, nom, x.aujourdhui, minutes, System.currentTimeMillis())
        }
        Titre(if (x.moi == p.id) "Changer mon arrivée" else "Changer l’arrivée de $nom")
        Note("La famille reçoit un message automatique dans la conversation.")
        val heure = a.heure
        if (a.motif != null && heure == null) Note("${a.motif} : pas d’heure d’arrivée aujourd’hui. En choisir une ne vaut que pour ce jour.")
        if (heure != null) Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) {
            listOf(15 to "+15 min", 30 to "+30 min", 60 to "+1 h").forEach { (n, texte) ->
                Bouton(texte, Modifier.weight(1f)) { changer((heure + n).coerceAtMost(23 * 60 + 59)) }
            }
        }
        Bouton("Choisir une heure", Modifier.fillMaxWidth(), fort = heure == null) { horloge = true }
        if (a.decalee && a.prevue != null) Bouton("Revenir à ${Arrivees.texte(a.prevue!!)}", Modifier.fillMaxWidth()) { changer(null) }
        else if (a.motif != null && heure != null) Bouton("Retirer l’heure d’aujourd’hui", Modifier.fillMaxWidth()) { changer(null) }
        val now = LocalMaintenant.current
        if (horloge) Horloge(heure ?: (now.hour * 60 + now.minute), { horloge = false }) { changer(it); horloge = false }
    }

    @Composable
    private fun Semaine(x: Contexte, p: Doc) {
        var jour by rememberSaveable(p.id) { mutableStateOf<Int?>(null) }
        Titre("Heures de chaque semaine")
        Column {
            (1..7).forEach { j ->
                val h = Arrivees.habituelle(x.docs, p.id, j)
                Trait()
                Row(Modifier.fillMaxWidth().heightIn(min = d(100, 58)), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
                    Corps(nomJour(j), Modifier.weight(1f))
                    if (h != null) Bouton("Retirer") { Arrivees.regler(x.noeud, p.id, j, null) }
                    Bouton(h?.let(Arrivees::texte) ?: "Régler", fort = h != null) { jour = j }
                }
            }
        }
        jour?.let { j ->
            Horloge(Arrivees.habituelle(x.docs, p.id, j) ?: (18 * 60), { jour = null }) { Arrivees.regler(x.noeud, p.id, j, it); jour = null }
        }
    }

    private val COURT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)

    /** Jours où la personne n'est pas attendue à une heure précise. Ses heures de la semaine reviennent toutes seules ensuite. */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Neutres(x: Contexte, p: Doc) {
        var ajout by rememberSaveable(p.id) { mutableStateOf<String?>(null) }
        val espace = Arrangement.spacedBy(d(12, 8))
        Titre("Jours sans heure d’arrivée")
        Note("Ces jours-là, l’heure habituelle n’est pas affichée. Elle revient ensuite toute seule.")
        Coche(Arrivees.feries(x.docs, p.id), { Arrivees.reglerFeries(x.noeud, p.id, it, x.aujourdhui) }, Modifier.fillMaxWidth()) { Corps("Jours fériés") }
        Coche(Arrivees.scolaires(x.docs, p.id), { Arrivees.reglerScolaires(x.noeud, p.id, it, x.aujourdhui) }, Modifier.fillMaxWidth()) { Corps("Congés scolaires"); Note("Zone A, comme dans l’agenda") }
        Corps("Télétravail chaque semaine")
        val teletravail = Arrivees.teletravail(x.docs, p.id)
        FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
            (1..7).forEach { j -> Bouton(nomJour(j), fort = j in teletravail) { Arrivees.reglerTeletravail(x.noeud, p.id, j, j !in teletravail, x.aujourdhui) } }
        }
        val periodes = Arrivees.periodes(x.docs, p.id, x.aujourdhui)
        Column {
            periodes.forEach { n ->
                val du = LocalDate.parse(n.texte("du")); val au = LocalDate.parse(n.texte("au"))
                Trait()
                Row(Modifier.fillMaxWidth().heightIn(min = d(100, 58)), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Corps(Arrivees.nom(n), graisse = 700); Note(if (du == au) "Le ${COURT.format(du)}" else "Du ${COURT.format(du)} au ${COURT.format(au)} inclus") }
                    BoutonRond(R.drawable.ic_moins, "Retirer : ${Arrivees.nom(n)}, ${COURT.format(du)}") { Arrivees.retablir(x.noeud, n.id) }
                }
            }
        }
        ajout?.let { motif -> Periode(x, p, motif) { ajout = null } } ?: Row(horizontalArrangement = espace) {
            Bouton("Télétravail", Modifier.weight(1f), icone = R.drawable.ic_plus) { ajout = Arrivees.TELETRAVAIL }
            Bouton("Congés", Modifier.weight(1f), icone = R.drawable.ic_plus) { ajout = Arrivees.CONGES }
        }
    }

    @Composable
    private fun Periode(x: Contexte, p: Doc, motif: String, fermer: () -> Unit) {
        var du by rememberSaveable { mutableStateOf("${x.aujourdhui}") }
        var au by rememberSaveable { mutableStateOf("${x.aujourdhui}") }
        var calendrier by rememberSaveable { mutableIntStateOf(0) }
        Carte(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(d(20, 12))) {
                Corps(if (motif == Arrivees.TELETRAVAIL) "Jours de télétravail" else "Jours de congés", graisse = 800)
                Bouton("Du ${COURT.format(LocalDate.parse(du))}", Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { calendrier = 1 }
                Bouton("Au ${COURT.format(LocalDate.parse(au))} inclus", Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { calendrier = 2 }
                Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) {
                    Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                    Bouton("Noter", Modifier.weight(1f), fort = true) { Arrivees.neutraliser(x.noeud, p.id, motif, LocalDate.parse(du), LocalDate.parse(au)); fermer() }
                }
            }
        }
        if (calendrier > 0) Calendrier(LocalDate.parse(if (calendrier == 1) du else au), { calendrier = 0 }) {
            if (calendrier == 1) { du = "$it"; if (au < du) au = du } else { au = "$it"; if (au < du) du = au }
            calendrier = 0
        }
    }
}
