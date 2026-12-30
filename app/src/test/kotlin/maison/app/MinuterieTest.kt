package maison.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.media.AudioManager
import android.os.Looper
import android.os.Vibrator
import androidx.test.core.app.ApplicationProvider
import java.nio.file.Files
import maison.regles.Minuteurs
import maison.socle.Central
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    private class Temoin : Minuterie.Son { var joue = false; override fun jouer() { joue = true }; override fun taire() { joue = false } }
    private val son = Temoin()
    private val minuterie = Minuterie(app, { maintenant }, son)

    @After fun ranger() { minuterie.arreter(); foyer.fermer(); dossier.deleteRecursively() }

    private fun suite() = shadowOf(Looper.getMainLooper()).idle()
    private fun avis(id: String) = systeme.getNotification(id, Minuterie.ID)

    @Test fun `un minuteur sonne a l heure puis s arrete partout`() {
        app.choisirProfil("1"); minuterie.suivre(foyer)
        val id = Minuteurs.lancer(foyer, "Pâtes", 9, "1", maintenant); val autre = Minuteurs.lancer(foyer, "Riz", 5, "2", maintenant); suite()
        // Celui d'une autre personne ne sonne pas sur ce téléphone.
        assertEquals(maintenant + 9 * 60_000, alarmes.nextScheduledAlarm!!.triggerAtMs); assertNull(avis(id))
        maintenant += 9 * 60_000; minuterie.examiner()
        assertTrue(son.joue); assertNotNull(avis(id)); assertNull(avis(autre))
        assertEquals("Pâtes : c’est prêt", avis(id).extras.getCharSequence("android.title").toString())
        minuterie.repondre(Minuterie.PROLONGER, id); suite(); assertNull(avis(id)); assertFalse(son.joue)
        maintenant += 60_000; minuterie.examiner(); assertNotNull(avis(id)); assertTrue(son.joue)
        Minuteurs.arreter(foyer, id); suite(); assertNull(avis(id)); assertFalse(son.joue)
    }

    @Test fun `il sonne sans limite et seul un arret le fait taire`() {
        minuterie.suivre(foyer); val id = Minuteurs.lancer(foyer, "Pâtes", 1, null, maintenant); val riz = Minuteurs.lancer(foyer, "Riz", 1, null, maintenant); suite()
        maintenant += 60_000; minuterie.examiner(); assertTrue(son.joue); assertEquals(0L, avis(id).timeoutAfter)
        maintenant += 5 * 3_600_000; minuterie.examiner(); assertTrue(son.joue); assertNotNull(avis(id))
        // Notification balayée : elle revient et le bruit continue.
        app.getSystemService(NotificationManager::class.java).cancel(id, Minuterie.ID); assertNull(avis(id))
        shadowOf(avis(riz).deleteIntent).savedIntent.let { assertEquals(Minuterie.SONNER, it.action) }
        minuterie.examiner(); assertNotNull(avis(id)); assertTrue(son.joue)
        minuterie.repondre(Minuterie.ARRETER, id); suite(); assertTrue(son.joue); assertEquals(listOf(riz), minuterie.sonnants.value.map { it.id })
        minuterie.repondre(Minuterie.ARRETER, riz); suite(); assertFalse(son.joue); assertNull(avis(riz))
    }

    @Test fun `une sonnerie interrompue reprend apres une relance mais un vieux minuteur reste muet`() {
        val id = Minuteurs.lancer(foyer, "Pâtes", 1, null, maintenant); val vieux = Minuteurs.lancer(foyer, "Vieux", 1, null, maintenant - 3_600_000)
        maintenant += 60_000; minuterie.suivre(foyer); suite(); assertNotNull(avis(id)); assertNull(avis(vieux))
        app.getSystemService(NotificationManager::class.java).cancelAll()
        maintenant += 3_600_000; val apres = Temoin()
        Minuterie(app, { maintenant }, apres).apply { suivre(foyer); suite(); assertTrue(apres.joue); assertNotNull(avis(id)); assertNull(avis(vieux)); arreter() }
        assertFalse(apres.joue)
    }

    @Test fun `en silencieux le volume des alarmes remonte puis revient`() {
        val audio = app.getSystemService(AudioManager::class.java)
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT; audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        val vrai = SonMinuteur(app)
        vrai.jouer(); vrai.jouer(); assertTrue(audio.getStreamVolume(AudioManager.STREAM_ALARM) >= audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * .7)
        assertTrue(shadowOf(app.getSystemService(Vibrator::class.java)).isVibrating)
        vrai.taire(); assertEquals(0, audio.getStreamVolume(AudioManager.STREAM_ALARM)); assertFalse(shadowOf(app.getSystemService(Vibrator::class.java)).isVibrating)
        // Volume baissé à la main pendant la sonnerie : il est respecté.
        vrai.jouer(); audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0); vrai.taire(); assertEquals(2, audio.getStreamVolume(AudioManager.STREAM_ALARM))
    }
}
