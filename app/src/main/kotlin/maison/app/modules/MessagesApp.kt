package maison.app.modules

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Champ
import maison.app.ChoixPhoto
import maison.app.Coche
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Enregistreur
import maison.app.Espace
import maison.app.Icone
import maison.app.Lecteur
import maison.app.LocalMaintenant
import maison.app.ModuleApp
import maison.app.Note
import maison.app.PhotoEntiere
import maison.app.R
import maison.app.Titre
import maison.app.Vide
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.image
import maison.regles.Conversation
import maison.regles.Minuteurs
import maison.regles.Sondages
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.ecrire
import maison.socle.supprimer

fun LocalDateTime.enMs() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
object MessagesApp : ModuleApp {
    override val module = Module("messages", "Messages", Onglet.FAMILLE, setOf(Conversation.TYPE, Sondages.VOTE, Conversation.EFFACEMENT))
    override val icone = R.drawable.ic_message

    private fun liste(x: Contexte) = Conversation.messages(x.docs, x.moi)

    private fun auteur(x: Contexte, m: Doc) = if (m.oui("auto")) "Message automatique" else x.nom(m.texte("auteur"))

    private fun texte(m: Doc) = when {
        Sondages.est(m) -> "Sondage : ${m.texte("texte")}"
        m.a("photo") -> "Photo"
        m.a("son") -> "Message vocal"
        else -> m.texte("texte")
    }

    /** Une ligne de notification. */
    fun ligne(x: Contexte, m: Doc) = if (m.oui("auto")) m.texte("texte") else "${x.nom(m.texte("auteur"))} : ${texte(m)}"

    private fun date(ms: Long, aujourdhui: LocalDate): String {
        val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        return DateTimeFormatter.ofPattern(if (t.toLocalDate() == aujourdhui) "HH:mm" else "dd/MM 'à' HH:mm").format(t)
    }

    override fun accueil(x: Contexte) = liste(x).isNotEmpty()

    override fun resume(x: Contexte): Pair<String, String> {
        val m = liste(x).lastOrNull() ?: return "Aucun message" to "Écrivez à la famille"
        return texte(m) to "${auteur(x, m)}, ${date(m.nombre("quand"), x.aujourdhui)}"
    }

