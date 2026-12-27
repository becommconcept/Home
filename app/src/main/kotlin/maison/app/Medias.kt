package maison.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.AudioAttributes
import android.media.ExifInterface
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import maison.socle.Noeud

object Images {
    private val cache = object : LruCache<String, ImageBitmap>(48 shl 20) {
        override fun sizeOf(cle: String, i: ImageBitmap) = i.width * i.height * 4
    }

    fun connue(id: String, cote: Int): ImageBitmap? = cache.get("$id-$cote")

    fun charger(id: String, fichier: File, cote: Int): ImageBitmap? {
        val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(fichier.path, bornes)
        val o = BitmapFactory.Options().apply { inSampleSize = echantillon(bornes.outWidth, bornes.outHeight, cote) }
        return BitmapFactory.decodeFile(fichier.path, o)?.asImageBitmap()?.also { cache.put("$id-$cote", it) }
    }

    /** Photo redressée et réduite, prête à partager. Les données cachées de la photo, comme le lieu, disparaissent. */
    fun reduire(c: Context, uri: Uri, cote: Int, carre: Boolean): Bitmap {
        val brute = if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val r = rapport(info.size.width, info.size.height, cote, carre)
            d.setTargetSize((info.size.width * r).toInt().coerceAtLeast(1), (info.size.height * r).toInt().coerceAtLeast(1))
        } else ancienne(c, uri, cote, carre)
        if (!carre) return brute
        val n = minOf(brute.width, brute.height)
        return Bitmap.createBitmap(brute, (brute.width - n) / 2, (brute.height - n) / 2, n, n)
    }

    fun jpeg(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()

    private fun ancienne(c: Context, uri: Uri, cote: Int, carre: Boolean): Bitmap {
        val octets = c.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(octets, 0, octets.size, o)
        val b = BitmapFactory.decodeByteArray(octets, 0, octets.size, BitmapFactory.Options().apply { inSampleSize = echantillon(o.outWidth, o.outHeight, cote) })
            ?: throw java.io.IOException("Photo illisible")
        val angle = when (ExifInterface(octets.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
        val r = rapport(b.width, b.height, cote, carre)
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(r, r); postRotate(angle) }, true)
    }

    private fun rapport(l: Int, h: Int, cote: Int, carre: Boolean) = minOf(1f, cote / (if (carre) minOf(l, h) else maxOf(l, h)).toFloat())

    private fun echantillon(l: Int, h: Int, cote: Int): Int { var n = 1; while (maxOf(l, h) / (n * 2) >= cote) n *= 2; return n }
}

/** Image partagée. Elle est réclamée si elle manque sur cet appareil, et apparaît à son arrivée. */
@Composable
fun image(n: Noeud, id: String, cote: Int): ImageBitmap? {
    val presents by n.fichiers.presents.collectAsState()
    val la = id in presents
    var image by remember(id, cote) { mutableStateOf(Images.connue(id, cote)) }
    LaunchedEffect(id, cote, la) {
        if (id.isEmpty() || image != null) return@LaunchedEffect
        if (la) image = withContext(Dispatchers.IO) { n.fichiers.lire(id)?.let { Images.charger(id, it, cote) } } else n.demander(id)
    }
    return image
}

/** Photo de la personne, ou ses initiales. */
@Composable
fun Visage(x: Contexte, id: String, taille: Dp, choisi: Boolean = false) {
    val photo = image(x.noeud, x.profil(id)?.texte("photo").orEmpty(), 256)
    if (photo == null) Pastille(x.nom(id), taille, choisi)
    else Image(photo, null, Modifier.size(taille).clip(CircleShape), contentScale = ContentScale.Crop)
}

