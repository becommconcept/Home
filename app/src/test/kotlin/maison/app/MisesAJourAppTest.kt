package maison.app

import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.Signature
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import maison.regles.Alarme
import maison.regles.ArbitreMisesAJour
import maison.regles.MisesAJour
import maison.regles.Proposition
import maison.socle.Arrivee
import maison.socle.Central
import maison.socle.Role
import maison.socle.ecrire
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private val CODE = BuildConfig.VERSION_CODE.toLong()

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Maison::class)
class MisesAJourAppTest {
    private val app get() = RuntimeEnvironment.getApplication() as Maison
    private val dossier = Files.createTempDirectory("maj").toFile()
    private val central = Central(dossier, 0, arbitres = listOf(ArbitreMisesAJour()))
    private var infos: PackageInfo? = PackageInfo()
    private val maj by lazy { MisesAJourApp(app) { infos } }

    @After fun ranger() { maj.arreter(); central.fermer(); dossier.deleteRecursively() }

    private fun fichier(code: Long, paquet: String = app.packageName, signature: String? = null) {
        infos = PackageInfo().apply { packageName = paquet; longVersionCode = code; versionName = "0.$code"; @Suppress("DEPRECATION") if (signature != null) signatures = arrayOf(Signature(signature)) }
    }
    private fun choisir(contenu: String = "nouvelle") = maj.preparer { contenu.byteInputStream() }
    private fun attendre(ok: () -> Boolean) {
        val fin = System.currentTimeMillis() + 8_000
        while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long" }; shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
    }
    private val courante get() = MisesAJour.courante(central.docs.value)

    @Test fun unMauvaisFichierEstRefuseAvecSaRaison() {
        maj.suivre(central); attendre { MisesAJour.codeCentral(central.docs.value) == CODE }
        infos = null; assertEquals("Ce fichier n’est pas une application Android.", choisir())
        fichier(CODE + 1, "autre.application"); assertEquals("Ce fichier n’est pas l’application Maison.", choisir())
        fichier(CODE + 1, signature = "abcd"); assertTrue(choisir()!!.contains("signature"))
        fichier(CODE - 1); assertTrue(choisir()!!.contains("plus ancienne"))
        assertEquals("Ce fichier n’a pas pu être lu.", maj.preparer { null }); assertNull(maj.choisi.value)
        attendre { File(dossier, "paquets").list()!!.isEmpty() }
    }

    @Test fun lEcranCentralProposeControlePuisInstalle() {
        maj.suivre(central); fichier(CODE + 1); assertNull(choisir())
        maj.proposer("Du neuf"); assertNull(maj.choisi.value)
        attendre { courante?.prete == true }
        val p = MisesAJour.offre(central.docs.value, true, CODE)!!
        // Hors de l'écran, l'installation attend que l'application soit affichée.
        app.devant = false; maj.installer(p); assertFalse(maj.etat.value.installation); assertEquals(p.id, maj.etat.value.demandee)
        app.devant = true; maj.reprendre()
        attendre { app.getSharedPreferences("maj", 0).getLong("lancee", 0) == CODE + 1 }
        maj.retour(Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED))
        assertEquals("L’installation a été annulée.", maj.etat.value.erreur)
        maj.plusTard(p, 1_000); assertEquals(p.id to 1_000L, maj.report.value); assertEquals(EtatMaj(), maj.etat.value)
    }

    @Test fun unFichierTrompeurNEstJamaisPropose() {
        maj.suivre(central); fichier(CODE + 1); choisir(); fichier(CODE + 5); maj.proposer("")
        attendre { courante?.refus != null }; assertFalse(courante!!.prete); assertNull(MisesAJour.offre(central.docs.value, true, CODE))
    }

    @Test fun lAlarmeActiveBloqueLInstallation() {
        maj.suivre(central); central.ecrire(Alarme.TYPE, "maison", "phase" to "ACTIVE"); assertTrue(Alarme.etat(central.docs.value).active)
        fichier(CODE + 1); choisir(); maj.proposer(""); attendre { courante?.prete == true }
        app.devant = true; maj.installer(courante!!); assertTrue(maj.etat.value.erreur!!.contains("alarme")); assertNull(maj.etat.value.demandee)
    }

    @Test fun laFinDUneMiseAJourEstAnnonceeUneFois() {
        val avis = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        maj.terminee(); assertEquals(0, avis.size())
        app.getSharedPreferences("maj", 0).edit().putLong("lancee", CODE).commit()
        maj.terminee(); assertEquals(1, avis.size()); avis.activeNotifications.size
        app.getSystemService(android.app.NotificationManager::class.java).cancelAll(); maj.terminee(); assertEquals(0, avis.size())
    }
}

class EcransMisesAJourTest : Ecrans() {
    private val p = Proposition("p", "f", 59_300_000, CODE + 1, "0.128", "Les courses se trient par rayon et le minuteur sonne plus fort.", "1", 0, "central", true, null)

