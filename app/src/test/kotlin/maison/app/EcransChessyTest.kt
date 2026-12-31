package maison.app

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import maison.app.jeux.chessy.ChessyApp
import maison.jeux.chessy.Avatar
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Echange
import maison.jeux.chessy.Heros
import maison.jeux.chessy.Maitrise
import maison.jeux.chessy.Objet
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.PlaceObjet
import maison.jeux.chessy.Rarete
import maison.jeux.chessy.RoleChessy
import maison.jeux.chessy.StatChessy
import maison.jeux.chessy.Talent
import maison.socle.Role
import maison.socle.ecrire
import maison.socle.json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

class EcransChessyTest : Ecrans() {
    private val jour = samedi.toEpochDay()
    /** Un combat en cours survit à l'écran : il ne doit pas passer d'un essai à l'autre. */
    @After fun oublier() { ChessyApp.combat = null }
    private fun creer(qui: String, r: RoleChessy) = Chessy.demander(poste(qui), OrdreChessy.Choisir(0, jour, r, if (qui == "1") Avatar.FILLE else Avatar.GARCON))

    /** Le héros arrive par les données partagées, un instant après la demande. */
    private fun voir(texte: String) { regle.waitUntil(5_000) { regle.onAllNodesWithText(texte).fetchSemanticsNodes().isNotEmpty() } }

