package maison.app

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import maison.app.modules.AlarmeApp
import maison.regles.Alarme
import maison.regles.Anniversaires
import maison.regles.ModeAlarme
import maison.regles.OrdreAlarme
import maison.socle.Lien
import maison.socle.Role
import maison.socle.ecrire
import maison.socle.supprimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcartesTest : Ecrans() {
    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("essai", Context.MODE_PRIVATE)
    private val ecartes = Ecartes()
    private var quand by mutableStateOf(heure)

    private fun accueil(role: Role = Role.TELEPHONE) = regle.setContent {
        Theme(role == Role.CENTRAL, false, quand) {
            val docs by central.docs.collectAsState()
            val x = Contexte(if (role == Role.TELEPHONE) poste("1") else central, docs, role, if (role == Role.TELEPHONE) "1" else null, quand.toLocalDate(), quand.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
            CompositionLocalProvider(LocalEcartes provides ecartes) { Navigation(x, modulesPour(role, emptySet()), Lien.CONNECTE) {} }
        }
    }
    private fun texte(t: String) = regle.onNodeWithText(t, substring = true)
    private fun SemanticsNodeInteraction.glisser(part: Float = .8f) { performScrollTo(); performTouchInput { swipeRight(centerX, centerX + regle.density.density * 390 * part, 400) }; regle.waitForIdle() }
    private fun icone(nom: String, combien: Int) = assertEquals(combien, regle.onAllNodesWithText(nom).fetchSemanticsNodes().size)
    /** Un doigt posé pendant que le pavé s'en va ne le laisse pas en travers. */
    @Test fun telGesteInterrompu() {
        exemple(); accueil(); val n = texte("2 articles"); n.performScrollTo(); regle.mainClock.autoAdvance = false
        n.performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(width * .15f, 0f)) }; up() }; regle.mainClock.advanceTimeByFrame(); regle.mainClock.advanceTimeByFrame()
        n.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(60f, 0f)); up() }; regle.mainClock.autoAdvance = true; partie("2 articles")
    }
    private fun la(t: String) { regle.waitForIdle(); texte(t).assertExists() }
    private fun partie(t: String) { regle.waitForIdle(); texte(t).assertDoesNotExist() }

    @Test fun telAnniversaire() {
        central.ecrire("profil", "1", "nom" to "Prénom 1"); Anniversaires.noter(central, "a", "Mamie", 2, 1, null); accueil()
        texte("Mamie").glisser(.15f); la("Mamie")
        texte("Mamie").glisser(); partie("Mamie"); la("De retour à la prochaine nouveauté"); photo("tel-ecarte")
        regle.onNodeWithText("Annuler").performClick(); la("Mamie"); partie("Annuler")
        texte("Mamie").glisser(); partie("Mamie")
        // Le lendemain, seul le décompte change.
        quand = heure.plusDays(1); partie("Mamie")
        // Un anniversaire plus lointain n'est pas dans le pavé, un plus proche si.
        Anniversaires.noter(central, "b", "Tonton", 9, 3, null); partie("Mamie")
        Anniversaires.noter(central, "c", "Cousine", 30, 12, null); la("Cousine"); texte("Cousine").glisser(); partie("Cousine")
        // Le jour même, il revient.
        quand = LocalDate.of(2026, 12, 30).atTime(9, 0); la("Cousine")
        quand = LocalDateTime.of(2026, 12, 31, 9, 0); la("Mamie")
    }

    @Test fun telCourses() {
        exemple(); accueil(); texte("2 articles").glisser(); partie("2 articles")
        central.supprimer("article", "Lait"); partie("1 article"); icone("Courses", 2) // L'icône et la barre « Annuler ».
        regle.mainClock.advanceTimeBy(7_000); partie("Annuler"); icone("Courses", 1); photo("tel-ecarte-disparu")
        central.ecrire("article", "Sel", "nom" to "Sel"); la("2 articles"); texte("2 articles").glisser(); partie("2 articles")
        // Liste vidée : rien de neuf, il ne reste que l'icône.
        regle.mainClock.advanceTimeBy(7_000); listOf("Œufs", "Sel").forEach { central.supprimer("article", it) }; partie("article"); icone("Courses", 1)
        // Avec du nouveau, le pavé revient et l'icône reste.
        central.ecrire("article", "Riz", "nom" to "Riz"); la("1 article"); icone("Courses", 2); central.supprimer("article", "Riz"); regle.waitForIdle(); icone("Courses", 1)
    }

    @Test fun telMessagesEtToucher() {
        exemple(); accueil(); texte("je lance le repas").glisser(); regle.waitForIdle()
        // Le mien ne ramène pas le pavé, celui d'un autre si.
        partie("je lance le repas"); central.ecrire("message", "m1", "texte" to "Écrit par moi", "auteur" to "1", "quand" to 1_900_000_000_000); partie("Écrit par moi")
        central.ecrire("message", "m2", "texte" to "Écrit par un autre", "auteur" to "2", "quand" to 1_900_000_000_001); la("Écrit par un autre")
        // Toucher ouvre toujours.
        texte("Écrit par un autre").performScrollTo().performTouchInput { click() }; regle.waitForIdle(); assertEquals(2, regle.onAllNodesWithText("Échanges").fetchSemanticsNodes().size)
    }

    @Test fun telCarteDuSoir() {
        exemple(); maison.regles.Repas.ecrire(central, samedi, "soir", "Gratin"); accueil(); texte("Gratin").glisser(); partie("Gratin"); photo("tel-ecarte-soir")
        // Elle ne se transforme pas en tuiles la nuit venue.
        quand = samedi.atTime(22, 30); partie("Gratin")
        maison.regles.Repas.ecrire(central, samedi, "soir", "Soupe"); la("Soupe")
    }

    @Test @Config(qualifiers = TAB) fun tabEcarter() {
        exemple(); quand = samedi.atTime(14, 0); maison.regles.Repas.ecrire(central, samedi, "midi", "Gratin"); accueil(Role.CENTRAL); texte("Gratin").glisser(.6f); partie("Gratin"); la("Annuler"); photo("tab-ecarte")
    }

    @Test fun lAlerteReste() {
        exemple(); Alarme.demander(central, OrdreAlarme.Activer(ModeAlarme.ABSENCE), System.currentTimeMillis()); central.ecrire(Alarme.TYPE, "maison", "phase" to "SIRENE"); accueil()
        val x = Contexte(central, central.docs.value, Role.TELEPHONE, "1", samedi); assertFalse(AlarmeApp.ecartable(x))
        texte("La sirène sonne").glisser(); la("La sirène sonne")
        ecartes.ecarter(mapOf("alarme" to AlarmeApp.nouveautes(x))); la("La sirène sonne")
    }

    @Test fun choixGardes() {
        val e = Ecartes(prefs); val annuler = e.ecarter(mapOf("courses" to setOf("a", "b"), "vide" to emptySet()))
        Ecartes(prefs).let { assertTrue(it.cache("courses", setOf("a"))); assertFalse(it.cache("courses", setOf("a", "c"))); assertTrue(it.cache("vide", emptySet())); assertFalse(it.cache("notes", emptySet())) }
        // Ce qui n'est plus montré redevient une nouveauté ; un module vidé reste caché.
        e.ranger(mapOf("courses" to setOf("b"), "vide" to null)); assertFalse(e.cache("courses", setOf("a"))); assertTrue(e.cache("courses", setOf("b"))); assertTrue(e.cache("vide", emptySet())); assertFalse(e.cache("vide", setOf("x")))
        e.ranger(mapOf("vide" to setOf("x"))); assertFalse(e.cache("vide", emptySet()))
        annuler(); assertFalse(Ecartes(prefs).cache("courses", setOf("b"))); assertEquals("{}", prefs.getString("ecartes", null))
        prefs.edit().putString("ecartes", "abîmé").commit(); assertFalse(Ecartes(prefs).cache("courses", emptySet()))
    }
}
