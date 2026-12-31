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
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.ZoneId
import maison.regles.Invites
import maison.regles.Passage
import maison.services.Commandes
import maison.services.RobotVu
import maison.services.Service
import maison.socle.Role
import maison.socle.ecrire
import maison.socle.supprimer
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
        robot("1", "Salon", "Roomba Combo", "travail", "vidange" to true); robot("4", "Entrée", "Roomba Combo", "base", "vidange" to true); robot("2", "Cuisine", "Braava jet", "base", "reservoir" to 60)
        robot("3", "Étage", "Roomba", "pause", "panne" to "les brosses sont bloquées", "plein" to true)
        central.ecrire(Service.TYPE, "stiga", "nom" to "Tondeuse du jardin", "etat" to "tonte", "batterie" to 71, "total" to 35, "lu" to lu)
        Invites.regler(central, "Maison invités", "bienvenue-ici")
    }

    private fun genre(role: Role) {
        appareils(); central.ecrire(Service.TYPE, "robot-1", "etat" to "bloque")
        regle.setContent { Theme(role == Role.CENTRAL, false, heure) { androidx.compose.foundation.layout.Column { val d by central.docs.collectAsState(); GenreRobots(Contexte(central, d, role, "1", samedi)) } } }
        regle.onNodeWithContentDescription("Il, pour Salon").assertIsSelected()
        regle.onNodeWithContentDescription("Elle, pour Salon").performClick().assertIsSelected()
        assertTrue(maison.services.ServiceRobot.elle(docs, "robot-1")); assertEquals(Service.ACTUALISER, Commandes.enCours(docs, "robot-1").single().texte("action"))
    }

    @Test fun telIlOuElle() { genre(Role.TELEPHONE); photo("tel-il-ou-elle") }
    @Test @Config(qualifiers = TAB) fun tabIlOuElle() { genre(Role.CENTRAL); photo("tab-il-ou-elle") }
    @Test fun unRobotAuFeminin() {
        appareils(); central.ecrire(Service.TYPE, "robot-1", "etat" to "bloque", "panne" to "elle est coincée, déplacez-la"); maison.services.ServiceRobot.appeler(central, "robot-1", true, 0)
        Commandes.enCours(docs, "robot-1").forEach { central.supprimer(Commandes.TYPE, it.id) }
        afficher(Role.TELEPHONE, depart = "robots"); photo("tel-robot-feminin"); regle.onNodeWithText("Bloquée").assertExists(); regle.onNodeWithText("Elle a besoin d’aide : elle est coincée, déplacez-la.").assertExists()
    }

    @Test fun telRobots() {
        appareils(); afficher(Role.TELEPHONE, depart = "robots"); photo("tel-robots")
        // Seul le robot posé sur une base qui vide le bac le propose.
        regle.onNodeWithText("Vider le bac").performScrollTo().performClick(); regle.waitForIdle()
        assertEquals("vider", Commandes.enCours(docs, "robot-4").single().texte("action")); regle.onNodeWithText("Demande en cours…", substring = true).assertExists()
        regle.onAllNodesWithContentDescription("Installer iRobot").assertCountEquals(4)
    }

    @Test @Config(qualifiers = TAB) fun tabPageAppareils() { appareils(); afficher(Role.CENTRAL, depart = "robots", seul = false); photo("tab-page-appareils"); regle.onNodeWithText("Tondeuse du jardin").assertExists() }
    @Test fun telPageAppareils() { appareils(); afficher(Role.TELEPHONE, depart = "robots", seul = false); photo("tel-page-appareils") }

    @Test fun telModules() = modules(Role.TELEPHONE, "tel-modules")
    @Test @Config(qualifiers = TAB) fun tabModules() = modules(Role.CENTRAL, "tab-modules")
    private fun modules(role: Role, nom: String) {
        val change = mutableListOf<Pair<String, Boolean>>()
        regle.setContent { Theme(role == Role.CENTRAL, false, heure) { Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState()).padding(d(48, 20))) { ModulesActifs(role, setOf("wifi")) { id, v -> change += id to v } } } }
        photo(nom); regle.onNodeWithText("Wi-Fi invité").performScrollTo().performClick(); regle.onNodeWithText("Tondeuse").performScrollTo().performClick()
        assertEquals(listOf("wifi" to true, "tondeuse" to false), change)
    }

    /** Le widget est dessiné à sa taille puis agrandi : un toucher tombe au bon endroit. */
    @Test fun leWidgetEstAgrandi() {
        val contexte = org.robolectric.RuntimeEnvironment.getApplication(); var touche: Pair<Float, Float>? = null
        val vue = object : android.view.View(contexte) { override fun onTouchEvent(e: android.view.MotionEvent): Boolean { touche = e.x to e.y; return true } }
        val loupe = Loupe(contexte, vue)
        fun exact(n: Int) = android.view.View.MeasureSpec.makeMeasureSpec(n, android.view.View.MeasureSpec.EXACTLY)
        loupe.measure(exact(1300), exact(650)); loupe.layout(0, 0, 1300, 650)
        assertEquals(1000 to 500, vue.width to vue.height)
        loupe.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 1170f, 260f, 0))
        assertEquals(900f, touche!!.first, .5f); assertEquals(200f, touche!!.second, .5f)
    }

    @Test @Config(qualifiers = TAB) fun tabRobots() { appareils(); afficher(Role.CENTRAL, depart = "robots"); photo("tab-robots") }
    @Test @Config(qualifiers = TAB) fun tabAccueilAppareils() { appareils(); afficher(Role.CENTRAL); photo("tab-accueil-appareils") }

    @Test fun telTondeuse() {
        appareils(); afficher(Role.TELEPHONE, depart = "tondeuse"); photo("tel-tondeuse")
        regle.onNodeWithContentDescription("Installer STIGA.GO").assertExists(); regle.onNodeWithText("Lancer la tonte").assertDoesNotExist()
        regle.onNodeWithContentDescription("Actualiser Tondeuse du jardin").performClick(); regle.waitForIdle(); assertEquals("actualiser", Commandes.enCours(docs, "stiga").single().texte("action"))
    }

    @Test fun telWifi() {
        appareils(); afficher(Role.TELEPHONE, depart = "wifi", nuit = true); photo("tel-wifi")
        // Le code dessiné est relu comme le ferait un téléphone.
        val i = android.graphics.BitmapFactory.decodeFile(File("build/photos/tel-wifi.png").path); val px = IntArray(i.width * i.height).also { i.getPixels(it, 0, i.width, 0, 0, i.width, i.height) }
        val lu = com.google.zxing.qrcode.QRCodeReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(com.google.zxing.RGBLuminanceSource(i.width, i.height, px))), mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true))
        assertEquals("WIFI:T:WPA;S:Maison invités;P:bienvenue-ici;;", lu.text)
    }

    private fun ms(jour: Int, h: Int, m: Int) = samedi.plusDays(jour.toLong()).atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun historique(role: Role, nom: String) {
        exemple()
        val liste = listOf(
            Passage("a", "Galaxy S23", "1", ms(-1, 18, 2), ms(0, 9, 14)), Passage("a", "Galaxy S23", "1", ms(0, 12, 30)), Passage("b", "Pixel 8", "2", ms(0, 8, 0), ms(0, 8, 45)),
            Passage("c", "Tablette", "2", ms(-2, 20, 0), ms(-2, 22, 5)), Passage("d", "Ancien", "parti", ms(0, 7, 0), ms(0, 7, 5)), Passage("b", "Pixel 8", "2", ms(-20, 8, 0), ms(-20, 8, 45)),
        ) + (3..9).map { Passage("e", "Redmi", "3", ms(-it, 10, 0), ms(-it, 11, 0)) }
        regle.setContent { Theme(role == Role.CENTRAL, false, heure) { Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState()).padding(d(48, 20)), Arrangement.spacedBy(d(20, 12))) { ListePassages(Contexte(central, docs, role, "1", samedi, ms(0, 17, 50)), liste) } } }
        photo(nom)
    }

    @Test fun telHistorique() {
        historique(Role.TELEPHONE, "tel-historique")
        regle.onNodeWithText("Depuis 12:30 · 5 h 20").assertExists(); regle.onNodeWithText("De 18:02 à 09:14 le samedi 26 · 15 h 12").assertExists()
        regle.onNodeWithText("De 08:00 à 08:45 · 45 min · Pixel 8").assertExists()
        regle.onNodeWithText("De 07:00 à 07:05", substring = true).assertDoesNotExist(); regle.onNodeWithText("Dimanche 6 décembre").assertDoesNotExist()
        regle.onNodeWithText("Voir les jours d’avant").performScrollTo().performClick(); regle.onNodeWithText("Dimanche 6 décembre").assertExists()
        regle.onNodeWithText("Tout le monde").performScrollTo().performClick()
        regle.onAllNodesWithText("Prénom 2").onLast().performClick(); regle.waitForIdle(); regle.onNodeWithText("Depuis 12:30 · 5 h 20").assertDoesNotExist()
    }
    @Test @Config(qualifiers = TAB) fun tabHistorique() = historique(Role.CENTRAL, "tab-historique")

    @Test fun telHistoriqueReserve() {
        appareils(); afficher(Role.TELEPHONE, depart = "wifi")
        regle.onNodeWithText("Historique des connexions").assertDoesNotExist()
        central.ecrire("profil", "2", "admin" to true); regle.waitForIdle()
        regle.onNodeWithText("Historique des connexions").assertDoesNotExist(); regle.onNodeWithText("visibles par les administrateurs", substring = true).assertExists(); photo("tel-wifi-note")
        central.ecrire("profil", "1", "admin" to true); regle.waitForIdle(); regle.onNodeWithText("visibles par les administrateurs", substring = true).assertDoesNotExist()
        regle.onNodeWithText("Historique des connexions").performScrollTo(); photo("tel-wifi-admin")
        regle.onNodeWithText("Historique des connexions").performClick(); regle.waitForIdle(); regle.onNodeWithText("Connexions au Wi-Fi").assertExists()
        // Droit retiré pendant la lecture : la page se ferme.
        central.ecrire("profil", "1", "admin" to false); regle.waitForIdle(); regle.onNodeWithText("Cet historique est réservé aux administrateurs.").assertExists()
    }

    @Test fun telWifiSaisie() {
        exemple(); afficher(Role.TELEPHONE, depart = "wifi"); photo("tel-wifi-saisie")
        regle.onNodeWithContentDescription("Nom du réseau").performTextInput("Invités"); regle.onNodeWithContentDescription("Mot de passe, 8 caractères au moins").performTextInput("court")
        regle.onNodeWithText("Créer le QR code").performClick(); regle.waitForIdle(); assertTrue(Invites.reseau(docs) == null)
        regle.onNodeWithContentDescription("Mot de passe, 8 caractères au moins").performTextInput("-plus-long"); regle.onNodeWithText("Créer le QR code").performClick(); regle.waitForIdle()
        assertEquals("court-plus-long".length, Invites.reseau(docs)!!.cle.length); regle.onNodeWithContentDescription("QR code du Wi-Fi invité").assertExists()
    }

    @Test @Config(qualifiers = TAB) fun tabConnexions() {
        regle.setContent { Theme(true, false, heure) { Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.spacedBy(24.dp)) {
            ConnexionRobots(EtatRobots(listOf("Salon"), vus = listOf(RobotVu("x", "Cuisine", "Braava jet", "")), problemes = mapOf("a" to "Salon est introuvable sur le Wi-Fi de cette tablette. Vérifiez qu’il est allumé et sur le même réseau")), { _, _ -> }, {}, {}) {}
            ConnexionRobots(EtatRobots(), { _, _ -> }, {}, {}) {}; ConnexionStiga(EtatConnexion(relie = true, probleme = "Compte Stiga accepté, mais liaison impossible avec le serveur de la tondeuse (broker2) : pas de réponse", essai = listOf("Compte : accepté, tondeuse trouvée (modèle A 750, serveur broker2)", "Liaison directe, broker2 : relié, mais la tondeuse ne répond pas", "Service en ligne : la tondeuse répond (base, batterie 64 %)")), { _, _ -> }) {}
        } } }
        photo("tab-liaisons")
    }

    @Test @Config(qualifiers = TAB) fun tabComptes() {
        var demande = ""
        fun lignes(e: EtatConnexion, mail: (String) -> Unit) = listOf(
            LigneCompte("Robots iRobot", R.drawable.ic_robot, "Relié, mais la lecture échoue", true) {}, LigneCompte("Tondeuse Stiga", R.drawable.ic_tondeuse, "Non relié") { ConnexionStiga(e, { _, _ -> }, mail = mail) {} },
            LigneCompte("Borne Ohme", R.drawable.ic_recharge, "Relié") {},
        )
        regle.setContent { Theme(true, false, heure) { Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState()).padding(32.dp)) { ListeComptes(lignes(EtatConnexion()) { demande = it }) } } }
        photo("tab-comptes"); regle.onNodeWithText("Tondeuse Stiga").performClick(); regle.onNodeWithContentDescription("Adresse e-mail").performTextInput("a@b.c")
        regle.onNodeWithText("Je me connecte avec Google").performClick(); photo("tab-comptes-google"); regle.onNodeWithText("Recevoir l’e-mail").performClick(); regle.waitForIdle(); assertEquals("a@b.c", demande)
    }
}
