package maison.app.jeux.commun

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import maison.app.BoutonRond
import maison.app.R
import maison.app.grand
import maison.jeux.commun.Seance

internal const val TAUX_SON = 22_050

internal fun jouerSon(e: ShortArray) { thread(name = "son", isDaemon = true) { runCatching {
    val piste = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(TAUX_SON).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(e.size * 2).build()
    try { piste.write(e, 0, e.size); piste.play(); Thread.sleep(e.size * 1000L / TAUX_SON + 100) } finally { piste.release() }
} } }

/** Sons des jeux de territoires et de bombe, calculés sur place : aucun fichier à embarquer. */
internal enum class SonJeu(private val duree: Double, private val onde: (t: Double, bruit: Double) -> Double) {
    TOUR(.7, { t, _ -> sin(2 * PI * (if (t < .16) 660 else 880) * t) * exp(-4 * t) }),
    ASSAUT(1.2, { t, b -> sin(2 * PI * 70 * t) * exp(-8 * (t % .3)) + b * .5 * exp(-3 * t) }),
    EXPLOSION(1.7, { t, b -> b * exp(-2.6 * t) + sin(2 * PI * (80 - 25 * t) * t) * exp(-2 * t) }),
    SUSPENSE(1.4, { t, _ -> sin(2 * PI * 196 * t) * .7 * exp(-1.4 * t) + sin(2 * PI * 207.6 * t) * .7 * exp(-1.4 * t) }),
    INDICE(.5, { t, _ -> sin(2 * PI * 1180 * t) * exp(-9 * t) }),
    VICTOIRE(1.6, { t, _ -> sin(2 * PI * listOf(523, 659, 784, 1047)[(t / .18).toInt().coerceAtMost(3)] * t) * exp(-1.6 * t) });

    val echantillons: ShortArray by lazy {
        val hasard = Random(ordinal); var bruit = 0.0
        ShortArray((duree * TAUX_SON).toInt()) { i ->
            bruit += (hasard.nextDouble(-1.0, 1.0) - bruit) * .18
            val t = i.toDouble() / TAUX_SON; val bords = ((duree - t) / .05).coerceAtMost(1.0) * (t / .004).coerceAtMost(1.0)
            ((onde(t, bruit * 2.2) * .55 * bords).coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
    }
    fun jouer() = jouerSon(echantillons)
}

/** Son de l'écran central, ou vibrations d'un téléphone : au choix sur chaque appareil. */
internal class ReglageSon(actif: Boolean, private val garder: (Boolean) -> Unit) {
    var actif by mutableStateOf(actif)
        private set
    fun basculer() { actif = !actif; garder(actif) }
}

@Composable
internal fun rememberSon(nom: String = "jeux"): ReglageSon {
    val prefs = LocalContext.current.getSharedPreferences(nom, Context.MODE_PRIVATE)
    return remember(nom) { ReglageSon(prefs.getBoolean("son", true)) { prefs.edit().putBoolean("son", it).apply() } }
}

@Composable
internal fun BoutonSon(son: ReglageSon) {
    val quoi = if (grand) "le son" else "les vibrations"
    BoutonRond(if (son.actif) R.drawable.ic_son else R.drawable.ic_son_moins, if (son.actif) "Couper $quoi" else "Remettre $quoi", Modifier.alpha(if (son.actif) 1f else .5f)) { son.basculer() }
}

/** Joue un son sur l'écran central, ou vibre sur un téléphone, quand la partie avance sous nos yeux. Ce qui était déjà là reste muet. */
@Composable
internal fun Ponctuer(p: Seance, son: ReglageSon, quoi: () -> SonJeu?) {
    val vue = LocalView.current; val central = grand
    var vu by remember(p.id) { mutableStateOf(p.version to p.coup) }
    LaunchedEffect(p.version, p.coup) {
        if (vu == p.version to p.coup) return@LaunchedEffect
        vu = p.version to p.coup
        val s = quoi() ?: return@LaunchedEffect
        if (son.actif) if (central) s.jouer() else vue.performHapticFeedback(if (s == SonJeu.EXPLOSION || s == SonJeu.ASSAUT) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP)
    }
}
