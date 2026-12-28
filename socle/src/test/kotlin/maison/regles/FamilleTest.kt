package maison.regles

import java.nio.file.Files
import java.time.LocalDate
import kotlin.math.sin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.socle.Central
import maison.socle.deType
import maison.socle.ecrire

class FamilleTest {
    private val dossier = Files.createTempDirectory("famille").toFile()
    private val n = Central(dossier, 0)
    private val docs get() = n.docs.value
    private val samedi = LocalDate.of(2026, 12, 26)
    private val vendredi = samedi.minusDays(1)

    @AfterTest fun ranger() { n.fermer(); dossier.deleteRecursively() }

    private fun la(vararg semaines: Long) = semaines.map { Presences.du(docs, samedi.plusWeeks(it)).la }

    @Test fun `une semaine sur deux avec echange le vendredi`() {
        n.ecrire("profil", "e", "enfant" to true); n.ecrire("profil", "a", "nom" to "A")
        fun la(d: LocalDate) = Presences.present(docs, docs.deType("profil").single { it.id == "e" }, d)
        assertTrue(la(samedi) && la(samedi.plusWeeks(1)))
        Presences.creer(n, samedi, la = true)
        assertEquals(vendredi, Presences.du(docs, samedi).debut); assertEquals(vendredi.plusWeeks(1), Presences.du(docs, samedi).fin)
        assertTrue(la(vendredi)); assertTrue(la(vendredi.plusDays(6)))
        assertFalse(la(vendredi.plusDays(7))); assertFalse(la(vendredi.minusDays(1))); assertTrue(la(vendredi.plusWeeks(2)))
        assertTrue(Presences.present(docs, docs.deType("profil").single { it.id == "a" }, vendredi.plusWeeks(1)))
    }

    @Test fun `la regle creee un mardi vaut pour la periode en cours`() {
        val mardi = LocalDate.of(2026, 12, 29)
        Presences.creer(n, mardi, la = false)
        assertEquals(vendredi, Presences.du(docs, mardi).debut); assertEquals(listOf(false, true, false), la(0, 1, 2))
    }

    @Test fun `une exception reste seule ou inverse la suite`() {
        Presences.creer(n, samedi, la = true)
        val l1 = Presences.du(docs, samedi.plusWeeks(1)).lundi
        Presences.changer(n, l1, true, suite = false); assertEquals(listOf(true, true, true, false), la(0, 1, 2, 3))
        assertTrue(Presences.periode(docs, l1).exception)
        Presences.changer(n, l1, false, suite = false); assertEquals(listOf(true, false, true, false), la(0, 1, 2, 3))
        assertFalse(Presences.periode(docs, l1).exception)
        Presences.changer(n, l1, true, suite = true); assertEquals(listOf(true, true, false, true), la(0, 1, 2, 3))
        Presences.changer(n, l1, false, suite = true); assertEquals(listOf(true, false, true, false), la(0, 1, 2, 3))
        Presences.changer(n, l1, true, suite = false); Presences.changer(n, l1.plusWeeks(1), false, suite = true)
        assertEquals(listOf(true, true, false, true), la(0, 1, 2, 3))
        // Une exception d'une semaine étendue ensuite à la suite.
        val l5 = l1.plusWeeks(4); val avant = Presences.periode(docs, l5).la
        Presences.changer(n, l5, !avant, suite = false); Presences.changer(n, l5, avant, suite = true)
        assertEquals(avant, Presences.periode(docs, l5).la); assertEquals(!avant, Presences.periode(docs, l5.plusWeeks(1)).la)
    }

    @Test fun `le jour d echange change une fois ou pour toujours`() {
        Presences.creer(n, samedi, la = true)
        val l1 = Presences.du(docs, samedi.plusWeeks(1)).lundi
        Presences.changerJour(n, l1, 7)
        assertTrue(Presences.du(docs, vendredi.plusWeeks(1)).la); assertFalse(Presences.du(docs, vendredi.plusDays(9)).la)
        assertEquals(vendredi.plusWeeks(2), Presences.periode(docs, l1).fin)
        Presences.changerJour(n, null, 1)
        assertEquals(1, Presences.periode(docs, l1.plusWeeks(1)).debut.dayOfWeek.value); assertEquals(7, Presences.periode(docs, l1).debut.dayOfWeek.value)
        assertEquals(5, Presences.suivantes(docs, samedi, 5).size)
    }

    @Test fun `couleur des enfants dans l agenda`() {
        n.ecrire("profil", "e", "enfant" to true); n.ecrire("profil", "f", "enfant" to true); n.ecrire("profil", "a", "nom" to "A")
        val profils = docs.deType("profil")
        assertNull(Presences.enfants(docs, profils))
        Presences.creer(n, samedi, la = true)
        assertNull(Presences.enfants(docs, profils.filter { it.id == "a" }))
        fun le(d: LocalDate, vararg qui: String) = Presences.enfants(docs, profils.filter { it.id in qui })!!(d)
        assertEquals(Presences.Enfants(true, true), le(samedi, "e", "f")); assertEquals(Presences.Enfants(true, false), le(vendredi.plusWeeks(1), "e", "f"))
        assertEquals(Presences.Enfants(false, false), le(vendredi.plusDays(8), "e", "f")); assertEquals(Presences.Enfants(false, true), le(vendredi.plusWeeks(2), "e", "f"))
        // Un seul enfant absent : l'autre est toujours à la maison.
        Presences.noterAbsence(n, "e", samedi, samedi)
        assertEquals(Presences.Enfants(true, true), le(samedi, "e", "f")); assertEquals(Presences.Enfants(false, false), le(samedi, "e"))
        // Deux semaines de suite à la maison : pas d'échange ce vendredi-là.
        Presences.changer(n, Presences.du(docs, vendredi.plusWeeks(1)).lundi, true, suite = false)
        assertEquals(Presences.Enfants(true, true), le(vendredi.plusWeeks(1), "e", "f"))
    }

