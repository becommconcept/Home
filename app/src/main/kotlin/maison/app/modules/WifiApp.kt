package maison.app.modules

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import maison.app.Bouton
import maison.app.Carte
import maison.app.Champ
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Vide
import maison.app.d
import maison.app.t
import maison.regles.Invites
import maison.services.Commandes
import maison.services.Service
import maison.services.ServiceWifi
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

/** Wi-Fi des invités : un QR code à montrer, et l'interrupteur du réseau si le boîtier est relié. */
object WifiApp : ModuleApp {
    override val module = Module("wifi", "Wi-Fi invité", Onglet.MAISON, setOf(Invites.TYPE))
    override val icone = R.drawable.ic_wifi

    private fun etat(x: Contexte) = Service.etat(x.docs, ServiceWifi.ID)
    override fun accueil(x: Contexte) = etat(x)?.oui("allume") == true

    override fun resume(x: Contexte): Pair<String, String> {
        val nom = Invites.reseau(x.docs)?.nom
        return when { etat(x) == null -> "Wi-Fi invité"; etat(x)!!.oui("allume") -> "Wi-Fi invité allumé"; else -> "Wi-Fi invité éteint" } to (nom ?: "Réseau à indiquer")
    }

    @Composable
    override fun Ecran(x: Contexte) {
        val reseau = Invites.reseau(x.docs)
        val e = etat(x)
        var modifier by rememberSaveable { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(20, 12)), Alignment.CenterHorizontally) {
            if (e != null) {
                val attente = Commandes.enCours(x.docs, ServiceWifi.ID).isNotEmpty()
                val allume = e.oui("allume")
                Carte(Modifier.fillMaxWidth()) {
                    Texte(if (allume) "Réseau allumé" else "Réseau éteint", t(52, 26), graisse = 800)
                    if (attente) Note("Demande en cours…") else if (e.a("erreur")) Corps(e.texte("erreur"))
                    Espace(18, 12)
                    Bouton(if (allume) "Éteindre" else "Allumer", Modifier.fillMaxWidth(), fort = !allume, actif = !attente) { Commandes.envoyer(x.noeud, ServiceWifi.ID, if (allume) ServiceWifi.ETEINDRE else ServiceWifi.ALLUMER, null, System.currentTimeMillis()) }
                }
            }
            if (reseau == null && x.role == Role.TELEPHONE && !x.configure) Vide("Un administrateur doit indiquer le réseau des invités.")
            else if (reseau == null || modifier) Saisie(x, reseau?.nom.orEmpty(), reseau?.cle.orEmpty(), reseau != null) { modifier = false }
            else {
                // Éteint, le code ne servirait à rien à un invité.
                if (e == null || e.oui("allume")) Carte(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        CodeQr(reseau.code, Modifier.width(d(680, 290)))
                        Espace(18, 12)
                        Texte(reseau.nom, t(46, 23), graisse = 800)
                        if (reseau.cle.isNotEmpty()) Corps(reseau.cle)
                        Note("À scanner avec l’appareil photo du téléphone")
                    }
                }
                if (x.role == Role.CENTRAL || x.configure) Bouton("Changer ce réseau", Modifier.fillMaxWidth(), icone = R.drawable.ic_crayon) { modifier = true }
            }
            Espace(20, 12)
        }
    }

    @Composable
    private fun Saisie(x: Contexte, nomActuel: String, cleActuelle: String, annulable: Boolean, fermer: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
        var nom by rememberSaveable { mutableStateOf(nomActuel) }
        var cle by rememberSaveable { mutableStateOf(cleActuelle) }
        Titre("Réseau des invités")
        Note("Recopiez le nom et le mot de passe réglés sur votre box ou votre boîtier. Ce que vous écrivez ici sert au QR code et ne change pas le réseau.")
        Champ(nom, { nom = it }, "Nom du réseau", Modifier.fillMaxWidth(), KeyboardCapitalization.None, ImeAction.Next)
        Champ(cle, { cle = it }, "Mot de passe, 8 caractères au moins", Modifier.fillMaxWidth(), KeyboardCapitalization.None)
        Bouton("Enregistrer", Modifier.fillMaxWidth(), fort = true, actif = Invites.valable(nom, cle)) { Invites.regler(x.noeud, nom, cle); fermer() }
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
