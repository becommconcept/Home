package maison.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import maison.regles.Taches
import maison.socle.Role
import maison.socle.deType
import maison.socle.ecrire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** Bonus, malus et validation des tâches, réservés aux administrateurs. */
class EcransTachesBonusTest : Ecrans() {
    private fun taches() = central.docs.value.deType(Taches.TYPE)
    private fun chambre() { central.ecrire(Taches.TYPE, "c", "nom" to "Ranger sa chambre", "rythme" to "jour", "depuis" to "2026-12-20", "qui" to "1", "bonus" to Taches.TOUTES, "bonusJours" to 14, "valider" to true) }

    @Test fun unAdministrateurRegleLeBonus() {
        exemple(); central.ecrire("profil", "1", "admin" to true); val avant = taches().map { it.id }.toSet(); afficher(Role.TELEPHONE, depart = "taches"); regle.onNodeWithText("Ajouter une tâche").performScrollTo().performClick(); regle.onNode(hasSetTextAction()).performTextInput("Vaisselle")
        regle.onNodeWithText("Critique").performScrollTo().performClick(); regle.onNodeWithText("PV").performClick(); regle.onNodeWithText("3 jours").performScrollTo().performClick(); regle.onNodeWithText("Malus si elle est oubliée").performScrollTo().performClick(); photo("taches-bonus"); regle.onNodeWithText("Ajouter").performScrollTo().performClick(); regle.waitForIdle()
        val t = taches().single { it.id !in avant }; assertEquals(listOf("CRITIQUE", "PV"), Taches.stats(t)); assertEquals(3, Taches.bonusJours(t)); assertTrue(t.oui("malus") && !t.oui("valider"))
        regle.onNodeWithText("Zombies : +10 % en PV, Critique pendant 3 jours, −10 % si oubliée").performScrollTo().assertExists(); photo("taches-bonus-liste")
    }
    @Test fun lesAutresNePeuventPasLaChanger() {
        exemple(); central.ecrire("profil", "2", "admin" to true); chambre(); afficher(Role.TELEPHONE, depart = "taches"); regle.onAllNodesWithText("Ranger sa chambre")[0].performClick(); regle.waitForIdle()
        regle.onNodeWithText("En attente d’un administrateur").assertExists(); regle.onNodeWithText("Un administrateur doit vérifier.").assertExists(); regle.onNodeWithText("Valider").assertDoesNotExist(); photo("taches-attente")
        regle.onAllNodesWithText("Ranger sa chambre")[1].performTouchInput { longClick() }; regle.onNodeWithText("Seul un administrateur peut modifier ou reporter cette tâche.").assertExists()
        regle.onNodeWithText("C’est compris").performClick(); regle.onNodeWithText("Ajouter une tâche").performScrollTo().performClick(); regle.onNodeWithText("Dans Chessy Zombies").assertDoesNotExist()
    }
    @Test @Config(qualifiers = TAB) fun validerSurLEcranCentral() {
        exemple(); central.ecrire("profil", "2", "admin" to true); chambre(); Taches.faire(central, taches().single { it.id == "c" }, samedi, 1000, true); afficher(Role.CENTRAL, depart = "taches"); photo("taches-tab-valider")
        regle.onNodeWithText("Valider").performClick(); regle.onNodeWithText("Qui êtes-vous ?").assertExists(); regle.onAllNodesWithText("Prénom 2").let { it[it.fetchSemanticsNodes().size - 1].performClick() }; regle.waitForIdle()
        taches().single { it.id == "c" }.let { assertEquals("", it.texte("aValider")); assertTrue(Taches.finBonus(it) > 0) }
    }
}