    @Test fun `une absence notee l emporte`() {
        n.ecrire("profil", "a", "nom" to "A"); val a = docs.deType("profil").single()
        val id = Presences.noterAbsence(n, "a", samedi.plusDays(2), samedi)
        assertFalse(Presences.present(docs, a, samedi.plusDays(2))); assertTrue(Presences.present(docs, a, samedi.plusDays(3)))
        assertEquals(1, Presences.absences(docs, samedi.plusDays(2)).size); assertEquals(0, Presences.absences(docs, samedi.plusDays(3)).size)
        Presences.oublierAbsence(n, id); assertTrue(Presences.present(docs, a, samedi))
    }

    @Test fun `on vote on change d avis et le sondage se ferme`() {
        val id = Sondages.creer(n, "1", "Ce soir ?", listOf("Pizza", " Crêpes", "", "Pizza"), false, 100, 1)
        fun m() = docs.deType("message").single { it.id == id }
        fun votes() = Sondages.resultats(docs, m()).map { it.votants }
        assertEquals(listOf("Pizza", "Crêpes"), m().liste("choix"))
        Sondages.voter(n, m(), "1", 0, 2); Sondages.voter(n, m(), "2", 0, 2); Sondages.voter(n, m(), "1", 1, 3)
        assertEquals(listOf(listOf("2"), listOf("1")), votes())
        Sondages.voter(n, m(), "1", 1, 3); assertEquals(listOf(listOf("2"), emptyList()), votes())
        Sondages.voter(n, m(), "1", 1, 100); assertEquals(emptyList(), votes()[1])
        val p = Sondages.creer(n, null, "Quand ?", listOf("a", "b"), true, null, 1); fun q() = docs.deType("message").single { it.id == p }
        Sondages.voter(n, q(), "1", 0, 9); Sondages.voter(n, q(), "1", 1, 9)
        assertEquals(listOf(listOf("1"), listOf("1")), Sondages.resultats(docs, q()).map { it.votants })
        Sondages.terminer(n, p); assertFalse(Sondages.ouvert(q(), 9))
    }

    @Test fun `un minuteur se met en pause se prolonge et sonne`() {
        val id = Minuteurs.lancer(n, "Pâtes", 9, "1", 0)
        fun m() = Minuteurs.tous(docs).single()
        assertEquals("9:00", Minuteurs.texte(Minuteurs.reste(m(), 0))); assertTrue(Minuteurs.concerne(m(), null) && Minuteurs.concerne(m(), "1") && !Minuteurs.concerne(m(), "2"))
        Minuteurs.pause(n, m(), 60_000); assertEquals(480_000, Minuteurs.reste(m(), 999_999)); assertFalse(Minuteurs.sonne(m(), 999_999))
        Minuteurs.reprendre(n, m(), 100_000); assertTrue(Minuteurs.sonne(m(), 580_000)); assertFalse(Minuteurs.sonne(m(), 579_999))
        Minuteurs.prolonger(n, m(), 600_000); assertEquals(60_000, Minuteurs.reste(m(), 600_000))
        Minuteurs.arreter(n, id); assertTrue(Minuteurs.tous(docs).isEmpty()); assertEquals("1:05:00", Minuteurs.texte(3_900_000))
    }

    @Test fun `notes repas et administrateurs`() {
        n.ecrire("note", "a", "auteur" to "1", "quand" to 1); n.ecrire("note", "b", "auteur" to "1", "pour" to listOf("2"), "quand" to 2)
        n.ecrire("note", "c", "auteur" to "1", "pour" to listOf("tous"), "quand" to 3); n.ecrire("note", "d", "pour" to listOf("2"), "quand" to 4)
        fun v(m: String?) = Notes.visibles(docs, m).joinToString("") { it.id }
        assertEquals("cba", v("1")); assertEquals("dcb", v("2")); assertEquals("c", v("3")); assertEquals("dc", v(null))
        assertTrue(Repas.prevus(docs, samedi).isEmpty()); Repas.ecrire(n, samedi, "soir", " Soupe "); assertEquals(listOf("Soir" to "Soupe"), Repas.prevus(docs, samedi))
        Repas.ecrire(n, samedi, "soir", ""); assertTrue(Repas.prevus(docs, samedi).isEmpty())
        n.ecrire("profil", "1", "nom" to "A"); assertTrue(Profils.peutConfigurer(docs, "2") && Profils.peutConfigurer(docs, null))
        n.ecrire("profil", "1", "admin" to true); assertTrue(Profils.peutConfigurer(docs, "1")); assertFalse(Profils.peutConfigurer(docs, "2") || Profils.peutConfigurer(docs, null))
    }

    @Test fun `le tableau allege les traits et la gomme les retrouve`() {
        val p = (0..500).map { Tableau.Point(it.toFloat(), 500 + 100 * sin(it / 60f)) }
        Tableau.tracer(n, p, 0, 6, "1", 1); Tableau.tracer(n, listOf(Tableau.Point(900f, 900f)), 1, 6, "2", 2)
        val t = Tableau.traits(docs); val lus = t.associateWith(Tableau::points); assertTrue(Tableau.points(t[0]).size in 5..80, "${Tableau.points(t[0]).size}")
        assertEquals(listOf(t[0]), Tableau.touches(lus, p[250])); assertEquals(listOf(t[1]), Tableau.touches(lus, Tableau.Point(910f, 905f)))
        assertTrue(Tableau.touches(lus, Tableau.Point(250f, 800f)).isEmpty())
        Tableau.effacer(n, t); assertTrue(Tableau.traits(docs).isEmpty())
    }
}
