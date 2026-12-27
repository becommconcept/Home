package maison.regles

import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.socle.Central
import maison.socle.deType
import maison.socle.ecrire

class LoisirsTest {
    private val dossier = Files.createTempDirectory("loisirs").toFile()
    private val n = Central(dossier, 0)
    private val docs get() = n.docs.value
    private val zone = ZoneId.of("Europe/Paris")
    private val samedi = LocalDate.of(2026, 12, 26)
    private fun ms(h: Int, m: Int = 0, date: LocalDate = samedi) = date.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    @AfterTest fun ranger() { n.fermer(); dossier.deleteRecursively() }

    @Test fun `agenda partage par un telephone et rendez-vous communs`() {
        val dentiste = Agendas.Evenement("Dentiste", ms(17), ms(18), lieu = "Centre")
        Agendas.partager(n, "1", listOf(dentiste, dentiste.copy(titre = "Vacances", debut = ms(0), fin = ms(0, date = samedi.plusDays(3)), entier = true)), false)
        val rev = docs.values.maxOf { it.rev }
        Agendas.partager(n, "1", listOf(dentiste.copy(titre = "Vacances", debut = ms(0), fin = ms(0, date = samedi.plusDays(3)), entier = true), dentiste), false)
        assertEquals(rev, docs.values.maxOf { it.rev }) // rien de neuf, rien d'envoyé
        Agendas.creer(n, null, " Repas ", ms(20), ms(2, date = samedi.plusDays(1)), false, "", emptyList())
        val du = Agendas.du(Agendas.tous(docs), samedi, zone)
        assertEquals(listOf("Vacances", "Dentiste", "Repas"), du.map { it.titre }); assertEquals(listOf(listOf("1"), listOf("1"), emptyList()), du.map { it.qui })
        assertEquals(listOf("Toute la journée", "17:00 – 18:00", "Dès 20:00"), du.map { Agendas.horaire(it, samedi, zone) })
        assertEquals(listOf("Vacances", "Repas"), Agendas.du(Agendas.tous(docs), samedi.plusDays(1), zone).map { it.titre })
        assertEquals(emptyList(), Agendas.du(Agendas.tous(docs), samedi.plusDays(3), zone))
        // Un rendez-vous qui revient après avoir disparu réapparaît, et le masquage ne laisse rien passer.
        Agendas.partager(n, "1", emptyList(), false); Agendas.partager(n, "1", listOf(dentiste), true)
        assertEquals(listOf("Occupé" to ""), Agendas.tous(docs).filter { "1" in it.qui }.map { it.titre to it.lieu })
        assertTrue(docs.deType(Agendas.PARTAGE).none { "Dentiste" in it.toString() })
    }

    @Test fun `une activite tardive suggere un retour`() {
        n.ecrire("profil", "1", "nom" to "A"); Arrivees.regler(n, "1", 6, 18 * 60 + 30)
        fun s(h: Int = 9) = Retours.suggestion(docs, "1", ms(h), zone)
        assertNull(s())
        n.ecrire(Activites.TYPE, "a", "nom" to "Piano", "qui" to "1", "jour" to 6, "debut" to 18 * 60, "fin" to 19 * 60 + 2)
        n.ecrire(Activites.TYPE, "b", "nom" to "Théâtre", "qui" to "1", "jour" to 6, "debut" to 21 * 60, "fin" to 23 * 60)
        assertEquals(Retours.Suggestion("Piano", 19 * 60 + 2, 19 * 60 + 35), s()); assertNull(s(20))
        Activites.annuler(n, Activites.toutes(docs).first { it.id == "a" }, samedi, true); assertNull(s())
        Activites.annuler(n, Activites.toutes(docs).first { it.id == "a" }, samedi, false)
        Retours.repondre(n, "1", "A", s()!!, false, ms(9), zone); assertNull(s()); assertEquals(18 * 60 + 30, Arrivees.du(docs, "1", samedi).heure)
        // Un rendez-vous encore plus tardif est une nouvelle question.
        Agendas.partager(n, "1", listOf(Agendas.Evenement("Réunion", ms(18), ms(20))), false)
        Retours.repondre(n, "1", "A", assertNotNull(s()), true, ms(9), zone)
        assertEquals(20 * 60 + 30, Arrivees.du(docs, "1", samedi).heure); assertNull(s())
        assertEquals("A arrivera à 20:30 au lieu de 18:30", docs.deType("message").single().texte("texte"))
        assertEquals(samedi.plusDays(7), Activites.prochaine(Activites.toutes(docs).first(), samedi.plusDays(1)))
    }

    @Test fun `films du plus demande au moins demande`() {
        Films.proposer(n, "Un film", false, "1", 1); Films.proposer(n, "Une série", true, "2", 2)
        val serie = Films.aVoir(docs).last(); assertTrue(serie.serie)
        Films.envie(n, serie.doc.id, "1", true); assertEquals("Une série", Films.aVoir(docs).first().doc.texte("titre"))
        Films.vu(n, Films.aVoir(docs).first(), samedi); assertEquals(1 to 2, Films.aVoir(docs).first().let { it.saison to it.episode })
        Films.saisonSuivante(n, Films.aVoir(docs).first()); assertEquals(2 to 1, Films.aVoir(docs).first().let { it.saison to it.episode })
        Films.vu(n, Films.aVoir(docs).last(), samedi); assertEquals(listOf("Un film"), Films.vus(docs).map { it.texte("titre") }); assertEquals(1, Films.aVoir(docs).size)
        Films.remettre(n, Films.vus(docs).single().id); assertEquals(2, Films.aVoir(docs).size)
    }

    @Test fun `chacun efface la conversation pour lui`() {
        n.ecrire("profil", "1", "nom" to "A"); n.ecrire("profil", "2", "nom" to "B")
        n.ecrire("message", "m", "texte" to "Un", "quand" to 10); n.ecrire("message", "arrivee-1-x", "auto" to true, "quand" to 11)
        Conversation.effacer(n, "1", 20); n.ecrire("message", "m2", "texte" to "Deux", "quand" to 30, "auteur" to "2")
        assertEquals(listOf("m2"), Conversation.messages(docs, "1").map { it.id }); assertEquals(3, Conversation.messages(docs, "2").size); assertEquals(3, Conversation.messages(docs, null).size)
        assertEquals(listOf("m2"), SuiviMessages.recus(docs, "1").map { it.id })
        Conversation.effacer(n, "2", 20); Conversation.purger(n, 20); assertEquals(3, docs.deType("message").size)
        Conversation.effacer(n, null, 20); Conversation.purger(n, 20); assertEquals(setOf("m2", "arrivee-1-x"), docs.deType("message").map { it.id }.toSet())
        Conversation.purger(n, 3 * 86_400_000L); assertEquals(listOf("m2"), docs.deType("message").map { it.id })
    }
}