    private fun envoyer(x: Contexte, vararg champs: Pair<String, Any?>) {
        x.noeud.ecrire("message", champs = arrayOf(*champs, "auteur" to x.moi, "quand" to System.currentTimeMillis()))
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var sondage by rememberSaveable { mutableStateOf(false) }
        if (sondage) return NouveauSondage(x) { sondage = false }
        var saisie by rememberSaveable { mutableStateOf("") }
        var ajout by rememberSaveable { mutableStateOf(false) }
        var photo by rememberSaveable { mutableStateOf(false) }
        var retirer by rememberSaveable { mutableStateOf<String?>(null) }
        var effacer by rememberSaveable { mutableStateOf(false) }
        var entiere by rememberSaveable { mutableStateOf<String?>(null) }
        val messages = liste(x)
        val position = rememberLazyListState()
        LaunchedEffect(messages.lastOrNull()?.id) { if (messages.isNotEmpty()) position.scrollToItem(0) }
        DisposableEffect(Unit) { onDispose(Lecteur::arreter) }
        fun poster() { if (saisie.isNotBlank()) envoyer(x, "texte" to saisie.trim()); saisie = "" }
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(d(20, 12))) {
            // Liste à l'envers : le dernier message reste visible quand le clavier s'ouvre.
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), position, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(d(26, 14), Alignment.Bottom)) {
                if (messages.isEmpty()) item { Vide("Aucun message pour l’instant.") }
                items(messages.asReversed(), key = { it.id }) { m -> Bulle(x, m, { entiere = it }) { retirer = m.id } }
            }
            val vocal = vocal { son, duree -> envoyer(x, "son" to x.noeud.joindre(son), "duree" to duree) }
            Row(Modifier.padding(bottom = d(8, 4)), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
                val depuis = vocal.depuis
                if (depuis != null) {
                    BoutonRond(R.drawable.ic_corbeille, "Annuler le message vocal", clic = vocal.annuler)
                    Corps("Enregistrement… ${Minuteurs.texte(depuis)}", Modifier.weight(1f), couleur = c.info)
                    BoutonRond(R.drawable.ic_envoyer, "Envoyer le message vocal", fort = true, clic = vocal.envoyer)
                } else {
                    BoutonRond(R.drawable.ic_plus, "Ajouter une photo, un sondage ou effacer") { ajout = true }
                    Champ(saisie, { saisie = it }, "Écrire un message", Modifier.weight(1f), action = ImeAction.Send, valider = ::poster)
                    if (saisie.isBlank()) BoutonRond(R.drawable.ic_micro, "Enregistrer un message vocal", fort = true, clic = vocal.commencer)
                    else BoutonRond(R.drawable.ic_envoyer, "Envoyer", fort = true, clic = ::poster)
                }
            }
            vocal.probleme?.let { Note(it) }
        }
        if (ajout) AlertDialog(
            { ajout = false }, confirmButton = {}, dismissButton = { Bouton("Annuler") { ajout = false } }, title = { Titre("Conversation") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
                    val app = LocalContext.current.applicationContext as? maison.app.Maison
                    if (x.profils.any { it.id != x.moi }) {
                        Bouton("Appeler la famille", Modifier.fillMaxWidth(), icone = R.drawable.ic_appel) { ajout = false; app?.telephonie?.lancer(AppelsApp.tous(x), false) }
                        Bouton("Visio avec la famille", Modifier.fillMaxWidth(), icone = R.drawable.ic_visio) { ajout = false; app?.telephonie?.lancer(AppelsApp.tous(x), true) }
                    }
                    Bouton("Photo", Modifier.fillMaxWidth(), icone = R.drawable.ic_photo) { ajout = false; photo = true }
                    Bouton("Sondage", Modifier.fillMaxWidth(), icone = R.drawable.ic_sondage) { ajout = false; sondage = true }
                    if (messages.isNotEmpty()) Bouton("Effacer la conversation", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { ajout = false; effacer = true }
                }
            },
        )
        if (photo) ChoixPhoto(1280, false, { photo = false }) { octets, rapport -> envoyer(x, "photo" to x.noeud.joindre(octets), "rapport" to (rapport * 1000).toInt()) }
        if (effacer) Confirmer(
            "Effacer la conversation ?", if (x.moi == null) "Elle disparaît de l’écran central. Chacun la garde sur son téléphone." else "Elle disparaît pour vous seul. Les autres la gardent.", "Effacer", { effacer = false },
        ) { Conversation.effacer(x.noeud, x.moi, System.currentTimeMillis()) }
        entiere?.let { PhotoEntiere(x.noeud, it) { entiere = null } }
        retirer?.let { id ->
            AlertDialog(
                { retirer = null }, title = { Titre("Supprimer ce message ?") }, text = { Corps("Il disparaît de tous les appareils.", graisse = 500) },
                confirmButton = { Bouton("Supprimer", fort = true) { x.noeud.supprimer("message", id); retirer = null } },
                dismissButton = { Bouton("Annuler") { retirer = null } },
            )
        }
    }

    @Composable
    private fun Bulle(x: Contexte, m: Doc, voir: (String) -> Unit, retirer: () -> Unit) {
        val heure = date(m.nombre("quand"), x.aujourdhui)
        if (m.oui("auto")) {
            val forme = RoundedCornerShape(d(36, 20))
            Column(Modifier.fillMaxWidth().clip(forme).background(c.doux).padding(d(28, 15))) {
                Corps(m.texte("texte"), graisse = 700)
                Note("Message automatique, $heure")
            }
            return
        }
        // Sur l'écran central commun, les messages « Maison » sont les siens.
        val aMoi = m.texte("auteur") == x.moi.orEmpty()
        val nom = x.nom(m.texte("auteur"))
        val forme = RoundedCornerShape(d(36, 20))
        val appui = if (aMoi) Modifier.combinedClickable(onLongClickLabel = "Supprimer", onLongClick = retirer, onClick = {}) else Modifier
        Box(Modifier.fillMaxWidth(), if (aMoi) Alignment.CenterEnd else Alignment.CenterStart) {
            Row(horizontalArrangement = Arrangement.spacedBy(d(18, 10)), verticalAlignment = Alignment.Bottom) {
                if (!aMoi) Visage(x, m.texte("auteur"), d(76, 40))
                Column(Modifier.widthIn(max = d(720, 270)), horizontalAlignment = if (aMoi) Alignment.End else Alignment.Start) {
                    Note(if (aMoi) "${if (x.moi == null) "Maison" else "Moi"}, $heure" else "$nom, $heure", Modifier.padding(bottom = d(8, 4)))
                    when {
                        Sondages.est(m) -> Carte(Modifier.fillMaxWidth().then(appui)) { Sondage(x, m, aMoi) }
                        m.a("photo") -> {
                            val rapport = (m.nombre("rapport") / 1000f).takeIf { it > 0 }?.coerceIn(.5f, 2f) ?: 1f
                            val photo = image(x.noeud, m.texte("photo"), 1280)
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(rapport).clip(forme).background(c.doux).combinedClickable(
                                    onClickLabel = "Agrandir", onLongClickLabel = if (aMoi) "Supprimer" else null, onLongClick = if (aMoi) retirer else null,
                                ) { voir(m.texte("photo")) },
                                Alignment.Center,
                            ) {
                                if (photo == null) Note("Photo en cours d’arrivée…")
                                else Image(photo, "Photo de $nom", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        }
                        aMoi -> Column(Modifier.clip(forme).background(c.fort).then(appui).padding(d(30, 15), d(20, 11))) {
                            if (m.a("son")) Vocal(x, m, true) else Corps(m.texte("texte"), graisse = 500, couleur = c.surFort)
                        }
                        else -> Carte { if (m.a("son")) Vocal(x, m, false) else Corps(m.texte("texte"), graisse = 500) }
                    }
                }
            }
        }
    }

    @Composable
    private fun Vocal(x: Contexte, m: Doc, surFort: Boolean) {
        val id = m.texte("son")
        val presents by x.noeud.fichiers.presents.collectAsState()
        val enCours by Lecteur.enCours.collectAsState()
        val la = id in presents
        LaunchedEffect(id, la) { if (!la) x.noeud.demander(id) }
        val encre = if (surFort) c.surFort else c.encre
        val action = if (enCours == m.id) "Arrêter" else "Écouter"
        Row(
            Modifier.heightIn(min = d(64, 34)).clip(CircleShape).clickable(la, action, Role.Button) { x.noeud.fichiers.lire(id)?.let { Lecteur.basculer(m.id, it) } },
            Arrangement.spacedBy(d(18, 10)), Alignment.CenterVertically,
        ) {
            Icone(if (enCours == m.id) R.drawable.ic_pause else R.drawable.ic_lire, d(48, 28), action, encre)
            Corps(if (la) "Message vocal, ${Minuteurs.texte(m.nombre("duree"))}" else "Message vocal en cours d’arrivée…", graisse = 700, couleur = encre)
        }
    }

    @Composable
    private fun Sondage(x: Contexte, m: Doc, aMoi: Boolean) {
        val maintenant = LocalMaintenant.current.enMs()
        val ouvert = Sondages.ouvert(m, maintenant)
        val lignes = Sondages.resultats(x.docs, m)
        val votants = lignes.flatMap { it.votants }.distinct().size
        var choix by rememberSaveable(m.id) { mutableStateOf<Int?>(null) }
        Corps(m.texte("texte"), graisse = 800)
        Note(
            listOfNotNull(
                if (m.oui("plusieurs")) "Plusieurs réponses possibles" else "Une seule réponse",
                if (!ouvert) "terminé" else if (m.a("fin")) "jusqu’à ${date(m.nombre("fin"), x.aujourdhui)}" else null,
            ).joinToString(", "),
        )
        lignes.forEach { l ->
            Espace(12, 7)
            val mien = x.moi != null && x.moi in l.votants
            val forme = RoundedCornerShape(d(26, 14))
            Box(
                Modifier.fillMaxWidth().clip(forme).background(c.fond)
                    .clickable(ouvert, if (mien) "Retirer mon vote" else "Voter", Role.Button) { if (x.moi == null) choix = l.index else Sondages.voter(x.noeud, m, x.moi, l.index, maintenant) },
            ) {
                val part = if (votants == 0) 0f else l.votants.size / votants.toFloat()
                Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(c.doux)) }
                Row(Modifier.fillMaxWidth().heightIn(min = d(88, 50)).padding(d(24, 13), d(12, 7)), Arrangement.spacedBy(d(12, 8)), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Corps(l.texte, graisse = 700)
                        if (l.votants.isNotEmpty()) Note(l.votants.joinToString(transform = x::nom))
                    }
                    if (mien) Icone(R.drawable.ic_coche, d(34, 20), "Mon choix")
                    Corps("${l.votants.size}", graisse = 800)
                }
            }
        }
        if (aMoi && ouvert) { Espace(16, 10); Bouton("Terminer le sondage", Modifier.fillMaxWidth()) { Sondages.terminer(x.noeud, m.id) } }
        // L'écran central est commun : on touche un choix, puis son prénom.
        choix?.let { i ->
            AlertDialog(
                { choix = null }, confirmButton = {}, dismissButton = { Bouton("Annuler") { choix = null } }, title = { Titre("Qui vote « ${m.liste("choix")[i]} » ?") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(14, 8))) {
                        x.profils.forEach { p -> Bouton(p.texte("nom"), Modifier.fillMaxWidth(), fort = p.id in lignes[i].votants) { Sondages.voter(x.noeud, m, p.id, i, maintenant); choix = null } }
                    }
                },
            )
        }
    }

    @Composable
    private fun NouveauSondage(x: Contexte, fermer: () -> Unit) {
        BackHandler(onBack = fermer)
        var question by rememberSaveable { mutableStateOf("") }
        var choix by rememberSaveable { mutableStateOf(listOf("", "")) }
        var plusieurs by rememberSaveable { mutableStateOf(false) }
        var fin by rememberSaveable { mutableIntStateOf(0) }
        val maintenant = LocalMaintenant.current
        val soir = maintenant.toLocalDate().atTime(21, 0)
        val fins = listOf("Sans limite" to null, "Dans 1 heure" to maintenant.plusHours(1), "Ce soir, 21:00" to soir, "Demain soir, 21:00" to soir.plusDays(1))
        val pret = question.isNotBlank() && choix.map { it.trim() }.filter { it.isNotEmpty() }.distinct().size >= 2
        val espace = Arrangement.spacedBy(d(12, 8))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(20, 12))) {
            Titre("Nouveau sondage")
            Champ(question, { question = it }, "Votre question", Modifier.fillMaxWidth(), action = ImeAction.Next)
            choix.forEachIndexed { i, v ->
                Champ(v, { n -> choix = choix.toMutableList().also { it[i] = n }.let { if (it.last().isNotBlank() && it.size < 8) it + "" else it } }, "Choix ${i + 1}", Modifier.fillMaxWidth(), action = ImeAction.Next)
            }
            Coche(plusieurs, { plusieurs = it }, Modifier.fillMaxWidth()) { Corps("Plusieurs réponses possibles") }
            Titre("Fin du vote")
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                fins.forEachIndexed { i, (nom, quand) -> if (quand == null || quand > maintenant) Bouton(nom, fort = fin == i) { fin = i } }
            }
            Row(horizontalArrangement = espace) {
                Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                Bouton("Envoyer", Modifier.weight(1f), fort = true, actif = pret) {
                    Sondages.creer(x.noeud, x.moi, question, choix, plusieurs, fins[fin].second?.enMs(), System.currentTimeMillis())
                    fermer()
                }
            }
            Espace(20, 12)
        }
    }

    private class EtatVocal(val depuis: Long?, val probleme: String?, val commencer: () -> Unit, val annuler: () -> Unit, val envoyer: () -> Unit)

    @Composable
    private fun vocal(recu: (ByteArray, Long) -> Unit): EtatVocal {
        val contexte = LocalContext.current
        val micro = remember { Enregistreur(contexte) }
        var actif by remember { mutableStateOf(false) }
        var depuis by remember { mutableLongStateOf(0) }
        var probleme by remember { mutableStateOf<String?>(null) }
        fun commencer() { actif = micro.commencer(); depuis = 0; probleme = if (actif) null else "Le micro n’est pas disponible." }
        fun envoyer() {
            val duree = micro.duree
            actif = false
            val son = micro.finir()
            if (son != null && duree >= 700) recu(son, duree) else probleme = "Message trop court. Touchez le micro, parlez, puis envoyez."
        }
        val accord = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) commencer() else probleme = "Autorisez le micro pour Maison dans les réglages Android." }
        LaunchedEffect(actif) { while (actif) { depuis = micro.duree; if (depuis >= Enregistreur.MAX) envoyer(); delay(250) } }
        DisposableEffect(Unit) { onDispose(micro::annuler) }
        return EtatVocal(
            depuis.takeIf { actif }, probleme,
            { if (Enregistreur.permis(contexte)) commencer() else accord.launch(Manifest.permission.RECORD_AUDIO) },
            { micro.annuler(); actif = false }, ::envoyer,
        )
    }
}
