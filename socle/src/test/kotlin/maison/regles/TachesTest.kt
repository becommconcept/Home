package maison.regles

import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import java.time.ZoneId
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import maison.jeux.chessy.Effets
import maison.jeux.chessy.StatChessy
import maison.socle.Central
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

class TachesTest {
    private val dossier = Files.createTempDirectory("taches").toFile()
    private val n = Central(dossier, 0)
    private val docs get() = n.docs.value
    private val mardi = LocalDate.of(2026, 12, 29)
    private val t get() = docs.deType(Taches.TYPE).single()
    private fun creer(rythme: String, heure: Int = 0, qui: String = "") = Taches.garder(n, null, " Poubelles ", rythme, 2, mardi, heure, qui, mardi)
    /** Jours prévus parmi les trente qui suivent mardi, comptés depuis mardi. */
    private fun jours() = (0L..29L).filter { Taches.le(t, mardi.plusDays(it)) != null }

    @AfterTest fun ranger() { n.fermer(); dossier.deleteRecursively() }

    @Test fun `chaque jour chaque semaine ou tous les quinze jours`() {
        creer(Taches.JOUR); assertEquals("Poubelles", t.texte("nom")); assertEquals((0L..29L).toList(), jours())
        Taches.garder(n, t, "Poubelles", Taches.SEMAINE, 2, null, 0, "", mardi); assertEquals(listOf(0L, 7, 14, 21, 28), jours())
        Taches.garder(n, t, "Poubelles", Taches.QUINZAINE, 2, mardi.plusWeeks(1), 0, "", mardi); assertEquals(listOf(7L, 21), jours())
        // La quinzaine tient au changement d'heure et d'année.
        assertEquals(0, Taches.le(t, mardi.plusWeeks(27))); assertNull(Taches.le(t, mardi.plusWeeks(28)))
    }

    @Test fun `cachee avant son heure`() {
        creer(Taches.SEMAINE, 17 * 60)
        assertEquals(0, Taches.aFaire(docs, mardi, 17 * 60 - 1, null).size); assertEquals(1, Taches.aFaire(docs, mardi, 17 * 60, null).size)
        Taches.faire(n, t, mardi, 17 * 60, true); assertEquals(0, Taches.aFaire(docs, mardi, 20 * 60, null).size); assertEquals(mardi.plusWeeks(1), Taches.prochaine(docs, t, mardi, 17 * 60))
        Taches.faire(n, t, mardi, 17 * 60, false); assertEquals(mardi, Taches.prochaine(docs, t, mardi, 17 * 60))
    }

    @Test fun `pour une personne, presente`() {
        n.ecrire("profil", "a", "nom" to "A"); n.ecrire("profil", "b", "nom" to "B"); creer(Taches.JOUR, qui = "a")
        fun nombre(moi: String?) = Taches.aFaire(docs, mardi, 0, moi).size
        assertEquals(listOf(1, 0, 1), listOf("a", "b", null).map(::nombre))
        Presences.noterAbsence(n, "a", mardi, mardi); assertEquals(listOf(0, 0, 0), listOf("a", "b", null).map(::nombre))
    }

    @Test fun `un report ne deplace qu une fois`() {
        creer(Taches.SEMAINE, 17 * 60)
        Taches.reporter(n, t, mardi, mardi.plusDays(1)); assertEquals(listOf(1L, 7, 14, 21, 28), jours()); assertEquals(17 * 60, Taches.le(t, mardi.plusDays(1)))
        assertEquals(mardi.plusDays(1), Taches.prochaine(docs, t, mardi, 17 * 60))
        // Reportée encore, y compris au-delà de la fois suivante.
        Taches.reporter(n, t, mardi.plusDays(1), mardi.plusDays(3)); assertEquals(listOf(3L, 7, 14, 21, 28), jours())
        // Avancée puis reculée : la date laissée n'est pas reprise.
        Taches.reporter(n, t, mardi.plusDays(7), mardi.plusDays(5)); Taches.reporter(n, t, mardi.plusDays(5), mardi.plusDays(6)); assertEquals(listOf(0L, 6, 14, 21, 28), jours())
        Taches.garder(n, t, "Autre nom", Taches.SEMAINE, 2, null, 17 * 60, "", mardi); assertEquals(listOf(0L, 6, 14, 21, 28), jours())
        Taches.garder(n, t, "Autre nom", Taches.SEMAINE, 3, null, 17 * 60, "", mardi); assertEquals(listOf(1L, 8, 15, 22, 29), jours())
    }

