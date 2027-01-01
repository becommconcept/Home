package maison.app

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import java.io.File
import java.time.ZoneId
import maison.app.modules.MessagesApp
import maison.regles.Minuteurs
import maison.regles.Notes
import maison.regles.Presences
import maison.regles.Repas
import maison.regles.Sondages
import maison.regles.Tableau
import maison.services.Commandes
import maison.services.Service
import maison.socle.Role
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.RuntimeEnvironment

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransFamilleTest : Ecrans() {
    private val docs get() = central.docs.value
    private fun ms(h: Int, m: Int) = samedi.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun image(l: Int, h: Int, couleur: Int) = Images.jpeg(Bitmap.createBitmap(l, h, Bitmap.Config.ARGB_8888).apply { eraseColor(couleur) })

    private fun famille() {
        exemple()
        central.ecrire("profil", "1", "admin" to true, "photo" to central.joindre(image(256, 256, Color.rgb(200, 120, 90))))
        central.ecrire("profil", "3", "enfant" to true, "photo" to central.joindre(image(256, 256, Color.rgb(90, 140, 190))))
        central.ecrire("profil", "4", "enfant" to true)
        Presences.creer(central, samedi, true)
        Repas.ecrire(central, samedi, "soir", "Lasagnes aux légumes"); Repas.ecrire(central, samedi.plusDays(1), "midi", "Poulet rôti")
    }

    private fun conversation() {
        famille()
        central.ecrire("message", "p", "photo" to central.joindre(image(1280, 853, Color.rgb(120, 160, 110))), "rapport" to 1500, "auteur" to "3", "quand" to ms(17, 46))
        central.ecrire("message", "v", "son" to central.joindre(byteArrayOf(1)), "duree" to 12_300, "auteur" to "1", "quand" to ms(17, 47))
        Sondages.creer(central, "2", "On mange quoi demain ?", listOf("Pizza", "Crêpes"), false, ms(21, 0), ms(17, 48))
        Sondages.voter(central, sondage(), "3", 1, ms(17, 49)); Sondages.voter(central, sondage(), "2", 0, ms(17, 49))
    }

    private fun sondage() = docs.deType("message").single(Sondages::est)
    private fun charge() { Thread.sleep(400); regle.waitForIdle() }

    @Test fun telConversation() {
        conversation(); afficher(Role.TELEPHONE, depart = "messages/famille"); regle.waitForIdle(); charge(); photo("tel-conversation")
        regle.onNodeWithText("Crêpes").performClick()
        assertEquals(listOf(listOf("2"), listOf("1", "3")), Sondages.resultats(docs, sondage()).map { it.votants.sorted() })
        val x = Contexte(central, docs, Role.TELEPHONE, "1", samedi)
        assertEquals(listOf("Prénom 3 : Photo", "Prénom 1 : Message vocal", "Prénom 2 : Sondage : On mange quoi demain ?"), listOf("p", "v", sondage().id).map { id -> MessagesApp.ligne(x, docs.deType("message").single { it.id == id }) })
    }

    @Test @Config(qualifiers = TAB) fun tabConversation() {
        conversation(); afficher(Role.CENTRAL, depart = "messages"); charge(); photo("tab-conversation")
        regle.onNodeWithText("Pizza").performClick(); photo("tab-vote")
        regle.onNodeWithText("Prénom 4").performClick()
        assertEquals(listOf("2", "4"), Sondages.resultats(docs, sondage())[0].votants.sorted())
    }

    private fun prive() {
        conversation()
        central.ecrire("profil", "1", "couleur" to "vert"); central.ecrire("profil", "3", "couleur" to "violet")
        central.ecrire("message", "s1", "texte" to "Tu peux passer prendre le cadeau ?", "auteur" to "2", "quand" to ms(17, 40), "entre" to listOf("1", "2"))
        central.ecrire("message", "s2", "texte" to "Oui, à 18:00", "auteur" to "1", "quand" to ms(17, 44), "cite" to "s1", "entre" to listOf("1", "2"))
        central.ecrire("message", "s3", "texte" to "Entre eux", "auteur" to "2", "quand" to ms(17, 45), "entre" to listOf("2", "3"))
    }

    @Test fun telConversations() {
        prive(); afficher(Role.TELEPHONE, depart = "messages"); photo("tel-conversations")
        regle.onNodeWithText("Entre eux", substring = true).assertDoesNotExist()
        regle.onNodeWithText("Prénom 2").performClick(); regle.waitForIdle()
        regle.onNodeWithText("Oui, à 18:00").performSemanticsAction(SemanticsActions.OnClick); photo("tel-actions"); regle.onNodeWithText("❤️").performClick()
        assertEquals(listOf("❤️" to listOf("1")), maison.regles.Conversation.reactions(docs)["s2"])
        regle.onNodeWithText("Oui, à 18:00").performSemanticsAction(SemanticsActions.OnClick); regle.onNodeWithText("Épingler").performScrollTo().performClick()
        regle.onNodeWithContentDescription("Écrire un message").performTextInput("Merci !"); regle.onNodeWithContentDescription("Envoyer").performClick()
        assertEquals(listOf("1", "2"), docs.deType("message").single { it.texte("texte") == "Merci !" }.liste("entre")); photo("tel-prive")
        regle.onNodeWithContentDescription("Retour").performClick(); regle.onNodeWithText("Moi : Merci !").assertExists()
    }

    @Test fun telAdminEfface() {
        prive(); central.ecrire("message", "b", "couleur" to null); maison.regles.Conversation.reagir(central, docs.deType("message").single { it.id == "a" }, "2", "👍"); maison.regles.Conversation.reagir(central, docs.deType("message").single { it.id == "a" }, "1", "👍")
        maison.regles.Conversation.epingler(central, "1", "famille", "b")
        listOf("p", "v").forEach { central.supprimer("message", it) }; central.supprimer("message", sondage().id); central.ecrire("message", "r", "texte" to "Parfait", "auteur" to "3", "quand" to ms(17, 49), "cite" to "b")
        afficher(Role.TELEPHONE, depart = "messages/famille"); photo("tel-groupe")
        regle.onNodeWithText("Je suis à la maison").performClick(); photo("tel-actions-admin")
        regle.onNodeWithText("Effacer pour tous").performScrollTo().performClick(); photo("tel-admin-confirme"); assertTrue(docs.deType("message").any { it.id == "a" })
        regle.onNodeWithText("Effacer").performClick(); assertTrue(docs.deType("message").none { it.id == "a" })
        regle.onNodeWithText("Parfait").performSemanticsAction(SemanticsActions.OnClick); regle.onNodeWithText("Citer").performScrollTo().performClick(); photo("tel-citer")
    }

    @Test @Config(qualifiers = TAB) fun tabGroupeSeul() {
        prive(); listOf("p", "v").forEach { central.supprimer("message", it) }; afficher(Role.CENTRAL, depart = "messages"); photo("tab-groupe")
        listOf("cadeau", "Oui, à 18:00", "Entre eux").forEach { regle.onNodeWithText(it, substring = true).assertDoesNotExist() }
        regle.onNodeWithText("Je suis à la maison").performClick(); regle.onNodeWithText("Plus d’emojis").performClick(); photo("tab-actions"); regle.onNodeWithText("Effacer pour tous").assertDoesNotExist()
    }

    @Test fun telSondage() {
        famille(); afficher(Role.TELEPHONE, depart = "messages/famille")
        regle.onNodeWithContentDescription("Ajouter une photo, un sondage ou effacer").performClick(); regle.onNodeWithText("Sondage").performClick()
        regle.onNodeWithContentDescription("Votre question").performTextInput("Cinéma ?")
        regle.onNodeWithContentDescription("Choix 1").performTextInput("Oui"); regle.onNodeWithContentDescription("Choix 2").performTextInput("Non")
        regle.onNodeWithContentDescription("Choix 3").assertExists(); photo("tel-sondage")
        regle.onNodeWithText("Envoyer").performScrollTo().performClick()
        assertEquals(listOf("Oui", "Non"), sondage().liste("choix"))
        regle.onNodeWithText("Terminer le sondage").performClick(); assertTrue(sondage().oui("clos"))
    }

    @Test fun telPresence() {
        famille(); afficher(Role.TELEPHONE, depart = "presence"); photo("tel-presence")
        regle.onAllNodesWithText("absents", substring = true).onFirst().performClick(); photo("tel-presence-choix")
        regle.onNodeWithText("Cette semaine seulement").performClick()
        assertTrue(Presences.du(docs, samedi.plusWeeks(1)).la && Presences.du(docs, samedi.plusWeeks(2)).la)
        regle.onNodeWithText("Échange le vendredi : changer").performScrollTo().performClick(); regle.onNodeWithText("Samedi").performClick()
        assertEquals(6, Presences.jour(docs))
        regle.onNodeWithText("Noter une absence").performScrollTo().performClick()
        regle.onNodeWithText("Noter").performScrollTo(); photo("tel-absence"); regle.onNodeWithText("Noter").performClick()
        assertFalse(Presences.present(docs, docs.deType("profil").single { it.id == "1" }, samedi))
    }

    @Test @Config(qualifiers = TAB) fun tabPremierePresence() {
        exemple(); afficher(Role.CENTRAL, depart = "presence")
        regle.onNodeWithText("Prénom 4").performClick(); regle.onNodeWithText("Continuer").performClick(); photo("tab-presence-debut")
        regle.onNodeWithText("Non").performClick(); photo("tab-presence")
        assertFalse(Presences.du(docs, samedi).la)
    }

    @Test fun telPresenceEnfant() {
        famille(); central.ecrire("profil", "1", "enfant" to true); afficher(Role.TELEPHONE, depart = "presence")
        regle.onAllNodesWithText("absents", substring = true).onFirst().performClick()
        regle.onNodeWithText("Cette semaine seulement").assertDoesNotExist()
    }

    @Test fun telMenu() {
        famille(); afficher(Role.TELEPHONE, depart = "menu"); photo("tel-menu")
        regle.onNodeWithText("Poulet rôti").performClick(); assertEquals(2, regle.onAllNodesWithText("Lasagnes aux légumes").fetchSemanticsNodes().size); photo("tel-menu-plat")
        regle.onNodeWithText("Retirer").performClick()
        assertTrue(Repas.prevus(docs, samedi.plusDays(1)).isEmpty())
    }

    @Test fun telMinuteurs() {
        famille(); central.ecrire(Minuteurs.TYPE, "m", "nom" to "Riz", "reste" to 200_000, "fin" to 1, "auteur" to "1"); afficher(Role.TELEPHONE, depart = "minuteurs")
        regle.onNodeWithText("Pâtes").performClick(); photo("tel-minuteurs")
        regle.onNodeWithText("Reprendre").performClick()
        regle.onNodeWithText("Démarrer").performScrollTo()
        assertFalse(Minuteurs.tous(docs).single().a("reste"))
    }

    private fun finis(role: Role) {
        famille(); central.ecrire(Minuteurs.TYPE, "m", "nom" to "Pâtes", "fin" to 1, "auteur" to "1"); central.ecrire(Minuteurs.TYPE, "o", "nom" to "Œufs durs", "fin" to 2, "auteur" to "1")
        regle.setContent { val d by central.docs.collectAsState(); Theme(role == Role.CENTRAL, false, heure) { MinuteursFinis(Minuteurs.tous(d), {}) { Minuteurs.arreter(central, it) } } }
    }

    @Test fun telMinuteurFini() {
        finis(Role.TELEPHONE); photo("tel-minuteur-fini")
        regle.onAllNodesWithText("Arrêter").onFirst().performClick(); regle.onNodeWithText("Pâtes").assertDoesNotExist(); regle.onNodeWithText("Œufs durs").assertExists()
    }

    @Test @Config(qualifiers = TAB) fun tabMinuteurFini() { finis(Role.CENTRAL); photo("tab-minuteur-fini") }

    @Test fun telNotes() {
        famille(); central.ecrire(Notes.TYPE, "n", "titre" to "Codes du Wi-Fi des amis", "texte" to "Demander à Prénom 2", "auteur" to "2", "pour" to listOf("1"), "quand" to 2)
        central.ecrire(Notes.TYPE, "s", "titre" to "Secret", "auteur" to "2", "quand" to 3)
        afficher(Role.TELEPHONE, depart = "notes"); regle.onNodeWithText("Secret").assertDoesNotExist(); photo("tel-notes")
        regle.onNodeWithText("Nouvelle note").performClick()
        regle.onNodeWithContentDescription("Titre").performTextInput("Idées cadeaux"); regle.onNodeWithContentDescription("Écrire la note").performTextInput("Un livre\nUn jeu")
        regle.onNodeWithText("Prénom 3").performScrollTo().performClick(); photo("tel-note")
        regle.onNodeWithText("Terminé").performScrollTo().performClick()
        val n = docs.deType(Notes.TYPE).single { it.texte("titre") == "Idées cadeaux" }
        assertEquals("Un livre\nUn jeu", n.texte("texte")); assertEquals(listOf("3"), n.liste("pour"))
        regle.onNodeWithText("Nouvelle note").performClick(); regle.onNodeWithText("Terminé").performScrollTo().performClick()
        assertEquals(3, docs.deType(Notes.TYPE).size)
    }

    private fun dessiner() {
        fun p(vararg v: Int) = v.toList().chunked(2).map { Tableau.Point(it[0].toFloat(), it[1].toFloat()) }
        Tableau.tracer(central, p(250, 600, 500, 380, 750, 600), 2, 24, "2", 1); Tableau.tracer(central, p(300, 600, 300, 900, 700, 900, 700, 600, 300, 600), 0, 11, "3", 2)
        Tableau.tracer(central, (0..60).map { Tableau.Point(500 + 90 * kotlin.math.cos(it / 9.5f), 200 + 90 * kotlin.math.sin(it / 9.5f)) }, 4, 11, "3", 3)
    }

    @Test fun telTableau() {
        famille(); dessiner(); afficher(Role.TELEPHONE, depart = "tableau")
        val t = regle.onNodeWithContentDescription("Tableau blanc"); regle.onNodeWithContentDescription("Bleu").performClick()
        t.performTouchInput { swipe(Offset(width * .1f, height * .9f), Offset(width * .9f, height * .9f)) }; photo("tel-tableau")
        assertEquals(4, Tableau.traits(docs).size); assertEquals(1L, Tableau.traits(docs).last().nombre("couleur"))
        regle.onNodeWithContentDescription("Gomme").performClick()
        t.performTouchInput { swipe(Offset(width * .5f, height * .8f), Offset(width * .5f, height * .95f)) }; assertEquals(3, Tableau.traits(docs).size)
        regle.onNodeWithContentDescription("Tout effacer").performClick(); regle.onAllNodesWithText("Tout effacer").onFirst().performClick()
        assertTrue(Tableau.traits(docs).isEmpty())
    }

    @Test @Config(qualifiers = TAB) fun tabTableau() { famille(); dessiner(); afficher(Role.CENTRAL, depart = "tableau"); photo("tab-tableau") }
    @Test @Config(qualifiers = TAB) fun tabFamille() { conversation(); afficher(Role.CENTRAL); photo("tab-famille") }
    @Test fun telFamille() { conversation(); afficher(Role.TELEPHONE, depart = "FAMILLE"); photo("tel-famille") }

    @Test fun telPersonnes() {
        famille()
        regle.setContent { Theme(false, false, heure) { val d = docs; androidx.compose.foundation.layout.Column { Personnes(Contexte(central, d, Role.TELEPHONE, "1", samedi)) { _, _ -> } } } }
        charge(); regle.onNodeWithText("Prénom 2").performClick(); regle.onNodeWithContentDescription("Violet").performClick(); photo("tel-personnes")
        assertEquals("violet", docs.deType("profil").single { it.id == "2" }.texte("couleur"))
        regle.onAllNodesWithText("Administrateur").fetchSemanticsNodes().let { assertEquals(2, it.size) }
    }

    @Test fun photoReduite() {
        val c = RuntimeEnvironment.getApplication()
        val f = File(c.cacheDir, "g.jpg").apply { writeBytes(image(3000, 2000, Color.RED)) }
        val b = Images.reduire(c, Uri.fromFile(f), 1280, false); assertEquals(1280 to 853, b.width to b.height)
        val v = Images.reduire(c, Uri.fromFile(f), 256, true); assertEquals(256 to 256, v.width to v.height)
        assertTrue(Images.jpeg(b).size < 400_000)
    }

    private fun appareils() {
        exemple()
        central.ecrire(Service.TYPE, "ohme", "etat" to "attente", "watts" to 0, "batterie" to 54, "objectif" to 80, "heure" to 420, "creneaux" to listOf("${ms(23, 0)}-${ms(23, 59)}"), "lu" to ms(17, 40))
        central.ecrire(Service.TYPE, "bmw", "batterie" to 54, "autonomie" to 236, "branchee" to true, "charge" to false, "verrouillee" to true, "kilometres" to 12840, "quand" to ms(17, 12), "lu" to ms(17, 30))
    }

    @Test fun telRecharge() {
        appareils(); afficher(Role.TELEPHONE, depart = "recharge"); photo("tel-recharge")
        regle.onNodeWithText("Charger maintenant").performClick()
        Commandes.enCours(docs, "ohme").single().let { assertEquals("max", it.texte("action")); assertEquals(1L, it.nombre("valeur")) }
        regle.onNodeWithText("Demande en cours…").assertExists()
    }

    @Test fun telVoiture() { appareils(); afficher(Role.TELEPHONE, depart = "voiture"); photo("tel-voiture") }
    /** Sur l'écran central, la recharge est à droite de la voiture ; sur un téléphone, au-dessous. */
    @Test @Config(qualifiers = TAB) fun tabRechargeADroite() {
        appareils(); afficher(Role.CENTRAL, depart = "recharge", seul = false); photo("tab-voiture-recharge")
        val (voiture, recharge) = listOf("Batterie à 54 %", "Branchée, en attente").map { regle.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        assertTrue(recharge.left > voiture.right)
        regle.onNodeWithText("Charger maintenant").performScrollTo().performClick(); assertEquals("max", Commandes.enCours(docs, "ohme").single().texte("action"))
    }
    @Test fun telVoitureRecharge() {
        appareils(); afficher(Role.TELEPHONE, depart = "voiture", seul = false); photo("tel-voiture-recharge")
        val (voiture, recharge) = listOf("Batterie à 54 %", "Branchée, en attente").map { regle.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        assertTrue(recharge.top > voiture.bottom)
    }
    @Test @Config(qualifiers = TAB) fun tabAppareils() { appareils(); afficher(Role.CENTRAL, depart = "recharge"); regle.onNodeWithText("Branchée, en attente").assertExists(); photo("tab-appareils") }

    @Test @Config(qualifiers = TAB) fun tabConnexions() {
        var recu = ""
        regle.setContent {
            Theme(true, false, heure) {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.background(c.fond).padding(d(48, 20)), androidx.compose.foundation.layout.Arrangement.spacedBy(d(44, 26))) {
                    ConnexionOhme(EtatConnexion(), { e, m -> recu = "$e/$m" }) {}
                    ConnexionBmw(EtatConnexion(erreur = "BMW refuse cet identifiant (400, invalid_client)."), {}, {})
                    ConnexionBmw(EtatConnexion(relie = true, probleme = "Demande refusée (403, CU-104)"), {}, {})
                    ConnexionBmw(EtatConnexion(autorisation = maison.services.Bmw(rien, { maison.services.Reponse(200, """{"user_code":"ABCD-1234","device_code":"D","verification_uri":"https://exemple"}""") }).demander("c")), {}, {})
                }
            }
        }
        regle.onNodeWithContentDescription("Adresse e-mail").performTextInput("a@b.c"); regle.onNodeWithContentDescription("Mot de passe").performTextInput("secret")
        photo("tab-connexions"); regle.onAllNodesWithText("Relier").onFirst().performClick(); assertEquals("a@b.c/secret", recu)
    }

    private val rien = object : maison.services.Coffre { override fun lire(nom: String): String? = null; override fun garder(nom: String, valeur: String?) = Unit }
}
