package maison.app

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.Executors
import maison.regles.Moteur
import maison.regles.Signal
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnection.PeerConnectionState
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

/** Relais à emprunter pour joindre la maison de l'extérieur. */
data class Passage(val adresse: String, val mot: String)

/**
 * Voix et image par WebRTC, directement entre les appareils et chiffrées de bout en bout.
 * Tout se passe sur le fil principal, sauf la recherche du passage et la caméra.
 */
class MoteurWebRtc(
    private val app: Context,
    /** Peut attendre le réseau : appelé hors du fil principal. Nul quand l'appareil est à la maison. */
    private val passage: () -> Passage?,
    private val envoyer: (vers: String, Signal) -> Unit,
    private val perdu: (appareil: String) -> Unit,
) : Moteur {
    private val fil = Handler(Looper.getMainLooper())
    private val annexe = Executors.newSingleThreadExecutor { Thread(it, "appel").apply { isDaemon = true } }

    private var session: Session? = null
    /** Images reçues, par appareil ; celle de cet appareil porte le nom MOI. */
    val images = mutableStateMapOf<String, VideoTrack>()
    val miroir = mutableStateOf(true)
    var egl: EglBase? = null
        private set

    override fun ouvrir(appel: String) { fermer(); session = Session(appel) }
    override fun ajouter(appareil: String, offrir: Boolean) { session?.ajouter(appareil, offrir) }
    override fun recevoir(appareil: String, s: Signal) { session?.recevoir(appareil, s) }
    override fun retirer(appareil: String) { session?.retirer(appareil) }
    override fun regler(micro: Boolean, camera: Boolean) { session?.regler(micro, camera) }
    override fun fermer() { session?.fermer(); session = null }
    fun changerCamera() { session?.changerCamera() }

    private inner class Session(val appel: String) {
        private val base = EglBase.create().also { egl = it }
        private val son: JavaAudioDeviceModule
        private val usine: PeerConnectionFactory
        private val voix: AudioTrack
        private val source: VideoSource
        private val image: VideoTrack
        private val pairs = HashMap<String, Pair>()
        private var camera: CameraVideoCapturer? = null
        private var texture: SurfaceTextureHelper? = null
        private var filme = false
        private var ferme = false

        init {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
            son = JavaAudioDeviceModule.builder(app).setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION).createAudioDeviceModule()
            usine = PeerConnectionFactory.builder().setAudioDeviceModule(son)
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(base.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(base.eglBaseContext)).createPeerConnectionFactory()
            voix = usine.createAudioTrack("voix", usine.createAudioSource(MediaConstraints()))
            source = usine.createVideoSource(false)
            // La piste existe même sans caméra : l'allumer en cours d'appel ne demande alors aucune nouvelle négociation.
            image = usine.createVideoTrack("image", source).apply { setEnabled(false) }
        }

        fun ajouter(appareil: String, offrir: Boolean) { if (appareil !in pairs) pairs[appareil] = Pair(appareil, offrir) }
        fun retirer(appareil: String) { pairs.remove(appareil)?.fermer(); debits() }

        fun recevoir(appareil: String, s: Signal) { pairs[appareil]?.recevoir(s) }

        fun regler(micro: Boolean, camera: Boolean) {
            voix.setEnabled(micro)
            image.setEnabled(camera)
            if (camera == filme) return
            filme = camera
            if (camera) images[MOI] = image else images.remove(MOI)
            // La caméra met parfois une seconde à répondre.
            annexe.execute { runCatching { if (camera) allumer() else this.camera?.stopCapture() } }
        }

        private fun allumer() {
            val c = camera ?: run {
                val e = if (Camera2Enumerator.isSupported(app)) Camera2Enumerator(app) else Camera1Enumerator()
                val nom = e.deviceNames.firstOrNull(e::isFrontFacing) ?: e.deviceNames.firstOrNull() ?: return
                fil.post { miroir.value = e.isFrontFacing(nom) }
                val t = SurfaceTextureHelper.create("camera", base.eglBaseContext).also { texture = it }
                e.createCapturer(nom, null).also { it.initialize(t, app, source.capturerObserver); camera = it }
            }
            c.startCapture(LARGEUR, HAUTEUR, IMAGES)
        }

        fun changerCamera() = annexe.execute {
            runCatching {
                camera?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                    override fun onCameraSwitchDone(avant: Boolean) { fil.post { miroir.value = avant } }
                    override fun onCameraSwitchError(e: String?) = Unit
                })
            }
        }

        fun fermer() {
            ferme = true
            images.clear()
            pairs.values.forEach { it.fermer() }; pairs.clear()
            annexe.execute {
                // Dans cet ordre : la caméra écrit dans la source, la source appartient à l'usine.
                runCatching { camera?.stopCapture() }; runCatching { camera?.dispose() }
                runCatching { texture?.dispose() }
                fil.post { runCatching { image.dispose(); source.dispose(); voix.dispose(); usine.dispose(); son.release() }; fil.postDelayed({ base.release(); if (egl === base) egl = null }, 500) }
            }
        }

        /** Échange avec un participant. */
        private inner class Pair(val appareil: String, val offrir: Boolean) : PeerConnection.Observer {
            private var liaison: PeerConnection? = null
            private var fini = false
            private var decrit = false
            private val chemins = ArrayList<IceCandidate>()
            private val attente = ArrayList<Signal>()
            private var coupure = 0L

            init {
                coupure = System.nanoTime()
                preparer { p ->
                    liaison = usine.createPeerConnection(reglage(p), this)?.also { l -> l.addTrack(voix, listOf("maison")); l.addTrack(image, listOf("maison")) }
                    debits()
                    if (offrir) proposer(false)
                    attente.toList().also { attente.clear() }.forEach(::recevoir)
                }
                surveiller()
            }

            private fun preparer(suite: (Passage?) -> Unit) = annexe.execute { val p = runCatching(passage).getOrNull(); fil.post { if (!fini) suite(p) } }

            private fun reglage(p: Passage?): PeerConnection.RTCConfiguration {
                val relais = p?.let { PeerConnection.IceServer.builder("turn:${it.adresse}?transport=tcp").setUsername("maison").setPassword(it.mot).createIceServer() }
                return PeerConnection.RTCConfiguration(listOfNotNull(relais)).apply {
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                    bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                    continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                }
            }

            private fun proposer(relance: Boolean) {
                val l = liaison ?: return
                val m = MediaConstraints().apply { if (relance) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true")) }
                l.createOffer(suite { d -> l.setLocalDescription(suite { envoyer(appareil, Signal.Offre(appel, d!!.description)) }, d) }, m)
            }

            fun recevoir(s: Signal) {
                val l = liaison ?: run { attente += s; return }
                when (s) {
                    is Signal.Offre -> if (decrit) preparer { p ->
                        // Réseau changé d'un côté ou de l'autre : on refait le chemin sans interrompre l'appel.
                        l.setConfiguration(reglage(p))
                        accepter(l, s)
                    } else accepter(l, s)
                    is Signal.Accord -> l.setRemoteDescription(suite { pret(l) }, SessionDescription(SessionDescription.Type.ANSWER, s.sdp))
                    is Signal.Chemin -> IceCandidate(s.media, s.ligne, s.texte).let { if (decrit) l.addIceCandidate(it) else chemins += it }
                    else -> Unit
                }
            }

            private fun accepter(l: PeerConnection, s: Signal.Offre) = l.setRemoteDescription(suite {
                pret(l)
                l.createAnswer(suite { d -> l.setLocalDescription(suite { envoyer(appareil, Signal.Accord(appel, d!!.description)) }, d) }, MediaConstraints())
            }, SessionDescription(SessionDescription.Type.OFFER, s.sdp))

            private fun pret(l: PeerConnection) { decrit = true; chemins.forEach(l::addIceCandidate); chemins.clear() }

            /** Sans liaison, celui qui a proposé recommence toutes les huit secondes ; après quarante, la personne est considérée partie. */
            private fun surveiller() {
                fil.postDelayed({
                    if (fini) return@postDelayed
                    if (coupure > 0) {
                        val secondes = (System.nanoTime() - coupure) / 1_000_000_000
                        if (secondes >= 40) { perdu(appareil); return@postDelayed }
                        if (offrir) preparer { p ->
                            liaison?.setConfiguration(reglage(p))
                            proposer(decrit)
                        }
                    }
                    surveiller()
                }, 8_000)
            }

            fun fermer() { fini = true; images.remove(appareil); liaison?.dispose(); liaison = null }

            fun debit() {
                // À plusieurs, chaque appareil envoie son image à tous les autres : elle est allégée.
                val max = if (pairs.size > 1) 500_000 else 1_500_000
                liaison?.senders?.firstOrNull { it.track()?.kind() == "video" }?.let { e -> e.parameters = e.parameters.apply { encodings.forEach { it.maxBitrateBps = max } } }
            }

            private fun suite(faire: (SessionDescription?) -> Unit) = object : SdpObserver {
                override fun onCreateSuccess(d: SessionDescription) { fil.post { if (!fini) faire(d) } }
                override fun onSetSuccess() { fil.post { if (!fini) faire(null) } }
                override fun onCreateFailure(e: String?) = Unit
                override fun onSetFailure(e: String?) = Unit
            }

            override fun onIceCandidate(c: IceCandidate) { fil.post { if (!fini) envoyer(appareil, Signal.Chemin(appel, c.sdpMid, c.sdpMLineIndex, c.sdp)) } }
            override fun onConnectionChange(e: PeerConnectionState) { fil.post { coupure = if (e == PeerConnectionState.CONNECTED) 0 else if (coupure > 0) coupure else System.nanoTime() } }
            override fun onAddTrack(r: RtpReceiver, flux: Array<out MediaStream>) { (r.track() as? VideoTrack)?.let { v -> fil.post { if (!fini) images[appareil] = v } } }
            override fun onSignalingChange(e: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(e: PeerConnection.IceConnectionState) = Unit
            override fun onIceConnectionReceivingChange(oui: Boolean) = Unit
            override fun onIceGatheringChange(e: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) = Unit
            override fun onAddStream(f: MediaStream) = Unit
            override fun onRemoveStream(f: MediaStream) = Unit
            override fun onDataChannel(d: DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
        }

        private fun debits() = pairs.values.forEach { it.debit() }
    }

    companion object {
        const val MOI = "moi"
        private const val LARGEUR = 1280
        private const val HAUTEUR = 720
        private const val IMAGES = 24

        fun camera(c: Context) = runCatching { (if (Camera2Enumerator.isSupported(c)) Camera2Enumerator(c) else Camera1Enumerator()).deviceNames.isNotEmpty() }.getOrDefault(false)
    }
}

/** Image d'un participant, recadrée pour remplir sa place. */
@Composable
fun ImageAppel(m: MoteurWebRtc, appareil: String, modifier: Modifier) {
    val piste = m.images[appareil] ?: return
    val egl = m.egl ?: return
    val c = LocalContext.current
    val vue = remember(piste) { VueAppel(c, egl.eglBaseContext) }
    vue.rendu.setMirror(appareil == MoteurWebRtc.MOI && m.miroir.value)
    DisposableEffect(vue) {
        runCatching { piste.addSink(vue.rendu) }
        // La piste peut déjà être fermée avec l'appel.
        onDispose { runCatching { piste.removeSink(vue.rendu) }; vue.rendu.release() }
    }
    AndroidView({ vue }, modifier)
}

/** Surface où WebRTC dessine une image, recadrée pour la remplir. */
internal class VueAppel(c: Context, egl: EglBase.Context) : TextureView(c), TextureView.SurfaceTextureListener {
    val rendu = EglRenderer("appel").apply { init(egl, EglBase.CONFIG_PLAIN, GlRectDrawer()) }

    init { surfaceTextureListener = this }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, l: Int, h: Int) { rendu.setLayoutAspectRatio(l / h.toFloat()); rendu.createEglSurface(s) }
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, l: Int, h: Int) { rendu.setLayoutAspectRatio(l / h.toFloat()) }
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { rendu.releaseEglSurface { s.release() }; return false }
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
}