    @Test fun `un report d une heure`() {
        creer(Taches.JOUR)
        assertEquals(19 * 60 + 10, Taches.dansUneHeure(t, mardi, mardi, 18 * 60 + 10)); assertNull(Taches.dansUneHeure(t, mardi, mardi, 23 * 60))
        Taches.reporter(n, t, mardi, mardi, 19 * 60); assertEquals(0, Taches.aFaire(docs, mardi, 18 * 60 + 59, null).size); assertEquals(1, Taches.aFaire(docs, mardi, 19 * 60, null).size)
        assertEquals(0, Taches.le(t, mardi.plusDays(1)))
        // Chaque jour, reporter à demain passe seulement celui-ci.
        Taches.reporter(n, t, mardi, mardi.plusDays(1)); assertEquals((1L..29L).toList(), jours())
        Taches.faire(n, t, mardi.plusDays(1), 0, true); assertEquals(mardi.plusDays(2), Taches.prochaine(docs, t, mardi.plusDays(1), 17 * 60))
    }

    @Test fun `tous les quinze jours, modifier le nom garde la bonne semaine et le report`() {
        creer(Taches.QUINZAINE); Taches.reporter(n, t, mardi, mardi.plusDays(2))
        Taches.garder(n, t, "Verre", Taches.QUINZAINE, 2, mardi.plusWeeks(2), 0, "", mardi); assertEquals(listOf(2L, 14, 28), jours())
        Taches.garder(n, t, "Verre", Taches.QUINZAINE, 2, mardi.plusWeeks(1), 0, "", mardi); assertEquals(listOf(7L, 21), jours())
    }

    private fun ouverte(jour: Long, minutes: Int = 0) = Taches.ouverte(docs, t, mardi.plusDays(jour), minutes)?.date?.let { it.toEpochDay() - mardi.toEpochDay() }

    @Test fun `reste a faire les jours suivants`() {
        creer(Taches.SEMAINE, 17 * 60)
        assertEquals(listOf(null, 0L, 0L, 0L, 7L), listOf(ouverte(0, 16 * 60), ouverte(0, 17 * 60), ouverte(1), ouverte(7, 16 * 60), ouverte(7, 17 * 60)))
        assertEquals(listOf(t), Taches.duJour(docs, mardi.plusDays(3), 0)); assertEquals(mardi, Taches.prochaine(docs, t, mardi.plusDays(3), 0))
        // Faite trois jours plus tard : cochée ce jour-là, et la semaine suivante n'est pas touchée.
        Taches.faire(n, t, mardi.plusDays(3), 0, true); assertNull(ouverte(3)); assertEquals(true, Taches.cochee(docs, t, mardi.plusDays(3), 0)); assertEquals(1, Taches.duJour(docs, mardi.plusDays(3), 0).size)
        assertEquals(0, Taches.duJour(docs, mardi.plusDays(4), 0).size); assertEquals(7L, ouverte(8))
        Taches.faire(n, t, mardi.plusDays(3), 0, false); assertEquals(0L, ouverte(3))
    }

    @Test fun `le retard d hier ne coche pas la fois de ce soir`() {
        creer(Taches.JOUR, 17 * 60); assertEquals(0L, ouverte(1, 8 * 60)); assertNull(Taches.dansUneHeure(t, mardi, mardi.plusDays(1), 8 * 60))
        Taches.faire(n, t, mardi.plusDays(1), 8 * 60, true); assertNull(ouverte(1, 8 * 60)); assertEquals(false, Taches.cochee(docs, t, mardi.plusDays(1), 8 * 60))
        assertEquals(1L, ouverte(1, 17 * 60)); assertEquals(listOf(17 * 60), Taches.plusTard(docs, mardi.plusDays(1), 8 * 60, null))
        // Cochée en avance puis décochée : hier reste fait.
        Taches.faire(n, t, mardi.plusDays(1), 9 * 60, true); assertNull(ouverte(1, 17 * 60)); Taches.faire(n, t, mardi.plusDays(1), 9 * 60, false); assertNull(ouverte(1, 9 * 60)); assertEquals(1L, ouverte(1, 17 * 60))
    }

