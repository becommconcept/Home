package maison.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.ZoneId
import maison.regles.Invites
import maison.services.Commandes
import maison.services.RobotVu
import maison.services.Service
import maison.socle.Role
import maison.socle.ecrire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransAppareilsTest : Ecrans() {
    private val docs get() = central.docs.value

    private fun appareils() {
        exemple()
        val lu = heure.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun robot(id: String, nom: String, modele: String, etat: String, vararg plus: Pair<String, Any?>) = central.ecrire(Service.TYPE, "robot-$id", "nom" to nom, "modele" to modele, "etat" to etat, "batterie" to 82, "lu" to lu, *plus)
        robot("1", "Salon", "Roomba Combo", "travail"); robot("2", "Cuisine", "Braava jet", "base", "reservoir" to 60)
        robot("3", "Étage", "Roomba", "pause", "panne" to "les brosses sont bloquées", "plein" to true)
        central.ecrire(Service.TYPE, "stiga", "nom" to "Tondeuse du jardin", "etat" to "tonte", "batterie" to 71, "total" to 35, "lu" to lu)
        Invites.regler(central, "Maison invités", "bienvenue-ici"); central.ecrire(Service.TYPE, "wifi", "allume" to true, "lu" to lu)
    }

    @Test fun telRobots() {
        appareils(); afficher(Role.TELEPHONE, depart = "robots"); photo("tel-robots")
        regle.onNodeWithText("Arrêter").performClick(); regle.waitForIdle()
        assertEquals("arreter", Commandes.enCours(docs, "robot-1").single().texte("action")); regle.onNodeWithText("Demande en cours…").assertExists()
        regle.onAllNodesWithText("Retour à la base").onFirst().performScrollTo()
    }

    @Test @Config(qualifiers = TAB) fun tabRobots() { appareils(); afficher(Role.CENTRAL, depart = "robots"); photo("tab-robots") }
    @Test @Config(qualifiers = TAB) fun tabAccueilAppareils() { appareils(); afficher(Role.CENTRAL); photo("tab-accueil-appareils") }

    @Test fun telTondeuse() {
        appareils(); afficher(Role.TELEPHONE, depart = "tondeuse"); photo("tel-tondeuse")
        regle.onNodeWithText("Retour à la base").performClick(); regle.waitForIdle(); assertEquals("rentrer", Commandes.enCours(docs, "stiga").single().texte("action"))
    }

    @Test fun telWifi() {
        appareils(); afficher(Role.TELEPHONE, depart = "wifi", nuit = true); photo("tel-wifi")
        // Le code dessiné est relu comme le ferait un téléphone.
        val i = android.graphics.BitmapFactory.decodeFile(File("build/photos/tel-wifi.png").path); val px = IntArray(i.width * i.height).also { i.getPixels(it, 0, i.width, 0, 0, i.width, i.height) }
        val lu = com.google.zxing.qrcode.QRCodeReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(com.google.zxing.RGBLuminanceSource(i.width, i.height, px))), mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true))
        assertEquals("WIFI:T:WPA;S:Maison invités;P:bienvenue-ici;;", lu.text)
        regle.onNodeWithText("Éteindre").performClick(); regle.waitForIdle(); assertEquals("eteindre", Commandes.enCours(docs, "wifi").single().texte("action"))
    }

    @Test fun telWifiSaisie() {
        exemple(); afficher(Role.TELEPHONE, depart = "wifi"); photo("tel-wifi-saisie")
        regle.onNodeWithContentDescription("Nom du réseau").performTextInput("Invités"); regle.onNodeWithContentDescription("Mot de passe, 8 caractères au moins").performTextInput("court")
        regle.onNodeWithText("Enregistrer").performClick(); regle.waitForIdle(); assertTrue(Invites.reseau(docs) == null)
        regle.onNodeWithContentDescription("Mot de passe, 8 caractères au moins").performTextInput("-plus-long"); regle.onNodeWithText("Enregistrer").performClick(); regle.waitForIdle()
        assertEquals("court-plus-long".length, Invites.reseau(docs)!!.cle.length); regle.onNodeWithContentDescription("QR code du Wi-Fi invité").assertExists()
    }

    @Test @Config(qualifiers = TAB) fun tabConnexions() {
        regle.setContent { Theme(true, false, heure) { Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.spacedBy(24.dp)) {
            ConnexionRobots(EtatRobots(listOf("Salon"), vus = listOf(RobotVu("x", "Cuisine", "Braava jet", "")), problemes = mapOf("a" to "Salon est introuvable sur le Wi-Fi de cette tablette. Vérifiez qu’il est allumé et sur le même réseau")), { _, _ -> }, {}, {}) {}
            ConnexionRobots(EtatRobots(), { _, _ -> }, {}, {}) {}; ConnexionStiga(EtatConnexion(relie = true, probleme = "Compte Stiga accepté, mais liaison impossible avec le serveur de la tondeuse (broker2) : pas de réponse", essai = listOf("Compte : accepté, tondeuse trouvée (modèle A 750, serveur broker2)", "Liaison directe, broker2 : relié, mais la tondeuse ne répond pas", "Service en ligne : la tondeuse répond (base, batterie 64 %)")), { _, _ -> }) {}; ConnexionWifi(EtatConnexion(), { _, _ -> }) {}
        } } }
        photo("tab-liaisons")
    }

    @Test @Config(qualifiers = TAB) fun tabComptes() {
        var demande = ""
        fun lignes(e: EtatConnexion, mail: (String) -> Unit) = listOf(
            LigneCompte("Robots iRobot", R.drawable.ic_robot, "Relié, mais la lecture échoue", true) {}, LigneCompte("Tondeuse Stiga", R.drawable.ic_tondeuse, "Non relié") { ConnexionStiga(e, { _, _ -> }, mail = mail) {} },
            LigneCompte("Borne Ohme", R.drawable.ic_recharge, "Relié") {}, LigneCompte("Boîtier TP-Link", R.drawable.ic_wifi, "Non relié") {},
        )
        regle.setContent { Theme(true, false, heure) { Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState()).padding(32.dp)) { ListeComptes(lignes(EtatConnexion()) { demande = it }) } } }
        photo("tab-comptes"); regle.onNodeWithText("Tondeuse Stiga").performClick(); regle.onNodeWithContentDescription("Adresse e-mail").performTextInput("a@b.c")
        regle.onNodeWithText("Je me connecte avec Google").performClick(); photo("tab-comptes-google"); regle.onNodeWithText("Recevoir l’e-mail").performClick(); regle.waitForIdle(); assertEquals("a@b.c", demande)
    }
}
