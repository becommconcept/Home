package maison.app.modules

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import maison.app.defile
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
import maison.app.LocalInterieure
import maison.app.LocalMaintenant
import maison.app.Maison
import maison.app.ModuleApp
import maison.app.Note
import maison.app.PhotoEntiere
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Vide
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.image
import maison.app.t
import maison.regles.Conversation
import maison.regles.CouleursMessages
import maison.regles.Minuteurs
import maison.regles.Sondages
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.ENTRE
import maison.socle.Telephone
import maison.socle.ecrire

fun LocalDateTime.enMs() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
object MessagesApp : ModuleApp {
    override val module = Module("messages", "Messages", Onglet.FAMILLE, setOf(Conversation.TYPE, Sondages.VOTE, Conversation.EFFACEMENT, Conversation.REACTION, Conversation.EPINGLE, Conversation.MASQUE))
    override val icone = R.drawable.ic_message

    /** Sur un téléphone, tout ce que la personne peut lire. L'écran central n'a que la conversation de groupe. */
    private fun liste(x: Contexte) = x.moi?.let { Conversation.toutes(x.docs, it) } ?: Conversation.messages(x.docs, null)

    override fun titre(x: Contexte, interieure: String?) = when (interieure) { null -> module.nom; Conversation.FAMILLE -> "Famille"; else -> x.nom(interieure) }

    private fun auteur(x: Contexte, m: Doc) = if (m.oui("auto")) "Message automatique" else x.nom(m.texte("auteur"))

    private fun texte(m: Doc) = when {
        Sondages.est(m) -> "Sondage : ${m.texte("texte")}"
        m.a("photo") -> "Photo"
        m.a("son") -> "Message vocal"
        else -> m.texte("texte")
    }

    /** Une ligne de notification. */
    fun ligne(x: Contexte, m: Doc) = if (m.oui("auto")) m.texte("texte") else "${x.nom(m.texte("auteur"))}${if (m.a(ENTRE)) ", en privé" else ""} : ${texte(m)}"

    private fun date(ms: Long, aujourdhui: LocalDate): String {
        val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        return DateTimeFormatter.ofPattern(if (t.toLocalDate() == aujourdhui) "HH:mm" else "dd/MM 'à' HH:mm").format(t)
    }

    override fun accueil(x: Contexte) = liste(x).isNotEmpty()
    /** Ses propres messages ne sont pas des nouveautés. */
    override fun nouveautes(x: Contexte) = liste(x).filter { x.moi == null || it.texte("auteur") != x.moi }.takeLast(50).map { it.id }.toSet()

    override fun resume(x: Contexte): Pair<String, String> {
        val m = liste(x).lastOrNull() ?: return "Aucun message" to "Écrivez à la famille"
        return texte(m) to "${auteur(x, m)}${if (m.a(ENTRE)) ", en privé" else ""}, ${date(m.nombre("quand"), x.aujourdhui)}"
    }

    override fun hauteurFixe(x: Contexte) = x.moi == null

    @Composable
    override fun Ecran(x: Contexte) {
        val page = LocalInterieure.current
        when {
            x.moi == null -> Fil(x, Conversation.FAMILLE)
            page.id == null -> Conversations(x, page.ouvrir)
            else -> key(page.id) { Fil(x, page.id) }
        }
    }

