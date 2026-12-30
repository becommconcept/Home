package maison.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

/**
 * Sonnerie de réveil en boucle. Elle passe par le canal des alarmes, que le mode silencieux ne coupe pas,
 * et remonte son volume s'il est trop bas pour être entendu, puis le rend.
 */
class SonMinuteur(private val app: Context) : Minuterie.Son {
    private val audio = app.getSystemService(AudioManager::class.java)
    private val vibreur = app.getSystemService(Vibrator::class.java)
    private val usage = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private var lecteur: MediaPlayer? = null
    private var bip: AudioTrack? = null
    private var eveil: PowerManager.WakeLock? = null
    private var priorite: AudioFocusRequest? = null
    /** Volume trouvé en arrivant et volume mis à la place. */
    private var volumes: Pair<Int, Int>? = null
    private var joue = false

    override fun jouer() {
        if (joue) return
        joue = true
        eveil = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maison:minuteur").apply { acquire() }
        // La musique en cours se met en pause, puis reprend.
        priorite = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(usage).build().also { audio.requestAudioFocus(it) }
        runCatching {
            val trouve = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            val voulu = ceil(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * VOLUME).toInt()
            if (trouve < voulu) { audio.setStreamVolume(AudioManager.STREAM_ALARM, voulu, 0); volumes = trouve to voulu }
        }
        val choisie = RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_ALARM)
        if (choisie == null || !lire(choisie)) biper()
        runCatching { vibreur.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 0), usage) }
    }

    override fun taire() {
        if (!joue) return
        joue = false
        fermerLecteur()
        bip?.run { runCatching { stop() }; release() }; bip = null
        runCatching { vibreur.cancel() }
        // Un volume changé entre-temps, par une personne ou par la sirène de l'alarme, est laissé tel quel.
        volumes?.let { (trouve, mis) -> runCatching { if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == mis) audio.setStreamVolume(AudioManager.STREAM_ALARM, trouve, 0) } }; volumes = null
        priorite?.let { audio.abandonAudioFocusRequest(it) }; priorite = null
        eveil?.takeIf { it.isHeld }?.release(); eveil = null
    }

    private fun lire(uri: Uri): Boolean {
        val l = MediaPlayer()
        lecteur = l
        return runCatching {
            l.setAudioAttributes(usage)
            l.setDataSource(app, uri)
            l.isLooping = true
            l.setOnErrorListener { _, _, _ -> if (joue && lecteur === l) { fermerLecteur(); biper() }; true }
            l.prepare(); l.start()
        }.onFailure { fermerLecteur() }.isSuccess
    }

    private fun fermerLecteur() { lecteur?.release(); lecteur = null }

    /** Trois bips par seconde et demie, quand l'appareil n'a pas de sonnerie de réveil ou ne peut pas la lire. */
    private fun biper() {
        if (bip != null) return
        val son = ShortArray(CADENCE * 3 / 2) { i ->
            val bip = i / (CADENCE / 8)
            if (bip < 6 && bip % 2 == 0) (sin(2 * PI * 1_760 * i / CADENCE) * 28_000).toInt().toShort() else 0
        }
        runCatching {
            bip = AudioTrack.Builder().setAudioAttributes(usage)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(CADENCE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(son.size * 2).build()
                .apply { write(son, 0, son.size); setLoopPoints(0, son.size, -1); play() }
        }
    }

    private companion object { const val CADENCE = 44_100; const val VOLUME = .7 }
}
