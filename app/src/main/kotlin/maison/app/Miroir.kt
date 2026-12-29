package maison.app

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.view.View
import java.util.concurrent.Executors
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.CapturerObserver
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame

enum class EtatMiroir { OUVERTURE, MONTRE, PANNE }

/**
 * Reflet en direct : la caméra de l'appareil, inversée comme dans une glace. L'image va droit de la caméra à l'écran,
 * sans être gardée ni envoyée. `dire` est appelé sur le fil principal, `libre` quand la caméra est vraiment rendue.
 */
class Reflet(private val app: Context, private val dire: (EtatMiroir) -> Unit, private val libre: (Reflet) -> Unit) {
    private val fil = Handler(Looper.getMainLooper())
    private val annexe = Executors.newSingleThreadExecutor { Thread(it, "miroir").apply { isDaemon = true } }
    private val base = EglBase.create()
    private val image = VueAppel(app, base.eglBaseContext).apply { rendu.setMirror(true); keepScreenOn = true }
    val vue: View get() = image
    private var camera: CameraVideoCapturer? = null
    private var texture: SurfaceTextureHelper? = null
    @Volatile private var ferme = false

    private fun annoncer(e: EtatMiroir) { fil.post { if (!ferme) dire(e) } }

    fun ouvrir() = annexe.execute {
        runCatching {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
            val recent = Camera2Enumerator.isSupported(app)
            val e = if (recent) Camera2Enumerator(app) else Camera1Enumerator()
            // La même caméra que l'alarme : une webcam branchée, sinon celle tournée vers la personne.
            val nom = (if (recent) Yeux.choisir(app.getSystemService(CameraManager::class.java)) else null)
                ?: e.deviceNames.firstOrNull(e::isFrontFacing) ?: e.deviceNames.firstOrNull() ?: return@runCatching annoncer(EtatMiroir.PANNE)
            val webcam = recent && app.getSystemService(CameraManager::class.java).getCameraCharacteristics(nom).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_EXTERNAL
            val t = SurfaceTextureHelper.create("miroir", base.eglBaseContext).also { texture = it }
            val c = e.createCapturer(nom, Suivi()).also { camera = it }
            c.initialize(t, app, object : CapturerObserver {
                override fun onCapturerStarted(oui: Boolean) { if (!oui) annoncer(EtatMiroir.PANNE) }
                override fun onCapturerStopped() = Unit
                // Une webcam branchée est déjà posée droite, quel que soit le sens de l'écran.
                override fun onFrameCaptured(f: VideoFrame) = image.rendu.onFrame(if (webcam) VideoFrame(f.buffer, 0, f.timestampNs) else f)
            })
            c.startCapture(1920, 1080, 30)
        }.onFailure { annoncer(EtatMiroir.PANNE) }
    }

    private inner class Suivi : CameraVideoCapturer.CameraEventsHandler {
        override fun onCameraError(e: String?) = annoncer(EtatMiroir.PANNE)
        override fun onCameraDisconnected() = annoncer(EtatMiroir.PANNE)
        override fun onCameraFreezed(e: String?) = annoncer(EtatMiroir.PANNE)
        override fun onCameraOpening(nom: String?) = Unit
        override fun onFirstFrameAvailable() = annoncer(EtatMiroir.MONTRE)
        override fun onCameraClosed() = Unit
    }

    fun fermer() {
        if (ferme) return
        ferme = true
        annexe.execute {
            runCatching { camera?.stopCapture() }; runCatching { camera?.dispose() }
            runCatching { texture?.dispose() }
            fil.post { libre(this); image.rendu.release(); fil.postDelayed({ base.release() }, 500) }
        }
        annexe.shutdown()
    }
}