    @Composable
    private fun Conversations(x: Contexte, ouvrir: (String) -> Unit) = Column(Modifier.defile(), Arrangement.spacedBy(d(18, 10))) {
        val app = LocalContext.current.applicationContext as? Maison
        val nonLus by remember { app?.avis?.nonLus ?: MutableStateFlow(emptyMap()) }.collectAsState()
        (listOf(Conversation.FAMILLE) + x.profils.map { it.id }.filter { it != x.moi }).forEach { avec ->
            val dernier = Conversation.messages(x.docs, x.moi, avec).lastOrNull()
            val neufs = nonLus[avec] ?: 0
            Carte(Modifier.fillMaxWidth(), { ouvrir(avec) }) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(22, 12)), Alignment.CenterVertically) {
                    if (avec == Conversation.FAMILLE) AppelsApp.Embleme(R.drawable.ic_famille) else Visage(x, avec, d(100, 50))
                    Column(Modifier.weight(1f)) {
                        Corps(titre(x, avec), graisse = 800)
                        Texte(
                            when { dernier == null -> if (avec == Conversation.FAMILLE) "Toute la maison" else "Écrire en privé"; dernier.oui("auto") -> texte(dernier); dernier.texte("auteur") == x.moi -> "Moi : ${texte(dernier)}"; else -> "${x.nom(dernier.texte("auteur"))} : ${texte(dernier)}" },
                            t(30, 14), graisse = if (neufs > 0) 800 else 500, couleur = if (neufs > 0) c.encre else c.discret, lignes = 1,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(d(8, 4))) {
                        if (dernier != null) Note(date(dernier.nombre("quand"), x.aujourdhui).substringBefore(" "))
                        if (neufs > 0) Box(Modifier.clip(CircleShape).background(c.info).semantics { contentDescription = "$neufs non lus" }.padding(d(16, 8), d(4, 2))) { Texte("$neufs", t(28, 13), graisse = 800, couleur = c.fond) }
                    }
                }
            }
        }
        Note("Une conversation privée n’apparaît que sur les téléphones des deux personnes. Les messages s’effacent après une semaine, sauf celui qui est épinglé.")
        Espace(20, 12)
    }

    @Composable
    private fun Fil(x: Contexte, avec: String) {
        var sondage by rememberSaveable { mutableStateOf(false) }
        if (sondage) return NouveauSondage(x, avec) { sondage = false }
        var saisie by rememberSaveable { mutableStateOf("") }
        var ajout by rememberSaveable { mutableStateOf(false) }
        var photo by rememberSaveable { mutableStateOf(false) }
        var effacer by rememberSaveable { mutableStateOf(false) }
        var entiere by rememberSaveable { mutableStateOf<String?>(null) }
        var choisi by rememberSaveable { mutableStateOf<String?>(null) }
        var supprimer by rememberSaveable { mutableStateOf<String?>(null) }
        var remplacer by rememberSaveable { mutableStateOf<String?>(null) }
        var cite by rememberSaveable { mutableStateOf<String?>(null) }
        var modifie by rememberSaveable { mutableStateOf<String?>(null) }
        val messages = remember(x.docs, avec) { Conversation.messages(x.docs, x.moi, avec) }
        val reactions = remember(x.docs) { Conversation.reactions(x.docs) }
        val epingle = remember(x.docs, avec) { Conversation.epingle(x.docs, x.moi, avec) }
        fun trouver(id: String?) = messages.find { it.id == id }
        val privee = Conversation.pour(x.moi, avec) != null
        val position = rememberLazyListState()
        val portee = rememberCoroutineScope()
        fun montrer(id: String) { val i = messages.asReversed().indexOfFirst { it.id == id }; if (i >= 0) portee.launch { position.animateScrollToItem(i) } }
        LaunchedEffect(messages.lastOrNull()?.id) { if (messages.isNotEmpty()) position.scrollToItem(0) }
        DisposableEffect(Unit) { onDispose(Lecteur::arreter) }
        fun envoyer(vararg champs: Pair<String, Any?>) {
            x.noeud.ecrire(Conversation.TYPE, champs = arrayOf(*champs, "auteur" to x.moi, "quand" to System.currentTimeMillis(), "cite" to cite, ENTRE to Conversation.pour(x.moi, avec)))
            cite = null
        }
        fun poster() {
            val ancien = trouver(modifie)
            if (ancien != null) Conversation.modifier(x.noeud, ancien, saisie) else if (saisie.isNotBlank()) envoyer("texte" to saisie.trim())
            saisie = ""; modifie = null
        }
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(d(20, 12))) {
            if (epingle != null) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(d(36, 20))).background(c.doux).clickable(onClickLabel = "Voir le message épinglé") { montrer(epingle.id) }.padding(d(28, 14), d(14, 8)),
                Arrangement.spacedBy(d(18, 10)), Alignment.CenterVertically,
            ) {
                Icone(R.drawable.ic_epingle, d(44, 24), "Message épinglé")
                Column(Modifier.weight(1f)) { Note(auteur(x, epingle)); Texte(texte(epingle), t(34, 16), graisse = 700, lignes = 3) }
                BoutonRond(R.drawable.ic_fermer, "Détacher le message") { Conversation.epingler(x.noeud, x.moi, avec, null) }
            }
            // Liste à l'envers : le dernier message reste visible quand le clavier s'ouvre.
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), position, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(d(26, 14), Alignment.Bottom)) {
                if (messages.isEmpty()) item { Vide(if (privee) "Aucun message. Seuls ${x.nom(avec)} et vous verrez cette conversation." else "Aucun message pour l’instant.") }
                items(messages.asReversed(), key = { it.id }) { m -> Bulle(x, m, reactions[m.id].orEmpty(), { trouver(it) }, ::montrer, { entiere = it }) { choisi = m.id } }
            }
            if (privee && (x.noeud as? Telephone)?.centralAncien?.collectAsState()?.value == true) Note("L’écran central doit être mis à jour. Vos messages privés partiront ensuite.")
            val vocal = vocal { son, duree -> envoyer("son" to x.noeud.joindre(son), "duree" to duree) }
            val rappel = trouver(modifie) ?: trouver(cite)
            if (rappel != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
                Icone(if (modifie != null) R.drawable.ic_crayon else R.drawable.ic_citer, d(40, 22), couleur = c.info)
                Column(Modifier.weight(1f)) { Note(if (modifie != null) "Modifier votre message" else "Répondre à ${auteur(x, rappel)}", couleur = c.info); Texte(texte(rappel), t(30, 14), lignes = 1) }
                BoutonRond(R.drawable.ic_fermer, if (modifie != null) "Ne pas modifier" else "Ne plus citer") { if (modifie != null) saisie = ""; modifie = null; cite = null }
            }
            Row(Modifier.padding(bottom = d(8, 4)), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
                val depuis = vocal.depuis
                if (depuis != null) {
                    BoutonRond(R.drawable.ic_corbeille, "Annuler le message vocal", clic = vocal.annuler)
                    Corps("Enregistrement… ${Minuteurs.texte(depuis)}", Modifier.weight(1f), couleur = c.info)
                    BoutonRond(R.drawable.ic_envoyer, "Envoyer le message vocal", fort = true, clic = vocal.envoyer)
                } else {
                    BoutonRond(R.drawable.ic_plus, "Ajouter une photo, un sondage ou effacer") { ajout = true }
                    Champ(saisie, { saisie = it }, "Écrire un message", Modifier.weight(1f), action = ImeAction.Send, valider = ::poster)
                    if (saisie.isBlank() && modifie == null) BoutonRond(R.drawable.ic_micro, "Enregistrer un message vocal", fort = true, clic = vocal.commencer)
                    else BoutonRond(R.drawable.ic_envoyer, if (modifie != null) "Garder la modification" else "Envoyer", fort = true, clic = ::poster)
                }
            }
            vocal.probleme?.let { Note(it) }
        }
        if (ajout) AlertDialog(
            { ajout = false }, confirmButton = {}, dismissButton = { Bouton("Annuler") { ajout = false } }, title = { Titre("Conversation") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(16, 10))) {
                    val app = LocalContext.current.applicationContext as? Maison
                    if (x.profils.any { it.id != x.moi }) {
                        val qui = if (privee) listOf(avec) else AppelsApp.tous(x)
                        val nom = if (privee) x.nom(avec) else "la famille"
                        Bouton("Appeler $nom", Modifier.fillMaxWidth(), icone = R.drawable.ic_appel) { ajout = false; app?.telephonie?.lancer(qui, false) }
                        Bouton("Visio avec $nom", Modifier.fillMaxWidth(), icone = R.drawable.ic_visio) { ajout = false; app?.telephonie?.lancer(qui, true) }
                    }
                    Bouton("Photo", Modifier.fillMaxWidth(), icone = R.drawable.ic_photo) { ajout = false; photo = true }
                    Bouton("Sondage", Modifier.fillMaxWidth(), icone = R.drawable.ic_sondage) { ajout = false; sondage = true }
                    if (messages.isNotEmpty()) Bouton("Tout effacer", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { ajout = false; effacer = true }
                }
            },
        )
        if (photo) ChoixPhoto(1280, false, { photo = false }) { octets, rapport -> envoyer("photo" to x.noeud.joindre(octets), "rapport" to (rapport * 1000).toInt()) }
        if (effacer) Confirmer(
            "Effacer tous les messages ?",
            (if (x.moi == null) "Ils disparaissent de l’écran central. Chacun les garde sur son téléphone." else if (privee) "Ils disparaissent pour vous seul. ${x.nom(avec)} les garde." else "Ils disparaissent pour vous seul. Les autres les gardent.") + if (epingle != null) " Le message épinglé reste." else "",
            "Tout effacer", { effacer = false },
        ) { Conversation.effacer(x.noeud, x.moi, System.currentTimeMillis(), avec) }
        entiere?.let { PhotoEntiere(x.noeud, it) { entiere = null } }
        trouver(choisi)?.let { m ->
            Actions(
                x, m, reactions[m.id].orEmpty(), m.id == epingle?.id, { choisi = null },
                citer = { cite = m.id; if (modifie != null) saisie = ""; modifie = null }, modifier = { modifie = m.id; cite = null; saisie = m.texte("texte") },
                epingler = { if (m.id == epingle?.id) Conversation.epingler(x.noeud, x.moi, avec, null) else if (epingle != null) remplacer = m.id else Conversation.epingler(x.noeud, x.moi, avec, m.id) },
                supprimer = { supprimer = m.id },
            )
        }
        trouver(supprimer)?.let { m ->
            val sien = m.texte("auteur") == x.moi.orEmpty() && !m.oui("auto")
            Confirmer(if (sien) "Effacer votre message ?" else if (m.oui("auto")) "Effacer ce message pour tous ?" else "Effacer le message de ${auteur(x, m)} pour tous ?", "Il disparaît de tous les appareils.", "Effacer", { supprimer = null }) { Conversation.supprimer(x.noeud, m) }
        }
        trouver(remplacer)?.let { m ->
            Confirmer("Remplacer le message épinglé ?", "Un seul message peut être épinglé. L’ancien s’effacera au bout d’une semaine, comme les autres.", "Remplacer", { remplacer = null }) { Conversation.epingler(x.noeud, x.moi, avec, m.id) }
        }
    }

    /** Ce qu'on peut faire d'un message, ouvert en le touchant. */
    @Composable
    private fun Actions(
        x: Contexte, m: Doc, reactions: List<Pair<String, List<String>>>, epingle: Boolean, fermer: () -> Unit,
        citer: () -> Unit, modifier: () -> Unit, epingler: () -> Unit, supprimer: () -> Unit,
    ) {
        var tous by rememberSaveable { mutableStateOf(false) }
        val sien = !m.oui("auto") && m.texte("auteur") == x.moi.orEmpty()
        @Composable fun Action(nom: String, icone: Int, faire: () -> Unit) = Bouton(nom, Modifier.fillMaxWidth(), icone = icone) { fermer(); faire() }
        AlertDialog(
            fermer, confirmButton = {}, dismissButton = { Bouton("Fermer", clic = fermer) },
            title = { Texte(texte(m), t(38, 18), graisse = 700, lignes = 2) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(16, 10))) {
                    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(d(8, 4)), maxItemsInEachRow = 6) {
                        (Conversation.EMOJIS + if (tous) Conversation.AUTRES_EMOJIS else emptyList()).forEach { e ->
                            val mien = reactions.any { it.first == e && x.moi.orEmpty() in it.second }
                            Box(
                                Modifier.size(d(84, 44)).clip(CircleShape).background(if (mien) c.doux else Color.Transparent)
                                    .clickable(onClickLabel = if (mien) "Retirer" else "Réagir", role = Role.Button) { fermer(); Conversation.reagir(x.noeud, m, x.moi, e) },
                                Alignment.Center,
                            ) { Texte(e, t(50, 26)) }
                        }
                    }
                    reactions.forEach { (e, qui) -> Note("$e ${qui.joinToString(transform = x::nom)}") }
                    if (!tous) Bouton("Plus d’emojis", Modifier.fillMaxWidth()) { tous = true }
                    Action("Citer", R.drawable.ic_citer, citer)
                    if (Conversation.peutModifier(m, x.moi)) Action("Modifier", R.drawable.ic_crayon, modifier)
                    Action(if (epingle) "Détacher" else "Épingler", R.drawable.ic_epingle, epingler)
                    if (!sien) Action(if (x.moi == null) "Effacer d’ici" else "Effacer pour moi", R.drawable.ic_corbeille) { Conversation.masquer(x.noeud, x.moi, m) }
                    if (Conversation.peutSupprimer(x.docs, m, x.moi)) Action(if (sien) "Effacer" else "Effacer pour tous", R.drawable.ic_corbeille, supprimer)
                }
            },
        )
    }

    @Composable
    private fun Bulle(x: Contexte, m: Doc, reactions: List<Pair<String, List<String>>>, trouver: (String) -> Doc?, montrer: (String) -> Unit, voir: (String) -> Unit, agir: () -> Unit) {
        val heure = date(m.nombre("quand"), x.aujourdhui)
        val forme = RoundedCornerShape(d(36, 20))
        val appui = Modifier.combinedClickable(onClickLabel = "Réagir, citer ou effacer", onLongClick = agir, onClick = agir)
        if (m.oui("auto")) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().clip(forme).background(c.doux).then(appui).padding(d(28, 15))) {
                    Corps(m.texte("texte"), graisse = 700)
                    Note("Message automatique, $heure")
                }
                Reactions(x, m, reactions)
            }
            return
        }
        // Sur l'écran central commun, les messages « Maison » sont les siens.
        val aMoi = m.texte("auteur") == x.moi.orEmpty()
        val nom = x.nom(m.texte("auteur"))
        val choisie = CouleursMessages.de(x.profil(m.texte("auteur")))?.let { Color(it) }
        val fond = choisie ?: if (aMoi) c.fort else c.carte
        val encre = if (choisie != null) Color.White else if (aMoi) c.surFort else c.encre
        Box(Modifier.fillMaxWidth(), if (aMoi) Alignment.CenterEnd else Alignment.CenterStart) {
            Row(horizontalArrangement = Arrangement.spacedBy(d(18, 10)), verticalAlignment = Alignment.Bottom) {
                if (!aMoi) Visage(x, m.texte("auteur"), d(76, 40))
                Column(Modifier.widthIn(max = d(720, 270)), horizontalAlignment = if (aMoi) Alignment.End else Alignment.Start) {
                    Note("${if (!aMoi) nom else if (x.moi == null) "Maison" else "Moi"}, $heure${if (m.oui("modifie")) ", modifié" else ""}", Modifier.padding(bottom = d(8, 4)))
                    if (Sondages.est(m)) Carte(Modifier.fillMaxWidth().then(appui)) { Citation(x, m, c.encre, trouver, montrer); Sondage(x, m, aMoi) }
                    else Column(Modifier.clip(forme).background(fond).then(appui)) {
                        val marge = Modifier.padding(horizontal = d(30, 15))
                        if (m.a("cite")) Box(marge.padding(top = d(20, 11))) { Citation(x, m, encre, trouver, montrer) }
                        if (m.a("photo")) {
                            val rapport = (m.nombre("rapport") / 1000f).takeIf { it > 0 }?.coerceIn(.5f, 2f) ?: 1f
                            val photo = image(x.noeud, m.texte("photo"), 1280)
                            Box(
                                Modifier.padding(top = if (m.a("cite")) d(16, 9) else d(0, 0)).fillMaxWidth().aspectRatio(rapport).background(c.doux)
                                    .combinedClickable(onClickLabel = "Agrandir", onLongClickLabel = "Réagir, citer ou effacer", onLongClick = agir) { voir(m.texte("photo")) },
                                Alignment.Center,
                            ) {
                                if (photo == null) Note("Photo en cours d’arrivée…")
                                else Image(photo, "Photo de $nom", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        } else Box(marge.padding(vertical = d(20, 11))) { if (m.a("son")) Vocal(x, m, encre) else Corps(m.texte("texte"), graisse = 500, couleur = encre) }
                    }
                    Reactions(x, m, reactions)
                }
            }
        }
    }

    /** Rappel du message auquel on répond, toujours dans son état actuel. */
    @Composable
    private fun Citation(x: Contexte, m: Doc, encre: Color, trouver: (String) -> Doc?, montrer: (String) -> Unit) {
        if (!m.a("cite")) return
        val origine = trouver(m.texte("cite"))
        Row(
            Modifier.height(IntrinsicSize.Min).clip(RoundedCornerShape(d(16, 8))).background(encre.copy(alpha = .13f))
                .clickable(origine != null, "Voir le message cité") { origine?.let { montrer(it.id) } },
        ) {
            Box(Modifier.width(d(8, 4)).fillMaxHeight().background(encre.copy(alpha = .7f)))
            Column(Modifier.padding(d(18, 9), d(10, 6))) {
                if (origine != null) Texte(if (origine.texte("auteur") == x.moi && !origine.oui("auto")) "Moi" else auteur(x, origine), t(28, 13), graisse = 800, couleur = encre)
                Texte(origine?.let(::texte) ?: "Message effacé", t(30, 14), couleur = encre, lignes = 2)
            }
        }
        Espace(10, 6)
    }

    @Composable
    private fun Reactions(x: Contexte, m: Doc, reactions: List<Pair<String, List<String>>>) {
        if (reactions.isEmpty()) return
        val espace = Arrangement.spacedBy(d(10, 6))
        FlowRow(Modifier.padding(top = d(10, 5)), espace, espace) {
            reactions.forEach { (e, qui) ->
                val mien = x.moi.orEmpty() in qui
                Row(
                    Modifier.clip(CircleShape).background(if (mien) c.doux else c.carte).border(d(3, 1), if (mien) c.info else c.trait, CircleShape)
                        .semantics { contentDescription = "$e ${qui.joinToString(transform = x::nom)}" }
                        .clickable(onClickLabel = if (mien) "Retirer" else "Réagir aussi", role = Role.Button) { Conversation.reagir(x.noeud, m, x.moi, e) }.padding(d(20, 10), d(8, 5)),
                    Arrangement.spacedBy(d(8, 4)), Alignment.CenterVertically,
                ) { Texte(e, t(32, 15)); if (qui.size > 1) Texte("${qui.size}", t(28, 13), graisse = 700) }
            }
        }
    }

    @Composable
    private fun Vocal(x: Contexte, m: Doc, encre: Color) {
        val id = m.texte("son")
        val presents by x.noeud.fichiers.presents.collectAsState()
        val enCours by Lecteur.enCours.collectAsState()
        val la = id in presents
        LaunchedEffect(id, la) { if (!la) x.noeud.demander(id) }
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
    private fun NouveauSondage(x: Contexte, avec: String, fermer: () -> Unit) {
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
        Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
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
                    Sondages.creer(x.noeud, x.moi, question, choix, plusieurs, fins[fin].second?.enMs(), System.currentTimeMillis(), Conversation.pour(x.moi, avec))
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
