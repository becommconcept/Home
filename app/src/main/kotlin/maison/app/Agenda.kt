package maison.app

import maison.socle.Cle
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.concurrent.thread
import maison.regles.Agendas
import maison.socle.Noeud

/** Agendas de ce téléphone. Rien n'est partagé tant que la personne n'a pas coché un agenda. */
class AgendaTelephone(private val app: Context, private val noeud: () -> Noeud?, private val moi: () -> String?) {
    data class Agenda(val id: Long, val nom: String, val compte: String, val google: Boolean = false, val modifiable: Boolean = false, val principal: Boolean = false)

    private val prefs = app.getSharedPreferences("agenda", Context.MODE_PRIVATE)
    val choisis: Set<Long> get() = prefs.getStringSet("choisis", null).orEmpty().map(String::toLong).toSet()
    val cache: Boolean get() = prefs.getBoolean("cache", false)
    private var ecoute = false
    private companion object { const val GOOGLE = "com.google" }

    fun permis() = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun choisir(ids: Set<Long>, cache: Boolean) {
        prefs.edit().putStringSet("choisis", ids.map(Long::toString).toSet()).putBoolean("cache", cache).putBoolean("regle", true).apply()
        actualiser()
    }

    fun oublier() { suivi?.cancel(); prefs.edit().clear().apply() }

    private var suivi: Job? = null
    /** Reporte les rendez-vous de Maison dans l'agenda Google dès qu'ils changent, d'où qu'ils viennent. */
    fun suivre(n: Noeud) {
        suivi?.cancel()
        suivi = CoroutineScope(Dispatchers.Default).launch {
            n.docs.map { docs -> docs.values.filter { it.type == Agendas.COMMUN }.toSet() }.distinctUntilChanged().collectLatest { delay(500); actualiser() }
        }
    }

