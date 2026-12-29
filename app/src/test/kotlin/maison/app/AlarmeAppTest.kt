package maison.app

import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import maison.regles.Alarme
import maison.regles.ArbitreAlarme
import maison.regles.Indice
import maison.regles.ModeAlarme
import maison.regles.OrdreAlarme
import maison.regles.PhaseAlarme
import maison.regles.ReglageAlarme
import maison.services.Film
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Telephone
import maison.socle.Lien
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.ecrire
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Notifications de l'alarme sur un téléphone, puis montage des images. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlarmeAppTest {
    private val app: Maison = ApplicationProvider.getApplicationContext()
    private val systeme = app.getSystemService(NotificationManager::class.java)
    private val dossier = Files.createTempDirectory("alarme").toFile()
    private var maintenant = System.currentTimeMillis()
    private val arbitre = ArbitreAlarme { maintenant }
    private val foyer = Central(File(dossier, "central"), 0, arbitres = listOf(arbitre))
    private val tel = object : Noeud by foyer { override fun modifier(modif: Modif) = if (modif.type in arbitre.ordres) arbitre.trancher(foyer, false, "1", modif) else foyer.modifier(modif) }
    private val lien = MutableStateFlow(Lien.CONNECTE)
    private lateinit var avis: AvisAlarme

    private fun suite() = shadowOf(Looper.getMainLooper()).idle()
    private fun dire(o: OrdreAlarme) { Alarme.demander(foyer, o, maintenant); suite() }
    private fun avancer(ms: Long) { maintenant += ms; dire(OrdreAlarme.Tic) }
    private fun affichee(id: Int = AvisAlarme.ID) = systeme.activeNotifications.find { it.id == id }?.notification
    private fun Notification.titre() = extras.getCharSequence("android.title").toString()
    private val etat get() = Alarme.etat(foyer.docs.value)

    @Before fun preparer() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        app.choisirProfil("1"); foyer.ecrire("profil", "1", "nom" to "Prénom 1")
        dire(OrdreAlarme.Regler(ReglageAlarme(essai = false)))
        avis = AvisAlarme(app) { maintenant }.also { it.enLigne = { true } }; avis.suivre(tel, lien); suite()
    }
    @After fun ranger() { avis.arreter(); foyer.fermer(); dossier.deleteRecursively() }

    private fun garder() { dire(OrdreAlarme.Activer(ModeAlarme.ABSENCE)); avancer(Alarme.DEPART) }

    @Test fun `un indice puis la sirene previennent et se coupent du telephone`() {
        garder(); assertNull(affichee())
        dire(OrdreAlarme.Relever(Indice.MOUVEMENT))
        affichee()!!.let { assertEquals("Alarme : un indice dans la maison", it.titre()); assertEquals(AvisAlarme.INDICE, it.channelId); assertEquals(0, it.flags and Notification.FLAG_INSISTENT); assertTrue(it.actions.all { a -> a.isAuthenticationRequired }) }
        dire(OrdreAlarme.Relever(Indice.BRIS)); avancer(Alarme.RETOUR)
        affichee()!!.let { assertEquals(AvisAlarme.SIRENE, it.channelId); assertTrue(it.flags and Notification.FLAG_INSISTENT != 0); assertNotNull(it.fullScreenIntent) }
        avis.repondre(AvisAlarme.TAIRE); suite(); assertEquals(PhaseAlarme.ACTIVE, etat.phase); assertEquals(0, affichee()!!.flags and Notification.FLAG_INSISTENT)
        avis.repondre(AvisAlarme.COUPER); suite(); assertFalse(etat.active); assertNull(affichee()); assertNull(affichee(AvisAlarme.ID_INFO))
    }

    @Test fun `l ecran central releve le debranchement et dit ce qui manque`() {
        maintenant = System.currentTimeMillis()
        val garde = Garde(app, foyer); garde.demarrer(); garde.secteur(true, true); suite()
        garder(); garde.secteur(false, true); suite()
        assertEquals(PhaseAlarme.ALERTE, etat.phase); assertEquals(listOf(Indice.DEBRANCHE), etat.vus)
        // Ni caméra ni micro autorisés dans cet essai : la famille le voit.
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4)); assertEquals(listOf("caméra", "micro", "prise de courant"), etat.manque)
        avis.repondre(AvisAlarme.COUPER); suite(); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4)); assertEquals(emptyList<String>(), etat.manque)
    }

    @Test fun `la camera en direct envoie une image par demande et se ferme seule`() {
        val garde = Garde(app, foyer) { maintenant }; garde.demarrer(); suite()
        val d = File(dossier, "tel").apply { mkdirs() }; val adresse = Adresse("127.0.0.1", foyer.port)
        Telephone.inscrire(d, adresse, "tel", foyer.inviter().affiche); val vrai = Telephone(d) { listOf(adresse) }
        fun attendre(ok: () -> Boolean) { val fin = System.currentTimeMillis() + 8_000; while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long" }; suite(); Thread.sleep(10) } }
        try {
            val central = Direct { garde }; val telephone = Direct { null }; val recus = CopyOnWriteArrayList<Pair<ByteArray?, String?>>()
            val ecoute = CoroutineScope(Dispatchers.Unconfined).launch { telephone.recus.collect { recus += it } }
            foyer.ecouter { de, m -> central.recevoir(de, m) }; vrai.ecouter { de, m -> telephone.recevoir(de, m) }; vrai.utiliser("1"); attendre { vrai.lien.value == Lien.CONNECTE }
            assertFalse(telephone.recevoir("autre", Direct.IMAGE)); assertFalse(central.recevoir("x", "{}"))
            // Sans accord d'un administrateur, la demande reste sans réponse.
            vrai.direct(Central.ID, Direct.DEMANDE); foyer.ecrire("profil", "1", "admin" to true); dire(OrdreAlarme.Habiliter(mapOf("1" to vrai.appareil))); Alarme.demander(vrai, OrdreAlarme.Regarder(vrai.appareil), maintenant); attendre { Alarme.regards(foyer.docs.value, maintenant).isNotEmpty() }; suite(); assertTrue(recus.isEmpty())
            // Caméra non autorisée dans cet essai : la raison arrive au téléphone.
            vrai.direct(Central.ID, Direct.DEMANDE); attendre { recus.size == 1 }; assertTrue(recus[0].second!!.startsWith("La caméra ne s’ouvre pas"))
            // Quelqu'un se regarde dans l'écran central : la caméra lui est laissée, puis rendue.
            val reflet = Reflet(app, {}, { app.miroir.compareAndSet(it, null) }); app.miroir.value = reflet; suite()
            assertFalse("caméra" in garde.pannes.value); vrai.direct(Central.ID, Direct.DEMANDE); attendre { recus.size == 2 }; assertTrue(recus[1].second!!.startsWith("Quelqu’un se sert du miroir"))
            reflet.fermer(); attendre { app.miroir.value == null && "caméra" in garde.pannes.value }; recus.removeAt(1)
            garde.pannes.value = emptySet(); vrai.direct(Central.ID, Direct.DEMANDE); suite(); Thread.sleep(200)
            val jpeg = ByteArray(40_000) { (it % 251).toByte() }; garde.diffuser(jpeg); garde.diffuser(jpeg); attendre { recus.size == 2 }; assertArrayEquals(jpeg, recus[1].first); Thread.sleep(200); assertEquals("Une image par demande", 2, recus.size)
            // Le téléphone ne demande plus rien : la caméra se ferme.
            maintenant += 16_000; shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3)); assertTrue(Alarme.regards(foyer.docs.value, maintenant).isEmpty())
            ecoute.cancel()
        } finally { vrai.fermer() }
    }

    @Test fun `l activation proposee s accepte de la notification`() {
        dire(OrdreAlarme.Dehors(true)); assertEquals("Plus personne à la maison ?", affichee(AvisAlarme.ID_INFO)!!.titre())
        avis.repondre(AvisAlarme.ACTIVER); suite(); assertEquals(PhaseAlarme.SORTIE, etat.phase); assertNull(affichee(AvisAlarme.ID_INFO))
    }

    @Test fun `une maison muette pendant l alarme se signale une fois`() {
        garder(); lien.value = Lien.CHERCHE; suite(); assertNull(affichee(AvisAlarme.ID_LIEN))
        maintenant += 5 * 60_000; avis.examiner(); assertEquals("La maison ne répond plus", affichee(AvisAlarme.ID_LIEN)!!.titre())
        systeme.cancel(AvisAlarme.ID_LIEN); maintenant += 60_000; avis.examiner(); assertNull(affichee(AvisAlarme.ID_LIEN))
    }

    @Test fun `l image arrivee ensuite s ajoute sans bruit`() {
        garder(); dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); assertNull(affichee()!!.getLargeIcon())
        val photo = foyer.joindre(Images.jpeg(Bitmap.createBitmap(48, 64, Bitmap.Config.ARGB_8888))); dire(OrdreAlarme.Joindre(etat.incident!!, image = photo))
        affichee()!!.let { assertNotNull(it.getLargeIcon()); assertTrue(it.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0) }
    }

    @Test fun `une image de camera est remise droite`() {
        // Lignes plus longues que l'image, comme sur beaucoup de caméras, et couleurs entrelacées.
        val y = ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4, 0, 5, 6, 7, 8, 0)); val uv = byteArrayOf(20, 30, 21, 31)
        val n = Nv21.depuis(4, 2, y, 5, ByteBuffer.wrap(uv), ByteBuffer.wrap(uv, 1, 3).slice(), 5, 2)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 30, 20, 31, 21), n.octets)
        n.tourner(90).let { assertEquals(2 to 4, it.largeur to it.hauteur); assertArrayEquals(byteArrayOf(5, 1, 6, 2, 7, 3, 8, 4, 30, 20, 31, 21), it.octets) }
        assertArrayEquals(byteArrayOf(8, 7, 6, 5, 4, 3, 2, 1, 31, 21, 30, 20), n.tourner(180).octets)
        assertArrayEquals(byteArrayOf(4, 8, 3, 7, 2, 6, 1, 5, 31, 21, 30, 20), n.tourner(270).octets)
        assertArrayEquals(n.octets, n.tourner(90).tourner(270).octets)
    }

    @Test fun `le montage aligne le son sur la premiere image et reste sous la taille permise`() {
        fun vue(t: Long, octets: Int) = t to Vue(t, ByteArray(octets) { 1 }, 480, 640, FloatArray(0))
        val f = Film.lire(monter((0..40).map { vue(1_000 + it * 250L, 30_000) }, (0..100).map { it * 100L to ByteArray(3_200) })!!)!!
        assertEquals(41, f.images.size); assertEquals(250_000, f.microsParImage); assertEquals(91 * 3_200, f.son.size)
        assertTrue(monter((0..40).map { vue(it * 250L, 400_000) }, emptyList())!!.size <= maison.socle.Fichiers.MAX); assertNull(monter(listOf(vue(0, 10)), emptyList()))
        val image = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        val vrai = (0 until 20).map { val t = it * 250L; t to Vue(t, Images.jpeg(image), 640, 480, FloatArray(0)) }
        File("build/essai-alarme.avi").apply { parentFile!!.mkdirs() }.writeBytes(monter(vrai, (0..49).map { it * 100L to ByteArray(3_200) { i -> (i % 50).toByte() } })!!)
        assertNotNull(BitmapFactory.decodeByteArray(vrai[0].second.jpeg, 0, vrai[0].second.jpeg.size))
    }
}
