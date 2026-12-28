package maison.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import java.io.File
import java.io.FileNotFoundException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import maison.regles.Alertes
import maison.regles.SauvegardeAnniversaires
import maison.regles.SauvegardeAnniversaires.Copie
import maison.socle.Noeud

/**
 * Sauvegarde mensuelle des anniversaires dans un fichier de Google Drive, choisi une fois par un administrateur.
 * Le fichier passe par le sélecteur d'Android et l'application Drive de l'appareil : ni mot de passe, ni compte développeur.
 */
class SauvegardeDrive(private val app: Context, private val noeud: () -> Noeud?, private val nomAppareil: () -> String) {
    private val prefs = app.getSharedPreferences("sauvegarde", Context.MODE_PRIVATE)
    /** Copies déjà faites. Gardées ici aussi : une lecture manquée dans Drive ne doit pas effacer les mois précédents. */
    private val local = File(app.filesDir, "anniversaires.json")
    val fichier: Uri? get() = prefs.getString("fichier", null)?.let(Uri::parse)
    private val derniere get() = prefs.getLong("derniere", 0)
    private var ronde: Job? = null

    /** Vérifie tout de suite, puis chaque heure, si un mois est passé. */
    fun suivre() {
        ronde?.cancel()
        ronde = CoroutineScope(Dispatchers.IO).launch { while (true) { runCatching { verifier(System.currentTimeMillis()) }; delay(3_600_000) } }
    }

    @Synchronized
    internal fun verifier(maintenant: Long, zone: ZoneId = ZoneId.systemDefault()) {
        val n = noeud() ?: return
        if (fichier == null) return
        // Un autre appareil a pris le relais.
        SauvegardeAnniversaires.suivi(n.docs.value).appareil?.let { if (it != n.appareil) { detacher(); Alertes.resoudre(n, ALERTE); return } }
        if (!SauvegardeAnniversaires.due(derniere, maintenant, zone)) return
        // Rien à sauvegarder : une copie vide ne doit pas pousser les bonnes dehors.
        if (SauvegardeAnniversaires.lignes(n.docs.value).isEmpty() || sauver(maintenant, zone)) return
        // Un appareil hors ligne une heure ou deux n'est pas un problème.
        val premier = prefs.getLong("echec", 0).takeIf { it > 0 } ?: maintenant.also { prefs.edit().putLong("echec", it).apply() }
        if (maintenant - premier >= PATIENCE) Alertes.signaler(n, ALERTE, "Les anniversaires ne sont plus sauvegardés dans le Drive. À relier de nouveau dans Agenda, Anniversaires.", maintenant)
    }

    /** Faux si Drive n'a pas accepté le fichier : la copie précédente y reste. */
    @Synchronized
    internal fun sauver(maintenant: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val n = noeud() ?: return false
        val uri = fichier ?: return false
        val anciennes = runCatching { SauvegardeAnniversaires.lire(local.readText()) }.getOrNull().orEmpty()
        val copies = SauvegardeAnniversaires.ajouter(anciennes, Copie(maintenant, SauvegardeAnniversaires.lignes(n.docs.value)), zone)
        if (!deposer(uri, SauvegardeAnniversaires.ecrire(copies))) return false
        runCatching { local.writeText(SauvegardeAnniversaires.ecrire(copies)) }
        prefs.edit().putLong("derniere", maintenant).remove("echec").apply()
        SauvegardeAnniversaires.fait(n, maintenant)
        Alertes.resoudre(n, ALERTE)
        return true
    }

    /**
     * Selon la version de Drive, un mode d'écriture peut laisser la fin de l'ancien contenu : on relit pour l'écarter.
     * Une relecture en retard ou impossible n'est pas un échec, car Drive envoie le fichier plus tard.
     */
    private fun deposer(uri: Uri, texte: String) = listOf("wt", "rwt", "w").any { mode ->
        runCatching {
            (app.contentResolver.openOutputStream(uri, mode) ?: throw FileNotFoundException()).use { it.write(texte.toByteArray()) }
            runCatching { contenu(uri) }.getOrNull()?.let { it.length > texte.length && it.startsWith(texte) } != true
        }.getOrDefault(false)
    }

