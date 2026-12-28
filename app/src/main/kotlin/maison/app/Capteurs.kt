package maison.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.view.Display
import android.view.Surface
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin
import maison.services.DetecteurMouvement
import maison.services.Film
import org.tensorflow.lite.Interpreter

/** Image prise par la caméra : `cases` sert à la détection, `jpeg` au film. */
class Vue(val quand: Long, val jpeg: ByteArray, val largeur: Int, val hauteur: Int, val cases: FloatArray)

/** Image de la caméra remise droite, au format NV21 qu'Android sait compresser. */
class Nv21(val octets: ByteArray, val largeur: Int, val hauteur: Int) {
    fun tourner(angle: Int): Nv21 {
        if (angle % 360 == 0) return this
        val droit = angle % 180 != 0
        val l = if (droit) hauteur else largeur; val h = if (droit) largeur else hauteur
        val suite = ByteArray(octets.size)
        // Place d'origine d'un point de l'image tournée, pour un plan de `a` x `b` points.
        fun source(x: Int, y: Int, a: Int, b: Int) = when (angle % 360) { 90 -> (b - 1 - x) * a + y; 180 -> (b - 1 - y) * a + a - 1 - x; else -> x * a + a - 1 - y }
        for (y in 0 until h) for (x in 0 until l) suite[y * l + x] = octets[source(x, y, largeur, hauteur)]
        val base = largeur * hauteur
        for (y in 0 until h / 2) for (x in 0 until l / 2) {
            val s = base + source(x, y, largeur / 2, hauteur / 2) * 2; val v = base + (y * (l / 2) + x) * 2
            suite[v] = octets[s]; suite[v + 1] = octets[s + 1]
        }
        return Nv21(suite, l, h)
    }

    fun jpeg(qualite: Int): ByteArray = ByteArrayOutputStream().also { YuvImage(octets, ImageFormat.NV21, largeur, hauteur, null).compressToJpeg(Rect(0, 0, largeur, hauteur), qualite, it) }.toByteArray()

    companion object {
        /** `pas` : octets d'une ligne à la suivante ; `saut` : octets d'un point au suivant. Ils varient d'une caméra à l'autre. */
        fun depuis(l: Int, h: Int, y: ByteBuffer, pasY: Int, u: ByteBuffer, v: ByteBuffer, pasC: Int, saut: Int): Nv21 {
            val o = ByteArray(l * h * 3 / 2)
            for (r in 0 until h) { y.position(r * pasY); y.get(o, r * l, l) }
            var i = l * h
            for (r in 0 until h / 2) for (k in 0 until l / 2) { val p = r * pasC + k * saut; o[i++] = v.get(p); o[i++] = u.get(p) }
            return Nv21(o, l, h)
        }
    }
}

/** Caméra de l'écran central, quatre images par seconde, sans aperçu. `panne` est appelé si elle s'arrête ou ne démarre pas. */
class Yeux(private val c: Context, private val vue: (Vue) -> Unit, private val panne: () -> Unit) {
    private val fil = HandlerThread("yeux").apply { start() }
    private val main = Handler(fil.looper)
    private val cameras = c.getSystemService(CameraManager::class.java)
    private var camera: CameraDevice? = null
    private var lecteur: ImageReader? = null
    private var derniere = 0L
    @Volatile private var ferme = false

    fun ouvrir() { main.post { runCatching { preparer() }.onFailure { echouer() } } }

    @SuppressLint("MissingPermission") // Vérifiée par `Garde` ; un refus arrive ici comme une panne.
    private fun preparer() {
        val id = choisir(cameras) ?: return echouer()
        val traits = cameras.getCameraCharacteristics(id)
        val tailles = traits.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!.getOutputSizes(ImageFormat.YUV_420_888)
        val taille = tailles.filter { it.width >= 640 && it.height >= 480 }.minByOrNull { it.width * it.height } ?: tailles.maxBy { it.width * it.height }
        val r = ImageReader.newInstance(taille.width, taille.height, ImageFormat.YUV_420_888, 2)
        lecteur = r
        r.setOnImageAvailableListener({ l -> runCatching { l.acquireLatestImage()?.use { lire(it, angle(traits)) } } }, main)
        cameras.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) { if (ferme) return d.close(); camera = d; runCatching { filmer(d, r.surface, traits) }.onFailure { echouer() } }
            override fun onDisconnected(d: CameraDevice) { d.close(); echouer() }
            override fun onError(d: CameraDevice, erreur: Int) { d.close(); echouer() }
        }, main)
    }

    @Suppress("DEPRECATION") // La forme récente n'existe qu'à partir d'Android 9.
    private fun filmer(d: CameraDevice, surface: Surface, traits: CameraCharacteristics) = d.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
        override fun onConfigured(s: CameraCaptureSession) {
            runCatching {
                val demande = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    // Peu d'images par seconde : la pose est plus longue et l'image plus claire le soir.
                    traits.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.filter { it.upper >= 10 }?.minWithOrNull(compareBy({ it.lower }, { it.upper }))?.let { set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
                }
                s.setRepeatingRequest(demande.build(), null, main)
            }.onFailure { echouer() }
        }
        override fun onConfigureFailed(s: CameraCaptureSession) = echouer()
    }, main)

    private fun lire(i: Image, angle: Int) {
        val maintenant = System.currentTimeMillis()
        if (ferme || maintenant - derniere < PAS) return
        derniere = maintenant
        val (y, u, v) = i.planes
        val n = Nv21.depuis(i.width, i.height, y.buffer, y.rowStride, u.buffer, v.buffer, u.rowStride, u.pixelStride)
        val cases = DetecteurMouvement.reduire(n.largeur, n.hauteur) { a, b -> n.octets[b * n.largeur + a].toInt() and 255 }
        val droite = n.tourner(angle)
        vue(Vue(maintenant, droite.jpeg(QUALITE), droite.largeur, droite.hauteur, cases))
    }

    private fun angle(t: CameraCharacteristics): Int {
        val capteur = t.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val ecran = c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).rotation * 90
        return when (t.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_FRONT -> (capteur + ecran) % 360
            CameraCharacteristics.LENS_FACING_BACK -> (capteur - ecran + 360) % 360
            // Une webcam branchée est déjà posée droite.
            else -> 0
        }
    }

    private fun echouer() { if (!ferme) { fermer(); panne() } }

    fun fermer() {
        if (ferme) return
        ferme = true
        main.post { camera?.close(); lecteur?.close(); fil.quitSafely() }
    }

    companion object {
        /** Assez pour reconnaître quelqu'un, et dix secondes de film passent vite sur un réseau lent. */
        const val PAS = 240L
        private const val QUALITE = 60

        /** Une webcam branchée d'abord, puis la caméra tournée vers la pièce. */
        fun choisir(m: CameraManager): String? {
            val sens = m.cameraIdList.associateWith { m.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) }
            return listOf(CameraCharacteristics.LENS_FACING_EXTERNAL, CameraCharacteristics.LENS_FACING_FRONT, CameraCharacteristics.LENS_FACING_BACK).firstNotNullOfOrNull { s -> sens.entries.firstOrNull { it.value == s }?.key }
        }
    }
}

