package maison.app.modules

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import maison.app.defile
import maison.app.Bouton
import maison.app.Calendrier
import maison.app.Champ
import maison.app.ChoixAdmin
import maison.app.Coche
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Horloge
import maison.app.LocalInterieure
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Titre
import maison.app.Trait
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.jeux.chessy.Effets
import maison.jeux.chessy.StatChessy
import maison.regles.Arrivees
import maison.regles.Taches
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role
import maison.socle.deType
import maison.socle.supprimer

fun nomJour(jour: Int): String =
    DayOfWeek.of(jour).getDisplayName(TextStyle.FULL, Locale.FRENCH).replaceFirstChar { it.uppercase() }

/** Minutes écoulées depuis minuit. */
val Contexte.minutes get() = Instant.ofEpochMilli(maintenant).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }

object TachesApp : ModuleApp {
    override val module = Module("taches", "Tâches", Onglet.TACHES, setOf(Taches.TYPE))
    override val icone = R.drawable.ic_taches
    private const val NOUVELLE = "nouvelle"
    /** Au-delà, l'accueil n'annonce plus que leur nombre. */
    private const val BANDEAUX = 3
    private val DUREES = mapOf(1 to "24 heures", 3 to "3 jours", 7 to "1 semaine", 14 to "2 semaines")
    private val COURT = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)

    private fun qui(x: Contexte, id: String) = if (id.isEmpty()) "Pour tout le monde" else x.nom(id)

    private fun retard(x: Contexte, date: LocalDate) = if (date < x.aujourdhui) ", à faire depuis ${le(date, x.aujourdhui)}" else ""

    /** Tâches annoncées en haut de l'accueil : celles de la personne sur un téléphone, toutes sur l'écran central. */
    fun annoncees(x: Contexte) = Taches.aFaire(x.docs, x.aujourdhui, x.minutes, x.moi)
    /** Le reste se résume dans la tuile. */
    private fun autres(x: Contexte) = annoncees(x).map { it.tache.id }.toSet().let { a -> Taches.aFaire(x.docs, x.aujourdhui, x.minutes, null).map { it.tache }.filter { it.id !in a } }

    override fun accueil(x: Contexte) = autres(x).isNotEmpty()
    override fun nouveautes(x: Contexte) = autres(x).map { it.id }.toSet().let { a -> Taches.aFaire(x.docs, x.aujourdhui, x.minutes, null).filter { it.tache.id in a }.map { "${it.tache.id} ${it.date}" }.toSet() }

    override fun resume(x: Contexte): Pair<String, String> {
        val reste = autres(x)
        return if (reste.isEmpty()) "Rien d’autre à faire" to "Voir les tâches"
        else "${reste.size} pour les autres" to reste.joinToString { "${it.texte("nom")} (${x.nom(it.texte("qui"))})" }
    }

    override fun titre(x: Contexte, interieure: String?) = if (interieure == NOUVELLE) "Nouvelle tâche" else if (interieure != null) "Modifier la tâche" else module.nom

    /** Tâches à faire maintenant, à la même place que les problèmes d'appareil. */
    @Composable
    fun Bandeaux(x: Contexte, ouvrir: (String) -> Unit) {
        val taches = annoncees(x)
        var options by rememberSaveable { mutableStateOf<String?>(null) }
        (if (taches.size > BANDEAUX + 1) taches.take(BANDEAUX) else taches).let { montrees ->
            montrees.forEach { t -> Bandeau(x, t, { ouvrir(module.id) }) { options = t.tache.id }; Espace(20, 12) }
            if (montrees.size < taches.size) { Bouton("Et ${taches.size - montrees.size} autres tâches à faire", Modifier.fillMaxWidth(), icone = icone) { ouvrir(module.id) }; Espace(20, 12) }
        }
        Options(x, options, { options = null }) { ouvrir("${module.id}/$it") }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Bandeau(x: Contexte, fois: Taches.Fois, ouvrir: () -> Unit, options: () -> Unit) = Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(d(30, 16))).background(c.doux)
            .combinedClickable(onClickLabel = "Voir les tâches", onLongClickLabel = "Modifier ou reporter", onLongClick = options, onClick = ouvrir).padding(d(28, 14)),
        Arrangement.spacedBy(d(20, 10)), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) { Corps(fois.tache.texte("nom"), graisse = 700); Note(qui(x, fois.tache.texte("qui")) + retard(x, fois.date)) }
        Bouton("C’est fait", fort = true, icone = R.drawable.ic_coche) { Taches.faire(x.noeud, fois.tache, x.aujourdhui, x.minutes, true) }
    }

    @Composable
    override fun Ecran(x: Contexte) {
        val ici = LocalInterieure.current
        ici.id?.let { id -> return Edition(x, x.docs[Cle(Taches.TYPE, id)]?.takeIf { !it.supprime }, id == NOUVELLE, ici.retour) }
        var options by rememberSaveable { mutableStateOf<String?>(null) }
        var demande by rememberSaveable { mutableStateOf("") }
        Column(Modifier.defile()) {
            val attente = Taches.aValider(x.docs)
            if (attente.isNotEmpty()) {
                Titre("À valider")
                Espace(12, 6)
                attente.forEach { t -> Trait(); AValider(x, t) { oui -> if (x.configure) Taches.valider(x.noeud, t, oui) else demande = "$oui ${t.id}" } }
                Espace(40, 24)
            }
            Titre("Aujourd’hui")
            Espace(12, 6)
            val jour = Taches.duJour(x.docs, x.aujourdhui, x.minutes)
            if (jour.isEmpty()) Vide("Aucune tâche prévue aujourd’hui.")
            jour.forEach { t ->
                val faite = Taches.cochee(x.docs, t, x.aujourdhui, x.minutes)
                val fois = Taches.ouverte(x.docs, t, x.aujourdhui, x.minutes)
                val tard = !faite && fois == null
                Trait()
                Coche(faite, { Taches.faire(x.noeud, t, x.aujourdhui, x.minutes, it) }, Modifier.fillMaxWidth(), appuiLong = { options = t.id }) {
                    Corps(t.texte("nom"), graisse = 700, couleur = if (faite || tard) c.discret else c.encre)
                    Note(qui(x, t.texte("qui")) + if (tard) ", à partir de ${Arrivees.texte(Taches.le(t, x.aujourdhui) ?: 0)}" else fois?.let { retard(x, it.date) }.orEmpty())
                    if (t.texte("aValider").isNotEmpty()) Note("En attente d’un administrateur", couleur = c.info)
                }
            }
            Espace(40, 24)
            Titre("Toutes les tâches")
            Espace(12, 6)
            val toutes = x.docs.deType(Taches.TYPE).filterNot(Taches::terminee).map { it to Taches.prochaine(x.docs, it, x.aujourdhui, x.minutes) }.sortedWith(compareBy({ it.second ?: LocalDate.MAX }, { it.first.texte("nom").lowercase() }))
            if (toutes.isEmpty()) Vide("Ajoutez une première tâche : à faire une seule fois, ou qui revient chaque jour, chaque semaine ou tous les quinze jours.")
            else Note("Un appui long sur une tâche permet de la modifier ou de la reporter.")
            Espace(12, 6)
            toutes.forEach { (t, prochaine) -> Trait(); Ligne(x, t, prochaine) { options = t.id } }
            Espace(20, 12)
            Bouton("Ajouter une tâche", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_plus) { ici.ouvrir(NOUVELLE) }
            Espace(30, 16)
        }
        Options(x, options, { options = null }, ici.ouvrir)
        // Écran central : on se désigne d'abord.
        if (demande.isNotEmpty()) Administrateur(x, { demande = "" }) { x.docs[Cle(Taches.TYPE, demande.substringAfter(' '))]?.let { Taches.valider(x.noeud, it, demande.startsWith("true")) }; demande = "" }
    }

    /** Une personne qui n'est pas administrateur voit seulement que la tâche attend. */
    @Composable
    private fun AValider(x: Contexte, t: Doc, repondre: (Boolean) -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = d(14, 8)), Arrangement.spacedBy(d(12, 8))) {
        Column { Corps(t.texte("nom"), graisse = 700); Note(qui(x, t.texte("qui")) + ", faite ${runCatching { LocalDate.parse(t.texte("faitLe")) }.getOrNull()?.let { le(it, x.aujourdhui) }.orEmpty()}") }
        if (x.configure || x.role == Role.CENTRAL) Row(horizontalArrangement = Arrangement.spacedBy(d(12, 8))) { Bouton("À refaire", Modifier.weight(1f)) { repondre(false) }; Bouton("Valider", Modifier.weight(1f), fort = true, icone = R.drawable.ic_coche) { repondre(true) } }
        else Note("Un administrateur doit vérifier.")
    }

    @Composable
    private fun Administrateur(x: Contexte, fermer: () -> Unit, oui: () -> Unit) = AlertDialog(fermer, confirmButton = { Bouton("Annuler", clic = fermer) }, text = { Column(verticalArrangement = Arrangement.spacedBy(d(16, 12))) { ChoixAdmin(x, oui) } })

    /** « +10 % PV et Critique pendant 24 heures, −10 % si oubliée ». */
    private fun effet(t: Doc): String? {
        if (!Taches.reglee(t)) return null
        val stats = Effets.stats(t); val noms = if (stats.size == StatChessy.entries.size) "sur toutes les stats" else "en " + stats.joinToString { it.nom }
        return listOfNotNull(if (stats.isEmpty()) null else "+10 % $noms pendant ${DUREES.getOrElse(Taches.bonusJours(t)) { "${Taches.bonusJours(t)} jours" }}", if (t.oui("malus")) "−10 % si oubliée" else null, if (t.oui("valider")) "à valider par un administrateur" else null).joinToString().let { "Zombies : $it" }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Ligne(x: Contexte, t: Doc, prochaine: LocalDate?, options: () -> Unit) = Column(
        Modifier.fillMaxWidth().combinedClickable(onClickLabel = "Modifier ou reporter", onLongClickLabel = "Modifier ou reporter", onLongClick = options, onClick = options).padding(vertical = d(14, 8)),
    ) {
        Corps(t.texte("nom"))
        val nom = nomJour(t.nombre("jour").toInt().coerceIn(1, 7)).lowercase()
        val report = Taches.report(t, x.aujourdhui)?.takeIf { it != x.aujourdhui && it == prochaine }
        val retard = prochaine != null && prochaine < x.aujourdhui
        val rythme = when (Taches.rythme(t)) {
            Taches.UNIQUE -> "Une seule fois" + if (report == null && !retard && prochaine != null) ", ${le(prochaine, x.aujourdhui)}" else ""
            Taches.JOUR -> "Chaque jour"
            Taches.QUINZAINE -> "Un $nom sur deux" + if (report == null && !retard && prochaine != null) ", prochaine fois ${le(prochaine, x.aujourdhui)}" else ""
            else -> "Chaque $nom"
        }
        val heure = t.nombre("heure").toInt()
        Note(rythme + if (heure > 0) ", à partir de ${Arrivees.texte(heure)}" else "")
        Note(qui(x, t.texte("qui")))
        effet(t)?.let { Note(it) }
        if (retard) Note("À faire depuis ${le(prochaine!!, x.aujourdhui)}", couleur = c.info)
        if (report != null) Note("Reportée à ${le(report, x.aujourdhui)}".replace("à le ", "au "), couleur = c.info)
    }

    private fun le(date: LocalDate, aujourdhui: LocalDate) = when (date) {
        aujourdhui -> "aujourd’hui"
        aujourdhui.plusDays(1) -> "demain"
        aujourdhui.minusDays(1) -> "hier"
        else -> "le ${COURT.format(date)}"
    }

    /** Choix ouverts par un appui long. */
    @Composable
    internal fun Options(x: Contexte, id: String?, fermer: () -> Unit, modifier: (String) -> Unit) {
        val t = id?.let { x.docs[Cle(Taches.TYPE, it)] }?.takeIf { !it.supprime } ?: return
        val prevue = Taches.prochaine(x.docs, t, x.aujourdhui, x.minutes)
        var calendrier by remember(id) { mutableStateOf(false) }; var admin by remember(id) { mutableStateOf(x.configure) }
        // Elle compte dans le jeu : sans cette règle, il suffirait de la reporter pour éviter un malus.
        if (Taches.reglee(t) && !admin) {
            if (x.role == Role.CENTRAL) Administrateur(x, fermer) { admin = true }
            else AlertDialog(fermer, confirmButton = { Bouton("C’est compris", clic = fermer) }, title = { Titre(t.texte("nom")) }, text = { Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) { Corps("Seul un administrateur peut modifier ou reporter cette tâche."); effet(t)?.let { Note(it) } } })
            return
        }
        fun reporter(a: LocalDate, heure: Int? = null) { if (prevue != null) Taches.reporter(x.noeud, t, prevue, a, heure); fermer() }
        if (calendrier && prevue != null) return Calendrier(maxOf(prevue, x.aujourdhui).plusDays(1), { calendrier = false }) { reporter(maxOf(it, x.aujourdhui)) }
        AlertDialog(
            fermer, confirmButton = {}, dismissButton = { Bouton("Annuler", clic = fermer) },
            title = { Titre(t.texte("nom")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(16, 10))) {
                    if (prevue != null) {
                        Note((if (prevue < x.aujourdhui) "À faire depuis" else "Prévue") + " ${le(prevue, x.aujourdhui)}." + if (Taches.rythme(t) == Taches.UNIQUE) "" else " Un report ne change que cette fois-là.")
                        if (prevue <= x.aujourdhui) Taches.dansUneHeure(t, prevue, x.aujourdhui, x.minutes)?.let { h -> Bouton("Reporter à ${Arrivees.texte(h)}", Modifier.fillMaxWidth()) { reporter(x.aujourdhui, h) } }
                        val lendemain = maxOf(prevue, x.aujourdhui).plusDays(1)
                        Bouton("Reporter à ${le(lendemain, x.aujourdhui)}".replace("à le ", "au "), Modifier.fillMaxWidth()) { reporter(lendemain) }
                        Bouton("Choisir un autre jour", Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { calendrier = true }
                    }
                    Bouton("Modifier", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_crayon) { fermer(); modifier(t.id) }
                }
            },
        )
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Edition(x: Contexte, t: Doc?, nouvelle: Boolean, fermer: () -> Unit) {
        // Retirée entre-temps depuis un autre appareil.
        if (t == null && !nouvelle) return Vide("Cette tâche n’existe plus.")
        var nom by rememberSaveable { mutableStateOf(t?.texte("nom").orEmpty()) }
        var rythme by rememberSaveable { mutableStateOf(t?.let(Taches::rythme) ?: Taches.SEMAINE) }
        var jour by rememberSaveable { mutableIntStateOf(t?.nombre("jour")?.toInt()?.takeIf { it in 1..7 } ?: x.aujourdhui.dayOfWeek.value) }
        // Tous les quinze jours : la première des deux dates possibles, ou celle d'après.
        val premiere = x.aujourdhui.plusDays(Math.floorMod(jour - x.aujourdhui.dayOfWeek.value, 7).toLong())
        var seconde by rememberSaveable { mutableStateOf(t?.texte("depart")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { Math.floorMod(premiere.toEpochDay() - it.toEpochDay(), 14) != 0 } == true) }
        var date by rememberSaveable { mutableStateOf(t?.takeIf { Taches.rythme(it) == Taches.UNIQUE }?.let(Taches::jourUnique) ?: x.aujourdhui) }
        var calendrier by rememberSaveable { mutableStateOf(false) }
        var heure by rememberSaveable { mutableIntStateOf(t?.nombre("heure")?.toInt() ?: 0) }
        var qui by rememberSaveable { mutableStateOf(t?.texte("qui").orEmpty()) }
        var horloge by rememberSaveable { mutableStateOf(false) }
        var retirer by rememberSaveable { mutableStateOf(false) }
        var stats by rememberSaveable { mutableStateOf(t?.let(Taches::stats).orEmpty()) }
        var jours by rememberSaveable { mutableIntStateOf(t?.let(Taches::bonusJours) ?: 1) }
        var malus by rememberSaveable { mutableStateOf(t?.oui("malus") == true) }
        var valider by rememberSaveable { mutableStateOf(t?.oui("valider") == true) }
        var admin by rememberSaveable { mutableStateOf(x.configure || x.role == Role.CENTRAL && t != null && Taches.reglee(t)) }; var demande by rememberSaveable { mutableStateOf(false) }
        val espace = Arrangement.spacedBy(d(12, 8))
        Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
            Champ(nom, { nom = it }, "Nom de la tâche", Modifier.fillMaxWidth())
            Titre("Quand la faire ?")
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                listOf(Taches.UNIQUE to "Une seule fois", Taches.JOUR to "Chaque jour", Taches.SEMAINE to "Chaque semaine", Taches.QUINZAINE to "Tous les 15 jours").forEach { (r, texte) -> Bouton(texte, fort = r == rythme) { rythme = r } }
            }
            if (rythme == Taches.UNIQUE) Bouton(COURT.format(date).replaceFirstChar { it.uppercase() }, Modifier.fillMaxWidth(), icone = R.drawable.ic_agenda) { calendrier = true }
            else if (rythme != Taches.JOUR) FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                (1..7).forEach { Bouton(nomJour(it), fort = it == jour) { jour = it } }
            }
            if (rythme == Taches.QUINZAINE) {
                Corps("Première fois")
                FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                    listOf(false, true).forEach { b -> Bouton(COURT.format(if (b) premiere.plusWeeks(1) else premiere).replaceFirstChar { it.uppercase() }, fort = seconde == b) { seconde = b } }
                }
            }
            Coche(heure > 0, { heure = if (it) 17 * 60 else 0 }, Modifier.fillMaxWidth()) { Corps("Ne l’afficher qu’à partir d’une heure"); Note("Avant, elle reste cachée de l’accueil et ne prévient personne.") }
            if (heure > 0) Bouton("À partir de ${Arrivees.texte(heure)}", Modifier.fillMaxWidth(), icone = R.drawable.ic_heure) { horloge = true }
            Titre("Pour qui ?")
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                Bouton("Tout le monde", fort = qui.isEmpty()) { qui = "" }
                x.profils.forEach { p -> Bouton(p.texte("nom"), fort = qui == p.id) { qui = p.id } }
            }
            if (admin) {
                Titre("Dans Chessy Zombies")
                Note("Une fois faite, la tâche renforce de 10 % le héros de la personne. Pour tout le monde, elle renforce tous les héros.")
                FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                    Bouton("Aucun bonus", fort = stats.isEmpty()) { stats = emptyList() }
                    Bouton("Toutes les stats", fort = Taches.TOUTES in stats) { stats = listOf(Taches.TOUTES) }
                    StatChessy.entries.forEach { s -> Bouton(s.nom, fort = s.name in stats) { stats = if (s.name in stats) stats - s.name else stats - Taches.TOUTES + s.name } }
                }
                if (stats.isNotEmpty()) { Corps("Pendant combien de temps ?"); FlowRow(horizontalArrangement = espace, verticalArrangement = espace) { DUREES.forEach { (j, texte) -> Bouton(texte, fort = jours == j) { jours = j } } } }
                Coche(malus, { malus = it }, Modifier.fillMaxWidth()) { Corps("Malus si elle est oubliée"); Note("−10 % le lendemain, jusqu’à ce qu’elle soit faite. Une personne absente n’est pas concernée.") }
                Coche(valider, { valider = it }, Modifier.fillMaxWidth()) { Corps("À valider par un administrateur"); Note("Le bonus ne commence qu’une fois la tâche vérifiée.") }
            } else if (x.role == Role.CENTRAL) Bouton("Bonus dans Chessy Zombies", Modifier.fillMaxWidth(), icone = R.drawable.ic_chessy) { demande = true }
            Row(horizontalArrangement = espace) {
                Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                Bouton(if (t == null) "Ajouter" else "Garder", Modifier.weight(1f), fort = true, actif = nom.isNotBlank()) {
                    Taches.garder(x.noeud, t, nom, rythme, jour, if (rythme == Taches.UNIQUE) date else if (seconde) premiere.plusWeeks(1) else premiere, heure, qui, x.aujourdhui)
                        .let { id -> if (admin && (stats.isNotEmpty() || malus || valider || t != null && Taches.reglee(t))) Taches.regler(x.noeud, id, stats, jours, malus, valider) }
                    fermer()
                }
            }
            if (t != null) Bouton("Retirer cette tâche", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { retirer = true }
            Espace(20, 12)
        }
        if (demande) Administrateur(x, { demande = false }) { admin = true; demande = false }
        if (horloge) Horloge(heure, { horloge = false }) { heure = it; horloge = false }
        if (calendrier) Calendrier(maxOf(date, x.aujourdhui), { calendrier = false }) { date = maxOf(it, x.aujourdhui); calendrier = false }
        if (retirer && t != null) Confirmer("Retirer cette tâche ?", "Elle disparaîtra de tous les appareils.", "Retirer", { retirer = false }) { x.noeud.supprimer(Taches.TYPE, t.id); fermer() }
    }
}