    fun agendas(): List<Agenda> = if (!permis()) emptyList() else runCatching {
        app.contentResolver.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE, Calendars.CALENDAR_ACCESS_LEVEL, Calendars.OWNER_ACCOUNT), null, null, null)?.use { q ->
            generateSequence { if (q.moveToNext()) Agenda(q.getLong(0), q.getString(1).orEmpty(), q.getString(2).orEmpty(), q.getString(3) == GOOGLE, q.getInt(4) >= Calendars.CAL_ACCESS_CONTRIBUTOR, q.getString(5) == q.getString(2)) else null }.toList()
        }
    }.getOrNull().orEmpty().sortedWith(compareBy({ !it.google }, { it.compte }, { !it.principal }, { it.nom.lowercase() }))

    /** Agenda Google partagé où écrire un rendez-vous, l'agenda principal de préférence. */
    fun ecriture(): Agenda? = agendas().filter { it.google && it.modifiable && it.id in choisis }.let { l -> l.firstOrNull { it.principal } ?: l.firstOrNull() }
    fun permisEcrire() = ContextCompat.checkSelfPermission(app, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Écrit dans l'agenda du téléphone ; Android l'envoie ensuite à Google. Faux si l'écriture n'a pas été possible. */
    fun ajouter(agenda: Long, titre: String, debut: Long, fin: Long, entier: Boolean, lieu: String, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        inserer(agenda, Agendas.Evenement(titre, debut, fin, entier, lieu), zone).also { if (it != null) actualiser() } != null

    private fun inserer(agenda: Long, e: Agendas.Evenement, zone: ZoneId): Long? = runCatching {
        app.contentResolver.insert(Events.CONTENT_URI, valeurs(e, zone).apply { put(Events.CALENDAR_ID, agenda) })?.let(ContentUris::parseId)
    }.getOrNull()

    /** Android note les journées entières à minuit en temps universel. */
    private fun ms(t: Long, entier: Boolean, zone: ZoneId) = if (entier) Instant.ofEpochMilli(t).atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() else t

    private fun valeurs(e: Agendas.Evenement, zone: ZoneId) = ContentValues().apply {
        put(Events.TITLE, e.titre.trim()); put(Events.EVENT_LOCATION, e.lieu.trim())
        put(Events.DTSTART, ms(e.debut, e.entier, zone)); put(Events.DTEND, ms(e.fin, e.entier, zone))
        put(Events.ALL_DAY, if (e.entier) 1 else 0); put(Events.EVENT_TIMEZONE, if (e.entier) "UTC" else zone.id)
    }

    /**
     * Rendez-vous de Maison déjà reportés dans Google pour une personne : identifiant de Maison, puis numéro dans l'agenda du téléphone et contenu reporté.
     * Un numéro négatif désigne un rendez-vous que la personne avait déjà noté elle-même : il est tenu à jour, jamais effacé.
     */
    private fun reports(profil: String) = "report/$profil/".let { debut ->
        prefs.all.filterKeys { it.startsWith(debut) }.map { (k, v) -> k.removePrefix(debut) to ("$v".substringBefore('|').toLong() to "$v".substringAfter('|')) }.toMap()
    }

    /** Met l'agenda Google de cette personne d'accord avec les rendez-vous de Maison qui la concernent, ou qui concernent toute la maison. */
    private fun reporter(n: Noeud, profil: String, zone: ZoneId, maintenant: Long) {
        if (!permis() || !permisEcrire()) return
        val docs = n.docs.value
        val miens = Agendas.communs(Agendas.tous(docs)).filter { Agendas.concerne(it, profil) }.associateBy { it.id!! }
        val faits = reports(profil)
        fun noter(id: String, numero: Long, contenu: String) = prefs.edit().putString("report/$profil/$id", "$numero|$contenu").apply()
        faits.forEach { (id, fait) ->
            // Une donnée absente n'est peut-être pas encore arrivée : seul un vrai retrait efface dans Google.
            if (id in miens || Cle(Agendas.COMMUN, id) !in docs) return@forEach
            val efface = fait.first < 0 || runCatching { app.contentResolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, fait.first), null, null) }.isSuccess
            if (efface) prefs.edit().remove("report/$profil/$id").apply()
        }
        val cible = ecriture() ?: return
        miens.forEach { (id, e) ->
            val contenu = listOf(e.debut, e.fin, e.entier, e.titre.trim(), e.lieu.trim()).joinToString("|")
            val fait = faits[id]
            if (fait == null) {
                if (e.fin <= maintenant) return@forEach
                (dejaNote(cible.id, e, zone)?.let { -it } ?: inserer(cible.id, e, zone))?.let { noter(id, it, contenu) }
            } else if (fait.second != contenu && runCatching { app.contentResolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, Math.abs(fait.first)), valeurs(e, zone), null, null) }.isSuccess) noter(id, fait.first, contenu)
        }
    }

    /** Même titre au même moment : la personne l'avait déjà dans son agenda. */
    private fun dejaNote(agenda: Long, e: Agendas.Evenement, zone: ZoneId): Long? = runCatching {
        app.contentResolver.query(
            Events.CONTENT_URI, arrayOf(Events._ID, Events.TITLE), "${Events.CALENDAR_ID} = ? AND ${Events.DTSTART} = ? AND ${Events.DELETED} = 0",
            arrayOf("$agenda", "${ms(e.debut, e.entier, zone)}"), null,
        )?.use { q -> generateSequence { if (q.moveToNext()) q.getLong(0) to q.getString(1).orEmpty() else null }.firstOrNull { it.second.trim().equals(e.titre.trim(), true) }?.first }
    }.getOrNull()

    /** Ouvre l'application d'agenda au bon jour : c'est là que se modifie un rendez-vous personnel. */
    fun ouvrir(c: Context, quand: Long) = runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").also { ContentUris.appendId(it, quand) }.build()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    /** Sans effet si la personne n'a jamais rien réglé. */
    fun actualiser() {
        if (!prefs.getBoolean("regle", false)) return
        suivre()
        thread(name = "agenda", isDaemon = true) { synchronized(this) { runCatching { partager(ZoneId.systemDefault(), System.currentTimeMillis()) } } }
    }

    internal fun partager(zone: ZoneId, maintenant: Long) {
        val n = noeud() ?: return
        val profil = moi() ?: return
        reporter(n, profil, zone, maintenant)
        Agendas.relier(n, profil, permisEcrire() && ecriture() != null)
        val evenements = if (choisis.isEmpty() || !permis()) emptyList() else lire(zone, maintenant) ?: return
        Agendas.partager(n, profil, evenements, cache)
    }

    /** Nul si l'agenda n'a pas pu être lu : ce qui est déjà partagé reste. */
    private fun lire(zone: ZoneId, maintenant: Long): List<Agendas.Evenement>? {
        val debut = Instant.ofEpochMilli(maintenant).atZone(zone).toLocalDate()
        fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, ms(debut)); ContentUris.appendId(it, ms(debut.plusDays(Agendas.JOURS))) }.build()
        val colonnes = arrayOf(Instances.CALENDAR_ID, Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.EVENT_LOCATION, Instances.STATUS, Instances.SELF_ATTENDEE_STATUS, Instances.EVENT_ID)
        val voulus = choisis
        // Ceux qui viennent de Maison y sont déjà.
        val reportes = moi()?.let { p -> reports(p).values.map { Math.abs(it.first) }.toSet() }.orEmpty()
        return app.contentResolver.query(uri, colonnes, null, null, null)?.use { q ->
            buildList {
                while (q.moveToNext()) {
                    if (q.getLong(0) !in voulus || q.getInt(6) == Events.STATUS_CANCELED && !q.isNull(6) || q.getInt(7) == 2 || q.getLong(8) in reportes) continue // 2 : invitation refusée
                    val entier = q.getInt(4) == 1
                    // Android note les journées entières à minuit en temps universel.
                    fun jour(ms: Long) = if (entier) ms(Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC).toLocalDate()) else ms
                    add(Agendas.Evenement(q.getString(1).orEmpty().ifBlank { "Sans titre" }, jour(q.getLong(2)), jour(q.getLong(3)), entier, q.getString(5).orEmpty()))
                }
            }
        }
    }

    private fun suivre() {
        if (ecoute || !permis()) return
        ecoute = true
        app.contentResolver.registerContentObserver(Events.CONTENT_URI, true, object : ContentObserver(Handler(Looper.getMainLooper())) {
            private val rappel = Runnable { actualiser() }
            private val attente = Handler(Looper.getMainLooper())
            // Une synchronisation change des dizaines de rendez-vous d'un coup.
            override fun onChange(propre: Boolean) { attente.removeCallbacks(rappel); attente.postDelayed(rappel, 3_000) }
        })
    }
}

