package maison.app.modules

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import maison.app.Bouton
import maison.app.Carte
import maison.app.Champ
import maison.app.Coche
import maison.app.Contexte
import maison.app.Corps
import maison.app.EnDirect
import maison.app.Espace
import maison.app.LocalInterieure
import maison.app.ModuleApp
import maison.app.Note
import maison.app.Pave
import maison.app.PorteMotDePasse
import maison.app.R
import maison.app.ServiceGarde
import maison.app.Texte
import maison.app.Titre
import maison.app.Trait
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.app.defile
import maison.app.image
import maison.app.maison
import maison.app.t
import maison.regles.Alarme
import maison.regles.EtatAlarme
import maison.regles.ModeAlarme
import maison.regles.OrdreAlarme
import maison.regles.PhaseAlarme
import maison.regles.ReglageAlarme
import maison.services.Film
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

/** Alarme de la maison : l'activer, la couper, voir ce qu'elle a enregistré. */
object AlarmeApp : ModuleApp {
    override val module = Module("alarme", "Alarme", Onglet.MAISON, Alarme.TYPES)
    override val icone = R.drawable.ic_alarme
    private const val REGLAGES = "reglages"
    private const val DIRECT = "direct"
    private const val JOURNAL = "journal"

    override fun accueil(x: Contexte) = Alarme.etat(x.docs).run { active || aProposer } || Alarme.incidents(x.docs).any { x.maintenant - it.nombre("quand") < 86_400_000L }
    override fun nouveautes(x: Contexte) = Alarme.etat(x.docs).let { e -> setOf("${e.phase} ${e.depuis}", "${e.aProposer}") } + Alarme.incidents(x.docs).map { it.id }
    override fun ecartable(x: Contexte) = !prioritaire(x)
    override fun prioritaire(x: Contexte) = Alarme.etat(x.docs).phase in setOf(PhaseAlarme.ALERTE, PhaseAlarme.SIRENE)
    override fun titre(x: Contexte, interieure: String?) = when (interieure) { null -> module.nom; REGLAGES -> "Réglages de l’alarme"; JOURNAL -> "Journal de l’alarme"; DIRECT -> "Caméra en direct"; else -> "Enregistrement" }

    override fun resume(x: Contexte): Pair<String, String> {
        val e = Alarme.etat(x.docs)
        val dernier = Alarme.incidents(x.docs).firstOrNull()
        return titre(e) to when { e.aProposer -> "Plus personne à la maison ?"; !e.active && dernier != null -> "Dernier enregistrement ${date(dernier.nombre("quand"))}"; else -> detail(x, e) }
    }

    private fun titre(e: EtatAlarme) = when (e.phase) {
        PhaseAlarme.COUPEE -> "Coupée"
        PhaseAlarme.SORTIE -> "S’active dans un instant"
        PhaseAlarme.ACTIVE -> "Active, mode ${e.mode.nom.lowercase()}"
        PhaseAlarme.ALERTE -> "Un indice relevé"
        PhaseAlarme.SIRENE -> "La sirène sonne"
    }

    private fun detail(x: Contexte, e: EtatAlarme): String = when (e.phase) {
        PhaseAlarme.SORTIE -> "Surveillance à partir de ${heureDe(e.fin)}"
        PhaseAlarme.ALERTE, PhaseAlarme.SIRENE -> e.vus.joinToString(". ") { it.nom }.ifEmpty { "Déclenchée depuis un téléphone" }
        PhaseAlarme.COUPEE -> if (e.depuis == 0L) "Jamais activée" else "Depuis ${date(e.depuis)}" + par(x, e.qui)
        PhaseAlarme.ACTIVE -> "Depuis ${date(e.depuis)}" + par(x, e.qui)
    }

    private fun par(x: Contexte, qui: String) = if (qui.isEmpty()) "" else ", par ${x.nom(qui)}"

    internal fun date(ms: Long): String = DateTimeFormatter.ofPattern("EEEE d MMMM 'à' HH:mm", Locale.FRENCH).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    private fun dire(x: Contexte, o: OrdreAlarme) = Alarme.demander(x.noeud, o, System.currentTimeMillis())