    @Test fun premierHeros() {
        exemple(); afficher(Role.TELEPHONE, depart = "chessy"); regle.onNodeWithText("Choisir").assertIsNotEnabled(); regle.onNodeWithText("Fille").performClick(); photo("chessy-tel-avatar"); regle.onNodeWithText("Choisir").performClick(); regle.onNodeWithText("Oui").performClick()
        voir("Commencer"); photo("chessy-tel-role"); regle.onNodeWithText("Tank").performScrollTo().performClick(); regle.onNodeWithText("Commencer").performClick(); voir("Portail attaqué")
        assertEquals(RoleChessy.TANK, Chessy.heros(central.docs.value).getValue("1").role); assertEquals(Avatar.FILLE, Chessy.heros(central.docs.value).getValue("1").avatar); regle.onNodeWithText("Portail attaqué").assertExists(); photo("chessy-tel-accueil")
    }
    /** Horloge arrêtée : chaque appui est d'abord pris en compte, puis le temps avance. */
    private fun passer(ms: Long) { regle.waitForIdle(); regle.mainClock.advanceTimeBy(ms); regle.waitForIdle() }
    @Test fun defense() {
        exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); afficher(Role.TELEPHONE, depart = "chessy"); voir("Défendre la maison"); regle.onNodeWithText("Défendre la maison").performClick(); photo("chessy-tel-preparer")
        regle.mainClock.autoAdvance = false; regle.onNodeWithText("Au portail").performClick(); repeat(24) { passer(500) }
        photo("chessy-tel-combat"); regle.onNodeWithText("Attaque").assertExists(); regle.onNodeWithText("Riposte").assertIsNotEnabled()
        regle.onNodeWithText("Rôle").performClick(); passer(500); photo("chessy-tel-changer"); regle.onNodeWithText("Tank").performClick(); repeat(4) { passer(500) }; photo("chessy-tel-combat-tank"); regle.onNodeWithText("Provocation").assertExists(); regle.onNodeWithText("Rôle, dans 3").assertIsNotEnabled()
    }
    @Test fun ficheEtBoutique() {
        exemple(); creer("1", RoleChessy.SOIGNEUR); afficher(Role.TELEPHONE, depart = "chessy"); voir("Mon héros"); regle.onNodeWithText("Mon héros").performClick(); photo("chessy-tel-fiche"); regle.onNodeWithText("Équipement porté").assertExists()
    }
    @Test fun arene() { exemple(); creer("1", RoleChessy.TIREUR); creer("3", RoleChessy.TANK); afficher(Role.TELEPHONE, depart = "chessy"); voir("Arène"); regle.onNodeWithText("Arène").performClick(); photo("chessy-tel-arene"); regle.onNodeWithText("Prénom 3").assertExists() }
    @Test @Config(qualifiers = TAB) fun tabFoyer() { exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.SOIGNEUR); afficher(Role.CENTRAL, depart = "chessy"); photo("chessy-tab-foyer"); regle.onNodeWithText("Prénom 1, niveau 2").assertExists() }

    @Test fun herosDAvantLeChoix() {
        exemple(); Chessy.demander(poste("1"), OrdreChessy.Choisir(0, jour, RoleChessy.TANK)); afficher(Role.TELEPHONE, depart = "chessy"); voir("Garçon"); regle.onNodeWithText("Garçon").performClick(); regle.onNodeWithText("Choisir").performClick(); regle.onNodeWithText("Oui").performClick(); voir("Portail attaqué")
        assertEquals(Avatar.GARCON, Chessy.heros(central.docs.value).getValue("1").avatar)
    }

    private fun poser(qui: String, change: (Heros) -> Heros) { central.ecrire(Chessy.TYPE, qui, "contenu" to json.encodeToJsonElement(Heros.serializer(), change(Chessy.heros(central.docs.value).getValue(qui)))) }
    @Test fun talents() {
        exemple(); creer("1", RoleChessy.EPEISTE); poser("1") { h -> h.copy(maitrises = h.maitrises.mapValues { Maitrise(6) }, talents = mapOf(Talent.EPEISTE_DEGATS to 3, Talent.EPEISTE_CRITIQUE to 1)) }; afficher(Role.TELEPHONE, depart = "chessy"); voir("Talents : 6"); photo("chessy-tel-accueil-talents"); regle.onNodeWithText("Talents : 6").performClick()
        photo("chessy-tel-talents"); regle.onNodeWithText("Riposte").performScrollTo().performClick(); photo("chessy-tel-apprendre"); regle.onNodeWithText("Apprendre").performClick(); voir("5 points à placer"); assertEquals(1, Chessy.heros(central.docs.value).getValue("1").talents[Talent.EPEISTE_AVANCEE])
    }
    @Test fun salon() {
        val casque = Objet(PlaceObjet.CASQUE, 9, Rarete.RARE, mapOf(StatChessy.BLOCAGE to 8)); val gants = Objet(PlaceObjet.GANTS, 4, Rarete.PEU_COMMUN, mapOf(StatChessy.CRITIQUE to 5), suite = 2)
        exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); poser("1") { it.copy(sac = listOf(gants)) }; poser("2") { it.copy(sac = listOf(casque)) }; afficher(Role.TELEPHONE, depart = "chessy"); voir("Salon"); regle.onNodeWithText("Salon").performClick(); regle.onNodeWithText("Proposer un échange").performClick()
        regle.onNodeWithText("Envoyer la proposition").assertIsNotEnabled(); regle.onNodeWithText(gants.nom(RoleChessy.EPEISTE)).performClick(); photo("chessy-tel-proposer"); regle.onNodeWithText(casque.nom(RoleChessy.EPEISTE)).performScrollTo().performClick(); regle.onNodeWithText("Envoyer la proposition").performClick(); voir("En attente de la réponse de Prénom 2")
        val (id, e) = Chessy.echanges(central.docs.value).entries.single(); assertEquals(Echange("1", "2", gants, casque), e)
        Chessy.demander(poste("2"), OrdreChessy.Repondre(1, jour, id, true)); voir("Prendre l’objet reçu"); regle.onNodeWithText("Prendre l’objet reçu").performClick(); voir("Aucun échange en cours."); assertEquals(listOf(casque), Chessy.heros(central.docs.value).getValue("1").sac)
        Chessy.demander(poste("2"), OrdreChessy.Proposer(2, jour, "f", "1", gants, casque)); voir("Accepter"); photo("chessy-tel-salon"); regle.onNodeWithText("Accepter").performClick(); voir("Aucun échange en cours."); assertEquals(listOf(gants), Chessy.heros(central.docs.value).getValue("1").sac)
    }
    @Test fun tuileDEchange() {
        exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); poser("2") { it.copy(sac = listOf(Objet(PlaceObjet.GANTS, 4))) }; Chessy.demander(poste("2"), OrdreChessy.Proposer(1, jour, "f", "1", Objet(PlaceObjet.GANTS, 4)))
        afficher(Role.TELEPHONE); voir("Prénom 2 vous propose un cadeau")
    }
}
