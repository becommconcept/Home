package maison.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import maison.regles.Arrivees
import maison.regles.Taches
import maison.socle.Central
import maison.socle.Invitation
import maison.socle.Lien
import maison.socle.Role
import maison.socle.deType
import maison.socle.ecrire
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TEL = "w390dp-h844dp-xxhdpi"
private const val TAB = "w800dp-h1280dp-xhdpi"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransTest {
    @get:Rule val regle = createComposeRule()
    private val dossier = Files.createTempDirectory("ecrans").toFile()
    private val central = Central(dossier, 0)
    private val samedi = LocalDate.of(2026, 12, 26)
    private val heure = samedi.atTime(17, 50)

    @After fun ranger() { central.fermer(); dossier.deleteRecursively() }

    private fun exemple() {
        fun ms(h: Int, m: Int) = samedi.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        (1..4).forEach { central.ecrire("profil", "$it", "nom" to "Prénom $it") }
        Arrivees.regler(central, "2", 6, 18 * 60 + 30)
        Arrivees.regler(central, "3", 6, 17 * 60)
        central.ecrire("message", "a", "texte" to "Je suis à la maison", "auteur" to "3", "quand" to ms(17, 3))
        Arrivees.decaler(central, "2", "Prénom 2", samedi, 19 * 60 + 15, ms(17, 42))
        central.ecrire("message", "b", "texte" to "D’accord, je lance le repas pour 19:30", "auteur" to "1", "quand" to ms(17, 45))
        listOf("Lait", "Pain", "Œufs").forEach { central.ecrire("article", it, "nom" to it) }
        central.ecrire("article", "Pain", "fait" to true)
        central.ecrire(Taches.TYPE, "t1", "nom" to "Sortir les poubelles", "jour" to 6, "qui" to "2")
        central.ecrire(Taches.TYPE, "t2", "nom" to "Mettre la table", "jour" to 6, "qui" to "")
    }

    private fun afficher(role: Role, nuit: Boolean = false, depart: String = ACCUEIL, lien: Lien = Lien.CONNECTE, quand: LocalDateTime = heure) =
        regle.setContent {
            Theme(role == Role.CENTRAL, nuit, quand) {
                val docs by central.docs.collectAsState()
                val x = Contexte(central, docs, role, if (role == Role.TELEPHONE) "1" else null, quand.toLocalDate())
                Navigation(x, modulesPour(role, emptySet()), lien, depart) {}
            }
        }

    private fun photo(nom: String) {
        regle.waitForIdle()
        val f = File("build/photos/$nom.png").apply { parentFile!!.mkdirs() }
        val vue = (regle.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val image = Bitmap.createBitmap(vue.width, vue.height, Bitmap.Config.ARGB_8888)
        regle.runOnUiThread { vue.draw(Canvas(image)) }
        f.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun telAccueil() { exemple(); afficher(Role.TELEPHONE); photo("tel-accueil") }
    @Test fun telNuitHorsLigne() { exemple(); afficher(Role.TELEPHONE, true, lien = Lien.CHERCHE); photo("tel-nuit") }
    @Test fun telMessages() { exemple(); afficher(Role.TELEPHONE, depart = "messages"); photo("tel-messages") }
    @Test fun telArrivees() { exemple(); Arrivees.regler(central, "1", 6, 1110); afficher(Role.TELEPHONE, depart = "arrivees"); photo("tel-arrivees") }

    @Test fun telCourses() {
        exemple(); afficher(Role.TELEPHONE, depart = "courses")
        regle.onNode(hasSetTextAction()).performTextInput("Beurre")
        regle.onNodeWithContentDescription("Ajouter").performClick()
        regle.onNodeWithText("Lait").performClick()
        photo("tel-courses")
        assertEquals(setOf("Lait", "Pain"), central.docs.value.deType("article").filter { it.oui("fait") }.map { it.texte("nom") }.toSet())
        regle.onNodeWithText("Retirer les 2 articles cochés").performClick()
        assertEquals(setOf("Beurre", "Œufs"), central.docs.value.deType("article").map { it.texte("nom") }.toSet())
    }

    @Test fun telTaches() {
        exemple(); afficher(Role.TELEPHONE, depart = "taches"); photo("tel-taches")
        regle.onNodeWithText("Ajouter une tâche").performScrollTo().performClick()
        regle.onNode(hasSetTextAction()).performScrollTo().performTextInput("Vaisselle")
        regle.onNodeWithText("Dimanche").performScrollTo().performClick()
        regle.onNodeWithText("Ajouter").performScrollTo(); photo("tel-taches-ajout")
        regle.onNodeWithText("Ajouter").performClick()
        assertEquals(7L, central.docs.value.deType("tache").single { it.texte("nom") == "Vaisselle" }.nombre("jour"))
    }

    @Test fun arriveeDecalee() {
        exemple(); Arrivees.regler(central, "1", 6, 1110); afficher(Role.TELEPHONE, depart = "arrivees")
        regle.onNodeWithText("+30 min").performScrollTo().performClick()
        assertEquals("Prénom 1 arrivera à 19:00 au lieu de 18:30", central.docs.value.values.single { it.id == "arrivee-1-2026-12-26" && it.type == "message" }.texte("texte"))
    }

    @Test @Config(qualifiers = TAB) fun tabAccueil() { exemple(); afficher(Role.CENTRAL); photo("tab-accueil") }
    @Test @Config(qualifiers = TAB) fun tabNuit() { exemple(); afficher(Role.CENTRAL, true); photo("tab-nuit") }
    @Test @Config(qualifiers = TAB) fun tabMessages() { exemple(); afficher(Role.CENTRAL, depart = "messages"); photo("tab-messages") }
    @Test @Config(qualifiers = TAB) fun tabTouteNeuve() { afficher(Role.CENTRAL); photo("tab-vide") }

    @Test @Config(qualifiers = TAB) fun tabArrivees() {
        exemple(); afficher(Role.CENTRAL, depart = "arrivees")
        regle.onNodeWithText("Prénom 3").performClick(); photo("tab-arrivees")
    }

    @Test fun demarrage() {
        var choix = ""
        regle.setContent { Theme(false, false, heure) { ChoixRole({ choix = "central" }) { choix = "tel" } } }
        photo("demarrage")
        regle.onNodeWithText("Téléphone").performClick(); assertEquals("tel", choix)
    }

    @Test fun liaison() {
        var recu = ""
        regle.setContent { Theme(false, false, heure) { FormulaireLiaison(true, false, null, {}) { code, _ -> recu = code } } }
        regle.onNode(hasSetTextAction()).performTextInput("k7qf-2mxp"); photo("liaison")
        regle.onNodeWithText("Relier").performClick(); assertEquals("K7QF-2MXP", recu)
    }

    @Test @Config(qualifiers = TAB) fun reglages() {
        var invite = false
        regle.setContent {
            Theme(true, false, heure) {
                androidx.compose.foundation.layout.Column {
                    Appareils(listOf(maison.socle.Appareil("a", "Téléphone 1", "")), setOf("a"), Invitation("K7QF2MXP", 0), "192.168.1.20", { invite = true }, {}, {})
                    ModulesActifs(Role.CENTRAL, setOf("courses")) { _, _ -> }
                }
            }
        }
        photo("tab-reglages")
        regle.onNodeWithText("Nouveau code").performClick(); assertTrue(invite)
    }

    @Test fun distance() {
        regle.setContent {
            Theme(false, false, heure) {
                androidx.compose.foundation.layout.Column(Modifier.background(c.fond).padding(20.dp), androidx.compose.foundation.layout.Arrangement.spacedBy(30.dp)) {
                    EtatDistance(Role.CENTRAL, EtatInternet(), false, false, false, {}) {}
                    EtatDistance(Role.TELEPHONE, EtatInternet(actif = true, connexion = "https://exemple"), true, false, false, {}) {}
                    EtatDistance(Role.TELEPHONE, EtatInternet(actif = true, identifie = true), true, true, true, {}) {}
                }
            }
        }
        photo("tel-distance")
        regle.onNodeWithText("Relié par Internet.").assertExists()
    }

    @Test fun telAlerte() {
        exemple(); maison.regles.Alertes.batterie(central, 20, false, 1); afficher(Role.TELEPHONE); photo("tel-alerte")
        regle.onNodeWithText("Écran central : batterie à 20 %. Branchez la tablette.").assertExists()
    }

    @Test fun reglagesAvis() {
        var r by androidx.compose.runtime.mutableStateOf(maison.regles.ReglageAvis())
        regle.setContent {
            Theme(false, false, heure) {
                androidx.compose.foundation.layout.Column(Modifier.background(c.fond).padding(20.dp)) { ChoixAvis(r, { r = it }, true, false, {}) {} }
            }
        }
        photo("tel-avis")
        regle.onNodeWithText("2 h").performClick(); assertEquals(120, r.rappel)
        regle.onNodeWithText("Messages").performClick(); assertTrue(!r.messages)
    }
}