    private fun contenu(uri: Uri): String = (app.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()).use { flux ->
        val octets = flux.readNBytesMax(LIMITE + 1)
        require(octets.size <= LIMITE)
        octets.decodeToString()
    }

    /** `readNBytes` manque avant Android 13. */
    private fun java.io.InputStream.readNBytesMax(max: Int): ByteArray {
        val sortie = java.io.ByteArrayOutputStream(); val bloc = ByteArray(8192)
        while (sortie.size() < max) { val lu = read(bloc, 0, minOf(bloc.size, max - sortie.size())); if (lu < 0) break; sortie.write(bloc, 0, lu) }
        return sortie.toByteArray()
    }

    /** Retient le fichier que l'administrateur vient de créer et y fait la première sauvegarde. Rend un problème à montrer, ou nul. */
    @Synchronized
    internal fun lier(uri: Uri, maintenant: Long): String? {
        val n = noeud() ?: return "La maison n’est pas encore prête. Réessayez dans un instant."
        if (uri.authority !in DRIVE) {
            // Le fichier vide vient d'être créé au mauvais endroit : il ne sert à personne.
            runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
            return "Cet endroit n’est pas dans Google Drive. Recommencez et choisissez « Drive » dans le menu en haut à gauche."
        }
        if (runCatching { app.contentResolver.takePersistableUriPermission(uri, DROITS) }.isFailure) return "Google Drive n’a pas donné l’accès durable à ce fichier. Mettez l’application Drive à jour, puis recommencez."
        fichier?.takeIf { it != uri }?.let(::rendre)
        prefs.edit().putString("fichier", uri.toString()).remove("derniere").remove("echec").apply()
        SauvegardeAnniversaires.relier(n, nomAppareil())
        if (SauvegardeAnniversaires.lignes(n.docs.value).isEmpty()) return null
        return if (sauver(maintenant)) null else "Le fichier est choisi, mais Drive ne répond pas. Maison réessaiera toute seule chaque heure."
    }

    fun arreter() { noeud()?.let { SauvegardeAnniversaires.arreter(it); Alertes.resoudre(it, ALERTE) }; detacher() }

    /** Cet appareil quitte la maison : il ne garde ni l'accès ni les copies. */
    fun oublier() { ronde?.cancel(); arreter(); local.delete() }

    private fun detacher() { fichier?.let(::rendre); prefs.edit().clear().apply() }
    private fun rendre(uri: Uri) { runCatching { app.contentResolver.releasePersistableUriPermission(uri, DROITS) } }

    /** Nul si le fichier est illisible ou n'est pas une sauvegarde de Maison. */
    fun lire(uri: Uri): List<Copie>? = runCatching { SauvegardeAnniversaires.lire(contenu(uri)) }.getOrNull()?.takeIf { it.isNotEmpty() }

    internal companion object {
        const val ALERTE = "sauvegarde-anniversaires"
        const val PATIENCE = 2 * 86_400_000L
        const val LIMITE = 5_000_000
        const val DROITS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val DRIVE = setOf("com.google.android.apps.docs.storage", "com.google.android.apps.docs.storage.legacy")
    }
}

private val DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH)
private fun date(ms: Long) = DATE.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
private fun nombre(n: Int, un: String, plusieurs: String) = if (n == 1) "1 $un" else "$n $plusieurs"
private fun anniversaires(n: Int) = nombre(n, "anniversaire", "anniversaires")

/** Une ligne pour la liste des anniversaires. */
fun resumeSauvegarde(x: Contexte): String {
    val s = SauvegardeAnniversaires.suivi(x.docs)
    val quand = s.quand
    return when {
        s.appareil == null -> if (quand == null) "Pas encore en place" else "Arrêtée. Dernière copie le ${date(quand)}"
        quand == null -> "En place, première copie à venir"
        else -> "Dernière copie le ${date(quand)}, la prochaine le ${DATE.format(SauvegardeAnniversaires.prochaine(quand, ZoneId.systemDefault()))}"
    }
}

