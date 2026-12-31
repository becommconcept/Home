package maison.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import maison.app.modules.AlarmeApp
import maison.app.modules.RobotsApp
import maison.app.modules.TondeuseApp
import maison.socle.Role
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class CadresTest : Ecrans() {
    private fun noms(modules: List<ModuleApp>, parRang: Int) = rangees(modules, parRang).map { r -> r.map { it.first.nom } }

    @Test fun rangement() {
        assertEquals(listOf(listOf("Maison"), listOf("Cuisine", "Voiture"), listOf("Famille"), listOf("Loisirs"), listOf("Jeux")), noms(MODULES, 5))
        assertEquals(listOf(listOf("Maison", "Cuisine"), listOf("Voiture", "Famille"), listOf("Loisirs", "Jeux")), noms(MODULES, 7))
        // Un module coupé perd son icône, un cadre vide disparaît, un module sans cadre n'en crée pas.
        assertEquals(listOf(listOf("Maison")), noms(listOf(TondeuseApp, RobotsApp, AlarmeApp), 5))
        assertEquals(listOf(RobotsApp, TondeuseApp), rangees(listOf(TondeuseApp, RobotsApp), 5)[0][0].second)
        assertEquals("Un module n'a qu'une icône", CADRES.flatMap { it.modules.toList() }.toSet().size, CADRES.sumOf { it.modules.size })
    }

    private fun icone(nom: String) = regle.onNode(hasText(nom) and hasClickAction())

    /** L'icône reste là même quand le module a sa tuile, et ouvre le module. */
    @Test fun telIconesToujoursLa() {
        exemple(); afficher(Role.TELEPHONE, nuit = true)
        icone("Aspirateur").performScrollTo(); photo("cadres-tel-nuit"); icone("Bombe").performScrollTo(); photo("cadres-tel-nuit-bas")
        regle.onNodeWithText("2 articles", substring = true).assertExists(); icone("Tondeuse").performScrollTo().performClick(); regle.waitForIdle()
        regle.onNodeWithText("La tondeuse n’a pas encore donné son état", substring = true).assertIsDisplayed()
    }

    @Test fun telJour() { exemple(); afficher(Role.TELEPHONE); icone("Bombe").performScrollTo(); photo("cadres-tel-jour") }

    @Test @Config(qualifiers = TAB) fun tabCadres() { exemple(); afficher(Role.CENTRAL, nuit = true); icone("Bombe").performScrollTo(); photo("cadres-tab-nuit") }
}
