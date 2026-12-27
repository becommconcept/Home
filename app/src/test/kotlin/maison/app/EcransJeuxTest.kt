package maison.app

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import maison.regles.Coup
import maison.regles.Echecs
import maison.regles.Partie
import maison.socle.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransJeuxTest : Ecrans() {
    private fun partie() = Echecs.parties(central.docs.value).first()
    private fun jouer(id: String, coups: String) = coups.split(' ').forEach { assertTrue(it, Echecs.jouer(central, id, Coup.lire(it)!!, 5)) }
    private fun toucher(case: String) { regle.onNodeWithContentDescription(case).performClick(); regle.waitForIdle() }

    @Test fun telEchecs() {
        exemple(); afficher(Role.TELEPHONE, depart = "echecs")
        regle.onNodeWithText("Prénom 2").performClick(); regle.onNodeWithText("Noirs").performClick(); photo("tel-echecs-choix")
        regle.onNodeWithText("Commencer").performClick(); regle.waitForIdle()
        assertEquals("2", partie().blancs); toucher("e7 pion noir"); toucher("e5"); assertTrue(partie().coups.isEmpty())
        jouer(partie().doc.id, "e2e4 d7d5 e4d5 d8d5 b1c3"); regle.waitForIdle()
        toucher("d5 dame noir"); photo("tel-echecs"); toucher("e5"); assertEquals("d5e5", partie().dernier!!.texte)
        regle.onNodeWithText("Proposer la nulle").performScrollTo().performClick(); regle.waitForIdle(); assertEquals("noirs", partie().doc.texte("nulle"))
    }

    @Test @Config(qualifiers = TAB) fun tabEchecs() {
        exemple(); afficher(Role.CENTRAL, depart = "echecs"); photo("tab-echecs-choix")
        regle.onNodeWithText("Commencer").performScrollTo().performClick(); regle.waitForIdle()
        toucher("e2 pion blanc"); toucher("e4"); toucher("e7 pion noir"); toucher("e5"); assertEquals(2, partie().coups.size)
        jouer(partie().doc.id, "d1h5 b8c6 f1c4 g8f6"); regle.waitForIdle(); photo("tab-echecs")
        toucher("h5 dame blanc"); toucher("f7 pion noir"); assertEquals(Partie.Fin.MAT, partie().fin); photo("tab-echecs-mat")
        regle.onNodeWithText("Revanche").performScrollTo().performClick(); regle.waitForIdle(); assertEquals(2, Echecs.parties(central.docs.value).size)
    }
}