@Composable
fun PageSauvegarde(x: Contexte, service: SauvegardeDrive?, fermer: () -> Unit) {
    var ouvert by remember { mutableStateOf(x.configure) }
    var copies by remember { mutableStateOf<List<Copie>?>(null) }
    BackHandler { if (copies != null) copies = null else fermer() }
    Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
        val lues = copies
        if (!ouvert) { ChoixAdmin(x) { ouvert = true }; Bouton("Retour", Modifier.fillMaxWidth(), clic = fermer) }
        else if (lues != null) Importation(x, lues) { copies = null }
        else Sauvegarde(x, service, { copies = it }, fermer)
        Espace(20, 12)
    }
}

@Composable
private fun Sauvegarde(x: Contexte, service: SauvegardeDrive?, lues: (List<Copie>) -> Unit, fermer: () -> Unit) {
    val portee = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var occupe by remember { mutableStateOf(false) }
    var arreter by remember { mutableStateOf(false) }
    val suivi = SauvegardeAnniversaires.suivi(x.docs)
    val ici = suivi.appareil == x.noeud.appareil && service?.fichier != null
    fun travailler(action: suspend () -> String?) { if (!occupe) { occupe = true; message = null; portee.launch { try { message = action() } finally { occupe = false } } } }
    fun importer(uri: Uri) = travailler {
        val recu = withContext(Dispatchers.IO) { service?.lire(uri) }
        if (recu == null) "Ce fichier n’est pas une sauvegarde des anniversaires de Maison, ou il est illisible pour l’instant." else { lues(recu); null }
    }
    val creation = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) travailler { withContext(Dispatchers.IO) { service?.lier(uri, System.currentTimeMillis()) } ?: "La sauvegarde est en place." }
    }
    val ouverture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) importer(uri) }
    fun lancer(action: () -> Unit) { runCatching(action).onFailure { message = "Cet appareil ne sait pas choisir un fichier." } }

    Titre("Sauvegarde dans le Drive")
    Corps(
        when {
            suivi.appareil == null -> "Maison copie les anniversaires dans un fichier de votre Google Drive, une fois par mois, et garde les ${SauvegardeAnniversaires.GARDEES} dernières copies. Choisissez « Drive » dans la fenêtre qui s’ouvre, puis « Enregistrer »."
            ici -> "Cet appareil copie les anniversaires dans votre Google Drive une fois par mois et garde les ${SauvegardeAnniversaires.GARDEES} dernières copies."
            else -> "La copie mensuelle est faite par ${suivi.nom.ifEmpty { "un autre appareil" }}."
        }, graisse = 500,
    )
    Note(resumeSauvegarde(x))
    message?.let { Corps(it, couleur = c.info) }
    if (occupe) Note("Un instant…")
    val creer = { lancer { creation.launch("Maison - anniversaires.json") } }
    if (ici) Bouton("Sauvegarder maintenant", Modifier.fillMaxWidth(), fort = true, actif = !occupe) {
        travailler { if (withContext(Dispatchers.IO) { service!!.sauver(System.currentTimeMillis()) }) "Les anniversaires sont sauvegardés." else "Google Drive ne répond pas, ou le fichier n’existe plus. S’il a été supprimé, choisissez un nouveau fichier." }
    } else Bouton(if (suivi.appareil == null) "Mettre en place la sauvegarde" else "Sauvegarder plutôt depuis cet appareil", Modifier.fillMaxWidth(), fort = suivi.appareil == null, actif = !occupe, clic = creer)
    Trait()
    Titre("Importer des anniversaires")
    Corps("Vous verrez ce qui change avant de valider. Rien n’est effacé.", graisse = 500)
    if (ici) Bouton("Reprendre depuis ma sauvegarde", Modifier.fillMaxWidth(), actif = !occupe) { service?.fichier?.let(::importer) }
    // Selon l'appareil qui l'a déposé, Drive range un fichier JSON sous des types différents.
    Bouton("Choisir un fichier dans le Drive", Modifier.fillMaxWidth(), actif = !occupe) { lancer { ouverture.launch(arrayOf("*/*")) } }
    if (ici) {
        Trait()
        Bouton("Choisir un nouveau fichier de sauvegarde", Modifier.fillMaxWidth(), actif = !occupe, clic = creer)
        Bouton("Arrêter la sauvegarde", Modifier.fillMaxWidth(), actif = !occupe) { arreter = true }
    }
    Bouton("Retour", Modifier.fillMaxWidth(), clic = fermer)
    if (arreter) Confirmer("Arrêter la sauvegarde ?", "Le fichier et ses copies restent dans votre Drive.", "Arrêter", { arreter = false }) { service?.arreter() }
}

