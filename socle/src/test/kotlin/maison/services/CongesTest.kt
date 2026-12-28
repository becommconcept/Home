package maison.services

import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import maison.regles.Alertes
import maison.regles.Conges
import maison.socle.Central

class CongesTest {
    private val dossier = Files.createTempDirectory("conges").toFile()
    private val n = Central(dossier, 0)
    private val zone = ZoneId.of("Europe/Paris")
    private var maintenant = LocalDate.of(2026, 12, 28).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private val appels = ArrayList<Requete>()
    private var reponse = Reponse(200, "")
    private fun service() = ServiceConges(n, CalendrierScolaire { r -> appels += r; reponse }, zone) { maintenant }
    private val lus get() = Conges.periodes(n.docs.value)

    @AfterTest fun ranger() { n.fermer(); dossier.deleteRecursively() }

    /** Lignes telles que le ministère les publie : minuit à Paris, écrit en temps universel. */
    private fun ligne(nom: String, debut: String, fin: String, pour: String = "-") = """{"description":"$nom","population":"$pour","start_date":"$debut:00+00:00","end_date":"$fin:00+00:00"}"""
    private fun publier(vararg l: String) { reponse = Reponse(200, """{"total_count":${l.size},"results":[${l.joinToString(",")}]}""") }

    @Test fun `les dates sont celles de Paris et l ete suit les eleves`() {
        publier(
            ligne("Vacances d'Été", "2027-07-02T22:00", "2027-08-31T22:00", "Enseignants"), ligne("Vacances d'Été", "2027-07-02T22:00", "2027-09-01T22:00", "Élèves"),
            ligne("Vacances de Noël", "2026-12-18T23:00", "2027-01-03T23:00"), ligne("Pont de l'Ascension", "2027-05-06T22:00", "2027-05-06T22:00"),
            ligne("Début des Vacances d'Été", "2028-07-03T22:00", "2028-07-03T22:00"),
        )
        service().tour()
        assertEquals(
            listOf(
                Conges.Periode(LocalDate.of(2026, 12, 19), LocalDate.of(2027, 1, 4), "Vacances de Noël"),
                Conges.Periode(LocalDate.of(2027, 5, 7), LocalDate.of(2027, 5, 8), "Pont de l’Ascension"),
                Conges.Periode(LocalDate.of(2027, 7, 3), LocalDate.of(2027, 9, 2), "Vacances d’été"),
                Conges.Periode(LocalDate.of(2028, 7, 4), LocalDate.of(2028, 9, 1), "Vacances d’été"),
            ), lus,
        )
        assertTrue(LocalDate.of(2027, 1, 3) in lus[0]); assertTrue(LocalDate.of(2027, 1, 4) !in lus[0])
        assertTrue("2026-09-01" in appels.single().url)
    }

    @Test fun `relu tous les trois mois meme apres un redemarrage`() {
        publier(ligne("Vacances de Noël", "2026-12-18T23:00", "2027-01-03T23:00"))
        val s = service(); s.tour(); s.tour(); assertEquals(1, appels.size)
        maintenant += 89 * 86_400_000L; s.tour(); service().tour(); assertEquals(1, appels.size)
        maintenant += 86_400_000L; service().tour(); assertEquals(2, appels.size)
        // Rien n'a changé dans le calendrier : la date de lecture avance quand même.
        service().tour(); assertEquals(2, appels.size)
        // Une panne garde les dates connues, sans alerte, et sera retentée.
        maintenant += 90 * 86_400_000L; reponse = Reponse(503, ""); val t = service(); t.tour(); assertEquals(3, appels.size); assertEquals(1, lus.size)
        repeat(20) { maintenant += 3_600_000L; t.tour() }
        assertTrue(appels.size > 5); assertTrue(Alertes.actives(n.docs.value).isEmpty())
        publier(ligne("Vacances d'Hiver", "2027-02-12T23:00", "2027-02-28T23:00")); maintenant += 86_400_000L; t.tour()
        assertEquals("Vacances d’hiver", lus.single().nom)
    }

    @Test fun `une reponse vide n efface pas les conges connus`() {
        publier(ligne("Vacances de Noël", "2026-12-18T23:00", "2027-01-03T23:00")); service().tour()
        maintenant += 91 * 86_400_000L; publier(); service().tour()
        assertEquals(1, lus.size)
    }
}
