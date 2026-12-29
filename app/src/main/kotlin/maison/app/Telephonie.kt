package maison.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import maison.app.modules.AppelsApp
import maison.regles.Appel
import maison.regles.Appels
import maison.regles.Distance
import maison.regles.Moteur
import maison.regles.Phase
import maison.regles.Relais
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Cle
import maison.socle.Lien
import maison.socle.Noeud
import maison.socle.Telephone

/** Appels de cet appareil : sonnerie, écran d'appel, son et maintien en arrière-plan. À utiliser sur le fil principal. */
class Telephonie(private val app: Maison, moteur: Moteur? = null, private val horloge: () -> Long = System::currentTimeMillis) {
    private val systeme = app.getSystemService(NotificationManager::class.java)
    private val fil = Handler(Looper.getMainLooper())
    private val portee = CoroutineScope(Dispatchers.Main)
    private var noeud: Noeud? = null
    private var appels: Appels? = null
    private var suivi: Job? = null

    /** Nul dans les essais, où la voix et l'image ne circulent pas. */
    val webrtc = if (moteur == null) MoteurWebRtc(app, ::passage, { vers, s -> appels?.envoyer(vers, s) }) { appels?.perdu(it) } else null
    private val moteur = moteur ?: webrtc!!
    val sortie = SortieSon(app)

    private val _etat = MutableStateFlow<Appel?>(null)
    val etat: StateFlow<Appel?> = _etat.asStateFlow()

