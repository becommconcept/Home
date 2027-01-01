package maison.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import maison.regles.Alarme
import maison.regles.MisesAJour
import maison.regles.Proposition
import maison.socle.Arrivee
import maison.socle.Central
import maison.socle.Cle
import maison.socle.Noeud

/** Fichier d'installation choisi par un administrateur, pas encore proposé. */
data class Choisi(val fichier: String, val taille: Long, val code: Long, val version: String)

/** Ce que cet appareil est en train de faire. `demandee` : proposition que la personne a acceptée d'installer. */
data class EtatMaj(val demandee: String? = null, val installation: Boolean = false, val erreur: String? = null)

/** Mises à jour de l'application sur cet appareil : préparation par un administrateur, réception, contrôle et installation. */
class MisesAJourApp(private val app: Maison, private val code: Long = BuildConfig.VERSION_CODE.toLong(), private val lire: (File) -> PackageInfo? = { archive(app, it) }) {
    private val prefs = app.getSharedPreferences("maj", Context.MODE_PRIVATE)
    private val portee = CoroutineScope(Dispatchers.IO)
    private val fil = Handler(Looper.getMainLooper())
    private var suivi: Job? = null
    private var noeud: Noeud? = null
    /** Fichier préparé ici, gardé jusqu'à ce que sa proposition soit revenue de l'écran central. */
    @Volatile private var mien: String? = null
    /** Une copie est en cours : rien ne doit être effacé. */
    @Volatile private var copie = false

    private val _etat = MutableStateFlow(EtatMaj())
    val etat: StateFlow<EtatMaj> = _etat.asStateFlow()
    private val _choisi = MutableStateFlow<Choisi?>(null)
    val choisi: StateFlow<Choisi?> = _choisi.asStateFlow()
    private val _report = MutableStateFlow(prefs.getString("report", null) to prefs.getLong("quand", 0))

    /** Proposition remise à plus tard, et quand. */
    val report: StateFlow<Pair<String?, Long>> = _report.asStateFlow()

    fun suivre(n: Noeud) {
        arreter()
        noeud = n
        suivi = portee.launch {
            launch { combine(n.docs, app.moi) { docs, moi -> docs[Cle(MisesAJour.INSTALLEE, n.appareil)] to moi }.distinctUntilChanged().collect { (_, moi) -> MisesAJour.declarer(n, code, BuildConfig.VERSION_NAME, moi) } }
            if (n is Central) launch { n.appareils.collect { MisesAJour.tenirListe(n, it) } }
            launch { combine(n.docs.map(MisesAJour::courante).distinctUntilChanged(), n.paquets.presents, choisi) { p, _, _ -> p }.collect { p -> runCatching { avancer(n, p) } } }
            launch { n.paquets.arrivee.collect { a -> if (a != null) arrivee(n, a) } }
        }
    }

    fun arreter() { suivi?.cancel(); noeud = null; _etat.value = EtatMaj(); _choisi.value = null }

    internal fun avancer(n: Noeud, p: Proposition?) {
        val demandee = _etat.value.demandee
        if (demandee != null && demandee != p?.id) renoncer()
        // Un fichier qui ne sert plus libère sa place. L'écran central garde celui qu'il distribue, et l'administrateur le sien tant qu'il n'est pas arrivé.
        val utile = p?.takeIf { n is Central || it.code > code || it.source == n.appareil && !it.prete && it.refus == null }?.fichier
        if (p != null && p.fichier == mien && _choisi.value == null) mien = null
        if (!copie) n.paquets.garder(setOfNotNull(utile, mien))
        if (p == null) return
        val fichier = n.paquets.lire(p.fichier)
        when {
            n is Central && !p.prete && p.refus == null -> when {
                fichier != null -> MisesAJour.controler(n, p, defaut(fichier, p.code))
                p.source == Central.ID -> MisesAJour.controler(n, p, "Le fichier n’est plus sur l’écran central.")
                n.paquets.place < p.taille * 3 -> MisesAJour.controler(n, p, PLACE)
                else -> n.reclamer(p.fichier, p.taille, p.source)
            }
            fichier != null && _etat.value.demandee == p.id && !_etat.value.installation -> fil.post(::reprendre)
        }
    }

    private fun arrivee(n: Noeud, a: Arrivee) {
        if (!a.echec) return
        val p = MisesAJour.courante(n.docs.value)?.takeIf { it.fichier == a.id } ?: return
        if (n is Central && !p.prete) MisesAJour.controler(n, p, "Le fichier n’est pas arrivé entier sur l’écran central.")
        else if (_etat.value.demandee != null) _etat.value = EtatMaj(erreur = "Le fichier n’est pas arrivé entier. Réessayez.")
    }