/** Micro de l'écran central. `son` reçoit des morceaux d'un dixième de seconde ; `notes`, deux fois par seconde, ce que le modèle reconnaît. */
class Oreilles(private val c: Context, private val son: (Long, ByteArray) -> Unit, private val notes: (FloatArray) -> Unit, private val panne: (micro: Boolean) -> Unit) {
    @Volatile private var ferme = false

    @SuppressLint("MissingPermission")
    fun ouvrir() = thread(name = "oreilles", isDaemon = true) {
        val taille = maxOf(AudioRecord.getMinBufferSize(Film.CADENCE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), Film.SON_PAR_SECONDE)
        val micro = runCatching { AudioRecord(MediaRecorder.AudioSource.MIC, Film.CADENCE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, taille).also { check(it.state == AudioRecord.STATE_INITIALIZED); it.startRecording(); check(it.recordingState == AudioRecord.RECORDSTATE_RECORDING) } }.getOrNull()
        if (micro == null) { if (!ferme) panne(true); return@thread }
        val modele = runCatching { modele() }.onFailure { panne(false) }.getOrNull()
        val morceau = ShortArray(Film.CADENCE / 10)
        val fenetre = FloatArray(FENETRE)
        val sortie = Array(1) { FloatArray(SONS) }
        var neufs = 0
        try {
            while (!ferme) {
                val n = micro.read(morceau, 0, morceau.size)
                if (n <= 0) { if (!ferme) panne(true); break }
                son(System.currentTimeMillis(), ByteArray(n * 2) { i -> (morceau[i / 2].toInt() shr (i % 2 * 8)).toByte() })
                System.arraycopy(fenetre, n, fenetre, 0, FENETRE - n)
                for (i in 0 until n) fenetre[FENETRE - n + i] = morceau[i] / 32768f
                neufs += n
                if (modele != null && neufs >= FENETRE / 2) { neufs = 0; modele.run(fenetre, sortie); notes(sortie[0]) }
            }
        } catch (_: Exception) { if (!ferme) panne(true) } finally { runCatching { micro.stop() }; micro.release(); modele?.close() }
    }

    private fun modele(): Interpreter = c.assets.openFd("yamnet.tflite").use { f -> Interpreter(f.createInputStream().channel.map(FileChannel.MapMode.READ_ONLY, f.startOffset, f.declaredLength), Interpreter.Options().setNumThreads(2)) }

    fun fermer() { ferme = true }

    companion object { private const val FENETRE = 15_600; const val SONS = 521 }
}

/** Position de l'écran central. Sans capteur, comme sur certains écrans, rien n'est relevé. */
class Aplomb(c: Context, private val mesure: (Float, Float, Float) -> Unit) : SensorEventListener {
    private val capteurs = c.getSystemService(SensorManager::class.java)
    fun ouvrir() { capteurs?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { capteurs.registerListener(this, it, 200_000) } }
    fun fermer() { capteurs?.unregisterListener(this) }
    override fun onSensorChanged(e: SensorEvent) = mesure(e.values[0], e.values[1], e.values[2])
    override fun onAccuracyChanged(s: Sensor?, precision: Int) = Unit
}

/** Sirène à deux tons, au volume maximal du canal des alarmes, rendu à son réglage ensuite. */
class Sirene(c: Context) {
    private val audio = c.getSystemService(AudioManager::class.java)
    private var piste: AudioTrack? = null
    private var avant = -1

    fun sonner() {
        if (piste != null) return
        val son = ShortArray(CADENCE) { i -> val f = if (i < CADENCE / 2) 960 else 770; (sin(2 * PI * f * i / CADENCE) * 32_000).toInt().toShort() }
        avant = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
        runCatching {
            piste = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(CADENCE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(son.size * 2).build()
                .apply { write(son, 0, son.size); setLoopPoints(0, son.size, -1); play() }
        }
    }

    fun taire() {
        piste?.run { runCatching { stop() }; release() } ?: return
        piste = null
        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, avant, 0) }
    }

    private companion object { const val CADENCE = 44_100 }
}