@Composable
private fun Importation(x: Contexte, copies: List<Copie>, fermer: () -> Unit) {
    var choix by remember { mutableStateOf(0) }
    var remplacer by remember { mutableStateOf(false) }
    var fini by remember { mutableStateOf<String?>(null) }
    fini?.let { Titre("Importation terminée"); Corps(it, graisse = 500); return Bouton("Terminé", Modifier.fillMaxWidth(), fort = true, clic = fermer) }
    val copie = copies[choix]
    val ecart = SauvegardeAnniversaires.comparer(x.docs, copie)
    Titre("Quelle copie importer ?")
    Column {
        copies.forEachIndexed { i, k -> Trait(); Coche(i == choix, { choix = i; remplacer = false }, Modifier.fillMaxWidth()) { Corps("Copie du ${date(k.quand)}"); Note(anniversaires(k.anniversaires.size)) } }
    }
    Carte(Modifier.fillMaxWidth()) {
        Corps(if (ecart.absents.isEmpty()) "Aucun anniversaire à ajouter" else "${anniversaires(ecart.absents.size)} à ajouter", graisse = 700)
        ecart.absents.forEach { Note("${it.nom}, ${jour(it)}") }
        if (ecart.identiques > 0) Note("Déjà dans Maison : ${ecart.identiques}")
    }
    if (ecart.differents.isNotEmpty()) Carte(Modifier.fillMaxWidth()) {
        Corps("${nombre(ecart.differents.size, "anniversaire différent", "anniversaires différents")} de la copie", graisse = 700)
        ecart.differents.forEach { (actuel, l) -> Note("${actuel.nom}, ${jour(actuel)}. Dans la copie : ${l.nom}, ${jour(l)}") }
        Coche(remplacer, { remplacer = it }, Modifier.fillMaxWidth()) { Corps("Reprendre ceux de la copie"); Note("Sinon, Maison garde les siens.") }
    }
    val utile = ecart.absents.isNotEmpty() || remplacer
    Bouton("Importer", Modifier.fillMaxWidth(), fort = true, actif = utile) {
        val fait = SauvegardeAnniversaires.importer(x.noeud, copie, remplacer)
        fini = listOfNotNull(
            "${nombre(fait.absents.size, "anniversaire ajouté", "anniversaires ajoutés")}.".takeIf { fait.absents.isNotEmpty() },
            "${nombre(fait.differents.size, "anniversaire repris", "anniversaires repris")} de la copie.".takeIf { remplacer && fait.differents.isNotEmpty() },
        ).joinToString(" ")
    }
    Bouton("Annuler", Modifier.fillMaxWidth(), clic = fermer)
}

private val JOUR = DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH)
/** 2024 est bissextile : le 29 février s'y écrit. */
private fun jour(l: SauvegardeAnniversaires.Ligne) = JOUR.format(LocalDate.of(2024, l.mois, l.jour)) + l.annee?.let { " $it" }.orEmpty()
