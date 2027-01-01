package maison.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import maison.app.modules.ChoixLieu
import maison.app.modules.enMs
import maison.regles.Activites
import maison.regles.Agendas
import maison.regles.Arrivees
import maison.regles.Conges
import maison.regles.Films
import maison.regles.Lieu
import maison.regles.Presences
import maison.regles.Reglages
import maison.regles.Repas
import maison.services.Service
import maison.socle.Cle
import maison.socle.Role
import maison.socle.deType
import maison.socle.ecrire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransLoisirsTest : Ecrans() {
    private val docs get() = central.docs.value
    private val zone = ZoneId.systemDefault()
    private fun ms(h: Int, m: Int = 0, date: LocalDate = samedi) = date.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private fun meteo(quand: LocalDateTime, code: Int, temperature: Int, neige: Boolean = false) {
        Reglages.situer(central, Lieu("Beaune", 47.02, 4.84))
        central.ecrire(
            Service.TYPE, "meteo", "code" to code, "temperature" to temperature, "neige" to neige, "lu" to quand.enMs(),
            "heures" to (0..23).map { "${quand.enMs() + it * 3_600_000L};${if (it in 5..8) 61 else code};${temperature + it % 6};${if (it in 5..8) 70 else 0}" },
            "jours" to (0..6).map { "${quand.toLocalDate().plusDays(it.toLong())};${listOf(code, 3, 61, 2, 0, 45, 95)[it]};${temperature - 3 + it};${temperature + 4 + it};${it * 12}" },
        )
    }

    private fun loisirs() {
        exemple()
        Agendas.partager(central, "1", listOf(Agendas.Evenement("Dentiste", ms(9), ms(10), lieu = "Centre-ville"), Agendas.Evenement("Réunion d’équipe", ms(18), ms(19, 30)), Agendas.Evenement("Vacances", ms(0, date = samedi.plusDays(2)), ms(0, date = samedi.plusDays(5)), true)), false)
        Agendas.creer(central, null, "Repas de famille", ms(12, 0, samedi.plusDays(1)), ms(15, 0, samedi.plusDays(1)), false, "Chez Mamie", emptyList())
        central.ecrire(Activites.TYPE, "p", "nom" to "Piano", "qui" to "3", "jour" to 6, "debut" to 14 * 60, "fin" to 15 * 60, "lieu" to "École de musique")
        central.ecrire(Activites.TYPE, "n", "nom" to "Natation", "qui" to "1", "jour" to 3, "debut" to 17 * 60, "fin" to 18 * 60 + 15, "lieu" to "Piscine")
        Films.proposer(central, "Titre du film 1", false, "2", 1); Films.proposer(central, "Titre de la série 1", true, "3", 2); Films.proposer(central, "Titre du film 2", false, null, 3)
        Films.envie(central, Films.aVoir(docs)[1].doc.id, "4", true)
        Repas.ecrire(central, samedi, "soir", "Lasagnes aux légumes")
    }

    @Test fun telAgenda() {
        loisirs(); afficher(Role.TELEPHONE, depart = "agenda", quand = samedi.atTime(8, 0)); regle.onNodeWithText("Mois").performClick(); photo("tel-agenda")
        regle.onNodeWithText("Ajouter").performClick()
        regle.onNodeWithContentDescription("Titre").performTextInput("Garagiste"); photo("tel-rendezvous")
        regle.onNodeWithText("Garder").performScrollTo().performClick()
        docs.deType(Agendas.COMMUN).single { it.texte("titre") == "Garagiste" }.let { assertEquals(ms(9), it.nombre("debut")); assertEquals(listOf("1"), it.liste("qui")) }
        regle.onNodeWithText("Garagiste").performScrollTo().performClick(); regle.onNodeWithText("Retirer ce rendez-vous").performScrollTo().performClick(); regle.onNodeWithText("Retirer").performClick()
        assertEquals(1, docs.deType(Agendas.COMMUN).size)
    }

    @Test @Config(qualifiers = TAB) fun tabAgenda() { loisirs(); afficher(Role.CENTRAL, depart = "agenda", quand = samedi.atTime(8, 0)); regle.onNodeWithText("Mois").performClick(); photo("tab-agenda")
        // L'écran central ne montre un agenda personnel que sur demande, et revient seul à celui de la maison.
        regle.onNodeWithText("Dentiste").assertDoesNotExist(); regle.onNodeWithText("Repas de famille").assertExists()
        regle.onNodeWithText(docs[Cle("profil", "1")]!!.texte("nom")).performClick(); regle.onNodeWithText("Dentiste").assertExists(); photo("tab-agenda-profil")
        regle.mainClock.advanceTimeBy(61_000); regle.onNodeWithText("Dentiste").assertDoesNotExist()
    }

    private fun annee() {
        loisirs(); listOf("3", "4").forEach { central.ecrire("profil", it, "enfant" to true) }
        Presences.creer(central, samedi, true)
        central.ecrire(Service.TYPE, Conges.ID, "lu" to ms(8), "periodes" to listOf("2026-12-19;2027-01-04;Vacances de Noël", "2027-02-13;2027-03-01;Vacances d’hiver", "2027-04-10;2027-04-26;Vacances de printemps", "2027-05-07;2027-05-08;Pont de l’Ascension", "2027-07-03;2027-09-02;Vacances d’été", "2027-10-23;2027-11-08;Vacances de la Toussaint"))
        listOf("2027-01-19" to "Orthodontiste", "2027-03-20" to "Spectacle", "2027-06-12" to "Kermesse", "2027-09-16" to "Réunion de classe").forEach { (j, t) -> LocalDate.parse(j).let { Agendas.creer(central, null, t, ms(17, 0, it), ms(18, 0, it), false, "", listOf("1", "3")) } }
    }

    @Test fun telAnnee() {
        annee(); afficher(Role.TELEPHONE, depart = "agenda"); photo("tel-annee")
        regle.onNodeWithText("Décembre 2026").assertExists(); regle.onNodeWithText("Novembre").performScrollTo().assertExists()
        regle.onNodeWithText("Mars").performScrollTo().performClick()
        regle.onNodeWithText("Mars 2027").assertExists(); regle.onNodeWithText("Spectacle").assertExists(); regle.onNodeWithText("Kermesse").assertDoesNotExist(); photo("tel-mois")
        regle.onNodeWithContentDescription("samedi 20 mars, enfants à la maison, rendez-vous").performScrollTo().performClick(); regle.onNodeWithText("Samedi 20 mars").assertExists()
        regle.onNodeWithContentDescription("Mois précédent").performScrollTo().performClick(); regle.onNodeWithText("Février 2027").assertExists()
        regle.onNodeWithContentDescription("samedi 13 février, enfants absents, vacances d’hiver").performClick(); regle.onAllNodesWithText("Enfants absents, vacances d’hiver").onFirst().assertExists()
        // Un rendez-vous ajouté depuis un jour choisi garde ce jour.
        regle.onNodeWithText("Ajouter").performScrollTo().performClick(); regle.onNodeWithText("Samedi 13 février").assertExists(); regle.onNodeWithText("Annuler").performScrollTo().performClick()
        // Un an plus tard, le calendrier s'arrête.
        repeat(10) { regle.onNodeWithContentDescription("Mois suivant").performClick() }
        regle.onNodeWithText("Décembre 2027").assertExists(); regle.onNodeWithContentDescription("Mois suivant").assertDoesNotExist()
        regle.onNodeWithText("Année").performScrollTo().performClick(); regle.onNodeWithText("Mars").assertExists()
    }

    @Test fun toucherUnJourDeLAnnee() {
        annee(); afficher(Role.TELEPHONE, depart = "agenda")
        // Le 19 janvier est le mardi de la quatrième semaine.
        regle.onNodeWithText("Janvier 2027").performScrollTo()
        regle.onNodeWithText("Janvier 2027").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 1.5f / 7, height * .45f)) }
        regle.onNodeWithText("Mardi 19 janvier").assertExists(); regle.onNodeWithText("Orthodontiste").assertExists()
    }

    @Test @Config(qualifiers = TAB) fun tabAnnee() { annee(); afficher(Role.CENTRAL, depart = "agenda", seul = false); photo("tab-annee"); regle.onNodeWithText("Novembre").assertExists(); regle.onNodeWithText("Mois").performClick(); photo("tab-mois") }
    @Test @Config(qualifiers = TAB) fun tabAnneeNuit() { annee(); afficher(Role.CENTRAL, true, depart = "agenda", seul = false); photo("tab-annee-nuit") }
    @Test @Config(qualifiers = "w1080dp-h1920dp-mdpi") fun centralAnnee() { annee(); afficher(Role.CENTRAL, depart = "agenda", seul = false); photo("central-annee") }
    @Test fun telMoisNuit() { annee(); afficher(Role.TELEPHONE, true, depart = "agenda"); regle.onNodeWithText("Mois").performClick(); photo("tel-mois-nuit") }

    @Test fun ecritureAgenda() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val a = AgendaTelephone(app, { central }, { "1" })
        assertTrue(a.ajouter(7, " Dentiste ", ms(9), ms(10), false, "Centre", ZoneId.of("Europe/Paris")))
        val nuit = java.time.LocalDate.of(2026, 12, 28).atStartOfDay(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
        assertTrue(a.ajouter(7, "Congé", nuit, nuit + 86_400_000, true, "", ZoneId.of("Europe/Paris")))
        val (rdv, conge) = org.robolectric.Shadows.shadowOf(app.contentResolver).insertStatements.map { it.contentValues }
        assertEquals("Dentiste", rdv.getAsString("title")); assertEquals(ms(9), rdv.getAsLong("dtstart")); assertEquals(7L, rdv.getAsLong("calendar_id")); assertEquals("Europe/Paris", rdv.getAsString("eventTimezone"))
        // Une journée entière reste sur sa date, sans déborder sur la veille.
        assertEquals(java.time.Instant.parse("2026-12-28T00:00:00Z").toEpochMilli(), conge.getAsLong("dtstart")); assertEquals(1, conge.getAsInteger("allDay")); assertEquals("UTC", conge.getAsString("eventTimezone"))
    }

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun petitTelephone() { loisirs(); afficher(Role.TELEPHONE, depart = "agenda", quand = samedi.atTime(8, 0)); photo("petit-agenda") }

    @Test fun telPartageAgenda() {
        var choix: Pair<Set<Long>, Boolean>? = null
        regle.setContent { Theme(false, false, heure) { PartageAgenda(listOf(AgendaTelephone.Agenda(3, "compte@exemple.fr", "compte@exemple.fr", true, true, true), AgendaTelephone.Agenda(1, "Travail", "compte@exemple.fr", true), AgendaTelephone.Agenda(2, "Famille", "Famille")), setOf(2), false, {}) { a, b -> choix = a to b } } }
        regle.onNodeWithText("Travail").performClick(); regle.onNodeWithText("Seulement « Occupé »").performClick(); photo("tel-partage")
        assertEquals(setOf(1L, 2L) to true, choix)
    }

    @Test fun telActivites() {
        loisirs(); afficher(Role.TELEPHONE, depart = "activites"); photo("tel-activites")
        regle.onNodeWithText("Annuler aujourd’hui").performScrollTo().performClick()
        assertTrue(Activites.du(docs, samedi).single { it.activite.id == "p" }.annulee); regle.onNodeWithText("Rétablir aujourd’hui").assertExists()
        regle.onNodeWithText("Ajouter une activité").performScrollTo().performClick()
        regle.onNodeWithContentDescription("Nom de l’activité").performTextInput("Judo"); regle.onNodeWithText("Mardi").performScrollTo().performClick(); photo("tel-activite")
        regle.onNodeWithText("Garder").performScrollTo().performClick()
        Activites.toutes(docs).single { it.texte("nom") == "Judo" }.let { assertEquals("1", it.texte("qui")); assertEquals(2, it.nombre("jour")) }
    }

    @Test fun telActiviteFamille() {
        loisirs(); afficher(Role.TELEPHONE, depart = "activites", quand = samedi.atTime(8, 0))
        regle.onNodeWithText("Ajouter une activité").performScrollTo().performClick()
        regle.onNodeWithContentDescription("Nom de l’activité").performTextInput("Randonnée"); regle.onNodeWithText("Toute la famille").performScrollTo().performClick()
        regle.onNodeWithText("Une fois par mois").performScrollTo().performClick(); regle.onNodeWithText("Le 4e samedi du mois").assertExists(); photo("tel-activite-mois")
        regle.onNodeWithText("Tous les 15 jours").performScrollTo().performClick(); photo("tel-activite-15-jours")
        regle.onNodeWithText("Garder").performScrollTo().performClick(); photo("tel-activites-famille")
        fun seances() = Activites.toutes(docs).single { it.texte("nom") == "Randonnée" }.let { Activites.prochaines(it, samedi) }
        assertEquals(listOf(samedi, samedi.plusDays(14)), seances().take(2).map { it.date }); assertTrue(seances().first().qui.isEmpty())
        // Une seule date change de lieu, puis une autre est annulée.
        val n = regle.onAllNodesWithText("Changer une date").fetchSemanticsNodes().size
        assertEquals(3, n); regle.onAllNodesWithText("Changer une date")[1].performScrollTo().performClick(); photo("tel-dates")
        regle.onNodeWithText("Samedi 9 janvier").performScrollTo().performClick()
        regle.onNodeWithContentDescription("Lieu").performTextInput("Forêt"); photo("tel-une-date"); regle.onNodeWithText("Garder").performScrollTo().performClick()
        regle.onNodeWithText("Modifiée").assertExists(); assertEquals(listOf("", "Forêt", ""), seances().take(3).map { it.lieu })
        regle.onNodeWithText("Samedi 23 janvier").performScrollTo().performClick(); regle.onNodeWithText("Annuler cette date").performScrollTo().performClick()
        assertEquals(listOf(false, false, true, false), seances().take(4).map { it.annulee }); photo("tel-dates-changees")
        regle.onNodeWithText("Retour").performScrollTo().performClick()
        // La répétition supprimée laisse la date modifiée.
        regle.onNodeWithText("Randonnée").performScrollTo().performClick(); regle.onNodeWithText("Supprimer la répétition").performScrollTo().performClick(); regle.onNodeWithText("Supprimer").performClick()
        assertEquals(listOf(samedi.plusDays(14)), seances().filter { !it.annulee }.map { it.date }); photo("tel-activites-arretee")
    }

    @Test fun activiteDepuisAgenda() {
        loisirs(); afficher(Role.TELEPHONE, depart = "agenda", quand = samedi.atTime(8, 0)); regle.onNodeWithText("Mois").performClick()
        regle.onNodeWithText("Tous").performScrollTo().performClick(); regle.onNodeWithText("Piano").performScrollTo().performClick()
        regle.onNodeWithText("Piano, cette date seulement").assertExists(); regle.onNodeWithText("Annuler cette date").performScrollTo().performClick()
        regle.onNodeWithText("Piano").assertDoesNotExist(); assertFalse(Activites.du(docs, samedi.plusDays(7)).single().annulee)
    }

    @Test @Config(qualifiers = TAB) fun tabActivites() {
        loisirs(); Activites.noter(central, "r", "Randonnée", "Forêt", emptyList(), maison.regles.Rythme.QUINZAINE, 6, samedi, 600, 720); Activites.noter(central, "g", "Jeux de société", "", listOf("1", "2"), maison.regles.Rythme.MOIS, 5, LocalDate.of(2027, 1, 29), 1200, 1320)
        afficher(Role.CENTRAL, depart = "activites"); photo("tab-activites")
    }

    @Test fun telRetour() {
        loisirs(); Arrivees.regler(central, "1", 6, 18 * 60 + 30); afficher(Role.TELEPHONE, depart = "arrivees", quand = samedi.atTime(8, 0)); photo("tel-retour")
        assertTrue(regle.onAllNodesWithText("Rentrer plutôt à 20:00 ?").fetchSemanticsNodes().size == 1)
    }

    @Test fun telFilms() {
        loisirs(); afficher(Role.TELEPHONE, depart = "films"); photo("tel-films")
        assertEquals("Titre de la série 1", Films.aVoir(docs).first().doc.texte("titre"))
        regle.onNodeWithText("Épisode vu").performClick(); regle.onNodeWithText("Série, saison 1, épisode 2").assertExists()
        regle.onAllNodesWithText("J’ai envie").onFirst().performClick(); assertTrue("1" in Films.aVoir(docs).first().envies)
        regle.onNodeWithContentDescription("Autres choix pour Titre de la série 1").performClick(); photo("tel-film-choix"); regle.onNodeWithText("Série terminée").performClick()
        regle.onNodeWithText("Déjà vus (1)").performScrollTo().performClick(); regle.onNodeWithText("Revoir").performScrollTo().performClick(); assertEquals(3, Films.aVoir(docs).size)
    }

    @Test @Config(qualifiers = TAB) fun tabFilms() {
        loisirs(); afficher(Role.CENTRAL, depart = "films"); photo("tab-films")
        regle.onAllNodesWithText("J’ai envie").onFirst().performClick(); regle.onNodeWithText("Prénom 2").performClick(); assertEquals(3, Films.aVoir(docs).first().envies.size)
    }

    @Test fun telEffacer() {
        exemple(); afficher(Role.TELEPHONE, depart = "messages/famille")
        regle.onNodeWithContentDescription("Ajouter une photo, un sondage ou effacer").performClick(); regle.onNodeWithText("Tout effacer").performClick(); photo("tel-effacer")
        regle.onNodeWithText("Tout effacer").performClick(); regle.onNodeWithText("Aucun message pour l’instant.").assertExists(); assertEquals(3, docs.deType("message").size)
    }

    @Test fun telMeteo() { exemple(); meteo(heure, 2, 4); afficher(Role.TELEPHONE, depart = "meteo"); photo("tel-meteo") }
    @Test @Config(qualifiers = TAB) fun tabMeteo() { exemple(); meteo(heure, 73, -1, true); afficher(Role.CENTRAL, depart = "meteo"); photo("tab-meteo") }

    @Test fun telLieu() {
        exemple()
        regle.setContent { Theme(false, false, heure) { androidx.compose.foundation.layout.Column { ChoixLieu(Contexte(central, docs, Role.TELEPHONE, "1", samedi)) { listOf(Lieu("Beaune", 47.0, 4.8, "Côte-d’Or, France")) } } } }
        regle.onNodeWithContentDescription("Nom de la commune").performTextInput("Beaune"); regle.onNodeWithText("Chercher").performClick()
        Thread.sleep(300); regle.waitForIdle(); photo("tel-lieu"); regle.onNodeWithText("Côte-d’Or, France").performClick()
        assertEquals("Beaune", Reglages.lieu(docs)?.nom)
    }

    @Test @Config(qualifiers = TAB) fun tabMatin() { loisirs(); val q = samedi.atTime(7, 30); meteo(q, 73, -1, true); afficher(Role.CENTRAL, quand = q); photo("tab-matin") }
    @Test @Config(qualifiers = TAB) fun tabSoir() { loisirs(); meteo(heure, 61, 8); afficher(Role.CENTRAL, true); photo("tab-soir"); regle.onNodeWithText("Ce soir").assertExists() }
    @Test @Config(qualifiers = TAB) fun tabEte() { exemple(); val q = LocalDateTime.of(2026, 7, 4, 14, 0); meteo(q, 2, 27); afficher(Role.CENTRAL, quand = q); photo("tab-ete") }
    @Test fun telMatin() { loisirs(); val q = samedi.atTime(7, 30); meteo(q, 61, 6); afficher(Role.TELEPHONE, quand = q); photo("tel-matin") }
    @Test fun telAutomne() { exemple(); val q = LocalDateTime.of(2026, 10, 14, 18, 0); meteo(q, 45, 11); afficher(Role.TELEPHONE, quand = q); photo("tel-automne") }

    private fun veille(nom: String, quand: LocalDateTime, minutes: Int, nuit: Boolean = false) {
        regle.setContent {
            Theme(true, nuit, quand) {
                val x = Contexte(central, docs, Role.CENTRAL, null, quand.toLocalDate(), quand.enMs())
                CompositionLocalProvider(LocalTemps provides temps(x)) { Veille(x, quand.minusMinutes(minutes.toLong()).enMs()) {} }
            }
        }
        repeat(3) { Thread.sleep(200); regle.waitForIdle() }; photo(nom)
    }

    private fun actualites() = central.ecrire(Service.TYPE, "actualites", "source" to "franceinfo", "lu" to ms(17), "titres" to JsonArray((1..7).map {
        JsonObject(mapOf("titre" to JsonPrimitive("Titre d’actualité numéro $it, assez long pour occuper deux lignes à l’écran"), "texte" to JsonPrimitive("Résumé de l’article en une ou deux phrases, tel que le journal le donne."), "quand" to JsonPrimitive(ms(17, it))))
    }))

    @Test @Config(qualifiers = TAB) fun tabVeille() { exemple(); meteo(heure, 73, -1, true); veille("tab-veille", heure, 2) }
    @Test @Config(qualifiers = TAB) fun tabVeilleNuit() { exemple(); meteo(heure, 0, 3); veille("tab-veille-nuit", samedi.atTime(22, 10), 2, true) }
    @Test @Config(qualifiers = TAB) fun tabVeilleActus() { exemple(); actualites(); meteo(heure, 3, 3); veille("tab-veille-actus", heure, 7) }
    @Test @Config(qualifiers = TAB) fun tabVeillePhotos() {
        exemple(); val b = Bitmap.createBitmap(1500, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(90, 140, 190)); Canvas(this).drawCircle(700f, 500f, 300f, Paint().apply { color = Color.rgb(240, 200, 90) }) }
        central.ecrire("cadre", "c", "photo" to central.joindre(Images.jpeg(b)), "quand" to 1); veille("tab-veille-photos", heure, 7)
    }
    @Test fun telPhotos() { exemple(); central.ecrire("cadre", "c", "photo" to central.joindre(Images.jpeg(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) })), "quand" to 1); afficher(Role.TELEPHONE, depart = "photos"); Thread.sleep(300); photo("tel-photos") }

    @Test fun alternance() {
        assertEquals(listOf(Scene.MAISON, Scene.ACTUALITES, Scene.PHOTOS, Scene.ACTUALITES, Scene.MAISON), (0L..4L).map { scene(it * 5, true, true) })
        assertEquals(listOf(Scene.MAISON, Scene.PHOTOS, Scene.MAISON), (0L..2L).map { scene(it * 5, true, false) }); assertEquals(Scene.MAISON, scene(5, false, false))
        assertFalse(scene(12, false, true) == Scene.ACTUALITES)
    }

    @Test @Config(qualifiers = TAB) fun tabReglages() {
        exemple()
        regle.setContent { Theme(true, false, heure) { androidx.compose.foundation.layout.Column { val d by central.docs.collectAsState(); val x = Contexte(central, d, Role.CENTRAL, null, samedi); ReglagesVeille(x) } } }
        regle.onNodeWithText("Le Monde").performClick(); regle.onNodeWithText("Jamais").performClick(); photo("tab-reglages-veille")
        assertEquals(Reglages.Veille(0, true, "lemonde"), Reglages.veille(docs))
    }
}