@Composable
fun ReglagesAgenda(x: Contexte, fermer: () -> Unit) {
    val agenda = (LocalContext.current.applicationContext as? Maison)?.agenda ?: return
    BackHandler(onBack = fermer)
    var permis by remember { mutableStateOf(agenda.permis() && agenda.permisEcrire()) }
    var refuse by remember { mutableStateOf(false) }
    val accord = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permis = agenda.permis() && agenda.permisEcrire(); refuse = !permis }
    if (!permis) Column(verticalArrangement = Arrangement.spacedBy(d(20, 12))) {
        Titre("Relier mon agenda Google")
        Corps("L’application lit l’agenda Google déjà présent sur ce téléphone, sans autre mot de passe. Vous choisirez ensuite quels agendas la maison peut voir. Rien n’est partagé avant votre choix. Ensuite, les rendez-vous notés dans Maison pour vous ou pour toute la maison s’ajoutent d’eux-mêmes à votre agenda Google.", graisse = 500)
        if (refuse) Note("Android a refusé l’accès. Vous pouvez l’autoriser dans les réglages du téléphone : Applications, Maison, Autorisations, Agenda.")
        Bouton("Autoriser l’accès à l’agenda", Modifier.fillMaxWidth(), fort = true) { accord.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) }
        Bouton("Retour", Modifier.fillMaxWidth(), clic = fermer)
    } else PartageAgenda(remember { agenda.agendas() }, agenda.choisis, agenda.cache, fermer, agenda::choisir)
}

@Composable
fun PartageAgenda(agendas: List<AgendaTelephone.Agenda>, depart: Set<Long>, cacheDepart: Boolean, fermer: () -> Unit, change: (Set<Long>, Boolean) -> Unit) {
    var choisis by remember { mutableStateOf(depart) }
    var cache by remember { mutableStateOf(cacheDepart) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(18, 10))) {
        Titre("Agendas à montrer dans mon onglet")
        if (agendas.none { it.google }) Vide("Aucun agenda Google sur ce téléphone. Dans les réglages d’Android, ouvrez « Comptes », ajoutez votre compte Google et activez la synchronisation de l’agenda.")
        Column {
            agendas.forEach { a ->
                Trait()
                Coche(a.id in choisis, { choisis = if (it) choisis + a.id else choisis - a.id; change(choisis, cache) }, Modifier.fillMaxWidth()) {
                    Corps(if (a.google && a.principal) "Mon agenda Google" else a.nom); if (a.compte != a.nom || a.google && a.principal) Note(a.compte)
                }
            }
        }
        Titre("Ce que la maison voit")
        Coche(cache, { cache = it; change(choisis, it) }, Modifier.fillMaxWidth()) { Corps("Seulement « Occupé »"); Note("Les titres et les lieux restent sur ce téléphone.") }
        Note("Les ${Agendas.JOURS} prochains jours sont partagés et mis à jour tout seuls. Décocher un agenda le retire de la maison.")
        Bouton("Terminé", Modifier.fillMaxWidth(), fort = true, clic = fermer)
        Espace(20, 12)
    }
}
