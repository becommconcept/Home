package maison.app.modules

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import maison.app.defile
import maison.app.Bouton
import maison.app.Carte
import maison.app.Champ
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.HistoriqueWifi
import maison.app.LocalInterieure
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Vide
import maison.app.d
import maison.app.t
import maison.regles.Invites
import maison.regles.Profils
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

/** Wi-Fi des invités : un QR code créé avec le nom et le mot de passe saisis. L'application ne touche pas au réseau. Les administrateurs y trouvent aussi l'historique des connexions. */
object WifiApp : ModuleApp {
    override val module = Module("wifi", "Wi-Fi invité", Onglet.MAISON, setOf(Invites.TYPE))
    override val icone = R.drawable.ic_wifi
    override val nomCourt = "Wi-Fi"

    private const val HISTORIQUE = "historique"
    override fun titre(x: Contexte, interieure: String?) = if (interieure == HISTORIQUE) "Connexions au Wi-Fi" else module.nom

    override fun accueil(x: Contexte) = false

    override fun resume(x: Contexte): Pair<String, String> = "Wi-Fi invité" to (Invites.reseau(x.docs)?.nom ?: "Créer le QR code")

    @Composable
    override fun Ecran(x: Contexte) {
        val lieu = LocalInterieure.current
        if (lieu.id == HISTORIQUE) return HistoriqueWifi(x)
        val reseau = Invites.reseau(x.docs)
        val admins = Profils.admins(x.docs)
        var modifier by rememberSaveable { mutableStateOf(false) }
        Column(Modifier.imePadding().defile(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterHorizontally) {
            if (reseau == null && x.role == Role.TELEPHONE && !x.configure) Vide("Un administrateur doit indiquer le réseau des invités.")
            else if (reseau == null || modifier) Saisie(x, reseau?.nom.orEmpty(), reseau?.cle.orEmpty(), reseau != null) { modifier = false }
            else {
                Carte(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        CodeQr(reseau.code, Modifier.width(d(680, 290)))
                        Espace(18, 12)
                        Texte(reseau.nom, t(46, 23), graisse = 800)
                        if (reseau.cle.isNotEmpty()) Corps(reseau.cle)
                        Note("À scanner avec l’appareil photo du téléphone")
                    }
                }
                if (x.role == Role.CENTRAL || x.configure) Bouton("Modifier", Modifier.fillMaxWidth(), icone = R.drawable.ic_crayon) { modifier = true }
            }
            // Chacun sait que ses heures sont notées ; seuls les administrateurs les lisent.
            if (admins.isNotEmpty()) {
                if (x.role == Role.CENTRAL || admins.any { it.id == x.moi }) Bouton("Historique des connexions", Modifier.fillMaxWidth(), icone = R.drawable.ic_famille) { lieu.ouvrir(HISTORIQUE) }
                else Note("Les heures de connexion de chaque téléphone au Wi-Fi de la maison sont notées et visibles par les administrateurs.")
            }
            Espace(20, 12)
        }
    }

    @Composable
    private fun Saisie(x: Contexte, nomActuel: String, cleActuelle: String, annulable: Boolean, fermer: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
        var nom by rememberSaveable { mutableStateOf(nomActuel) }
        var cle by rememberSaveable { mutableStateOf(cleActuelle) }
        Titre("Réseau des invités")
        Note("Recopiez exactement le nom et le mot de passe de votre réseau invité, majuscules comprises. Le QR code est créé avec ces deux informations.")
        Champ(nom, { nom = it }, "Nom du réseau", Modifier.fillMaxWidth(), KeyboardCapitalization.None, ImeAction.Next)
        Champ(cle, { cle = it }, "Mot de passe, 8 caractères au moins", Modifier.fillMaxWidth(), KeyboardCapitalization.None)
        Bouton("Créer le QR code", Modifier.fillMaxWidth(), fort = true, actif = Invites.valable(nom, cle)) { Invites.regler(x.noeud, nom, cle); fermer() }
        if (annulable) Bouton("Annuler", Modifier.fillMaxWidth(), clic = fermer)
    }

    /** Fond blanc et marge de quatre carrés obligatoires, même la nuit : sans eux, certains téléphones ne lisent pas le code. */
    @Composable
    private fun CodeQr(texte: String, modifier: Modifier) {
        val m = remember(texte) { Encoder.encode(texte, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix }
        Canvas(modifier.aspectRatio(1f).clip(RoundedCornerShape(d(24, 14))).background(Color.White).semantics { contentDescription = "QR code du Wi-Fi invité" }) {
            // Taille et place entières en pixels : pas de lignes claires entre les carrés.
            val cote = (size.width / (m.width + 8)).toInt().toFloat(); val marge = ((size.width - cote * m.width) / 2).toInt().toFloat()
            for (l in 0 until m.height) for (k in 0 until m.width) if (m[k, l].toInt() == 1) drawRect(Color.Black, Offset(marge + k * cote, marge + l * cote), Size(cote, cote))
        }
    }
}
