package maison.app

import android.app.NotificationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Echange
import maison.jeux.chessy.EtatEchange
import maison.jeux.chessy.GenrePartie
import maison.jeux.chessy.Partie
import maison.jeux.chessy.Parties
import maison.jeux.chessy.Expedition
import maison.jeux.chessy.Heros
import maison.jeux.chessy.RoleChessy
import maison.jeux.chessy.Objet
import maison.jeux.chessy.PlaceObjet
import maison.socle.json
import maison.regles.Alertes
import maison.regles.ArbitreNaval
import maison.regles.ConfigNavale
import maison.regles.Coup
import maison.regles.Naval
import maison.regles.OrdreNaval
import maison.regles.Echecs
import maison.regles.Taches
import maison.socle.Central
import maison.socle.Lien
import maison.socle.ecrire
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AvisTest {
    private val app: Maison = ApplicationProvider.getApplicationContext()
    private val systeme = app.getSystemService(NotificationManager::class.java)
    private val dossier = Files.createTempDirectory("avis").toFile()
    private val foyer = Central(dossier, 0)
    private val lien = MutableStateFlow(Lien.CHERCHE)
    private var maintenant = a(10, 0)
    private lateinit var avis: Avis

    private fun a(h: Int, m: Int) = LocalDate.of(2026, 12, 26).atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun avis(id: Int) = shadowOf(systeme).getNotification(if (id == Avis.ID_RAPPEL) "t" else null, id)
    private fun titre(id: Int) = avis(id)?.extras?.getCharSequence("android.title")?.toString()
    private fun texte(id: Int) = avis(id)?.extras?.getCharSequence("android.text")?.toString()
    private fun suite() = shadowOf(Looper.getMainLooper()).idle()
    private fun ecrire(id: String, auteur: String, texte: String) { foyer.ecrire("message", id, "texte" to texte, "auteur" to auteur, "quand" to maintenant); suite() }

    @Before fun preparer() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        app.choisirProfil("1")
        foyer.ecrire("profil", "1", "nom" to "Prénom 1"); foyer.ecrire("profil", "2", "nom" to "Prénom 2")
        foyer.ecrire("message", "vieux", "texte" to "Ancien", "auteur" to "2", "quand" to 1)
        avis = Avis(app) { maintenant }
        avis.suivre(foyer, lien); suite()
        lien.value = Lien.CONNECTE; suite()
    }

    @After fun ranger() { avis.arreter(); foyer.fermer(); dossier.deleteRecursively() }

    @Test fun `un message arrive tout de suite, l historique et les miens non`() {
        assertNull(avis(Avis.ID_MESSAGES))
        ecrire("a", "1", "De moi"); assertNull(avis(Avis.ID_MESSAGES))
        ecrire("b", "2", "J’arrive")
        assertEquals("Prénom 2 : J’arrive", texte(Avis.ID_MESSAGES))
        assertEquals(Avis.MESSAGES, avis(Avis.ID_MESSAGES).channelId)
        ecrire("c", "2", "Presque"); assertEquals("2 messages non lus", titre(Avis.ID_MESSAGES))
        avis.affichee(true); avis.voir("messages/2"); assertNotNull(avis(Avis.ID_MESSAGES))
        avis.voir("messages/famille"); assertNull(avis(Avis.ID_MESSAGES))
        ecrire("d", "2", "Vu en direct"); assertNull(avis(Avis.ID_MESSAGES))
        avis.affichee(false); ecrire("e", "2", "Encore"); assertNotNull(avis(Avis.ID_MESSAGES))
    }

    @Test fun `un message prive est annonce et compte dans sa conversation`() {
        foyer.ecrire("message", "s", "texte" to "Surprise", "auteur" to "2", "quand" to maintenant, "entre" to listOf("1", "2")); suite()
        assertEquals("Prénom 2, en privé : Surprise", texte(Avis.ID_MESSAGES)); assertEquals(mapOf("2" to 1), avis.nonLus.value)
        assertEquals("messages/2", shadowOf(avis(Avis.ID_MESSAGES).contentIntent).savedIntent.getStringExtra(Avis.PAGE))
        foyer.ecrire("message", "s", "texte" to "Corrigé"); foyer.ecrire("message", "x", "texte" to "Entre eux", "auteur" to "2", "quand" to maintenant, "entre" to listOf("2", "3")); suite()
        assertEquals(1, avis.nonLus.value["2"]); assertEquals(1, avis.nonLus.value.size)
        avis.affichee(true); avis.voir("messages/famille"); assertNotNull(avis(Avis.ID_MESSAGES)); avis.voir("messages/2"); assertNull(avis(Avis.ID_MESSAGES)); assertTrue(avis.nonLus.value.isEmpty())
    }

    @Test fun `aux echecs une seule notification par coup recu`() {
        val id = Echecs.commencer(foyer, "2", "1", maintenant); suite(); assertNull(avis(Avis.ID_ECHECS))
        Echecs.jouer(foyer, id, Coup.lire("e2e4")!!, maintenant); suite(); assertEquals("Prénom 2 a joué e4.", texte(Avis.ID_ECHECS))
        systeme.cancel(Avis.ID_ECHECS); avis.examiner(); assertNull(avis(Avis.ID_ECHECS))
        Echecs.jouer(foyer, id, Coup.lire("e7e5")!!, maintenant); suite(); Echecs.jouer(foyer, id, Coup.lire("g1f3")!!, maintenant); suite(); assertEquals("Prénom 2 a joué Cf3.", texte(Avis.ID_ECHECS))
        Echecs.jouer(foyer, id, Coup.lire("b8c6")!!, maintenant); suite(); assertNull(avis(Avis.ID_ECHECS))
    }

    @Test fun `a la bataille navale une notification par invitation, placement et tour`() {
        val arbitre = ArbitreNaval(kotlin.random.Random(1)) { maintenant }
        fun ordre(qui: String, o: OrdreNaval) { arbitre.trancher(foyer, false, qui, maison.socle.Modif("o", Naval.ORDRE, "o", mapOf("contenu" to maison.socle.json.encodeToJsonElement(OrdreNaval.serializer(), o)))); suite() }
        suite(); ordre("2", OrdreNaval.Creer("p", ConfigNavale(flotte = listOf(2)))); assertEquals("Prénom 2 vous propose une partie.", texte(Avis.ID_NAVAL))
        ordre("1", OrdreNaval.Rejoindre("p")); assertNull(avis(Avis.ID_NAVAL)); ordre("2", OrdreNaval.Lancer("p", 1)); assertEquals("Placez votre flotte.", texte(Avis.ID_NAVAL))
        ordre("1", OrdreNaval.Placer("p", 2, listOf(listOf(0, 1)))); assertNull(avis(Avis.ID_NAVAL)); ordre("2", OrdreNaval.Placer("p", 2, listOf(listOf(0, 1))))
        fun p() = Naval.partie(foyer.docs.value, "p")!!
        if (p().actif == "2") ordre("2", OrdreNaval.Tirer("p", 2, p().coup, 143)); assertEquals("À vous de tirer.", texte(Avis.ID_NAVAL))
        // Le second tir du même tour n'est pas annoncé de nouveau.
        systeme.cancel(Avis.ID_NAVAL); ordre("1", OrdreNaval.Tirer("p", 2, p().coup, 0)); assertEquals("1", p().actif); assertNull(avis(Avis.ID_NAVAL))
    }

    @Test fun `un echange du salon est annonce une fois puis sa reponse`() {
        fun echange(id: String, e: Echange) = foyer.ecrire(Chessy.ECHANGE, id, "contenu" to json.encodeToJsonElement(Echange.serializer(), e))
        val gants = Objet(PlaceObjet.GANTS, 4)
        suite(); echange("a", Echange("2", "1", gants)); suite(); assertEquals("Prénom 2 vous offre un objet.", texte(Avis.ID_ECHANGE)); systeme.cancel(Avis.ID_ECHANGE); avis.examiner(); assertNull(avis(Avis.ID_ECHANGE))
        echange("b", Echange("1", "2", gants, gants)); suite(); assertNull(avis(Avis.ID_ECHANGE)); echange("b", Echange("1", "2", gants, gants, EtatEchange.ACCEPTE)); suite(); assertEquals("Prénom 2 a accepté votre échange.", texte(Avis.ID_ECHANGE))
    }

    @Test fun `le retour d expedition est annonce une seule fois`() {
        val fin = maintenant + 12 * Expedition.HEURE; fun poser(e: Expedition?) { foyer.ecrire(Chessy.TYPE, "1", "contenu" to json.encodeToJsonElement(Heros.serializer(), Heros(RoleChessy.TANK, 1, expedition = e))); suite() }
        suite(); poser(Expedition(fin, 1)); assertNull(avis(Avis.ID_COFFRE)); maintenant = fin; avis.examiner(); assertEquals("Il rapporte un coffre à ouvrir.", texte(Avis.ID_COFFRE))
        systeme.cancel(Avis.ID_COFFRE); avis.examiner(); assertNull(avis(Avis.ID_COFFRE)); poser(null); assertNull(avis(Avis.ID_COFFRE))
    }

    @Test fun `une invitation a jouer et une tache a valider sont annoncees une seule fois`() {
        suite(); foyer.ecrire(Parties.TYPE, "p", "contenu" to json.encodeToJsonElement(Partie.serializer(), Partie(GenrePartie.DEFENSE, "2", maintenant, 1, listOf("1")))); suite(); assertEquals("Chessy Zombies : Défense du portail.", texte(Avis.ID_INVITATION)); systeme.cancel(Avis.ID_INVITATION); avis.examiner(); assertNull(avis(Avis.ID_INVITATION))
        foyer.ecrire("profil", "3", "admin" to true); foyer.ecrire(Taches.TYPE, "c", "nom" to "Chambre", "qui" to "2", "valider" to true, "aValider" to "2026-12-25", "faitLe" to "2026-12-25"); suite(); assertNull(avis(Avis.ID_VALIDATION))
        foyer.ecrire("profil", "1", "admin" to true); suite(); assertEquals("Chambre (Prénom 2)", texte(Avis.ID_VALIDATION)); systeme.cancel(Avis.ID_VALIDATION); avis.examiner(); assertNull(avis(Avis.ID_VALIDATION))
    }

    @Test fun `un vote est demande une seule fois`() {
        suite(); foyer.ecrire("score_vote", "bombe.p.2", "jeu" to "bombe", "code" to "ABCD", "auteur" to "2", "quand" to maintenant, "votants" to listOf("1", "3")); suite()
        assertEquals("Prénom 2 a recommencé la partie ABCD. À vous de voter.", texte(Avis.ID_VOTE)); systeme.cancel(Avis.ID_VOTE); avis.examiner(); assertNull(avis(Avis.ID_VOTE))
        foyer.ecrire("score_vote", "bombe.p.3", "jeu" to "bombe", "code" to "ABCD", "auteur" to "2", "quand" to maintenant, "votants" to listOf("1", "3")); suite(); assertNotNull(avis(Avis.ID_VOTE))
        listOf("2", "3").forEach { foyer.ecrire("score_vote", "bombe.p.$it", "pour" to listOf("1")) }; suite(); assertNull(avis(Avis.ID_VOTE))
        foyer.ecrire("score_vote", "bombe.q.2", "jeu" to "bombe", "code" to "EFGH", "auteur" to "1", "quand" to maintenant, "votants" to listOf("3")); suite(); assertNull(avis(Avis.ID_VOTE))
    }

    @Test fun `la nuit le message est discret et le rappel attend le matin`() {
        foyer.ecrire(Taches.TYPE, "t", "nom" to "Poubelles", "jour" to 7, "qui" to "1")
        maintenant = a(23, 0); ecrire("b", "2", "Bonne nuit")
        assertEquals(Avis.DISCRET, avis(Avis.ID_MESSAGES).channelId)
        maintenant += 2 * 3_600_000; avis.examiner(); assertNull(avis(Avis.ID_RAPPEL))
        maintenant += 6 * 3_600_000 + 1; avis.examiner(); assertEquals("Poubelles", texte(Avis.ID_RAPPEL))
    }

    @Test fun `le rappel revient a la frequence choisie jusqu a ce que ce soit fait`() {
        avis.regler(avis.reglage.value.copy(rappel = 30))
        foyer.ecrire(Taches.TYPE, "t", "nom" to "Poubelles", "jour" to 6, "qui" to "1")
        foyer.ecrire(Taches.TYPE, "u", "nom" to "Pour un autre", "jour" to 6, "qui" to "2"); suite()
        assertNull(avis(Avis.ID_RAPPEL))
        maintenant += 30 * 60_000; avis.examiner(); assertEquals("Poubelles", texte(Avis.ID_RAPPEL))
        systeme.cancel("t", Avis.ID_RAPPEL)
        maintenant += 29 * 60_000; avis.examiner(); assertNull(avis(Avis.ID_RAPPEL))
        maintenant += 60_000; avis.examiner(); assertNotNull(avis(Avis.ID_RAPPEL))
        foyer.ecrire(Taches.TYPE, "t", "fait" to "2026-12-26"); suite(); assertNull(avis(Avis.ID_RAPPEL))
    }

    @Test fun `une tache est annoncee a son heure et se regle depuis la notification`() {
        avis.regler(avis.reglage.value.copy(rappel = 240)); maintenant = a(16, 50)
        foyer.ecrire(Taches.TYPE, "t", "nom" to "Poubelles", "rythme" to Taches.JOUR, "heure" to 17 * 60, "qui" to ""); suite()
        assertNull(avis(Avis.ID_RAPPEL))
        // Le téléphone se réveille à 17:00 pile, sans attendre le prochain quart d'heure.
        assertEquals(a(17, 0), shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.minOf { it.triggerAtMs })
        maintenant = a(17, 0); avis.examiner(); assertEquals("Poubelles", texte(Avis.ID_RAPPEL)); assertEquals(Avis.RAPPELS, avis(Avis.ID_RAPPEL).channelId)
        assertEquals(listOf("C’est fait", "Dans 1 heure"), avis(Avis.ID_RAPPEL).actions.map { "${it.title}" })
        avis.repondre(Avis.PLUS_TARD + "t"); suite(); assertNull(avis(Avis.ID_RAPPEL)); maintenant = a(17, 59); avis.examiner(); assertNull(avis(Avis.ID_RAPPEL))
        maintenant = a(18, 0); avis.examiner(); assertNotNull(avis(Avis.ID_RAPPEL))
        systeme.cancel("t", Avis.ID_RAPPEL); maintenant = a(18, 30); avis.examiner(); assertNull(avis(Avis.ID_RAPPEL))
        avis.repondre(Avis.FAIT + "t"); suite(); assertTrue(Taches.aFaire(foyer.docs.value, LocalDate.of(2026, 12, 26), 1439, "1").isEmpty())
    }

    @Test fun `une tache en retard reste rappelee et se coche le lendemain`() {
        foyer.ecrire(Taches.TYPE, "t", "nom" to "Poubelles", "jour" to 5, "depuis" to "2026-12-20", "heure" to 17 * 60, "qui" to "")
        maintenant += 3_600_000; avis.examiner(); assertEquals("Poubelles", texte(Avis.ID_RAPPEL))
        avis.repondre(Avis.FAIT + "t"); suite(); assertNull(avis(Avis.ID_RAPPEL)); assertEquals("2026-12-25", foyer.docs.value.values.single { it.id == "t" }.texte("fait"))
    }

    @Test fun `plusieurs taches ne sonnent qu une fois`() {
        listOf("t", "u").forEach { foyer.ecrire(Taches.TYPE, it, "nom" to it, "rythme" to Taches.JOUR) }
        maintenant += 3_600_000; avis.examiner()
        assertEquals(setOf(Avis.RAPPELS, Avis.DISCRET), listOf("t", "u").map { shadowOf(systeme).getNotification(it, Avis.ID_RAPPEL).channelId }.toSet())
    }

    @Test fun `un message n est jamais rappele`() {
        ecrire("b", "2", "Une fois"); systeme.cancel(Avis.ID_MESSAGES)
        repeat(5) { maintenant += 3_600_000; avis.examiner() }
        assertTrue(shadowOf(systeme).allNotifications.isEmpty())
    }

    @Test fun `une relance de l application garde la notification sans la refaire`() {
        ecrire("b", "2", "Toujours là")
        avis = Avis(app) { maintenant }; avis.suivre(foyer, lien); suite()
        assertNotNull(avis(Avis.ID_MESSAGES))
        systeme.cancel(Avis.ID_MESSAGES)
        avis = Avis(app) { maintenant }; avis.suivre(foyer, lien); suite()
        assertNull(avis(Avis.ID_MESSAGES))
    }

    @Test fun `un probleme est notifie une fois puis disparait une fois regle`() {
        fun alerte() = shadowOf(systeme).getNotification("batterie-central", Avis.ID_ALERTE)
        Alertes.batterie(foyer, 20, false, maintenant); suite()
        assertEquals("Écran central : batterie à 20 %. Branchez la tablette.", alerte().extras.getCharSequence("android.text").toString())
        assertEquals(Avis.ALERTES, alerte().channelId)
        systeme.cancel("batterie-central", Avis.ID_ALERTE)
        Alertes.batterie(foyer, 19, false, maintenant + 1); suite(); maintenant += 7_200_000; avis.examiner()
        assertNull(alerte())
        Alertes.batterie(foyer, 19, true, maintenant); suite(); assertTrue(Alertes.actives(foyer.docs.value).isEmpty())
        maintenant = a(23, 0); Alertes.batterie(foyer, 15, false, maintenant); suite(); assertEquals(Avis.DISCRET, alerte().channelId)
        Alertes.batterie(foyer, 15, true, maintenant); suite(); assertNull(alerte())
        Alertes.signaler(foyer, "fumee", "Fumée détectée", maintenant, grave = true); suite()
        assertEquals(Avis.ALERTES, shadowOf(systeme).getNotification("fumee", Avis.ID_ALERTE).channelId)
    }

    @Test fun `un retour suggere est notifie une fois et se regle depuis la notification`() {
        maison.regles.Arrivees.regler(foyer, "1", 6, 18 * 60)
        foyer.ecrire("activite", "p", "nom" to "Piano", "qui" to "1", "jour" to 6, "debut" to 18 * 60, "fin" to 19 * 60); suite()
        assertEquals("Rentrer plutôt à 19:30 ?", titre(Avis.ID_RETOUR)); assertEquals(2, avis(Avis.ID_RETOUR).actions.size)
        systeme.cancel(Avis.ID_RETOUR); maintenant += 3_600_000; avis.examiner(); assertNull(avis(Avis.ID_RETOUR))
        avis.repondre(Avis.ACCEPTER); suite(); assertEquals(19 * 60 + 30, maison.regles.Arrivees.du(foyer.docs.value, "1", LocalDate.of(2026, 12, 26)).heure)
    }

    @Test fun `tout peut etre coupe`() {
        avis.regler(avis.reglage.value.copy(messages = false, rappel = 0)); suite()
        ecrire("b", "2", "Silence"); maintenant += 7_200_000; avis.examiner()
        assertTrue(shadowOf(systeme).allNotifications.isEmpty())
    }

    @Test fun `le reveil relance le service apres un redemarrage`() {
        val filtre = app.packageManager.queryBroadcastReceivers(android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED).setPackage(app.packageName), 0)
        assertFalse(filtre.isEmpty())
        val s = org.robolectric.Robolectric.buildService(ServiceLiaison::class.java).create()
        app.getSharedPreferences("appareil", 0).edit().putString("role", "TELEPHONE").commit()
        s.startCommand(0, 1)
        assertNotNull(shadowOf(s.get()).lastForegroundNotification)
        s.destroy()
    }
}
