package maison.app

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.os.Looper
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import java.time.Duration
import maison.services.Service
import maison.services.ServiceTondeuse
import maison.services.Stiga
import maison.socle.Role
import maison.socle.ecrire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

private fun installer(a: AppliNative) = shadowOf(RuntimeEnvironment.getApplication().packageManager).run {
    val c = ComponentName(a.paquet, "Accueil")
    addOrUpdateActivity(ActivityInfo().apply { packageName = a.paquet; name = "Accueil"; exported = true })
    addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
}

private fun maison.socle.Central.ecrireTondeuse() = ecrire(Service.TYPE, ServiceTondeuse.ID, "nom" to "Tondeuse du jardin", "etat" to Stiga.TONTE, "batterie" to 71, "lu" to 1_798_300_000_000)

class EcransNativesTest : Ecrans() {
    @Test @Config(qualifiers = TAB) fun leRetourAutomatiqueSeDemandeUneFois() {
        installer(AppliNative.STIGA); ShadowSettings.setCanDrawOverlays(false)
        exemple(); central.ecrireTondeuse(); afficher(Role.CENTRAL, depart = "tondeuse")
        regle.onNodeWithContentDescription("Ouvrir STIGA.GO").assertExists(); regle.onNodeWithText("Autoriser le retour automatique").assertExists(); photo("tab-tondeuse-native")
    }

    @Test fun unTelephoneOuvreSansRetour() {
        installer(AppliNative.STIGA); ShadowSettings.setCanDrawOverlays(false)
        exemple(); central.ecrireTondeuse(); afficher(Role.TELEPHONE, depart = "tondeuse")
        regle.onNodeWithContentDescription("Ouvrir STIGA.GO").assertExists(); regle.onNodeWithText("Autoriser le retour automatique").assertDoesNotExist()
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@Config(sdk = [34], application = Maison::class)
class NativesTest {
    private val app get() = RuntimeEnvironment.getApplication() as Maison
    private val ombre get() = shadowOf(app as Application)
    private fun passer(secondes: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(secondes))

    @Test fun laMaisonRevientApresUneMinute() {
        installer(AppliNative.IROBOT); ShadowSettings.setCanDrawOverlays(true)
        assertTrue(app.natives.ouvrir(AppliNative.IROBOT, listOf("robot-1"), true))
        assertEquals(AppliNative.IROBOT.paquet, ombre.nextStartedActivity.component!!.packageName)
        passer(55); assertNull(ombre.nextStartedActivity)
        passer(6); assertEquals(Principale::class.java.name, ombre.nextStartedActivity.component!!.className)
    }

    @Test fun revenirSoiMemeAnnuleLeRetour() {
        installer(AppliNative.IROBOT); ShadowSettings.setCanDrawOverlays(true)
        app.natives.ouvrir(AppliNative.IROBOT, listOf("robot-1"), true); ombre.nextStartedActivity
        app.natives.revenue(); passer(120); assertNull(ombre.nextStartedActivity)
    }

    @Test fun sansAutorisationNiCentralRienNeRevient() {
        installer(AppliNative.IROBOT); ShadowSettings.setCanDrawOverlays(false)
        app.natives.ouvrir(AppliNative.IROBOT, emptyList(), true); ombre.nextStartedActivity; passer(120); assertNull(ombre.nextStartedActivity)
        ShadowSettings.setCanDrawOverlays(true)
        app.natives.ouvrir(AppliNative.IROBOT, emptyList(), false); ombre.nextStartedActivity; passer(120); assertNull(ombre.nextStartedActivity)
        assertFalse(app.natives.ouvrir(AppliNative.STIGA, emptyList(), true))
    }
}
