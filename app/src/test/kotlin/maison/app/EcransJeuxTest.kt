package maison.app

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import java.time.ZoneId
import maison.jeux.bombe.Bombe
import maison.jeux.commun.Votes
import maison.regles.Coup
import maison.regles.Echecs
import maison.regles.Naval
import maison.regles.Partie
import maison.socle.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransJeuxTest : Ecrans() {
    private fun partie() = Echecs.parties(central.docs.value).first()
    private fun jouer(id: String, coups: String) = coups.split(' ').forEach { assertTrue(it, Echecs.jouer(central, id, Coup.lire(it)!!, 5)) }
    private fun toucher(case: String) { regle.onNodeWithContentDescription(case).performClick(); regle.waitForIdle() }

    @Test fun telEchecs() {
        exemple(); afficher(Role.TELEPHONE, depart = "echecs")
        regle.onNodeWithText("Prénom 2").performClick(); regle.onNodeWithText("Noirs").performClick(); photo("tel-echecs-choix")
        regle.onNodeWithText("Commencer").performClick(); regle.waitForIdle()
        assertEquals("2", partie().blancs); toucher("e7 pion noir"); toucher("e5"); assertTrue(partie().coups.isEmpty())
        jouer(partie().doc.id, "e2e4 d7d5 e4d5 d8d5 b1c3"); regle.waitForIdle()
        toucher("d5 dame noir"); photo("tel-echecs"); toucher("e5"); assertEquals("d5e5", partie().dernier!!.texte)
        regle.onNodeWithText("Proposer la nulle").performScrollTo().performClick(); regle.waitForIdle(); assertEquals("noirs", partie().doc.texte("nulle"))
    }

    @Test @Config(qualifiers = TAB) fun tabEchecs() {
        exemple(); afficher(Role.CENTRAL, depart = "echecs"); photo("tab-echecs-choix")
        regle.onNodeWithText("Commencer").performScrollTo().performClick(); regle.waitForIdle()
        toucher("e2 pion blanc"); toucher("e4"); toucher("e7 pion noir"); toucher("e5"); assertEquals(2, partie().coups.size)
        jouer(partie().doc.id, "d1h5 b8c6 f1c4 g8f6"); regle.waitForIdle(); photo("tab-echecs")
        toucher("h5 dame blanc"); toucher("f7 pion noir"); assertEquals(Partie.Fin.MAT, partie().fin); photo("tab-echecs-mat")
        regle.onNodeWithText("Revanche").performScrollTo().performClick(); regle.waitForIdle(); assertEquals(2, Echecs.parties(central.docs.value).size)
    }

    /** Une partie de chaque sorte en cours et une semaine de résultats. */
    private fun soiree(): String {
        exemple()
        fun finir(a: String, b: String, blancs: Boolean?) { val id = Echecs.commencer(central, a, b, 1); if (blancs == null) Echecs.repondreNulle(central, id, true) else Echecs.abandonner(central, id, !blancs); Echecs.effacer(central, id) }
        heureScores = heure.minusWeeks(1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); finir("4", "1", true)
        heureScores = heure.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        finir("1", "2", true); finir("1", "3", true); finir("2", "1", true); finir("3", "2", null); finir("3", "4", null)
        val b = Bombe.creer(poste("2")); Bombe.rejoindre(poste("1"), Bombe.partie(central.docs.value, b)!!); Bombe.lancer(poste("2"), Bombe.partie(central.docs.value, b)!!)
        jouer(Echecs.commencer(central, "2", "1", 5), "e2e4"); Naval.creer(poste("3")); return b
    }

    @Test fun telPageJeux() {
        val b = soiree(); afficher(Role.TELEPHONE, depart = PAGE_JEUX, seul = false); photo("jeux-tel-page")
        listOf("Bataille", "Territoires", "Bombe", "Échecs").forEach { regle.onNodeWithText(it).assertExists() }
        // Partie créée par un autre joueur : elle se supprime quand même, après confirmation, et cela compte comme une défaite.
        regle.onNodeWithContentDescription("Supprimer la partie de Bombe").performScrollTo().performClick(); photo("jeux-tel-supprimer"); regle.onNodeWithText("ce sera une défaite pour vous", substring = true).assertExists(); regle.onNodeWithText("Supprimer").performClick(); regle.waitForIdle(); assertNull(Bombe.partie(central.docs.value, b))
        assertEquals("2", central.docs.value.values.single { it.type == "score" && b in it.id }.texte("vainqueur")); regle.onNodeWithText("6 pts").performScrollTo().assertExists(); photo("jeux-tel-scores"); regle.onNodeWithContentDescription("Semaine précédente").performClick(); regle.waitForIdle(); regle.onNodeWithText("3 pts").assertExists(); regle.onNodeWithText("0 pt").assertExists()
        // Une partie d'échecs s'ouvre directement, et le retour ramène à la page des jeux.
        regle.onNodeWithText("À vous de jouer").performScrollTo().performClick(); regle.waitForIdle(); toucher("e7 pion noir"); toucher("e5"); assertEquals(2, partie().coups.size)
        repeat(2) { regle.onNodeWithContentDescription("Retour").performClick(); regle.waitForIdle() }; regle.onNodeWithText("Tableau des scores").assertExists()
        // Une seule partie d'échecs avec la même personne.
        regle.onNodeWithText("Échecs").performClick(); regle.waitForIdle(); regle.onNodeWithText("Prénom 2").performScrollTo().performClick(); regle.waitForIdle(); photo("jeux-tel-echecs-deja"); regle.onNodeWithText("Commencer").assertDoesNotExist()
        regle.onNodeWithText("Reprendre la partie").performScrollTo().performClick(); regle.waitForIdle(); regle.onNodeWithText("Supprimer la partie").performScrollTo().performClick(); regle.onNodeWithText("Supprimer").performClick(); regle.waitForIdle(); assertTrue(Echecs.parties(central.docs.value).isEmpty())
    }
    @Test @Config(qualifiers = TAB) fun tabPageJeux() { soiree(); afficher(Role.CENTRAL, depart = PAGE_JEUX, seul = false); photo("jeux-tab-page") }
    @Test fun telPageJeuxVide() { exemple(); afficher(Role.TELEPHONE, nuit = true, depart = PAGE_JEUX, seul = false); regle.onNodeWithText("Aucune partie finie cette semaine", substring = true).assertExists(); photo("jeux-tel-vide") }

    @Test fun telSalonEnDouble() {
        exemple(); fun p(id: String) = Bombe.partie(central.docs.value, id)!!
        val a = Bombe.creer(poste("1")); Bombe.rejoindre(poste("2"), p(a)); Bombe.lancer(poste("1"), p(a)); val b = Bombe.creer(poste("1")); Bombe.rejoindre(poste("2"), p(b))
        afficher(Role.TELEPHONE, depart = "bombe/$b"); regle.onNodeWithText("Lancer la partie").assertDoesNotExist(); photo("jeux-tel-double"); regle.onNodeWithText("Ouvrir la partie ${p(a).code}").performClick(); regle.waitForIdle(); regle.onNodeWithText("Choisissez une action").assertExists()
    }

    /** Le créateur recommence une partie en cours : la question se pose par-dessus la partie, puis sur la page des jeux. */
    @Test fun telVoteDefaite() {
        exemple(); val id = Bombe.creer(poste("2")); fun p() = Bombe.partie(central.docs.value, id)!!
        listOf("1", "3").forEach { Bombe.rejoindre(poste(it), p()) }; Bombe.lancer(poste("2"), p()); Bombe.recommencer(poste("2"), p())
        afficher(Role.TELEPHONE, depart = "bombe/$id", quand = java.time.LocalDateTime.now()); regle.onNodeWithText("Prénom 2 a recommencé la partie ${p().code}").assertExists(); photo("jeux-tel-vote")
        regle.onNodeWithText("Oui, une défaite").performClick(); regle.waitForIdle(); regle.onNodeWithText("Oui, une défaite").assertDoesNotExist()
        assertEquals(listOf("1"), central.docs.value.values.single { it.type == "score_vote" }.liste("pour"))
        repeat(2) { regle.onNodeWithContentDescription("Retour").performClick(); regle.waitForIdle() }; regle.onNodeWithText("Vote en cours, 1 sur 2", substring = true).assertExists()
        Votes.repondre(poste("3"), Votes.ouverts(central.docs.value, System.currentTimeMillis()).single(), true); regle.waitForIdle(); regle.onNodeWithText("Vote en cours", substring = true).assertDoesNotExist(); regle.onNodeWithText("1 défaite").assertExists()
    }
    @Test fun telVotePageJeux() {
        exemple(); val id = Bombe.creer(poste("2")); fun p() = Bombe.partie(central.docs.value, id)!!
        Bombe.rejoindre(poste("1"), p()); Bombe.lancer(poste("2"), p()); Bombe.recommencer(poste("2"), p())
        afficher(Role.TELEPHONE, depart = PAGE_JEUX, quand = java.time.LocalDateTime.now(), seul = false); photo("jeux-tel-vote-page"); regle.onNodeWithText("Non").performScrollTo().performClick(); regle.waitForIdle()
        regle.onNodeWithText("Oui, une défaite").assertDoesNotExist(); assertTrue(central.docs.value.values.none { it.type == "score" })
    }
}