    @Test fun `un retard se reporte`() {
        creer(Taches.SEMAINE); Taches.reporter(n, t, mardi, mardi.plusDays(3))
        assertEquals(listOf(null, null, 3L, 3L, 7L), listOf(ouverte(0), ouverte(2), ouverte(3), ouverte(6), ouverte(7)))
        Taches.reporter(n, t, mardi.plusDays(3), mardi.plusDays(5)); assertEquals(listOf(null, 5L, 5L), listOf(ouverte(4), ouverte(5), ouverte(6)))
        Taches.reporter(n, t, mardi.plusDays(5), mardi.plusDays(6), 10 * 60); assertNull(ouverte(6, 9 * 60)); assertEquals(6L, ouverte(6, 10 * 60))
    }

    @Test fun `une seule fois`() {
        Taches.garder(n, null, "Vaccin", Taches.UNIQUE, 2, mardi.plusDays(40), 0, "", mardi)
        assertEquals(mardi.plusDays(40), Taches.prochaine(docs, t, mardi, 0)); assertEquals(listOf(null, 40L, 40L), listOf(ouverte(39), ouverte(40), ouverte(90)))
        Taches.reporter(n, t, mardi.plusDays(40), mardi.plusDays(50)); assertEquals(listOf(null, 50L, 50L), listOf(ouverte(45), ouverte(50), ouverte(80)))
        // Changer le nom garde le report ; changer l'heure garde la date reportée.
        Taches.garder(n, t, "Rappel", Taches.UNIQUE, 2, Taches.jourUnique(t), 0, "", mardi); assertEquals(listOf(null, 50L), listOf(ouverte(45), ouverte(50)))
        Taches.garder(n, t, "Rappel", Taches.UNIQUE, 2, Taches.jourUnique(t), 600, "", mardi); assertEquals(listOf(null, null, 50L), listOf(ouverte(45), ouverte(50), ouverte(50, 600)))
        val fait = mardi.plusDays(52); Taches.faire(n, t, fait, 0, true)
        assertEquals(true, Taches.terminee(t)); assertNull(ouverte(60)); assertNull(Taches.prochaine(docs, t, fait, 0)); assertEquals(1, Taches.duJour(docs, fait, 0).size); assertEquals(0, Taches.duJour(docs, fait.plusDays(1), 0).size)
        Taches.faire(n, t, fait, 0, false); assertEquals(50L, ouverte(52)); Taches.faire(n, t, fait, 0, true)
        Taches.entretenir(n, fait.plusDays(30)); assertEquals(1, docs.deType(Taches.TYPE).size); Taches.entretenir(n, fait.plusDays(31)); assertEquals(0, docs.deType(Taches.TYPE).size)
    }

    @Test fun `une tache d avant n est pas en retard a l installation`() {
        n.ecrire(Taches.TYPE, "v", "nom" to "Vitres", "jour" to 2, "qui" to ""); assertNull(ouverte(1))
        Taches.entretenir(n, mardi.plusDays(1)); assertNull(ouverte(6)); assertEquals(7L, ouverte(9))
        // Une nouvelle date ne crée pas de retard non plus.
        Taches.garder(n, t, "Vitres", Taches.SEMAINE, 1, null, 0, "", mardi.plusDays(9)); assertNull(ouverte(9)); assertEquals(13L, ouverte(14))
    }

    @Test fun `une fois tombee pendant une absence n est pas un retard`() {
        n.ecrire("profil", "a", "nom" to "A"); creer(Taches.SEMAINE, qui = "a"); Presences.noterAbsence(n, "a", mardi, mardi.plusDays(2))
        assertEquals(listOf(0, 0), listOf(1L, 3L).map { Taches.aFaire(docs, mardi.plusDays(it), 0, null).size }); assertEquals(1, Taches.aFaire(docs, mardi.plusDays(8), 0, null).size)
    }