    // Côté administrateur

    /** Lit le fichier choisi. Rend la raison s'il ne convient pas. À appeler hors du fil principal. */
    fun choisir(uri: Uri): String? = preparer { app.contentResolver.openInputStream(uri) }

    /** Propose la version déjà installée ici : Android garde son fichier d'installation. */
    fun choisirLaMienne(): String? = preparer { File(app.applicationInfo.sourceDir).inputStream() }

    internal fun preparer(ouvrir: () -> InputStream?): String? {
        val n = noeud ?: return ILLISIBLE
        copie = true
        try { return ranger(n, ouvrir) } finally { copie = false; avancer(n, MisesAJour.courante(n.docs.value)) }
    }

    private fun ranger(n: Noeud, ouvrir: () -> InputStream?): String? {
        oublierChoix()
        val id = runCatching { ouvrir()?.use(n.paquets::ajouter) }.getOrNull() ?: return ILLISIBLE
        val fichier = n.paquets.lire(id) ?: return ILLISIBLE
        val refus = defaut(fichier, null)
            ?: "Cette version est plus ancienne que celle de l’écran central.".takeIf { PackageInfoCompat.getLongVersionCode(lire(fichier)!!) < MisesAJour.codeCentral(n.docs.value) }
        if (refus != null) return refus
        val infos = lire(fichier)!!
        mien = id
        _choisi.value = Choisi(id, fichier.length(), PackageInfoCompat.getLongVersionCode(infos), infos.versionName.orEmpty())
        return null
    }

    fun proposer(note: String) {
        val c = _choisi.value ?: return
        val n = noeud ?: return
        MisesAJour.proposer(n, c.fichier, c.taille, c.code, c.version, note, System.currentTimeMillis())
        _choisi.value = null
    }

    fun oublierChoix() { mien = null; _choisi.value = null }

    // Installation

    fun plusTard(p: Proposition, maintenant: Long = System.currentTimeMillis()) {
        prefs.edit().putString("report", p.id).putLong("quand", maintenant).apply()
        _report.value = p.id to maintenant
        renoncer()
    }

    fun renoncer() {
        noeud?.paquets?.renoncer()
        if (_etat.value.installation) app.packageManager.packageInstaller.run { mySessions.forEach { s -> runCatching { abandonSession(s.sessionId) } } }
        _etat.value = EtatMaj()
    }

    /** Raison de ne pas installer maintenant : l'application s'arrête quelques secondes pendant l'installation. */
    private fun empechement(n: Noeud): String? = when {
        n is Central && Alarme.etat(n.docs.value).active -> "L’alarme est active. Coupez-la avant d’installer."
        app.telephonie.etat.value != null -> "Un appel est en cours. Réessayez quand il sera fini."
        else -> null
    }

    fun installer(p: Proposition) {
        val n = noeud ?: return
        val erreur = empechement(n) ?: PLACE.takeIf { n.paquets.place < p.taille * 2 }
        if (erreur != null) { _etat.value = EtatMaj(erreur = erreur); return }
        _etat.value = EtatMaj(demandee = p.id)
        if (n.paquets.lire(p.fichier) != null) reprendre() else n.reclamer(p.fichier, p.taille, Central.ID)
    }

    /** Lance l'installation acceptée dès que le fichier est là et que l'application est affichée : Android peut demander une confirmation. */
    fun reprendre() {
        val n = noeud ?: return
        val p = MisesAJour.courante(n.docs.value)?.takeIf { it.id == _etat.value.demandee } ?: return
        val fichier = n.paquets.lire(p.fichier) ?: return
        if (!app.devant || _etat.value.installation) return
        empechement(n)?.let { _etat.value = EtatMaj(erreur = it); return }
        _etat.update { it.copy(installation = true) }
        portee.launch {
            val erreur = defaut(fichier, p.code) ?: runCatching { confier(fichier, p.code) }.exceptionOrNull()?.let { "Android n’a pas pu ouvrir le fichier. Réessayez." }
            if (erreur != null) _etat.value = EtatMaj(erreur = erreur)
        }
    }

