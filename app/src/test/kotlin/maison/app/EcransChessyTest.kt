package maison.app

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import maison.app.jeux.chessy.ChessyApp
import maison.jeux.chessy.Avatar
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Attente
import maison.jeux.chessy.Echange
import maison.jeux.chessy.EtapePartie
import maison.jeux.chessy.GenrePartie
import maison.jeux.chessy.OrdrePartie
import maison.jeux.chessy.Parties
import maison.jeux.chessy.Pas
import maison.jeux.chessy.Expedition
import maison.jeux.chessy.Heros
import maison.jeux.chessy.Maitrise
import maison.jeux.chessy.Objet
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.PlaceObjet
import maison.jeux.chessy.Rarete
import maison.jeux.chessy.RoleChessy
import maison.jeux.chessy.StatChessy
import maison.jeux.chessy.Talent
import maison.regles.Taches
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
    @After fun oublier() { ChessyApp.combat = null; ChessyApp.commun = null; ChessyApp.bilan = null }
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
        exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); afficher(Role.TELEPHONE, depart = "chessy"); voir("Défendre"); regle.onNodeWithText("Défendre").performClick(); photo("chessy-tel-preparer")
        regle.mainClock.autoAdvance = false; regle.onNodeWithText("Au portail").performClick(); repeat(24) { passer(500) }
        photo("chessy-tel-combat"); regle.onNodeWithText("Attaque").assertExists(); regle.onNodeWithText("Riposte").assertIsNotEnabled()
        regle.onNodeWithText("Rôle").performClick(); passer(500); photo("chessy-tel-changer"); regle.onNodeWithText("Tank").performClick(); repeat(4) { passer(500) }; photo("chessy-tel-combat-tank"); regle.onNodeWithText("Provocation").assertExists(); regle.onNodeWithText("Rôle, dans 3").assertIsNotEnabled()
    }
    @Test fun ficheEtBoutique() {
        exemple(); creer("1", RoleChessy.SOIGNEUR); afficher(Role.TELEPHONE, depart = "chessy"); voir("Mon héros"); regle.onNodeWithText("Mon héros").performClick(); photo("chessy-tel-fiche"); regle.onNodeWithText("Ouvrir l’inventaire").performScrollTo().performClick(); voir("Équipement porté")
    }
    @Test fun arene() { exemple(); creer("1", RoleChessy.TIREUR); creer("3", RoleChessy.TANK); afficher(Role.TELEPHONE, depart = "chessy"); voir("Arène"); regle.onNodeWithText("Arène").performClick(); photo("chessy-tel-arene"); assertEquals(2, regle.onAllNodesWithText("Prénom 3").fetchSemanticsNodes().size) }
    @Test @Config(qualifiers = TAB) fun tabFoyer() { exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.SOIGNEUR); afficher(Role.CENTRAL, depart = "chessy"); photo("chessy-tab-foyer"); regle.onNodeWithText("Prénom 1, niveau 2").assertExists() }

    @Test fun herosDAvantLeChoix() {
        exemple(); Chessy.demander(poste("1"), OrdreChessy.Choisir(0, jour, RoleChessy.TANK)); afficher(Role.TELEPHONE, depart = "chessy"); voir("Garçon"); regle.onNodeWithText("Garçon").performClick(); regle.onNodeWithText("Choisir").performClick(); regle.onNodeWithText("Oui").performClick(); voir("Portail attaqué")
        assertEquals(Avatar.GARCON, Chessy.heros(central.docs.value).getValue("1").avatar)
    }

    private fun poser(qui: String, change: (Heros) -> Heros) { central.ecrire(Chessy.TYPE, qui, "contenu" to json.encodeToJsonElement(Heros.serializer(), change(Chessy.heros(central.docs.value).getValue(qui)))) }
    @Test fun talents() {
        exemple(); creer("1", RoleChessy.EPEISTE); poser("1") { h -> h.copy(maitrises = h.maitrises.mapValues { Maitrise(6) }, talents = mapOf(Talent.EPEISTE_DEGATS to 3, Talent.EPEISTE_CRITIQUE to 1)) }; afficher(Role.TELEPHONE, depart = "chessy"); voir("Talents"); photo("chessy-tel-accueil-talents"); regle.onNodeWithText("Talents").performClick()
        photo("chessy-tel-talents"); regle.onNodeWithText("Riposte").performScrollTo().performClick(); photo("chessy-tel-apprendre"); regle.onNodeWithText("Apprendre").performClick(); voir("5 points à placer"); assertEquals(1, Chessy.heros(central.docs.value).getValue("1").talents[Talent.EPEISTE_AVANCEE])
    }
    @Test fun salon() {
        val casque = Objet(PlaceObjet.CASQUE, 9, Rarete.RARE, mapOf(StatChessy.BLOCAGE to 8)); val gants = Objet(PlaceObjet.GANTS, 4, Rarete.PEU_COMMUN, mapOf(StatChessy.CRITIQUE to 5), suite = 2)
        exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); poser("1") { it.copy(sac = listOf(gants)) }; poser("2") { it.copy(sac = listOf(casque)) }; afficher(Role.TELEPHONE, depart = "chessy"); voir("Échange"); regle.onNodeWithText("Échange").performClick(); regle.onNodeWithText("Proposer un échange").performClick()
        regle.onNodeWithText("Envoyer la proposition").assertIsNotEnabled(); regle.onNodeWithText(gants.nom(RoleChessy.EPEISTE)).performClick(); photo("chessy-tel-proposer"); regle.onNodeWithText(casque.nom(RoleChessy.EPEISTE)).performScrollTo().performClick(); regle.onNodeWithText("Envoyer la proposition").performClick(); voir("En attente de la réponse de Prénom 2")
        val (id, e) = Chessy.echanges(central.docs.value).entries.single(); assertEquals(Echange("1", "2", gants, casque), e)
        Chessy.demander(poste("2"), OrdreChessy.Repondre(1, jour, id, true)); voir("Prendre l’objet reçu"); regle.onNodeWithText("Prendre l’objet reçu").performClick(); voir("Aucun échange en cours."); assertEquals(listOf(casque), Chessy.heros(central.docs.value).getValue("1").sac)
        Chessy.demander(poste("2"), OrdreChessy.Proposer(2, jour, "f", "1", gants, casque)); voir("Accepter"); photo("chessy-tel-salon"); regle.onNodeWithText("Accepter").performClick(); voir("Aucun échange en cours."); assertEquals(listOf(gants), Chessy.heros(central.docs.value).getValue("1").sac)
    }
    @Test fun tuileDEchange() {
        exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); poser("2") { it.copy(sac = listOf(Objet(PlaceObjet.GANTS, 4))) }; Chessy.demander(poste("2"), OrdreChessy.Proposer(1, jour, "f", "1", Objet(PlaceObjet.GANTS, 4)))
        afficher(Role.TELEPHONE); voir("Prénom 2 vous propose un cadeau")
    }

    private val ici = heure.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    @Test fun expedition() {
        heureChessy = ici; exemple(); creer("1", RoleChessy.TIREUR); afficher(Role.TELEPHONE, depart = "chessy"); voir("Expédition"); regle.onNodeWithText("Expédition").performClick(); photo("chessy-tel-partir"); regle.onNodeWithText("3 h").performClick(); regle.onNodeWithText("12 h").performClick(); regle.onNodeWithText("Partir").performClick()
        voir("En expédition"); regle.onNodeWithText("Retour à 05:50, avec un coffre.").assertExists(); regle.onNodeWithText("Défendre").assertDoesNotExist(); photo("chessy-tel-dehors")
        // Douze heures plus tard.
        heureChessy = ici + 12 * Expedition.HEURE; poser("1") { it.copy(expedition = Expedition(ici, jour)) }; voir("Ouvrir le coffre"); photo("chessy-tel-retour"); regle.onNodeWithText("Ouvrir le coffre").performClick(); voir("Dans le coffre"); photo("chessy-tel-coffre"); regle.onNodeWithText("Merci").performClick(); voir("Défendre")
        assertEquals(1, Chessy.heros(central.docs.value).getValue("1").sac.size)
    }
    @Test fun inventaireEtGalette() {
        exemple(); creer("1", RoleChessy.SOIGNEUR); poser("1") { it.copy(galettes = 2, sac = listOf(Objet(PlaceObjet.GANTS, 4, Rarete.RARE))) }; afficher(Role.TELEPHONE, depart = "chessy"); voir("Inventaire"); regle.onNodeWithText("Inventaire").performClick(); voir("Manger"); photo("chessy-tel-inventaire"); regle.onNodeWithText("Manger").performClick(); regle.waitForIdle()
        assertEquals(1, Chessy.heros(central.docs.value).getValue("1").galettes); regle.onNodeWithText("Manger").assertIsNotEnabled()
    }
    @Test fun picazombie() {
        exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); afficher(Role.TELEPHONE, depart = "chessy"); voir("Mme Picazombie"); regle.onNodeWithText("Mme Picazombie").performClick(); photo("chessy-tel-boss-prepare")
        regle.mainClock.autoAdvance = false; regle.onNodeWithText("L’affronter").performClick(); repeat(30) { passer(500) }; photo("chessy-tel-boss"); regle.onNodeWithContentDescription("Quitter le combat").performClick(); passer(500); regle.onNodeWithText("Quitter").performClick(); passer(500)
        voir("Combat abandonné"); assertEquals(jour, Chessy.heros(central.docs.value).getValue("1").boss)
    }
    @Test fun remiseAZero() {
        exemple(); central.ecrire("profil", "1", "admin" to true); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); afficher(Role.TELEPHONE, depart = "chessy"); voir("Foyer"); regle.onNodeWithText("Foyer").performClick(); photo("chessy-tel-foyer")
        regle.onNodeWithText("Réinitialiser le jeu").performClick(); photo("chessy-tel-reinit"); regle.onNodeWithText("Tout effacer").performClick(); voir("Garçon"); assertEquals(0, Chessy.heros(central.docs.value).size)
    }
    @Test fun remiseAZeroReservee() { exemple(); central.ecrire("profil", "2", "admin" to true); creer("1", RoleChessy.EPEISTE); afficher(Role.TELEPHONE, depart = "chessy"); voir("Foyer"); regle.onNodeWithText("Foyer").performClick(); voir("Le foyer"); regle.onNodeWithText("Réinitialiser le jeu").assertDoesNotExist() }
    @Test fun laCroixFaitSortir() { exemple(); creer("1", RoleChessy.EPEISTE); afficher(Role.TELEPHONE, depart = "chessy"); voir("Défendre"); regle.onNodeWithContentDescription("Quitter le jeu").performClick(); regle.waitForIdle(); regle.onNodeWithText("Portail attaqué").assertDoesNotExist() }

    private fun partie() = Parties.parties(central.docs.value).entries.single()
    private fun attente() = partie().let { (id, p) -> Parties.rejouer(p, Parties.pas(central.docs.value, id), null) }
    /** Joue pour l'autre téléphone dès que c'est à lui. */
    private fun jouerAutre(qui: String) { val t = attente(); val a = t.attente(); if (a is Attente.Tour && a.qui == qui) Parties.demander(poste(qui), OrdrePartie.Jouer(partie().key, Parties.pas(central.docs.value, partie().key).size, Pas(t.a.combat.conseil(a.c)).texte())) }
    @Test fun inviterEtJouerADeux() {
        heureChessy = ici; exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); Taches.garder(central, null, "Table", Taches.JOUR, 1, null, 0, "1", samedi).let { Taches.regler(central, it, listOf("PV", "ESQUIVE"), 1, true, false); Taches.faire(central, central.docs.value.values.first { d -> d.id == it }, samedi, 0, true, ici) }
        afficher(Role.TELEPHONE, depart = "chessy"); voir("Arène"); photo("chessy-tel-effets"); regle.onNodeWithText("Arène").performClick(); regle.onAllNodesWithText("Prénom 2")[0].performClick(); photo("chessy-tel-inviter"); regle.onNodeWithText("Inviter").performClick()
        voir("En attente des réponses"); photo("chessy-tel-attente"); Parties.demander(poste("2"), OrdrePartie.Repondre(partie().key, true)); voir("Lancer le combat à 2"); regle.mainClock.autoAdvance = false; regle.onNodeWithText("Lancer le combat à 2").performClick()
        repeat(400) { if (it < 200 && partie().value.etape == EtapePartie.EN_COURS && regle.onAllNodesWithText("À vous de jouer").fetchSemanticsNodes().isEmpty()) { jouerAutre("2"); passer(300) } }
        assertEquals(EtapePartie.EN_COURS, partie().value.etape); photo("chessy-tel-commun"); val avant = Parties.pas(central.docs.value, partie().key).size; regle.onNodeWithText("Attaque").performClick(); repeat(6) { passer(300) }; assertEquals(true, Parties.pas(central.docs.value, partie().key).size > avant)
        regle.onNodeWithText("Auto").performClick(); var tours = 0; while (Parties.parties(central.docs.value).isNotEmpty() && tours++ < 600) { if (partie().value.etape == EtapePartie.EN_COURS) jouerAutre("2"); else if ("1" in partie().value.encaisse) break; passer(400) }
        repeat(4) { passer(400) }; photo("chessy-tel-commun-fin"); regle.onNodeWithText("Rentrer à la maison").assertExists(); regle.onNodeWithText("Combat arrêté").assertDoesNotExist(); assertEquals(1, Chessy.heros(central.docs.value).getValue("1").duels)
    }
    @Test fun invitationRecue() {
        heureChessy = ici; exemple(); creer("1", RoleChessy.EPEISTE); creer("2", RoleChessy.TANK); Parties.demander(poste("2"), OrdrePartie.Creer("p", GenrePartie.DEFENSE, listOf("1"), true, false, StatChessy.PV)); afficher(Role.TELEPHONE, depart = "chessy"); voir("Prénom 2 vous invite"); photo("chessy-tel-invitation")
        regle.onNodeWithText("Rejoindre").performClick(); voir("Ne plus participer"); regle.mainClock.autoAdvance = false; Parties.demander(poste("2"), OrdrePartie.Lancer("p")); repeat(20) { jouerAutre("2"); passer(400) }; photo("chessy-tel-defense-commune"); regle.onNodeWithText("Vous").assertExists()
        regle.onNodeWithContentDescription("Quitter le combat").performClick(); passer(500); regle.onNodeWithText("Quitter").performClick(); passer(500); assertEquals(listOf("1"), partie().value.partis); voir("Portail attaqué")
    }
}