    private fun ms(d: LocalDate, heure: Int) = d.atTime(heure, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun effet(qui: String, d: LocalDate, heure: Int) = Effets.de(docs, qui, ms(d, heure))

    @Test fun `une tache faite donne un bonus et oubliee un malus`() {
        n.ecrire("profil", "a", "nom" to "A"); n.ecrire("profil", "b", "nom" to "B"); val id = Taches.garder(n, null, "Table", Taches.JOUR, 2, null, 19 * 60, "a", mardi); Taches.regler(n, id, listOf("PV", "CRITIQUE"), 1, true, false)
        assertTrue(effet("a", mardi, 20).isEmpty()); Taches.faire(n, t, mardi, 20 * 60, true, ms(mardi, 20)); val deux = mapOf(StatChessy.PV to .1, StatChessy.CRITIQUE to .1)
        assertEquals(deux, effet("a", mardi.plusDays(1), 19)); assertTrue(effet("b", mardi, 21).isEmpty()); assertTrue(effet("a", mardi.plusDays(1), 20).isEmpty())
        Taches.faire(n, t, mardi, 20 * 60, false); assertTrue(effet("a", mardi, 21).isEmpty()); assertEquals(deux.mapValues { -.1 }, effet("a", mardi.plusDays(1), 8))
        // Rattrapée le lendemain matin : le malus s'en va. Absent, on n'a rien oublié.
        Taches.faire(n, t, mardi.plusDays(1), 8 * 60, true, ms(mardi.plusDays(1), 8)); assertEquals(deux, effet("a", mardi.plusDays(1), 9))
        Presences.noterAbsence(n, "a", mardi.plusDays(1), mardi.plusDays(3)); assertTrue(effet("a", mardi.plusDays(3), 12).isEmpty())
    }

    @Test fun `un administrateur valide ou refuse`() {
        val id = Taches.garder(n, null, "Chambre", Taches.SEMAINE, 2, null, 0, "a", mardi); Taches.regler(n, id, listOf(Taches.TOUTES), 14, true, true); assertTrue(Taches.reglee(t))
        Taches.faire(n, t, mardi, 600, true, ms(mardi, 10)); assertEquals(1, Taches.aValider(docs).size); assertTrue(effet("a", mardi, 11).isEmpty() && effet("a", mardi.plusDays(1), 11).isEmpty())
        Taches.valider(n, t, false); assertTrue(Taches.aValider(docs).isEmpty()); assertEquals(mardi, Taches.ouverte(docs, t, mardi, 700)?.date)
        Taches.faire(n, t, mardi, 700, true, ms(mardi, 12)); Taches.valider(n, t, true, ms(mardi, 13)); assertEquals(StatChessy.entries.size, effet("a", mardi.plusDays(14), 12).size); assertTrue(effet("a", mardi.plusDays(14), 13).isEmpty())
    }

    @Test fun `les taches des enfants suivent la garde et ne reviennent pas une fois retirees`() {
        n.ecrire("profil", "e", "nom" to "E", "enfant" to true); n.ecrire("profil", "p", "nom" to "P"); Presences.creer(n, mardi, true); Taches.desEnfants(n, mardi); Taches.desEnfants(n, mardi); assertEquals(2, docs.deType(Taches.TYPE).size)
        fun chambre() = docs.deType(Taches.TYPE).single { it.id == "chambre-e" }
        val depart = mardi.plusDays(3)
        fun nombre(d: LocalDate, moi: String?, h: Int = 20 * 60) = Taches.aFaire(docs, d, h, moi).map { it.tache.id }
        assertEquals(listOf("table-e"), nombre(mardi, "e")); assertTrue(nombre(mardi, "p").isEmpty())
        // Le jour du départ : la chambre est due, pas la table du soir.
        assertEquals(listOf("chambre-e"), nombre(depart, "e").filter { Taches.le(docs.deType(Taches.TYPE).single { d -> d.id == it }, depart) != null && it != "table-e" }); assertTrue(nombre(depart.plusDays(1), "e").isEmpty())
        assertEquals(depart.plusWeeks(2), Taches.prochaine(docs, chambre(), depart.plusDays(1), 0))
        // La garde s'inverse : la tâche se décale d'une semaine.
        Presences.changer(n, Presences.du(docs, depart).lundi, true, true); Taches.entretenir(n, mardi); assertTrue(Taches.le(chambre(), depart) == null && Taches.le(chambre(), depart.plusWeeks(1)) != null)
        n.supprimer(Taches.TYPE, "table-e"); Taches.desEnfants(n, mardi); assertFalse(docs.deType(Taches.TYPE).any { it.id == "table-e" })
    }
}
