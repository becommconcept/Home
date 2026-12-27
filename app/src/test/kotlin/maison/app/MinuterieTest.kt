package maison.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.nio.file.Files
import maison.regles.Minuteurs
import maison.socle.Central
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MinuterieTest {
    private val app: Maison = ApplicationProvider.getApplicationContext()
    private val systeme = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val alarmes = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val dossier = Files.createTempDirectory("minuterie").toFile()
    private val foyer = Central(dossier, 0)
    private var maintenant = 1_000_000L
    private val minuterie = Minuterie(app) { maintenant }

    @After fun ranger() { minuterie.arreter(); foyer.fermer(); dossier.deleteRecursively() }

    private fun suite() = shadowOf(Looper.getMainLooper()).idle()
    private fun avis(id: String) = systeme.getNotification(id, Minuterie.ID)

    @Test fun `un minuteur sonne a l heure puis s arrete partout`() {
        app.choisirProfil("1"); minuterie.suivre(foyer)
        val id = Minuteurs.lancer(foyer, "Pâtes", 9, "1", maintenant); val autre = Minuteurs.lancer(foyer, "Riz", 5, "2", maintenant); suite()
        // Celui d'une autre personne ne sonne pas sur ce téléphone.
        assertEquals(maintenant + 9 * 60_000, alarmes.nextScheduledAlarm!!.triggerAtMs); assertNull(avis(id))
        maintenant += 9 * 60_000; minuterie.examiner()
        assertTrue(avis(id).flags and Notification.FLAG_INSISTENT != 0); assertNull(avis(autre))
        assertEquals("Pâtes : c’est prêt", avis(id).extras.getCharSequence("android.title").toString())
        minuterie.repondre(Minuterie.PROLONGER, id); suite(); assertNull(avis(id))
        maintenant += 60_000; minuterie.examiner(); assertNotNull(avis(id))
        Minuteurs.arreter(foyer, id); suite(); assertNull(avis(id))
    }

    @Test fun `apres une relance il ne sonne pas une seconde fois ni trop tard`() {
        val id = Minuteurs.lancer(foyer, "Pâtes", 1, null, maintenant); val vieux = Minuteurs.lancer(foyer, "Vieux", 1, null, maintenant - 3_600_000)
        maintenant += 60_000; minuterie.suivre(foyer); suite(); assertNotNull(avis(id)); assertNull(avis(vieux))
        app.getSystemService(NotificationManager::class.java).cancelAll()
        Minuterie(app) { maintenant }.apply { suivre(foyer); suite(); assertNull(avis(id)); arreter() }
    }
}
