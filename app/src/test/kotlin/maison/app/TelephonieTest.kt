package maison.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import maison.regles.Moteur
import maison.regles.Phase
import maison.regles.Signal
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Lien
import maison.socle.Telephone
import maison.socle.ecrire
import maison.socle.json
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

/** Sonnerie et réponse sur l'écran central, avec un vrai téléphone relié en face. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TelephonieTest {
    private val app: Maison = ApplicationProvider.getApplicationContext()
    private val systeme = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val dossier = Files.createTempDirectory("telephonie").toFile()
    private val foyer = Central(File(dossier, "central"), 0)
    private val pairs = mutableListOf<String>()
    private val moteur = object : Moteur {
        override fun ouvrir(appel: String) = Unit
        override fun ajouter(appareil: String, offrir: Boolean) { pairs += appareil }
        override fun recevoir(appareil: String, s: Signal) = Unit
        override fun retirer(appareil: String) { pairs -= appareil }
        override fun regler(micro: Boolean, camera: Boolean) = Unit
        override fun fermer() { pairs.clear() }
    }
    private val telephonie = Telephonie(app, moteur)
    private val tel = File(dossier, "tel").apply { mkdirs() }.let { d ->
        Telephone.inscrire(d, Adresse("127.0.0.1", foyer.port), "tel", foyer.inviter().affiche)
        Telephone(d) { listOf(Adresse("127.0.0.1", foyer.port)) }
    }
    private val recus = CopyOnWriteArrayList<Signal>()

    @After fun ranger() { telephonie.arreter(); tel.fermer(); foyer.fermer(); dossier.deleteRecursively() }

    private fun attendre(ok: () -> Boolean) { val fin = System.currentTimeMillis() + 8_000; while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long" }; shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) } }
    private fun dire(s: Signal) { assertTrue(tel.direct(null, json.encodeToString<Signal>(s))) }
    private fun sonnerie() = systeme.getNotification(Telephonie.ID_SONNERIE)

    private fun preparer() {
        foyer.ecrire("profil", "2", "nom" to "Prénom 2"); telephonie.suivre(foyer)
        tel.ecouter { _, m -> recus += json.decodeFromString<Signal>(m) }
        attendre { tel.lien.value == Lien.CONNECTE }
    }

    @Test fun `un appel sonne se refuse puis se manque`() {
        preparer()
        dire(Signal.Sonne("a", "t", "2", listOf(""), true)); attendre { sonnerie() != null }
        val avis = sonnerie()!!
        assertTrue(avis.flags and Notification.FLAG_INSISTENT != 0); assertNotNull(avis.fullScreenIntent); assertEquals(Notification.CATEGORY_CALL, avis.category)
        assertEquals("Prénom 2", avis.extras.getCharSequence("android.title").toString())
        telephonie.refuser(); attendre { recus.any { it is Signal.Refuse } && sonnerie() == null }
        dire(Signal.Sonne("b", "u", "2", listOf(""), false)); attendre { sonnerie() != null }
        dire(Signal.Fin("b", "u")); attendre { sonnerie() == null }
        assertEquals("Prénom 2 a essayé de vous joindre.", systeme.getNotification("2", Telephonie.ID_MANQUE).extras.getCharSequence("android.text").toString())
        // Un appel destiné à une autre personne ne sonne pas ici.
        dire(Signal.Sonne("c", "v", "2", listOf("3"), false)); dire(Signal.Sonne("d", "w", "2", listOf(""), false)); attendre { telephonie.etat.value != null }; assertEquals("d", telephonie.etat.value!!.id)
    }

    @Test fun `une reponse relie les deux puis tout se libere`() {
        preparer()
        dire(Signal.Sonne("a", "t", "2", listOf(""), true)); attendre { telephonie.etat.value?.phase == Phase.SONNE }
        telephonie.repondre(true); attendre { recus.any { it is Signal.Rejoint } }
        assertEquals(false, telephonie.etat.value!!.camera)
        dire(Signal.Present("a", "2")); attendre { pairs == listOf(tel.appareil) }; assertNull(sonnerie())
        val services = generateSequence { shadowOf(app).nextStartedService }.map(Intent::getComponent).mapNotNull { it?.shortClassName }.toList()
        assertTrue(services.toString(), services.any { it.endsWith("ServiceAppel") })
        telephonie.raccrocher(); attendre { telephonie.etat.value == null && recus.any { it is Signal.Quitte } }; assertTrue(pairs.isEmpty())
    }
}
