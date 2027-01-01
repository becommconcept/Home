package maison.regles

import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import maison.services.Service
import maison.socle.Central
import maison.socle.deType
import maison.socle.ecrire

class ArriveesTest {
    private val dossier = Files.createTempDirectory("arrivees").toFile()
    private val n = Central(dossier, 0)
    private val lundi = LocalDate.of(2027, 1, 4)
    private val docs get() = n.docs.value
    private fun le(date: LocalDate, qui: String = "p") = Arrivees.du(docs, qui, date)

    init { n.ecrire("profil", "p", "nom" to "Léa"); n.ecrire("profil", "e", "nom" to "Tom", "enfant" to true); (1..7).forEach { Arrivees.regler(n, "p", it, 1080); Arrivees.regler(n, "e", it, 1000) } }
    @AfterTest fun ranger() { n.fermer(); dossier.deleteRecursively() }

    @Test fun `les jours feries de 2026 et 2027`() {
        fun feries(annee: Int) = generateSequence(LocalDate.of(annee, 1, 1)) { it.plusDays(1) }.takeWhile { it.year == annee }.filter { Feries.nom(it) != null }.map { "$it".drop(5) }.toList()
        assertEquals(listOf("01-01", "04-06", "05-01", "05-08", "05-14", "05-25", "07-14", "08-15", "11-01", "11-11", "12-25"), feries(2026))
        assertEquals(listOf("01-01", "03-29", "05-01", "05-06", "05-08", "05-17", "07-14", "08-15", "11-01", "11-11", "12-25"), feries(2027))
    }

    @Test fun `un jour ferie n'attend personne, sauf choix contraire`() {
        val ferie = LocalDate.of(2027, 1, 1)
        assertEquals(Arrivee(null, null, "Jour de l’An"), le(ferie)); assertEquals(Arrivee(1080, 1080), le(ferie.plusDays(1)))
        Arrivees.reglerFeries(n, "p", false, lundi); assertEquals(1080, le(ferie).heure); assertNull(le(ferie, "e").heure)
    }

    @Test fun `teletravail de chaque semaine et conges`() {
        Arrivees.reglerTeletravail(n, "p", 2, true, lundi); Arrivees.reglerTeletravail(n, "p", 5, true, lundi); Arrivees.reglerTeletravail(n, "p", 5, false, lundi)
        assertEquals("Télétravail", le(lundi.plusDays(1)).motif); assertEquals("Télétravail", le(lundi.plusDays(8)).motif); assertEquals(1080, le(lundi.plusDays(4)).heure); assertEquals(1000, le(lundi.plusDays(1), "e").heure)
        // Dates données à l'envers ; bornes incluses ; les congés passent devant le télétravail.
        Arrivees.neutraliser(n, "p", Arrivees.CONGES, lundi.plusDays(3), lundi)
        assertEquals(listOf(null, "Congés", "Congés", "Congés", "Congés", null), (-1L..4L).map { le(lundi.plusDays(it)).motif })
        assertEquals(1, Arrivees.periodes(docs, "p", lundi.plusDays(3)).size); assertEquals(0, Arrivees.periodes(docs, "p", lundi.plusDays(4)).size)
        Arrivees.retablir(n, Arrivees.periodes(docs, "p", lundi).single().id); assertEquals(1080, le(lundi).heure)
    }

    @Test fun `les conges scolaires ne comptent d'office que pour les enfants`() {
        n.ecrire(Service.TYPE, Conges.ID, "periodes" to listOf(Conges.texte(Conges.Periode(lundi, lundi.plusDays(2), "Vacances de Noël"))))
        assertEquals("Vacances de Noël", le(lundi, "e").motif); assertEquals(1000, le(lundi.plusDays(2), "e").heure); assertEquals(1080, le(lundi).heure)
        Arrivees.reglerScolaires(n, "p", true, lundi); Arrivees.reglerScolaires(n, "e", false, lundi)
        assertNull(le(lundi).heure); assertEquals(1000, le(lundi, "e").heure)
    }

    @Test fun `une heure choisie pour un jour neutralise passe avant, et inversement si le jour est neutralise apres`() {
        fun message() = docs.deType("message").single()
        Arrivees.decaler(n, "p", "Léa", lundi, 1140, 1); Arrivees.neutraliser(n, "p", Arrivees.TELETRAVAIL, lundi, lundi)
        assertNull(le(lundi).heure); assertEquals("Léa n’a plus d’heure d’arrivée prévue ce jour-là", message().texte("texte")); assertEquals(1, message().nombre("quand"))
        Arrivees.decaler(n, "p", "Léa", lundi, 1200, 2); assertEquals(1200, le(lundi).heure); assertEquals("Léa arrivera à 20:00", message().texte("texte"))
        Arrivees.decaler(n, "p", "Léa", lundi, null, 3); assertNull(le(lundi).heure); assertEquals("Léa n’a plus d’heure d’arrivée prévue ce jour-là", message().texte("texte"))
        // Le jour même, cocher le télétravail efface aussi l'heure déjà décalée.
        Arrivees.decaler(n, "e", "Tom", lundi, 1140, 4); Arrivees.reglerTeletravail(n, "e", 1, true, lundi); assertNull(le(lundi, "e").heure)
    }

    @Test fun `aucun retour suggere un jour neutralise`() {
        val soir = lundi.atTime(8, 0).atZone(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
        n.ecrire(Activites.TYPE, "a", "nom" to "Judo", "jour" to 1, "debut" to 1090, "fin" to 1150, "qui" to listOf("p"))
        fun s() = Retours.suggestion(docs, "p", soir, ZoneId.of("Europe/Paris"))
        assertEquals("Judo", s()?.motif); Arrivees.neutraliser(n, "p", Arrivees.CONGES, lundi, lundi); assertNull(s())
    }
}
