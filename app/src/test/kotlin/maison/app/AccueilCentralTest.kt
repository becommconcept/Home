package maison.app

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import maison.regles.Alertes
import maison.regles.Anniversaires
import maison.regles.Arrivees
import maison.regles.Minuteurs
import maison.regles.Repas
import maison.regles.Taches
import maison.services.Irobot
import maison.services.Service
import maison.services.ServiceRobot
import maison.services.Stiga
import maison.socle.Cle
import maison.socle.Role
import maison.socle.ecrire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** L'écran central n'annonce que ce que la famille a demandé ; les téléphones gardent leurs tuiles. */
@Config(sdk = [34], qualifiers = TAB, application = android.app.Application::class)
class AccueilCentralTest : Ecrans() {
    private fun la(t: String) = regle.onNodeWithText(t, substring = true).assertExists()
    private fun absent(t: String) = regle.onNodeWithText(t, substring = true).assertDoesNotExist()
    private val robot = ServiceRobot.idDe("r1")

    private fun journee() {
        exemple()
        Repas.ecrire(central, samedi, "midi", "Gratin"); Anniversaires.noter(central, "a", "Mamie", 26, 12, 1956); Anniversaires.noter(central, "b", "Tonton", 28, 12, null)
        Minuteurs.lancer(central, "Pâtes", 600, null, System.currentTimeMillis())
        central.ecrire(Service.TYPE, robot, "nom" to "Robot du bas", "etat" to Irobot.BLOQUE, "panne" to "roue coincée")
        central.ecrire(Service.TYPE, "stiga", "nom" to "Tondeuse", "etat" to Stiga.TONTE)
        central.ecrire(Taches.TYPE, "t3", "nom" to "Ranger le garage", "jour" to 4, "qui" to "2", "depuis" to samedi.minusDays(3))
        Alertes.signaler(central, "batterie-central", "Écran central : batterie à 15 %.", 1); Alertes.signaler(central, robot, "Robot du bas ne répond plus depuis plusieurs heures.", 2); Alertes.signaler(central, "$robot-panne", "Robot du bas : roue coincée.", 3)
    }

    @Test fun seulementLaListe() {
        journee(); afficher(Role.CENTRAL, quand = samedi.atTime(14, 0)); photo("central-journee")
        listOf("Robot du bas : bloqué", "ne répond plus", "Pâtes", "Mamie, 70 ans", "Gratin", "Prénom 3", "Sortir les poubelles", "Mettre la table", "Ranger le garage", "À faire depuis").forEach { assertTrue(it, regle.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isNotEmpty()) }
        listOf("batterie à 15", "Robot du bas : roue coincée.", "Tonton", "2 articles", "je lance le repas", "En train de tondre").forEach(::absent)
        // Les icônes mènent toujours partout.
        regle.onNodeWithText("Courses").performScrollTo().performClick(); regle.waitForIdle(); la("Lait")
    }

    @Test fun cocherUneTache() {
        exemple(); afficher(Role.CENTRAL); la("Sortir les poubelles"); regle.onNodeWithText("Sortir les poubelles").performScrollTo().performClick(); regle.waitForIdle()
        absent("Sortir les poubelles"); la("Mettre la table"); assertEquals("$samedi", central.docs.value.getValue(Cle(Taches.TYPE, "t1")).texte("fait"))
    }

    @Test fun matinEtVeilleDAnniversaire() {
        exemple(); Anniversaires.noter(central, "b", "Tonton", 27, 12, null); afficher(Role.CENTRAL, quand = samedi.atTime(7, 30)); photo("central-matin")
        absent("Tonton"); absent("Ce matin"); la("Prénom 3")
    }

    @Test fun soirSansArrivees() {
        exemple(); listOf("2", "3").forEach { Arrivees.neutraliser(central, it, Arrivees.CONGES, samedi, samedi) }; Repas.ecrire(central, samedi, "soir", "Soupe"); afficher(Role.CENTRAL); photo("central-soir")
        la("Soupe"); absent("19:15")
    }

    @Test @Config(qualifiers = TEL) fun leTelephoneNeChangePas() {
        journee(); afficher(Role.TELEPHONE, quand = samedi.atTime(14, 0)); listOf("batterie à 15", "2 articles", "je lance le repas", "Puis Tonton").forEach(::la)
    }

    @Test @Config(qualifiers = TEL) fun joursSansArrivee() {
        exemple(); Arrivees.regler(central, "1", 6, 1110); afficher(Role.TELEPHONE, depart = "arrivees")
        fun toucher(t: String) { regle.onAllNodesWithText(t).onFirst().performScrollTo().performClick(); regle.waitForIdle() }
        toucher("Congés"); photo("neutre-ajout"); toucher("Noter"); assertNull(Arrivees.du(central.docs.value, "1", samedi).heure); la("Congés, pas d’heure d’arrivée")
        regle.onNodeWithText("Jours sans heure d’arrivée").performScrollTo(); regle.onNodeWithContentDescription("Retirer : Congés", substring = true).performScrollTo(); photo("neutre-tel")
        regle.onNodeWithContentDescription("Retirer : Congés", substring = true).performClick(); assertEquals(1110, Arrivees.du(central.docs.value, "1", samedi).heure)
        regle.waitForIdle(); regle.onNodeWithText("Jours fériés").performScrollTo().performClick(); assertEquals(false, Arrivees.feries(central.docs.value, "1"))
        regle.onAllNodesWithText("Samedi")[1].performScrollTo().performClick(); regle.waitForIdle(); la("Télétravail, pas d’heure d’arrivée")
    }
}
