package maison.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import maison.app.modules.Glace
import maison.socle.Role
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransMiroirTest : Ecrans() {
    /** Une petite icône sur l'accueil, puis tout l'écran ; fermer ramène à la rubrique. */
    @Test fun telDepuisAccueil() {
        exemple(); afficher(Role.TELEPHONE)
        regle.onNodeWithText("Miroir").performScrollTo(); photo("miroir-tel-accueil"); regle.onNodeWithText("Miroir").performClick()
        regle.onNodeWithText("Aucune caméra sur cet appareil.").assertIsDisplayed(); photo("miroir-tel-sans-camera")
        regle.onNodeWithText("Accueil").assertDoesNotExist()
        regle.onNodeWithContentDescription("Fermer le miroir").performClick(); regle.onNodeWithText("Se voir en direct").assertIsDisplayed(); photo("miroir-tel-images")
    }

    @Test @Config(qualifiers = TAB) fun tabAccueil() {
        exemple(); afficher(Role.CENTRAL)
        regle.onNodeWithText("Miroir").performScrollTo(); photo("miroir-tab-accueil"); regle.onNodeWithText("Miroir").performClick()
        regle.onNodeWithText("Aucune caméra sur cet écran. Branchez une webcam USB, puis réessayez.").assertIsDisplayed(); photo("miroir-tab-sans-camera")
        regle.onNodeWithText("Réessayer").performClick(); regle.onNodeWithContentDescription("Fermer le miroir").performClick(); photo("miroir-tab-images")
    }

    @Test fun glace() {
        var ferme = 0
        regle.setContent { Theme(false, false, heure) { Glace(null, null, { ferme++ }) { Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFE8D9C8), Color(0xFF8A6F5A))))) } } }
        photo("miroir-tel-glace"); regle.onNodeWithContentDescription("Fermer le miroir").performClick(); regle.runOnIdle { assertEquals(1, ferme) }
    }
}
