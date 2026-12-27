package maison.app

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import maison.regles.Saison
import maison.socle.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

class MaisonTourTest : Ecrans() {
    @Test fun leTourSeReferme() {
        assertEquals(0, VuesMaison.vue(0f))
        assertEquals(0, VuesMaison.vue(36f))
        assertEquals(35, VuesMaison.vue(-1f))
        assertEquals(1, VuesMaison.vue(73.2f))
        assertEquals(36f, VuesMaison.repos(30f), 0f)
        assertEquals(0f, VuesMaison.repos(-10f), 0f)
    }

    @Test fun toutesLesVuesExistent() {
        val assets = RuntimeEnvironment.getApplication().assets
        val decors = listOf(false, true).flatMap { nuit -> Saison.entries.map { Decor.ambiance(Temps(it), nuit) } + Decor.ambiance(Temps(neige = true), nuit) }
        for (d in decors) for (v in 0 until VuesMaison.NOMBRE) assets.open(VuesMaison.fichier(d, v)).use { assertNotNull(it) }
    }

    @Test @Config(qualifiers = TAB) fun tabMaisonTournee() {
        exemple(); afficher(Role.CENTRAL)
        regle.onNodeWithContentDescription("Vue de la maison").performTouchInput { swipeLeft(durationMillis = 600) }
        photo("tab-maison-tournee")
    }
}
