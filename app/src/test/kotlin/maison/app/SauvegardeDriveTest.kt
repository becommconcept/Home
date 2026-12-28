package maison.app

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.ZoneId
import maison.regles.Alertes
import maison.regles.Anniversaires
import maison.regles.SauvegardeAnniversaires
import maison.socle.Role
import maison.socle.ecrire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class SauvegardeDriveTest : Ecrans() {
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val zone = ZoneId.systemDefault()
    private fun jour(plus: Long) = heure.plusDays(plus).atZone(zone).toInstant().toEpochMilli()
    private val adresse = Uri.parse("content://${SauvegardeDrive.DRIVE.first()}/document/1")

    private fun service(): Pair<SauvegardeDrive, FauxDrive> {
        app.getSharedPreferences("sauvegarde", 0).edit().clear().commit(); File(app.filesDir, "anniversaires.json").delete()
        val faux = FauxDrive(app.contentResolver, adresse, File(dossier, "drive.json"))
        return SauvegardeDrive(app, { central }) { "l’écran central" } to faux
    }

    @Test fun chaqueMois() {
        exemple(); val (s, drive) = service()
        Anniversaires.noter(central, "m", "Mamie", 2, 1, 1956)
        assertNull(s.lier(adresse, jour(0))); assertEquals(1, s.lire(adresse)!!.size)
        s.verifier(jour(20), zone); assertEquals(1, s.lire(adresse)!!.size)
        Anniversaires.noter(central, "p", "Papi", 3, 1, null)
        s.verifier(jour(32), zone); assertEquals(listOf(2, 1), s.lire(adresse)!!.map { it.anniversaires.size })
        // Drive absent : pas d'alerte avant deux jours, une seule ensuite, levée au retour. Les copies précédentes restent.
        drive.panne = true
        s.verifier(jour(70), zone); assertEquals(0, Alertes.actives(central.docs.value).size)
        s.verifier(jour(73), zone); s.verifier(jour(74), zone); assertEquals(1, Alertes.actives(central.docs.value).size)
        drive.panne = false
        s.verifier(jour(75), zone); assertEquals(0, Alertes.actives(central.docs.value).size); assertEquals(3, s.lire(adresse)!!.size)
        // Plus aucun anniversaire : pas de copie vide.
        Anniversaires.retirer(central, "m"); Anniversaires.retirer(central, "p"); s.verifier(jour(120), zone); assertEquals(3, s.lire(adresse)!!.size)
    }

    @Test fun ailleursQueDansDrive() {
        val (s, _) = service()
        assertNotNull(s.lier(Uri.parse("content://com.android.externalstorage.documents/document/1"), jour(0))); assertNull(s.fichier)
    }

    @Test fun unAutreAppareilPrendLeRelais() {
        val (s, _) = service(); Anniversaires.noter(central, null, "Mamie", 2, 1, 1956); s.lier(adresse, jour(0))
        central.ecrire(SauvegardeAnniversaires.TYPE, "anniversaires", "appareil" to "autre"); s.verifier(jour(40), zone)
        assertNull(s.fichier); assertEquals(1, s.lire(adresse)!!.size); assertEquals("autre", SauvegardeAnniversaires.suivi(central.docs.value).appareil)
    }

    private fun page(role: Role, moi: String?, s: SauvegardeDrive?) = regle.setContent {
        Theme(role == Role.CENTRAL, false, heure) {
            val docs by central.docs.collectAsState()
            Column { PageSauvegarde(Contexte(central, docs, role, moi, samedi, jour(0)), s) {} }
        }
    }

    @Test fun telImporter() {
        exemple(); val (s, _) = service()
        Anniversaires.noter(central, "m", "Mamie", 2, 1, 1956); Anniversaires.noter(central, "p", "Papi", 3, 5, null); Anniversaires.noter(central, "t", "Tata", 9, 6, 1980)
        s.lier(adresse, jour(0)); Anniversaires.retirer(central, "m"); Anniversaires.noter(central, "p", "Papi", 4, 5, null)
        page(Role.TELEPHONE, "1", s); photo("sauv-tel-page")
        regle.onNodeWithText("Reprendre depuis ma sauvegarde").performScrollTo().performClick()
        regle.waitUntil(5_000) { regle.onAllNodesWithText("Quelle copie importer ?").fetchSemanticsNodes().isNotEmpty() }
        regle.onNodeWithText("1 anniversaire à ajouter").assertExists(); regle.onNodeWithText("Mamie, 2 janvier 1956").assertExists(); photo("sauv-tel-import")
        regle.onNodeWithText("Reprendre ceux de la copie").performScrollTo().performClick()
        regle.onNodeWithText("Importer").performScrollTo().performClick()
        regle.onNodeWithText("1 anniversaire ajouté. 1 anniversaire repris de la copie.").assertExists()
        assertEquals(listOf("Mamie" to 2, "Papi" to 3, "Tata" to 9), SauvegardeAnniversaires.lignes(central.docs.value).map { it.nom to it.jour })
    }

    @Test @Config(qualifiers = TAB) fun tabDemandeUnAdministrateur() {
        exemple(); central.ecrire("profil", "2", "admin" to true); val (s, _) = service()
        page(Role.CENTRAL, null, s); regle.onNodeWithText("Mettre en place la sauvegarde").assertDoesNotExist(); regle.onNodeWithText("Prénom 1").assertDoesNotExist()
        regle.onNodeWithText("Prénom 2").performClick(); regle.onNodeWithText("Mettre en place la sauvegarde").assertIsDisplayed(); photo("sauv-tab-page")
    }

    @Test fun telRecherche() {
        exemple(); central.ecrire("profil", "2", "admin" to true)
        listOf("Élodie" to 3, "Mamie" to 1, "Marc" to 3).forEach { (nom, mois) -> Anniversaires.noter(central, null, nom, 12, mois, 1970) }
        afficher(Role.TELEPHONE, depart = "anniversaires", seul = false)
        // La sauvegarde n'est pas proposée à qui n'est pas administrateur.
        regle.onNodeWithText("Sauvegarde dans le Drive").assertDoesNotExist()
        regle.onNodeWithContentDescription("Rechercher un nom, un mois").performTextInput("mars"); regle.waitForIdle(); photo("sauv-tel-recherche")
        regle.onNodeWithText("Élodie, 57 ans").assertExists(); regle.onNodeWithText("Mamie, 57 ans").assertDoesNotExist()
        regle.onNodeWithContentDescription("Effacer la recherche").performClick(); regle.onNodeWithText("Mamie, 57 ans").assertExists()
        regle.onNodeWithContentDescription("Rechercher un nom, un mois").performTextInput("xyz"); regle.onNodeWithText("Aucun anniversaire ne correspond à « xyz ».").assertExists()
    }

    @Test @Config(qualifiers = TAB) fun tabListe() {
        exemple(); listOf("Élodie", "Mamie", "Marc").forEachIndexed { i, nom -> Anniversaires.noter(central, null, nom, 12, i + 1, 1970) }
        afficher(Role.CENTRAL, depart = "anniversaires", seul = false); regle.onNodeWithText("Pas encore en place").assertExists(); photo("sauv-tab-liste")
    }
}

/** Fichier de Drive imité. En panne, rien ne s'ouvre. */
class FauxDrive(resolveur: ContentResolver, adresse: Uri, fichier: File) {
    var panne = false
    init {
        shadowOf(resolveur).registerInputStreamSupplier(adresse) { if (panne) null else fichier.inputStream() }
        shadowOf(resolveur).registerOutputStreamSupplier(adresse) { if (panne) null else fichier.outputStream() }
    }
}