    private fun confier(fichier: File, nouveau: Long) {
        val installateur = app.packageManager.packageInstaller
        installateur.mySessions.forEach { s -> runCatching { installateur.abandonSession(s.sessionId) } }
        val reglage = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(fichier.length())
            // Android 12 et plus : une application qui se met à jour elle-même peut se passer de confirmation. Android reste libre de la demander.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val numero = installateur.createSession(reglage)
        installateur.openSession(numero).use { s ->
            s.openWrite("maison.apk", 0, fichier.length()).use { sortie -> fichier.inputStream().use { it.copyTo(sortie) }; s.fsync(sortie) }
            prefs.edit().putLong("lancee", nouveau).commit()
            val retour = PendingIntent.getBroadcast(app, numero, Intent(app, RetourInstallation::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(retour.intentSender)
        }
    }

    internal fun retour(i: Intent) {
        when (val statut = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val demande = IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java)
                if (demande == null || runCatching { app.startActivity(demande.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) _etat.value = EtatMaj(erreur = "Android n’a pas pu afficher sa demande. Réessayez.")
            }
            PackageInstaller.STATUS_SUCCESS -> _etat.value = EtatMaj()
            else -> _etat.value = EtatMaj(erreur = raison(statut))
        }
    }

    /** Raison de ne pas installer ce fichier. Android refuserait aussi une autre signature, mais sans l'expliquer. */
    private fun defaut(fichier: File, attendu: Long?): String? {
        val infos = lire(fichier) ?: return "Ce fichier n’est pas une application Android."
        if (infos.packageName != app.packageName) return "Ce fichier n’est pas l’application Maison."
        val siennes = signatures(infos)
        if (siennes.isNotEmpty() && siennes != signatures(app.packageManager.getPackageInfo(app.packageName, SIGNATURES))) return "Ce fichier n’a pas la signature de la famille : il ne s’installerait pas."
        if (attendu != null && PackageInfoCompat.getLongVersionCode(infos) != attendu) return "Ce fichier ne contient pas la version annoncée."
        return null
    }

    /** Après une mise à jour lancée d'ici, l'application s'est fermée : l'écran central revient seul s'il y est autorisé, sinon une notification l'annonce. */
    fun terminee() {
        if (prefs.getLong("lancee", 0) != code) return
        prefs.edit().remove("lancee").apply()
        val ouvrir = Intent(app, Principale::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (noeud is Central && Natives.permis(app) && runCatching { app.startActivity(ouvrir) }.isSuccess) return
        val systeme = app.getSystemService(NotificationManager::class.java)
        systeme.createNotificationChannel(NotificationChannel(CANAL, "Mises à jour", NotificationManager.IMPORTANCE_DEFAULT))
        systeme.notify(
            CANAL, 1,
            NotificationCompat.Builder(app, CANAL).setSmallIcon(R.drawable.ic_maison).setContentTitle("Maison est à jour").setContentText("Version ${BuildConfig.VERSION_NAME} installée. Touchez pour rouvrir.")
                .setContentIntent(PendingIntent.getActivity(app, 0, ouvrir, PendingIntent.FLAG_IMMUTABLE)).setAutoCancel(true).build(),
        )
    }

    companion object {
        private const val CANAL = "maj"
        private const val ILLISIBLE = "Ce fichier n’a pas pu être lu."
        private const val PLACE = "Il n’y a plus assez de place sur l’appareil."
        @Suppress("DEPRECATION") private val SIGNATURES = PackageManager.GET_SIGNATURES or if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0

        fun archive(c: Context, f: File): PackageInfo? = c.packageManager.getPackageArchiveInfo(f.path, SIGNATURES)

        @Suppress("DEPRECATION")
        private fun signatures(i: PackageInfo): Set<String> =
            ((if (Build.VERSION.SDK_INT >= 28) i.signingInfo?.apkContentsSigners else null) ?: i.signatures).orEmpty().map { it.toCharsString() }.toSet()

        /** Android demande une seule fois, pour chaque appareil, d'autoriser Maison à installer. */
        fun autorise(c: Context) = c.packageManager.canRequestPackageInstalls()
        fun demandeAutorisation(c: Context) = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))

        private fun raison(statut: Int) = when (statut) {
            PackageInstaller.STATUS_FAILURE_ABORTED -> "L’installation a été annulée."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "L’appareil a bloqué l’installation. Sur un Samsung, regardez « Blocage auto » dans les paramètres de sécurité."
            PackageInstaller.STATUS_FAILURE_STORAGE -> PLACE
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, PackageInstaller.STATUS_FAILURE_INVALID -> "Android a refusé ce fichier."
            else -> "L’installation n’a pas abouti. Réessayez."
        }
    }
}

/** Réponse d'Android pendant une installation. */
class RetourInstallation : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) = c.maison.misesAJour.retour(intent)
}
