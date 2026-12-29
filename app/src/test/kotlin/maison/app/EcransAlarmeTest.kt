package maison.app

import android.graphics.Bitmap
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import maison.regles.Alarme
import maison.regles.Indice
import maison.regles.ModeAlarme
import maison.regles.OrdreAlarme
import maison.regles.PhaseAlarme
import maison.regles.ReglageAlarme
import maison.services.Film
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
        exemple(); afficher(Role.TELEPHONE, depart = "alarme"); regle.onNodeWithText("Voir la caméra en direct").performClick(); regle.waitForIdle()
        regle.onNodeWithText("Ouverture de la caméra…").assertExists(); photo("tel-alarme-direct")
        // Un membre de la famille qui n'est pas administrateur ne voit plus le bouton.
        regle.onNodeWithContentDescription("Retour").performClick(); central.ecrire("profil", "2", "admin" to true); regle.waitForIdle(); regle.onNodeWithText("Voir la caméra en direct").assertDoesNotExist()
    }

    @Test @Config(qualifiers = TAB) fun tabSignalDirect() {
        exemple(); val t = poste("1"); Alarme.demander(t, OrdreAlarme.Regarder("t"), System.currentTimeMillis())
        regle.mainClock.autoAdvance = false
        regle.setContent { Theme(true, false, heure) { androidx.compose.foundation.layout.Box { EcranGarde(Contexte(central, central.docs.value, Role.CENTRAL, null, samedi)); SignalDirect(central, androidx.compose.ui.Modifier) } } }
        regle.mainClock.advanceTimeBy(100); regle.onNodeWithText("Prénom 1 regarde la caméra").assertExists()
        garder(); regle.mainClock.advanceTimeBy(100); regle.onNodeWithText("Prénom 1 regarde la caméra").assertDoesNotExist()
    }

    @Test fun telReglages() {
        exemple(); afficher(Role.TELEPHONE, depart = "alarme/reglages"); photo("tel-alarme-reglages")
        regle.onNodeWithText("Mode silencieux").performClick(); regle.waitForIdle(); assertEquals(ReglageAlarme(essai = false), Alarme.reglage(central.docs.value))
        regle.onNodeWithContentDescription("Code, 4 à 8 chiffres").performScrollTo().performTextInput("12"); regle.onNodeWithContentDescription("Code, 4 à 8 chiffres").performTextInput("ab34")
        regle.onNodeWithText("Enregistrer").performScrollTo().performClick(); regle.waitForIdle(); assertTrue(etat.code)
    }

    @Test @Config(qualifiers = TAB) fun tabAlarme() { exemple(); afficher(Role.CENTRAL, depart = "alarme", seul = false); photo("tab-alarme") }
    @Test @Config(qualifiers = TAB) fun tabAccueilAvecAlarme() { exemple(); garder(mode = ModeAlarme.NUIT); afficher(Role.CENTRAL); photo("tab-accueil-alarme"); regle.onNodeWithText("Active, mode nuit").assertExists() }

    @Test @Config(qualifiers = TAB) fun tabGarde() {
        exemple(); dire(OrdreAlarme.Code("1234")); garder()
        regle.setContent { Theme(true, true, heure) { EcranGarde(Contexte(central, central.docs.value, Role.CENTRAL, null, samedi)) } }
        photo("tab-garde"); regle.onNodeWithText("Couper avec le code").performClick()
        "9999".forEach { regle.onNodeWithText("$it").performClick() }; regle.onNodeWithContentDescription("Valider").performClick(); regle.waitForIdle(); assertTrue(etat.active)
        photo("tab-garde-code"); "1234".forEach { regle.onNodeWithText("$it").performClick() }; regle.onNodeWithContentDescription("Valider").performClick(); regle.waitForIdle(); assertFalse(etat.active)
    }
}
