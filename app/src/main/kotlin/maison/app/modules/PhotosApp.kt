package maison.app.modules

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import maison.app.Bouton
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Images
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.app.grand
import maison.app.image
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

/** Photos montrées par l'écran central en veille. Chacun peut en ajouter depuis son téléphone. */
object PhotosApp : ModuleApp {
    const val TYPE = "cadre"
    private const val MAX = 100
    override val module = Module("photos", "Photos de la veille", Onglet.LOISIRS, setOf(TYPE))
    override val icone = R.drawable.ic_photo

    fun toutes(x: Contexte) = x.docs.deType(TYPE).sortedByDescending { it.nombre("quand") }

    override fun accueil(x: Contexte) = false
    override fun hauteurFixe(x: Contexte) = toutes(x).isNotEmpty()

    override fun resume(x: Contexte) = toutes(x).size.let { n -> (if (n == 0) "Aucune photo" else if (n == 1) "1 photo" else "$n photos") to "Montrées par l’écran central en veille" }

    @Composable
    override fun Ecran(x: Contexte) {
        val contexte = LocalContext.current
        val portee = rememberCoroutineScope()
        var reste by remember { mutableStateOf(0) }
        var probleme by remember { mutableStateOf<String?>(null) }
        var retirer by rememberSaveable { mutableStateOf<String?>(null) }
        val photos = toutes(x)
        fun ajouter(uris: List<Uri>) {
            val prises = uris.take((MAX - photos.size).coerceAtLeast(0))
            probleme = if (prises.size < uris.size) "Le cadre garde $MAX photos au plus." else null
            reste = prises.size
            portee.launch {
                var ratees = 0
                prises.forEach { u ->
                    val octets = withContext(Dispatchers.IO) { runCatching { Images.jpeg(Images.reduire(contexte, u, 1600, false)) }.getOrNull() }
                    if (octets == null) ratees++ else x.noeud.ecrire(TYPE, champs = arrayOf("photo" to x.noeud.joindre(octets), "auteur" to x.moi, "quand" to System.currentTimeMillis()))
                    reste--
                }
                if (ratees > 0) probleme = if (ratees == 1) "Une photo n’a pas pu être lue." else "$ratees photos n’ont pas pu être lues."
            }
        }
        val galerie = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { ajouter(it) }
        val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { ajouter(it) }
        fun ouvrir(action: () -> Unit) { runCatching(action).onFailure { probleme = "Aucune application pour cela sur cet appareil." } }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(18, 10))) {
            Bouton("Choisir dans la galerie", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_photo) { ouvrir { galerie.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
            Bouton("Choisir dans Google Drive", Modifier.fillMaxWidth(), icone = R.drawable.ic_plus) { ouvrir { documents.launch(arrayOf("image/*")) } }
            Note("Pour Google Drive : dans la fenêtre qui s’ouvre, touchez le menu en haut à gauche, puis Drive.")
            if (reste > 0) Note("Ajout en cours, encore $reste…", couleur = c.info)
            probleme?.let { Note(it, couleur = c.info) }
            if (photos.isEmpty()) Vide("Les photos choisies ici défilent sur l’écran central quand personne ne s’en sert.")
            else LazyVerticalGrid(GridCells.Fixed(if (grand) 4 else 3), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(d(12, 6)), verticalArrangement = Arrangement.spacedBy(d(12, 6))) {
                items(photos, key = { it.id }) { p ->
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(d(22, 12))).background(c.doux).clickable(onClickLabel = "Retirer") { retirer = p.id }) {
                        image(x.noeud, p.texte("photo"), 400)?.let { Image(it, "Photo de ${x.nom(p.texte("auteur"))}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                }
            }
        }
        retirer?.let { id -> Confirmer("Retirer cette photo ?", "L’écran central ne la montrera plus.", "Retirer", { retirer = null }) { x.noeud.supprimer(TYPE, id) } }
    }
}
