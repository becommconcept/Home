package maison.app

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.RoleChessy
import maison.socle.Role
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

class EcransChessyTest : Ecrans() {
    private val jour = samedi.toEpochDay()
    private fun creer(qui: String, r: RoleChessy) = Chessy.demander(poste(qui), OrdreChessy.Choisir(0, jour, r))

    @Test fun premierHeros() {
        exemple(); afficher(Role.TELEPHONE, depart = "chessy"); photo("chessy-tel-role"); regle.onNodeWithText("Tank").performScrollTo().performClick(); regle.onNodeWithText("Commencer").performClick(); regle.waitForIdle()
        assertEquals(RoleChessy.TANK, Chessy.heros(central.docs.value).getValue("1").role); regle.onNodeWithText("Portail attaqué").assertExists(); photo("chessy-tel-accueil")
    }
    /** Horloge arrêtée : chaque appui est d'abord pris en compte, puis le temps avance. */
    private fun passer(ms: Long) { regle.waitForIdle(); regle.mainClock.advanceTimeBy(ms); regle.waitForIdle() }
    @Test fun defense() {
        exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); afficher(Role.TELEPHONE, depart = "chessy"); regle.onNodeWithText("Défendre la maison").performClick(); photo("chessy-tel-preparer")
        regle.mainClock.autoAdvance = false; regle.onNodeWithText("Au portail").performClick(); repeat(24) { passer(500) }
        photo("chessy-tel-combat"); regle.onNodeWithText("Attaque").assertExists(); regle.onNodeWithText("Riposte").assertIsNotEnabled()
    }
    @Test fun ficheEtBoutique() {
        exemple(); creer("1", RoleChessy.SOIGNEUR); afficher(Role.TELEPHONE, depart = "chessy"); regle.onNodeWithText("Mon héros").performClick(); photo("chessy-tel-fiche"); regle.onNodeWithText("Équipement porté").assertExists()
    }
    @Test fun arene() { exemple(); creer("1", RoleChessy.TIREUR); creer("3", RoleChessy.TANK); afficher(Role.TELEPHONE, depart = "chessy"); regle.onNodeWithText("Arène").performClick(); photo("chessy-tel-arene"); regle.onNodeWithText("Prénom 3").assertExists() }
    @Test @Config(qualifiers = TAB) fun tabFoyer() { exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.SOIGNEUR); afficher(Role.CENTRAL, depart = "chessy"); photo("chessy-tab-foyer"); regle.onNodeWithText("Prénom 1, niveau 2").assertExists() }
}
