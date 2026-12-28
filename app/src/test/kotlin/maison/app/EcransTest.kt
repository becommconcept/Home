package maison.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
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

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransTest : Ecrans() {
    /** Sans rien à montrer, l'accueil n'a que de petites icônes, qui ouvrent les modules. */
    @Test fun telAccueilCalme() {
        central.ecrire("profil", "1", "nom" to "Prénom 1"); afficher(Role.TELEPHONE); photo("tel-accueil-calme")
        regle.onNodeWithText("Saint Étienne").assertExists(); regle.onNodeWithText("Liste vide").assertDoesNotExist()
        regle.onNodeWithText("Courses").performScrollTo().performClick(); regle.waitForIdle(); regle.onNodeWithText("La liste est vide. Ajoutez un article ci-dessous.").assertExists()
    }
    @Test @Config(qualifiers = TAB) fun tabAccueilCalme() { central.ecrire("profil", "1", "nom" to "Prénom 1"); afficher(Role.CENTRAL); photo("tab-accueil-calme") }
    @Test fun telAccueil() { exemple(); afficher(Role.TELEPHONE); photo("tel-accueil") }
    @Test fun telNuitHorsLigne() { exemple(); afficher(Role.TELEPHONE, true, lien = Lien.CHERCHE); photo("tel-nuit") }
    @Test fun telMessages() { exemple(); afficher(Role.TELEPHONE, depart = "messages/famille"); photo("tel-messages") }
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

    private fun poubelles() = central.docs.value.deType("tache").single { it.texte("nom") == "Poubelles" }

    @Test fun telTacheRecurrente() {
        exemple(); afficher(Role.TELEPHONE, depart = "taches")
        regle.onNodeWithText("Ajouter une tâche").performScrollTo().performClick()
        regle.onNode(hasSetTextAction()).performTextInput("Poubelles")
        regle.onNodeWithText("Tous les 15 jours").performClick(); regle.onNodeWithText("Dimanche").performScrollTo().performClick()
        regle.onNodeWithText("Dimanche 3 janvier").performScrollTo().performClick()
        regle.onNodeWithText("Ne l’afficher qu’à partir d’une heure").performScrollTo().performClick(); regle.onNodeWithText("À partir de 17:00").assertExists(); photo("tel-taches-quinzaine")
        regle.onNodeWithText("Ajouter").performScrollTo().performClick()
        assertEquals(listOf("quinzaine", "2027-01-03", "1020"), poubelles().let { listOf(it.texte("rythme"), it.texte("depart"), "${it.nombre("heure")}") })
        regle.onNodeWithText("Un dimanche sur deux, prochaine fois le dimanche 3 janvier, à partir de 17:00").performScrollTo(); photo("tel-taches-liste")
        regle.onNodeWithText("Poubelles").performTouchInput { longClick() }; photo("tel-taches-options")
        regle.onNodeWithText("Reporter au lundi 4 janvier").performClick(); assertEquals("2027-01-04", poubelles().texte("reporteA")); regle.onNodeWithText("Reportée au lundi 4 janvier").assertExists()
        regle.onNodeWithText("Poubelles").performScrollTo().performTouchInput { longClick() }; regle.onNodeWithText("Modifier").performClick()
        regle.onNodeWithText("Modifier la tâche").assertExists(); regle.onNodeWithText("Chaque jour").performClick(); regle.onNodeWithText("Garder").performScrollTo().performClick()
        assertEquals("jour", poubelles().texte("rythme")); assertEquals("", poubelles().texte("reporteA"))
    }

    @Test fun telTachePonctuelle() {
        exemple(); central.ecrire(Taches.TYPE, "r", "nom" to "Appeler le plombier", "rythme" to "unique", "depart" to "2026-12-23", "depuis" to "2026-12-20", "qui" to "1")
        afficher(Role.TELEPHONE, depart = "taches"); regle.onNodeWithText("Prénom 1, à faire depuis le mercredi 23 décembre").assertExists(); photo("tel-taches-retard")
        regle.onNodeWithText("Ajouter une tâche").performScrollTo().performClick(); regle.onNode(hasSetTextAction()).performTextInput("Pneus")
        regle.onNodeWithText("Une seule fois").performClick(); regle.onNodeWithText("Samedi 26 décembre").assertExists(); regle.onNodeWithText("Lundi").assertDoesNotExist(); photo("tel-taches-unique")
        regle.onNodeWithText("Ajouter").performScrollTo().performClick()
        val pneus = central.docs.value.deType("tache").single { it.texte("nom") == "Pneus" }
        assertEquals(listOf("unique", "2026-12-26", "2026-12-26"), listOf("rythme", "depart", "depuis").map(pneus::texte)); regle.onNodeWithText("Une seule fois, aujourd’hui").assertExists()
        regle.onAllNodesWithText("Appeler le plombier").onFirst().performClick(); regle.onAllNodesWithText("Appeler le plombier").assertCountEquals(1)
    }

    @Test @Config(qualifiers = TAB) fun tabTacheEnRetard() {
        exemple(); central.ecrire(Taches.TYPE, "r", "nom" to "Appeler le plombier", "rythme" to "unique", "depart" to "2026-12-25", "depuis" to "2026-12-20", "qui" to "1")
        afficher(Role.CENTRAL, seul = false); regle.onNodeWithText("Prénom 1, à faire depuis hier").assertExists(); photo("tab-tache-retard")
        regle.onNodeWithText("Appeler le plombier").performTouchInput { longClick() }; regle.onNodeWithText("Reporter à demain").performClick(); regle.onNodeWithText("Appeler le plombier").assertDoesNotExist()
        assertEquals("2026-12-27", central.docs.value.deType("tache").single { it.id == "r" }.texte("reporteA"))
    }

    @Test fun telTacheCachee() {
        exemple(); central.ecrire(Taches.TYPE, "p", "nom" to "Poubelles", "rythme" to "jour", "heure" to 18 * 60, "qui" to "1")
        afficher(Role.TELEPHONE); regle.onNodeWithText("Mettre la table").assertExists(); regle.onNodeWithText("Poubelles").assertDoesNotExist()
    }

    @Test fun telTachePlusTard() {
        exemple(); central.ecrire(Taches.TYPE, "p", "nom" to "Poubelles", "rythme" to "jour", "heure" to 18 * 60, "qui" to "1")
        afficher(Role.TELEPHONE, depart = "taches"); regle.onNodeWithText("Prénom 1, à partir de 18:00").assertExists(); photo("tel-taches-plus-tard")
        // Un appui court coche, un appui long ouvre les options.
        regle.onAllNodesWithText("Mettre la table").onFirst().performClick()
        assertEquals("2026-12-26", central.docs.value.deType("tache").single { it.id == "t2" }.texte("fait"))
    }

    @Test @Config(qualifiers = TAB) fun tabTaches() {
        exemple(); central.ecrire(Taches.TYPE, "p", "nom" to "Poubelles", "rythme" to "jour", "heure" to 17 * 60, "qui" to "1")
        maison.regles.Alertes.batterie(central, 20, false, 1); afficher(Role.CENTRAL, seul = false); photo("tab-taches")
        regle.onNodeWithText("Poubelles").performTouchInput { longClick() }; regle.onNodeWithText("Reporter à 18:50").performClick(); regle.onNodeWithText("Poubelles").assertDoesNotExist()
        assertEquals(18 * 60 + 50L, poubelles().nombre("reporteHeure"))
        regle.onAllNodesWithText("C’est fait").onFirst().performClick(); regle.onAllNodesWithText("C’est fait").onFirst().performClick(); regle.onNodeWithText("C’est fait").assertDoesNotExist()
        assertEquals(2, central.docs.value.deType("tache").count { it.texte("fait") == "2026-12-26" })
    }

    @Test fun telAccueilTaches() {
        exemple(); (1..5).forEach { central.ecrire(Taches.TYPE, "p$it", "nom" to "Tâche $it", "rythme" to "jour", "qui" to "") }
        afficher(Role.TELEPHONE); photo("tel-accueil-taches"); regle.onNodeWithText("Et 3 autres tâches à faire").performScrollTo().performClick(); regle.onNodeWithText("Aujourd’hui").assertExists()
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