    @Composable
    override fun Ecran(x: Contexte) {
        when (val page = LocalInterieure.current.id) {
            null -> Accueil(x)
            REGLAGES -> Reglages(x)
            JOURNAL -> Journal(x)
            DIRECT -> EnDirect(x)
            else -> Alarme.incidents(x.docs).find { it.id == page }?.let { Enregistrement(x, it) } ?: Vide("Cet enregistrement a été effacé.")
        }
    }

    @Composable
    private fun Accueil(x: Contexte) = Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
        val e = Alarme.etat(x.docs); val r = Alarme.reglage(x.docs)
        val lieu = LocalInterieure.current
        val telephone = x.role == Role.TELEPHONE
        // Une demande en attente partirait trop tard : l'écran central la refuserait.
        val relie = lieu.relie
        var code by remember(e.active) { mutableStateOf(false) }
        Carte(Modifier.fillMaxWidth()) {
            Texte(titre(e), t(46, 23), graisse = 800)
            Note(if (e.aProposer) "Aucun téléphone n’est sur le Wi-Fi de la maison." else detail(x, e))
            if (e.manque.isNotEmpty()) { Espace(14, 8); Corps("Surveillance incomplète : ${e.manque.joinToString(", ")}.", graisse = 700, couleur = ALERTE) }
            if (r.essai) { Espace(14, 8); Note("Mode silencieux : la sirène ne sonne pas seule. Les téléphones sont prévenus normalement.") }
            Espace(22, 14)
            Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
                if (!e.active) ModeAlarme.entries.forEach { m ->
                    Bouton(if (m == ModeAlarme.ABSENCE) "Activer, la maison est vide" else "Activer pour la nuit", Modifier.fillMaxWidth(), fort = m == ModeAlarme.ABSENCE, actif = relie) { dire(x, OrdreAlarme.Activer(m)) }
                } else {
                    if (telephone || !e.veille) Bouton("Couper l’alarme", Modifier.fillMaxWidth(), fort = true, actif = relie) { dire(x, OrdreAlarme.Couper()) }
                    else if (!e.code) Note("À couper depuis un téléphone de la maison.")
                    else if (code) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(d(30, 16))).background(Color(0xFF122033)), Alignment.Center) { Pave { dire(x, OrdreAlarme.Couper(it)) } }
                    else Bouton("Couper avec le code", Modifier.fillMaxWidth(), fort = true) { code = true }
                    if (telephone && e.phase == PhaseAlarme.SIRENE) Bouton("Arrêter la sirène, garder l’alarme", Modifier.fillMaxWidth(), actif = relie) { dire(x, OrdreAlarme.Taire) }
                    else if (telephone && e.veille) LancerSirene(relie) { dire(x, OrdreAlarme.Sirene) }
                }
            }
            if (!relie) { Espace(14, 8); Note("Écran central injoignable : l’alarme ne peut pas être commandée d’ici pour le moment.") }
        }
        if (telephone && Alarme.peutRegarder(x.docs, x.moi, x.noeud.appareil)) Bouton("Voir la caméra en direct", Modifier.fillMaxWidth(), actif = relie, icone = R.drawable.ic_oeil) { lieu.ouvrir(DIRECT) }
        if (x.role == Role.CENTRAL) Autorisations(r)
        val incidents = Alarme.incidents(x.docs)
        if (incidents.isNotEmpty()) {
            Titre("Enregistrements")
            Note("Effacés au bout de sept jours.")
            incidents.take(10).forEach { i -> Ligne(x, i) { lieu.ouvrir(i.id) } }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(16, 10))) {
            Bouton("Journal", Modifier.weight(1f)) { lieu.ouvrir(JOURNAL) }
            if (!telephone || x.configure) Bouton("Réglages", Modifier.weight(1f)) { lieu.ouvrir(REGLAGES) }
        }
        Espace(20, 12)
    }

    @Composable
    private fun LancerSirene(relie: Boolean, faire: () -> Unit) {
        var sur by remember { mutableStateOf(false) }
        LaunchedEffect(sur) { if (sur) { delay(5_000); sur = false } }
        Bouton(if (sur) "Toucher encore pour la lancer" else "Lancer la sirène", Modifier.fillMaxWidth(), actif = relie) { if (sur) faire(); sur = !sur }
    }

    @Composable
    private fun Autorisations(r: ReglageAlarme) {
        val contexte = LocalContext.current
        fun permis(p: String) = ContextCompat.checkSelfPermission(contexte, p) == PackageManager.PERMISSION_GRANTED
        fun manquantes() = listOfNotNull(Manifest.permission.CAMERA.takeIf { r.camera }, Manifest.permission.RECORD_AUDIO.takeIf { r.micro }).filterNot(::permis)
        var aDemander by remember(r) { mutableStateOf(manquantes()) }
        var refuse by remember { mutableStateOf(false) }
        val accord = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { aDemander = manquantes(); refuse = aDemander.isNotEmpty(); ServiceGarde.demarrer(contexte) }
        if (aDemander.isEmpty()) return
        Carte(Modifier.fillMaxWidth()) {
            Corps("L’alarme a besoin de la caméra et du micro de cet écran.")
            Note(if (refuse) "Android ne les a pas accordés. Ils s’autorisent dans les paramètres de l’appareil, Applications, Maison, Autorisations." else "Ils ne s’ouvrent que pendant que l’alarme est active, ou la caméra seule quand une personne habilitée demande à voir.")
            Espace(16, 10)
            Bouton("Autoriser", Modifier.fillMaxWidth(), fort = true) { accord.launch(aDemander.toTypedArray()) }
        }
    }

    @Composable
    private fun Ligne(x: Contexte, i: Doc, ouvrir: () -> Unit) = Carte(Modifier.fillMaxWidth(), ouvrir, d(20, 12)) {
        Row(horizontalArrangement = Arrangement.spacedBy(d(22, 12)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(d(150, 76)).clip(RoundedCornerShape(d(20, 12))).background(c.doux), Alignment.Center) {
                val photo = image(x.noeud, i.texte("image"), 256)
                if (photo != null) Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else maison.app.Icone(R.drawable.ic_alarme, d(50, 26), couleur = c.discret)
            }
            Column(Modifier.weight(1f)) {
                Corps(date(i.nombre("quand")).replaceFirstChar { it.uppercase() })
                Note(indices(i))
                verdict(i)?.let { Note(it, couleur = c.info) }
            }
        }
    }

    private fun indices(i: Doc) = Alarme.indicesDe(i).joinToString(". ") { it.nom }.ifEmpty { "Sirène déclenchée depuis un téléphone" }
    private fun verdict(i: Doc) = when { i.oui("sirene") -> "La sirène a sonné"; i.oui("aurait") -> "Mode silencieux : la sirène aurait sonné"; else -> null }

    @Composable
    private fun Enregistrement(x: Contexte, i: Doc) = Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
        val contexte = LocalContext.current
        var effacer by remember(i.id) { mutableStateOf(false) }
        val ids = Alarme.films(i)
        val presents by x.noeud.fichiers.presents.collectAsState()
        LaunchedEffect(ids) { ids.forEach(x.noeud::demander) }
        val arrives = ids.takeWhile { it in presents }
        var films by remember(i.id) { mutableStateOf(emptyList<Film>()) }
        LaunchedEffect(arrives) { films = withContext(Dispatchers.IO) { arrives.mapNotNull { id -> x.noeud.fichiers.lire(id)?.let { Film.lire(it.readBytes()) } } } }
        Titre(date(i.nombre("quand")).replaceFirstChar { it.uppercase() })
        Note(listOfNotNull(indices(i), verdict(i)).joinToString(". "))
        if (films.isNotEmpty()) Projection(films)
        else image(x.noeud, i.texte("image"), 1280)?.let { Image(it, "Image prise par la caméra", Modifier.fillMaxWidth().aspectRatio(it.width / it.height.toFloat()).clip(RoundedCornerShape(d(30, 16)))) }
        val lieu = LocalInterieure.current
        if (!i.oui("fini") && x.role == Role.TELEPHONE && Alarme.peutRegarder(x.docs, x.moi, x.noeud.appareil)) Bouton("Voir la caméra en direct", Modifier.fillMaxWidth(), actif = lieu.relie, icone = R.drawable.ic_oeil) { lieu.ouvrir(DIRECT) }
        when {
            ids.isEmpty() && !i.oui("fini") -> Note("Film en cours d’enregistrement…")
            ids.isEmpty() -> Note("Pas de film : la caméra était coupée ou indisponible.")
            arrives.size < ids.size -> Note("Film en cours de réception, ${arrives.size} morceaux sur ${ids.size}…")
        }
        if (films.isNotEmpty() && arrives.size == ids.size) Bouton("Partager le film", Modifier.fillMaxWidth(), icone = R.drawable.ic_envoyer) { partager(contexte, i, films) }
        if (films.isNotEmpty()) Note("Une fois partagé, le film se lit avec VLC ou sur un ordinateur.")
        Espace(10, 6)
        if (!Alarme.etat(x.docs).code) Note("Pour supprimer cet enregistrement, définissez d’abord un code dans les réglages de l’alarme.", couleur = c.discret)
        else if (!effacer) Bouton("Supprimer cet enregistrement", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { effacer = true }
        else {
            Note("Composez le code de l’alarme pour supprimer cet enregistrement. La suppression est notée au journal.", couleur = c.discret)
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(d(30, 16))).background(Color(0xFF122033)), Alignment.Center) { Pave { dire(x, OrdreAlarme.Effacer(i.id, it)) } }
            Bouton("Annuler", Modifier.fillMaxWidth()) { effacer = false }
        }
        Espace(20, 12)
    }

    /** Lit les morceaux à la suite, image et son. */
    @Composable
    private fun Projection(films: List<Film>) {
        var lit by remember { mutableStateOf(false) }
        var image by remember { mutableStateOf<ImageBitmap?>(null) }
        val premiere = films.first()
        LaunchedEffect(premiere) { if (image == null) image = withContext(Dispatchers.Default) { decoder(premiere.images.first()) } }
        LaunchedEffect(lit) {
            if (!lit) return@LaunchedEffect
            for (f in films) {
                val piste = bande(f)
                try {
                    val debut = System.currentTimeMillis()
                    piste?.play()
                    for ((n, o) in f.images.withIndex()) {
                        val du = debut + n * f.microsParImage / 1000L
                        if (System.currentTimeMillis() > du + 2 * f.microsParImage / 1000L) continue
                        val b = withContext(Dispatchers.Default) { decoder(o) }
                        delay((du - System.currentTimeMillis()).coerceAtLeast(0)); if (b != null) image = b
                    }
                    delay(f.microsParImage / 1000L)
                } finally { piste?.release() }
            }
            lit = false
        }
        Box(Modifier.fillMaxWidth().aspectRatio(premiere.largeur / premiere.hauteur.toFloat()).clip(RoundedCornerShape(d(30, 16))).background(Color.Black)) {
            image?.let { Image(it, "Film de la caméra", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        val secondes = films.sumOf { it.duree } / 1000
        Bouton(if (lit) "Arrêter" else "Lire le film, $secondes s", Modifier.fillMaxWidth(), fort = true, icone = if (lit) R.drawable.ic_arreter else R.drawable.ic_lire) { lit = !lit }
    }

    private fun decoder(o: ByteArray) = BitmapFactory.decodeByteArray(o, 0, o.size)?.asImageBitmap()

    private fun bande(f: Film): AudioTrack? = if (f.son.isEmpty()) null else runCatching {
        AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(Film.CADENCE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(f.son.size).build().apply { write(f.son, 0, f.son.size) }
    }.getOrNull()

    private fun partager(contexte: Context, i: Doc, films: List<Film>) {
        val quand = DateTimeFormatter.ofPattern("yyyy-MM-dd-HH-mm-ss").format(Instant.ofEpochMilli(i.nombre("quand")).atZone(ZoneId.systemDefault()))
        val fichier = File(contexte.cacheDir, "film").apply { deleteRecursively(); mkdirs() }.resolve("alarme-$quand.avi")
        runCatching {
            fichier.writeBytes(Film.reunir(films)!!.enAvi())
            val adresse = FileProvider.getUriForFile(contexte, "${contexte.packageName}.photo", fichier)
            contexte.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/x-msvideo").putExtra(Intent.EXTRA_STREAM, adresse).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    @Composable
    private fun Journal(x: Contexte) = Column(Modifier.defile(), Arrangement.spacedBy(d(18, 11))) {
        val lignes = Alarme.journal(x.docs)
        if (lignes.isEmpty()) Vide("Rien pour l’instant. Chaque activation, coupure et indice sera noté ici.")
        else Note("Gardé trois mois.")
        lignes.take(200).forEach { l ->
            Column { Corps(l.texte("texte")); Note(date(l.nombre("quand")).replaceFirstChar { it.uppercase() } + par(x, l.texte("qui"))) }
            Trait()
        }
        Espace(20, 12)
    }

    @Composable
    private fun Reglages(x: Contexte) = Column(Modifier.imePadding().defile(), Arrangement.spacedBy(d(20, 12))) {
        val e = Alarme.etat(x.docs); val r = Alarme.reglage(x.docs)
        if (x.role == Role.TELEPHONE && !x.configure) return@Column Vide("Un administrateur règle l’alarme.")
        var ouvert by remember { mutableStateOf(x.role == Role.TELEPHONE) }
        val mot = (LocalContext.current.applicationContext as? maison.app.Maison)?.motDePasse
        if (!ouvert && mot != null) return@Column PorteMotDePasse(x, mot) { ouvert = true }
        if (e.active) return@Column Vide("Les réglages se changent quand l’alarme est coupée.")
        fun change(n: ReglageAlarme) = dire(x, OrdreAlarme.Regler(n))
        Column {
            Coche(r.essai, { change(r.copy(essai = it)) }, Modifier.fillMaxWidth()) { Corps("Mode silencieux"); Note("La sirène ne sonne pas seule. À garder une semaine, le temps de compter les fausses alertes.") }
            Trait()
            Coche(r.camera, { change(r.copy(camera = it)) }, Modifier.fillMaxWidth()) { Corps("Caméra"); Note("Mouvements et film, seulement quand la maison est vide. À tourner vers l’intérieur, jamais vers la rue ou les voisins.") }
            Trait()
            Coche(r.micro, { change(r.copy(micro = it)) }, Modifier.fillMaxWidth()) { Corps("Micro"); Note("Bruit de verre brisé, et son des enregistrements. L’écoute reste sur l’écran central.") }
        }
        Titre("Sensibilité")
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(14, 8))) {
            listOf("Basse", "Moyenne", "Haute").forEachIndexed { i, nom -> Bouton(nom, Modifier.weight(1f), fort = r.sensibilite == i + 1) { change(r.copy(sensibilite = i + 1)) } }
        }
        Note("Moins sensible si un animal, un rideau ou des reflets déclenchent des alertes.")
        Titre("Code de l’écran central")
        Note(if (e.code) "Un code permet de couper l’alarme sur l’écran central. Il ne sert à rien d’autre." else "Sans code, l’alarme se coupe seulement depuis un téléphone de la maison. Un code de 4 à 8 chiffres permet de la couper aussi sur l’écran central.")
        var code by rememberSaveable { mutableStateOf("") }
        Champ(code, { v -> code = v.filter { it in '0'..'9' }.take(8) }, if (e.code) "Nouveau code" else "Code, 4 à 8 chiffres", Modifier.fillMaxWidth(), secret = true)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(14, 8))) {
            Bouton("Enregistrer", Modifier.weight(1f), fort = true, actif = Alarme.codeValable(code)) { dire(x, OrdreAlarme.Code(code)); code = "" }
            if (e.code) Bouton("Retirer", Modifier.weight(1f)) { dire(x, OrdreAlarme.Code(null)) }
        }
        val garde = if (x.role == Role.CENTRAL) (LocalContext.current.applicationContext as? maison.app.Maison)?.garde else null
        if (x.role == Role.CENTRAL) {
            Titre("Sirène")
            Note("Trois secondes au volume maximal.")
            Bouton("Essayer la sirène", Modifier.fillMaxWidth(), icone = R.drawable.ic_son) { garde?.essayerSirene() }
        }
        Espace(20, 12)
    }

    private val ALERTE: Color @Composable get() = if (maison.app.LocalNuit.current) Color(0xFFFFC98A) else Color(0xFF9A4B00)
}