/** Demande une photo à la galerie ou à l'appareil photo, puis la rend réduite avec son rapport largeur / hauteur. */
@Composable
fun ChoixPhoto(cote: Int, carre: Boolean, fermer: () -> Unit, retirer: (() -> Unit)? = null, recu: (ByteArray, Float) -> Unit) {
    val contexte = LocalContext.current
    val portee = rememberCoroutineScope()
    var erreur by remember { mutableStateOf<String?>(null) }
    fun lire(uri: Uri?) {
        if (uri == null) return
        portee.launch {
            val photo = withContext(Dispatchers.IO) { runCatching { Images.reduire(contexte, uri, cote, carre).let { Images.jpeg(it) to it.width / it.height.toFloat() } }.getOrNull() }
            if (photo == null) erreur = "Cette photo ne peut pas être lue." else { recu(photo.first, photo.second); fermer() }
        }
    }
    val fichier = remember { File(contexte.cacheDir, "photo/prise.jpg").apply { parentFile!!.mkdirs() } }
    val prise = remember { FileProvider.getUriForFile(contexte, "${contexte.packageName}.photo", fichier) }
    val galerie = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), ::lire)
    val appareil = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { if (it) lire(prise) }
    // L'application se sert aussi de la caméra pour la visio : Android exige alors son accord avant toute photo.
    val accord = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) runCatching { appareil.launch(prise) } else erreur = "Autorisez la caméra pour prendre une photo." }
    fun ouvrir(action: () -> Unit) { runCatching(action).onFailure { erreur = "Aucune application pour cela sur cet appareil." } }
    AlertDialog(
        fermer, confirmButton = {}, dismissButton = { Bouton("Annuler", clic = fermer) }, title = { Titre("Ajouter une photo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
                erreur?.let { Corps(it) }
                Bouton("Choisir dans la galerie", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_photo) {
                    ouvrir { galerie.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                }
                if (contexte.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
                    Bouton("Prendre une photo", Modifier.fillMaxWidth(), icone = R.drawable.ic_camera) { ouvrir { accord.launch(Manifest.permission.CAMERA) } }
                if (retirer != null) Bouton("Retirer la photo", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { retirer(); fermer() }
            }
        },
    )
}

@Composable
fun PhotoEntiere(n: Noeud, id: String, fermer: () -> Unit) = Dialog(fermer, DialogProperties(usePlatformDefaultWidth = false)) {
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClickLabel = "Fermer", onClick = fermer), Alignment.Center) {
        image(n, id, 1280)?.let { Image(it, "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}

/** Message vocal en cours d'enregistrement. */
class Enregistreur(private val c: Context) {
    private var micro: MediaRecorder? = null
    private var debut = 0L
    private val fichier = File(c.cacheDir, "vocal.m4a")

    val duree get() = System.currentTimeMillis() - debut

    @Suppress("DEPRECATION")
    fun commencer(): Boolean {
        Lecteur.arreter()
        val m = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(c) else MediaRecorder()
        return runCatching {
            m.setAudioSource(MediaRecorder.AudioSource.MIC)
            m.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            m.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            m.setAudioChannels(1); m.setAudioSamplingRate(16_000); m.setAudioEncodingBitRate(24_000)
            m.setOutputFile(fichier.path)
            m.prepare(); m.start()
            micro = m; debut = System.currentTimeMillis()
        }.onFailure { m.release() }.isSuccess
    }

    /** Rend le son, ou rien s'il est trop court pour être lisible. */
    fun finir(): ByteArray? {
        val m = micro ?: return null
        micro = null
        val bon = runCatching { m.stop() }.isSuccess
        m.release()
        return if (bon) fichier.readBytes().also { fichier.delete() } else null
    }

    fun annuler() { finir() }

    companion object {
        const val MAX = 120_000L
        fun permis(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}

/** Un seul message vocal à la fois. */
object Lecteur {
    private var lecteur: MediaPlayer? = null
    private val _enCours = MutableStateFlow<String?>(null)
    val enCours: StateFlow<String?> = _enCours.asStateFlow()

    fun basculer(id: String, fichier: File) {
        val meme = _enCours.value == id
        arreter()
        if (meme) return
        val l = MediaPlayer()
        runCatching {
            l.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            l.setDataSource(fichier.path)
            l.setOnCompletionListener { arreter() }
            l.prepare(); l.start()
            lecteur = l; _enCours.value = id
        }.onFailure { l.release() }
    }

    fun arreter() { lecteur?.release(); lecteur = null; _enCours.value = null }
}