    private fun proposition(prete: Boolean, centralAJour: Boolean) {
        exemple(); central.ecrire("profil", "1", "admin" to true)
        central.ecrire(MisesAJour.INSTALLEE, Central.ID, "code" to if (centralAJour) CODE + 1 else CODE, "version" to if (centralAJour) "0.128" else "0.127")
        central.ecrire(MisesAJour.INSTALLEE, "a", "nom" to "Samsung SM-S911B", "code" to CODE, "version" to "0.127", "profil" to "1")
        central.ecrire(MisesAJour.INSTALLEE, "b", "nom" to "Google Pixel 8")
        central.ecrire(MisesAJour.TYPE, "p", "fichier" to "f", "taille" to 59_300_000, "code" to CODE + 1, "version" to "0.128", "note" to p.note, "source" to "a", "prete" to prete)
    }

    private fun page(role: Role, moi: String?, choisi: Choisi? = null, proposer: (String) -> Unit = {}) = regle.setContent {
        Theme(role == Role.CENTRAL, false, heure) {
            val docs by central.docs.collectAsState()
            PageMisesAJour(Contexte(central, docs, role, moi, samedi, heure.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()), EtatMaj(), null, choisi, false, null, true, true, {}, {}, {}, {}, proposer, {}, {})
        }
    }

    @Test fun laFenetreProposeLaVersion() {
        var choix = ""
        regle.setContent { Theme(false, false, heure) { FenetreNouvelleVersion(p, EtatMaj(), null, true, { choix += "installer" }, { choix += "tard" }) } }
        regle.onNodeWithText("Nouvelle version disponible").assertIsDisplayed(); regle.onNodeWithText("Version 0.128, 59 Mo").assertIsDisplayed(); photo("tel-maj-fenetre")
        regle.onNodeWithText("Installer").performClick(); regle.onNodeWithText("Plus tard").performClick(); assertEquals("installertard", choix)
    }

    @Test @Config(qualifiers = TAB) fun laReceptionAvance() {
        regle.setContent { Theme(true, false, heure) { FenetreNouvelleVersion(p, EtatMaj("p"), Arrivee("f", 30_000_000, 59_300_000), true, {}, {}) } }
        regle.onNodeWithText("Réception : 50 %").assertIsDisplayed(); regle.onNodeWithText("Installer").assertDoesNotExist(); photo("tab-maj-reception")
    }

    @Test fun unAdministrateurProposeDepuisSonTelephone() {
        proposition(prete = true, centralAJour = true); var note: String? = null
        page(Role.TELEPHONE, "1", Choisi("g", 59_300_000, CODE + 2, "0.129")) { note = it }
        regle.onNodeWithText("Installer la version 0.128").assertExists(); photo("tel-maj-admin")
        regle.onNodeWithContentDescription("Ce qui change").performScrollTo().performTextInput("Essai"); regle.onNodeWithText("Proposer à tous").performScrollTo().performClick(); assertEquals("Essai", note)
        regle.onNodeWithText("Inconnue").performScrollTo(); photo("tel-maj-versions")
    }

    @Test fun lesAutresVoientSeulementLeurVersion() {
        proposition(prete = true, centralAJour = false); page(Role.TELEPHONE, "2")
        regle.onNodeWithText("Aucune mise à jour à installer.").assertExists(); regle.onNodeWithText("Proposer une version").assertDoesNotExist(); regle.onNodeWithText("Versions installées").assertDoesNotExist()
    }

    @Test @Config(qualifiers = TAB) fun lEcranCentralPasseEnPremier() {
        proposition(prete = true, centralAJour = false); page(Role.CENTRAL, null)
        regle.onNodeWithText("Installer la version 0.128").assertExists(); regle.onNodeWithText("À installer d’abord", substring = true).assertExists(); photo("tab-maj")
    }

    @Test @Config(application = Maison::class) fun laFenetreSOuvreSurLAccueilEtSeReporte() {
        proposition(prete = true, centralAJour = true); val maj = MisesAJourApp(RuntimeEnvironment.getApplication() as Maison) { null }
        regle.setContent { Theme(false, false, heure) {
            val docs by central.docs.collectAsState(); val x = Contexte(central, docs, Role.TELEPHONE, "2", samedi, System.currentTimeMillis())
            Navigation(x, modulesPour(Role.TELEPHONE, emptySet()), maison.socle.Lien.CONNECTE, fenetre = { FenetreMaj(maj, x) }) {}
        } }
        regle.onNodeWithText("Nouvelle version disponible").assertIsDisplayed(); photo("tel-maj-accueil")
        regle.onNodeWithText("Plus tard").performClick(); regle.onNodeWithText("Nouvelle version disponible").assertDoesNotExist()
        assertNotNull(maj.report.value.first)
    }
}
