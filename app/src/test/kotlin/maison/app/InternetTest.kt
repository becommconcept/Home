package maison.app

import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.file.Files
import maison.regles.Alertes
import maison.regles.Distance
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Lien
import maison.socle.Telephone
import maison.socle.deType
import maison.socle.ecrire
import maison.tunnel.Systeme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Le réseau privé est simulé ici ; le vrai est essayé par distance/construire.sh essai. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class InternetTest {
    private val app: android.app.Application = ApplicationProvider.getApplicationContext()
    private val base = Files.createTempDirectory("internet").toFile()
    private val central = Central(File(base, "c"), 0)
    private var tel: Telephone? = null

    private class Faux(val port: Int) : Ouvreur {
        var ouverts = 0; var fermes = 0; lateinit var systeme: Systeme; var casse = false
        override fun ouvrir(dossier: String, nom: String, portCentral: Int, systeme: Systeme): Reseau {
            if (casse) error("cassé")
            ouverts++; this.systeme = systeme
            return object : Reseau {
                override fun chemin(ip: String, port: Int) = this@Faux.port
                override fun reseauChange(interfaceActive: String, passerelle: String) = Unit
                override fun deconnecter() = Unit
                override fun fermer() { fermes++ }
            }
        }
    }

    private fun attendre(quoi: String, ok: () -> Boolean) {
        val fin = System.currentTimeMillis() + 8_000
        while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long : $quoi" }; Thread.sleep(10) }
    }

    @After fun ranger() { tel?.fermer(); central.fermer(); base.deleteRecursively() }

    @Test fun `l ecran central partage son adresse et previent s il faut se reconnecter`() {
        val f = Faux(0); val i = Internet(app, { central }, f)
        i.demarrer(); i.activer(); attendre("ouverture") { f.ouverts == 1 }
        f.systeme.change("https://connexion", ""); assertEquals("https://connexion", i.etat.value.connexion)
        assertTrue(Alertes.actives(central.docs.value).isEmpty())
        f.systeme.change("", "100.70.1.2")
        assertEquals(Adresse("100.70.1.2", central.port), Distance.adresse(central.docs.value))
        f.systeme.change("https://encore", ""); assertEquals(1, Alertes.actives(central.docs.value).size)
        f.systeme.change("", "100.70.1.2"); assertTrue(Alertes.actives(central.docs.value).isEmpty())
        // Au lancement suivant, l'accès repart seul.
        val g = Faux(0); val j = Internet(app, { central }, g)
        assertTrue(j.etat.value.identifie); j.demarrer(); attendre("reprise") { g.ouverts == 1 }
    }

    @Test fun `le telephone passe par internet puis le referme de retour sur le wifi`() {
        val d = File(base, "t").apply { mkdirs() }
        Telephone.inscrire(d, Adresse("127.0.0.1", central.port), "t", central.inviter().affiche)
        Distance.publier(central, "100.70.1.2", 47810)
        val f = Faux(central.port); lateinit var i: Internet
        // « localhost » joue le Wi-Fi, 127.0.0.1 le port local de l'accès à distance.
        var wifi = true
        val t = Telephone(d) { Distance.chemins(Adresse("localhost", central.port), Distance.adresse(tel?.docs?.value.orEmpty()), wifi, false, i::chemin) }.also { tel = it }
        i = Internet(app, { t }, f, repos = 50); i.suivre(t)
        attendre("wifi") { t.voie.value?.hote == "localhost" }
        i.activer(); attendre("ouverture") { f.ouverts == 1 }
        f.systeme.change("", "100.70.1.3"); attendre("repos à la maison") { f.fermes == 1 }
        assertTrue(i.etat.value.identifie)
        wifi = false; t.couper()
        attendre("internet") { t.voie.value?.hote == Internet.LOCAL && t.lien.value == Lien.CONNECTE }
        assertEquals(2, f.ouverts)
        t.ecrire("article", "a", "nom" to "Lait"); attendre("message") { central.docs.value.deType("article").size == 1 }
        f.systeme.change("", "100.70.1.3"); Thread.sleep(150); assertEquals(1, f.fermes)
        wifi = true; t.couper(); attendre("retour") { t.voie.value?.hote == "localhost" && f.fermes == 2 }
    }

    @Test fun `deux arrets pendant l ouverture suspendent l acces`() {
        app.getSharedPreferences("internet", 0).edit().putBoolean("actif", true).putInt("essais", 2).commit()
        val f = Faux(0); val i = Internet(app, { central }, f)
        i.demarrer(); attendre("erreur") { i.etat.value.erreur }; assertEquals(0, f.ouverts)
        i.activer(); attendre("nouvel essai") { f.ouverts == 1 }; assertFalse(i.etat.value.erreur)
        i.desactiver(); attendre("fermeture") { f.fermes == 1 }; assertNull(i.chemin(Adresse("100.70.1.2")))
    }
}
