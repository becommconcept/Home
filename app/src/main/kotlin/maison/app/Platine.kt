package maison.app

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import maison.services.Commandes
import maison.services.EtatMusique
import maison.services.Musique
import maison.socle.Central
import maison.socle.Doc

/** Android ne montre les lecteurs de musique qu'à une application autorisée à lire les notifications. Leur contenu n'est jamais lu. */
class AccesMusique : NotificationListenerService()

/** Musique de l'écran central : lit et commande l'application qui joue, sans la remplacer. */
class Platine(private val app: Context, private val central: Central) {
    private val sessions = app.getSystemService(MediaSessionManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)
    /** Dernière pochette, par morceau : l'image n'est partagée qu'une fois. */
    private var pochette = "" to ""

    init {
        CoroutineScope(Dispatchers.Main).launch {
            while (isActive) {
                val faites = runCatching { Musique.prendre(central, System.currentTimeMillis()).onEach { d -> runCatching { executer(d) } }.isNotEmpty() }.getOrDefault(false)
                // Le lecteur met un instant à refléter la demande.
                if (faites) delay(350)
                runCatching { Musique.publier(central, lire()) }
                withTimeoutOrNull(1_500) { central.docs.map { Commandes.enCours(it, Musique.ID).size }.first { it > 0 } }
            }
        }
    }

    /** Ce qui joue d'abord, puis Amazon Music, puis le dernier lecteur utilisé. */
    private fun lecteur(): MediaController? = sessions.getActiveSessions(ComponentName(app, AccesMusique::class.java)).filter { it.packageName != app.packageName }.let { l ->
        l.firstOrNull { it.playbackState?.state in JOUE } ?: l.firstOrNull { it.packageName == AMAZON } ?: l.firstOrNull()
    }

    internal fun lire(): EtatMusique {
        val t = System.currentTimeMillis()
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val base = EtatMusique(acces = permis(app), volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max, recherche = recherche(null), quand = t)
        val l = if (base.acces) lecteur() else null
        val m = l?.metadata
        val p = l?.playbackState
        if (l == null) return base.copy(suivant = false, precedent = false)
        val titre = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val artiste = m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val joue = p?.state in JOUE
        val avance = if (joue && p != null && p.lastPositionUpdateTime > 0) SystemClock.elapsedRealtime() - p.lastPositionUpdateTime else 0
        val actions = p?.actions ?: 0
        return base.copy(
            appli = nom(l.packageName), titre = titre, artiste = artiste, pochette = image("$titre\n$artiste", m), lecture = joue,
            position = ((p?.position ?: 0).coerceAtLeast(0) + avance), duree = (m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0).coerceAtLeast(0),
            suivant = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L, precedent = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L, recherche = recherche(l),
        )
    }

    private fun nom(paquet: String) = runCatching { app.packageManager.run { getApplicationLabel(getApplicationInfo(paquet, 0)).toString() } }.getOrDefault("Lecteur")

    private fun image(morceau: String, m: MediaMetadata?): String {
        if (pochette.first == morceau && pochette.second.isNotEmpty()) return pochette.second
        val b = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON) ?: return ""
        val r = minOf(1f, 480f / maxOf(b.width, b.height))
        val id = central.joindre(Images.jpeg(Bitmap.createScaledBitmap(b.copy(Bitmap.Config.ARGB_8888, false), (b.width * r).toInt().coerceAtLeast(1), (b.height * r).toInt().coerceAtLeast(1), true)))
        pochette = morceau to id
        return id
    }

    private fun intention(texte: String) = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(AMAZON)
        .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*").putExtra(SearchManager.QUERY, texte).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun recherche(l: MediaController?) = (l?.playbackState?.actions ?: 0) and PlaybackState.ACTION_PLAY_FROM_SEARCH != 0L || intention("").resolveActivity(app.packageManager) != null

    private fun executer(d: Doc) {
        val l = if (permis(app)) lecteur() else null
        val c = l?.transportControls
        when (d.texte("action")) {
            Musique.LIRE -> if (c != null) c.play() else ouvrir(app)
            Musique.PAUSE -> c?.pause()
            Musique.SUIVANT -> c?.skipToNext()
            Musique.PRECEDENT -> c?.skipToPrevious()
            Musique.VOLUME -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, (d.nombre("valeur").toInt().coerceIn(0, 100) * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) + 50) / 100, 0)
            Musique.OUVRIR -> ouvrir(app)
            Musique.CHERCHER -> if (c != null && l.playbackState?.actions?.and(PlaybackState.ACTION_PLAY_FROM_SEARCH) != 0L) c.playFromSearch(d.texte("texte"), null) else app.startActivity(intention(d.texte("texte")))
        }
    }

    companion object {
        const val AMAZON = "com.amazon.mp3"
        private val JOUE = setOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING)

        fun permis(c: Context) = c.packageName in NotificationManagerCompat.getEnabledListenerPackages(c)

        /** Faux si Amazon Music n'est pas installé. */
        fun ouvrir(c: Context): Boolean = runCatching { c.startActivity(c.packageManager.getLaunchIntentForPackage(AMAZON)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

        fun autoriser(c: Context) {
            val precis = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(c, AccesMusique::class.java).flattenToString()) else null
            listOfNotNull(precis, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)).any { runCatching { c.startActivity(it) }.isSuccess }
        }

        fun fiche(c: Context) { runCatching { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))) } }
    }
}