    init {
        val sonnerie = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        systeme.createNotificationChannels(
            listOf(
                NotificationChannel(SONNERIE, "Appels de la maison", NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), sonnerie)
                    enableVibration(true); vibrationPattern = longArrayOf(0, 800, 700, 800, 700)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
                NotificationChannel(MANQUES, "Appels manqués", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(EN_COURS, "Appel en cours", NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    fun suivre(n: Noeud) {
        arreter()
        noeud = n
        val a = Appels(n, { app.moi.value }, moteur, horloge) { de, video -> manque(de, video) }
        appels = a
        n.ecouter { de, contenu ->
            if (app.direct.recevoir(de, contenu) || app.passages.recevoir(n, de, contenu)) return@ecouter
            // Un téléphone endormi doit rester éveillé le temps de sonner.
            app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maison:appel").acquire(5_000)
            fil.post { if (appels === a) recevoir(de, contenu) }
        }
        suivi = portee.launch {
            launch { while (isActive) { delay(1_000); if (a.etat.value != null) a.battre() } }
            a.etat.collect(::changer)
        }
    }

    internal fun recevoir(de: String, contenu: String) {
        appels?.run { sourd = AppelsApp.module.id in app.modulesCoupes.value || (noeud is Telephone && app.moi.value == null); recevoir(de, contenu) }
    }

    fun arreter() {
        appels?.raccrocher()
        suivi?.cancel()
        _etat.value?.let { changer(null) }
        appels = null; noeud = null
    }

    /** Vrai si un appel peut partir maintenant. */
    val joignable get() = (noeud as? Telephone)?.let { it.lien.value == Lien.CONNECTE } ?: (noeud != null)

    /** Ouvre l'écran d'appel, qui demande les autorisations puis appelle. */
    fun lancer(invites: List<String>, video: Boolean) = ouvrirEcran { putExtra(EcranAppel.INVITES, invites.toTypedArray()).putExtra(EcranAppel.VIDEO, video) }

    fun revenir() = ouvrirEcran {}

    private fun ouvrirEcran(suite: Intent.() -> Unit) { runCatching { app.startActivity(Intent(app, EcranAppel::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply(suite)) } }

    fun appeler(invites: List<String>, video: Boolean, filmer: Boolean) = appels?.appeler(invites, video, video && filmer && camera) == true
    fun inviter(qui: String) { appels?.inviter(listOf(qui)) }
    fun repondre(video: Boolean) { appels?.repondre(video && camera) }
    fun refuser() { appels?.refuser() }
    fun raccrocher() { appels?.raccrocher() }
    fun regler(micro: Boolean? = null, camera: Boolean? = null) { val a = etat.value ?: return; appels?.regler(micro ?: a.micro, camera ?: a.camera) }

    /** L'écran central peut ne pas avoir de caméra : la visio y marche alors en réception. */
    val camera by lazy { MoteurWebRtc.camera(app) }

    private fun changer(a: Appel?) {
        val avant = _etat.value
        _etat.value = a
        if (a?.phase == Phase.SONNE) { if (avant?.phase != Phase.SONNE) sonner(a) } else systeme.cancel(ID_SONNERIE)
        if (a?.actif == true) {
            if (avant?.actif != true) { sortie.prendre(video = a.video || noeud is Central); ServiceAppel.demarrer(app) }
            sortie.ecoute(proche = !a.camera && noeud is Telephone)
        } else if (avant?.actif == true) { sortie.rendre(); ServiceAppel.arreter(app) }
    }

    fun nom(profil: String): String = if (profil == Appels.MAISON) "Maison" else noeud?.docs?.value?.get(Cle("profil", profil))?.texte("nom").orEmpty().ifEmpty { "Quelqu’un" }

    private fun ecran(code: Int, repondre: Boolean) = PendingIntent.getActivity(
        app, code, Intent(app, EcranAppel::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EcranAppel.REPONDRE, repondre), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun geste(action: String) = PendingIntent.getBroadcast(app, action.hashCode(), Intent(app, GesteAppel::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    private fun sonner(a: Appel) {
        val avis = NotificationCompat.Builder(app, SONNERIE)
            .setSmallIcon(if (a.video) R.drawable.ic_visio else R.drawable.ic_appel)
            .setContentTitle(nom(a.de))
            .setContentText(if (a.video) "Appel visio" else "Appel audio")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(Person.Builder().setName(nom(a.de)).setImportant(true).build(), geste(REFUSER), ecran(ID_SONNERIE + 1, true)).setIsVideo(a.video))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(ecran(ID_SONNERIE, false))
            .setFullScreenIntent(ecran(ID_SONNERIE, false), true)
            .build()
        avis.flags = avis.flags or Notification.FLAG_INSISTENT
        systeme.notify(ID_SONNERIE, avis)
        if (app.devant) revenir()
    }

    internal fun avisEnCours(): Notification = NotificationCompat.Builder(app, EN_COURS)
        .setSmallIcon(R.drawable.ic_appel)
        .setContentTitle("Appel en cours")
        .setContentText("Touchez pour revenir à l’appel.")
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setOngoing(true)
        .setContentIntent(ecran(ID_EN_COURS, false))
        .addAction(0, "Raccrocher", geste(RACCROCHER))
        .build()

    private fun manque(de: String, video: Boolean) {
        val ouvrir = PendingIntent.getActivity(
            app, ID_MANQUE, Intent(app, Principale::class.java).putExtra(Avis.PAGE, AppelsApp.module.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        systeme.notify(
            de, ID_MANQUE,
            NotificationCompat.Builder(app, MANQUES).setSmallIcon(R.drawable.ic_appel).setContentTitle(if (video) "Visio manquée" else "Appel manqué").setContentText("${nom(de)} a essayé de vous joindre.")
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL).setContentIntent(ouvrir).setAutoCancel(true).build(),
        )
    }

    /** Hors de la maison, l'image et la voix passent par l'écran central, comme le reste. */
    private fun passage(): Passage? {
        val t = noeud as? Telephone ?: return null
        val voie = t.voie.value ?: return null
        val relais = Relais.lire(t.docs.value) ?: return null
        return when {
            voie.hote == Internet.LOCAL -> Distance.adresse(t.docs.value)?.let { app.internet.chemin(Adresse(it.hote, relais.port)) }?.let { Passage("${it.hote}:${it.port}", relais.mot) }
            Distance.privee(voie.hote) -> Passage("${voie.hote}:${relais.port}", relais.mot)
            else -> null
        }
    }

    companion object {
        internal const val ID_SONNERIE = 30
        internal const val ID_MANQUE = 32
        internal const val ID_EN_COURS = 33
        internal const val SONNERIE = "appels"
        private const val MANQUES = "manques"
        private const val EN_COURS = "appel"
        internal const val REFUSER = "refuser-appel"
        internal const val RACCROCHER = "raccrocher"

        /** Sans cette autorisation, un téléphone verrouillé montre une simple notification au lieu de l'écran d'appel. */
        fun pleinEcran(c: Context) = Build.VERSION.SDK_INT < 34 || c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    }
}

class GesteAppel : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { c.maison.telephonie.run { if (i.action == Telephonie.REFUSER) refuser() else raccrocher() } }
}

/** Garde le micro et la caméra pendant qu'on regarde autre chose. */
class ServiceAppel : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        var types = 0
        if (Build.VERSION.SDK_INT >= 30) {
            fun permis(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
            if (permis(Manifest.permission.RECORD_AUDIO)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (permis(Manifest.permission.CAMERA)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        // Sans micro ni caméra, l'écoute seule entre dans la liaison avec la maison.
        if (types == 0) types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        runCatching { ServiceCompat.startForeground(this, Telephonie.ID_EN_COURS, maison.telephonie.avisEnCours(), types) }.onFailure { stopSelf() }
        if (maison.telephonie.etat.value?.actif != true) stopSelf()
        return START_NOT_STICKY
    }

    companion object {
        fun demarrer(c: Context) { runCatching { c.startForegroundService(Intent(c, ServiceAppel::class.java)) } }
        fun arreter(c: Context) { c.stopService(Intent(c, ServiceAppel::class.java)) }
    }
}

/** Choix du haut-parleur, de l'écouteur ou d'un casque. La musique en cours se met en pause pendant l'appel. */
class SortieSon(private val app: Context) {
    private val audio = app.getSystemService(AudioManager::class.java)
    private var demande: AudioFocusRequest? = null
    private var proximite: PowerManager.WakeLock? = null
    private val _fort = MutableStateFlow(true)
    /** Vrai quand le son sort du haut-parleur. */
    val fort: StateFlow<Boolean> = _fort.asStateFlow()

    fun prendre(video: Boolean) {
        val voix = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        demande = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).setAudioAttributes(voix).build().also { audio.requestAudioFocus(it) }
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        diriger(video && casque() == null)
    }

    fun rendre() {
        ecoute(false)
        if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice() else @Suppress("DEPRECATION") { audio.isSpeakerphoneOn = false }
        audio.mode = AudioManager.MODE_NORMAL
        demande?.let { audio.abandonAudioFocusRequest(it) }; demande = null
    }

    private fun casque(): AudioDeviceInfo? = if (Build.VERSION.SDK_INT < 31) null else audio.availableCommunicationDevices.firstOrNull { it.type in CASQUES }

    fun diriger(fort: Boolean) {
        _fort.value = fort
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                fun interne(type: Int) = audio.availableCommunicationDevices.firstOrNull { it.type == type }
                val vers = if (fort) interne(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) else casque() ?: interne(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
                if (vers == null) audio.clearCommunicationDevice() else audio.setCommunicationDevice(vers)
            } else @Suppress("DEPRECATION") { audio.isSpeakerphoneOn = fort }
        }
        proche()
    }

    private var pres = false
    /** Écran éteint contre l'oreille, seulement avec l'écouteur et sans caméra. */
    fun ecoute(proche: Boolean) { pres = proche; proche() }

    private fun proche() {
        val oui = pres && !_fort.value && casque() == null
        if (oui && proximite == null) {
            val p = app.getSystemService(PowerManager::class.java)
            if (p.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) proximite = p.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "maison:oreille").apply { acquire(4 * 3_600_000L) }
        } else if (!oui) { proximite?.takeIf { it.isHeld }?.release(); proximite = null }
    }

    private companion object {
        val CASQUES = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET, 26 /* casque Bluetooth LE */)
    }
}
