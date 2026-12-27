package maison.app.modules

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Icone
import maison.app.Maison
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Telephonie
import maison.app.Visage
import maison.app.d
import maison.regles.Appels
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

object AppelsApp : ModuleApp {
    override val module = Module("appels", "Appels et visio", Onglet.FAMILLE, emptySet())
    override val icone = R.drawable.ic_appel

    /** Rien n'attend jamais ici : c'est une action, à portée de main parmi les icônes. */
    override fun accueil(x: Contexte) = false

    override fun resume(x: Contexte) = "Appeler la famille" to "À la voix ou en visio"

    /** Tout le monde sauf la personne qui appelle. L'écran central compte comme le profil Maison. */
    fun tous(x: Contexte) = (listOf(Appels.MAISON) + x.profils.map { it.id }) - (x.moi ?: Appels.MAISON)

    @Composable
    override fun Ecran(x: Contexte) {
        val contexte = LocalContext.current
        val app = contexte.applicationContext as? Maison
        fun appeler(qui: List<String>, video: Boolean) { app?.telephonie?.lancer(qui, video) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(18, 10))) {
            if (app != null && !Telephonie.pleinEcran(contexte)) Carte(Modifier.fillMaxWidth()) {
                Corps("Autorisez l’affichage plein écran pour voir les appels quand cet appareil est verrouillé.")
                Espace(16, 10)
                Bouton("Autoriser", Modifier.fillMaxWidth(), fort = true) { runCatching { contexte.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${contexte.packageName}"))) } }
            }
            val autres = x.profils.filter { it.id != x.moi }
            if (autres.isNotEmpty()) Ligne("Toute la famille", "Sonne sur tous les appareils", { Embleme(R.drawable.ic_famille) }) { appeler(tous(x), it) }
            if (x.role == Role.TELEPHONE) Ligne("Maison", "Sonne sur l’écran central", { Embleme(R.drawable.ic_maison) }) { appeler(listOf(Appels.MAISON), it) }
            autres.forEach { p -> Ligne(p.texte("nom"), "Sur son téléphone", { Visage(x, p.id, d(100, 50)) }) { appeler(listOf(p.id), it) } }
            if (autres.isEmpty()) Note("Les personnes de la famille apparaissent ici dès qu’elles ont un profil.")
            Espace(20, 12)
        }
    }

    @Composable
    internal fun Embleme(icone: Int) = Box(Modifier.size(d(100, 50)).clip(CircleShape).background(Color(0xFF1D5FA8)), Alignment.Center) { Icone(icone, d(54, 27), couleur = Color.White) }

    @Composable
    private fun Ligne(nom: String, note: String, visage: @Composable () -> Unit, appeler: (video: Boolean) -> Unit) = Carte(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(22, 12)), Alignment.CenterVertically) {
            visage()
            Column(Modifier.weight(1f)) { Corps(nom, graisse = 800); Note(note) }
            BoutonRond(R.drawable.ic_appel, "Appel audio, $nom") { appeler(false) }
            BoutonRond(R.drawable.ic_visio, "Appel visio, $nom") { appeler(true) }
        }
    }
}
