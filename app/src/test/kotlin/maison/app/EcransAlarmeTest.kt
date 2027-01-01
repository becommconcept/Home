package maison.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import maison.regles.Alarme
import maison.regles.Indice
import maison.regles.ModeAlarme
import maison.regles.MotDePasse
import maison.regles.OrdreAlarme
import maison.regles.PhaseAlarme
import maison.regles.ReglageAlarme
import maison.services.Film
import maison.socle.Appareil
import maison.socle.Role
import maison.socle.ecrire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransAlarmeTest : Ecrans() {
    private val etat get() = Alarme.etat(central.docs.value)
    private fun dire(o: OrdreAlarme) { Alarme.demander(central, o, System.currentTimeMillis()) }

    private fun garder(phase: PhaseAlarme = PhaseAlarme.ACTIVE, mode: ModeAlarme = ModeAlarme.ABSENCE) {
        dire(OrdreAlarme.Activer(mode))
        // Le délai de départ est passé.
        central.ecrire(Alarme.TYPE, "maison", "phase" to phase.name)
    }

    private fun incident(): String {
        dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); val i = etat.incident!!
        val jpeg = Images.jpeg(Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF6B7F92.toInt()) })
        dire(OrdreAlarme.Joindre(i, image = central.joindre(jpeg))); dire(OrdreAlarme.Joindre(i, film = central.joindre(Film(480, 640, 250_000, List(36) { jpeg }, ByteArray(0)).enAvi())))
        return i
    }

    @Test fun telAlarme() {
        exemple(); afficher(Role.TELEPHONE, depart = "alarme"); photo("tel-alarme-coupee")
        regle.onNodeWithText("Activer, la maison est vide").performClick(); regle.waitForIdle(); assertEquals(PhaseAlarme.SORTIE, etat.phase); assertEquals("1", etat.qui)
        central.ecrire(Alarme.TYPE, "maison", "phase" to "ACTIVE"); incident(); regle.waitForIdle(); Thread.sleep(300); photo("tel-alarme-indice")
        regle.onNodeWithText("Couper l’alarme").performClick(); regle.waitForIdle(); assertFalse(etat.active)
        regle.onNodeWithText("Journal").performScrollTo().performClick(); regle.onNodeWithText("Alarme coupée").assertExists(); photo("tel-alarme-journal")
    }

    @Test fun telEnregistrement() {
        exemple(); garder(); val i = incident(); dire(OrdreAlarme.Relever(Indice.BRIS)); afficher(Role.TELEPHONE, depart = "alarme/$i"); regle.waitForIdle()
        regle.waitUntil(5_000) { runCatching { regle.onNodeWithText("Lire le film, 9 s").assertExists() }.isSuccess }; photo("tel-alarme-film"); regle.onNodeWithText("Partager le film").assertExists()
    }

    @Test fun telSireneADeuxTouches() {
        exemple(); garder(); afficher(Role.TELEPHONE, depart = "alarme")
        regle.onNodeWithText("Lancer la sirène").performClick(); regle.waitForIdle(); assertEquals(PhaseAlarme.ACTIVE, etat.phase)
        regle.onNodeWithText("Toucher encore pour la lancer").performClick(); regle.waitForIdle(); assertEquals(PhaseAlarme.SIRENE, etat.phase); regle.onNodeWithText("Arrêter la sirène, garder l’alarme").assertExists()
    }

    @Test fun telDirect() {
        exemple(); afficher(Role.TELEPHONE, depart = "alarme"); regle.onNodeWithText("Voir la caméra en direct").assertDoesNotExist()
        central.ecrire("profil", "1", "admin" to true); dire(OrdreAlarme.Habiliter(mapOf("1" to central.appareil))); regle.waitForIdle(); regle.onNodeWithText("Voir la caméra en direct").performClick(); regle.waitForIdle()
        regle.onNodeWithText("Ouverture de la caméra…").assertExists(); photo("tel-alarme-direct")
        // L'habilitation retirée, le bouton disparaît.
        regle.onNodeWithContentDescription("Retour").performClick(); dire(OrdreAlarme.Habiliter(emptyMap())); regle.waitForIdle(); regle.onNodeWithText("Voir la caméra en direct").assertDoesNotExist()
    }

    @Test @Config(qualifiers = TAB) fun tabVoyants() {
        exemple(); central.ecrire("profil", "1", "admin" to true); central.ecrire("profil", "2", "admin" to true)
        regle.setContent { val docs by central.docs.collectAsState(); Theme(true, false, heure) { Column(Modifier.background(c.fond).padding(d(48, 20))) { ChoixVoyants(Contexte(central, docs, Role.CENTRAL, null, samedi), listOf(Appareil("a", "Galaxy S23", ""), Appareil("b", "Pixel 8", "")), mapOf("b" to "2")) { dire(OrdreAlarme.Habiliter(it)) } } } }
        regle.onNodeWithText("Prénom 2").performClick(); regle.waitForIdle(); assertEquals(mapOf("2" to "b"), Alarme.voyants(central.docs.value)); regle.onNodeWithText("Prénom 3").assertDoesNotExist(); photo("tab-voyants")
        regle.onNodeWithText("Pixel 8").performClick(); regle.onNodeWithText("Galaxy S23").performClick(); regle.waitForIdle(); assertEquals(mapOf("2" to "a"), Alarme.voyants(central.docs.value))
    }

    @Test @Config(qualifiers = TAB) fun tabMotDePasse() {
        exemple(); val mot = MotDePasse(RangementLocal(org.robolectric.RuntimeEnvironment.getApplication())); var ouvert = 0; var essai by mutableIntStateOf(0)
        regle.setContent { Theme(true, false, heure) { Column(Modifier.background(c.fond).padding(d(48, 20))) { key(essai) { PorteMotDePasse(Contexte(central, central.docs.value, Role.CENTRAL, null, samedi), mot) { ouvert++ } } } } }
        fun voir(texte: String) = regle.waitUntil(5_000) { runCatching { regle.onNodeWithText(texte).assertExists() }.isSuccess }
        regle.onNodeWithContentDescription("Mot de passe, 6 caractères au moins").performTextInput("vigne-2026"); regle.onNodeWithContentDescription("Le même une seconde fois").performTextInput("vigne-2026"); regle.onNodeWithText("Enregistrer").performClick()
        voir("C’est noté"); photo("tab-mot-secours"); regle.onNodeWithText("C’est noté").performClick(); regle.waitForIdle(); assertEquals(1, ouvert)
        essai++; regle.waitForIdle(); regle.onNodeWithContentDescription("Mot de passe").performTextInput("faux-mot"); regle.onNodeWithText("Ouvrir").performClick(); voir("Ce mot de passe n’est pas le bon."); photo("tab-mot"); assertEquals(1, ouvert)
        regle.onNodeWithContentDescription("Mot de passe").performTextInput("vigne-2026"); regle.onNodeWithText("Ouvrir").performClick(); regle.waitUntil(5_000) { ouvert == 2 }
    }

    @Test fun telReglages() {
        exemple(); afficher(Role.TELEPHONE, depart = "alarme/reglages"); photo("tel-alarme-reglages")
        regle.onNodeWithText("Mode silencieux").performClick(); regle.waitForIdle(); assertEquals(ReglageAlarme(essai = false), Alarme.reglage(central.docs.value))
        regle.onNodeWithContentDescription("Code, 4 à 8 chiffres").performScrollTo().performTextInput("12"); regle.onNodeWithContentDescription("Code, 4 à 8 chiffres").performTextInput("ab34")
        regle.onNodeWithText("Enregistrer").performScrollTo().performClick(); regle.waitForIdle(); assertTrue(etat.code)
    }

    @Test @Config(qualifiers = TAB) fun tabAlarme() { exemple(); afficher(Role.CENTRAL, depart = "alarme", seul = false); photo("tab-alarme") }
    @Test @Config(qualifiers = TAB) fun tabAccueilAvecAlarme() {
        // Active, elle ne s'annonce pas sur l'écran central ; déclenchée, si.
        exemple(); garder(mode = ModeAlarme.NUIT); afficher(Role.CENTRAL); regle.onNodeWithText("Active, mode nuit").assertDoesNotExist()
        central.ecrire(Alarme.TYPE, "maison", "phase" to "SIRENE"); regle.waitForIdle(); photo("tab-accueil-alarme"); regle.onNodeWithText("La sirène sonne").assertExists()
    }

    @Test @Config(qualifiers = TAB) fun tabGarde() {
        exemple(); dire(OrdreAlarme.Code("1234")); garder()
        regle.setContent { Theme(true, true, heure) { EcranGarde(Contexte(central, central.docs.value, Role.CENTRAL, null, samedi)) } }
        photo("tab-garde"); regle.onNodeWithText("Couper avec le code").performClick()
        "9999".forEach { regle.onNodeWithText("$it").performClick() }; regle.onNodeWithContentDescription("Valider").performClick(); regle.waitForIdle(); assertTrue(etat.active)
        photo("tab-garde-code"); "1234".forEach { regle.onNodeWithText("$it").performClick() }; regle.onNodeWithContentDescription("Valider").performClick(); regle.waitForIdle(); assertFalse(etat.active)
    }
}
