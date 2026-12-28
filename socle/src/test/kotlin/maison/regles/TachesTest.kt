package maison.regles

import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import maison.socle.Central
import maison.socle.deType
import maison.socle.ecrire

class TachesTest {
    private val dossier = Files.createTempDirectory("taches").toFile()
    private val n = Central(dossier, 0)
    private val docs get() = n.docs.value
    private val mardi = LocalDate.of(2026, 12, 29)
    private val t get() = docs.deType(Taches.TYPE).single()
    private fun creer(rythme: String, heure: Int = 0, qui: String = "") = Taches.garder(n, null, " Poubelles ", rythme, 2, mardi, heure, qui)
    /** Jours prévus parmi les trente qui suivent mardi, comptés depuis mardi. */
    private fun jours() = (0L..29L).filter { Taches.le(t, mardi.plusDays(it)) != null }

    @AfterTest fun ranger() { n.fermer(); dossier.deleteRecursively() }

    @Test fun `chaque jour chaque semaine ou tous les quinze jours`() {
        creer(Taches.JOUR); assertEquals("Poubelles", t.texte("nom")); assertEquals((0L..29L).toList(), jours())
        Taches.garder(n, t, "Poubelles", Taches.SEMAINE, 2, null, 0, ""); assertEquals(listOf(0L, 7, 14, 21, 28), jours())
        Taches.garder(n, t, "Poubelles", Taches.QUINZAINE, 2, mardi.plusWeeks(1), 0, ""); assertEquals(listOf(7L, 21), jours())
        // La quinzaine tient au changement d'heure et d'année.
        assertEquals(0, Taches.le(t, mardi.plusWeeks(27))); assertNull(Taches.le(t, mardi.plusWeeks(28)))
    }

    @Test fun `cachee avant son heure`() {
        creer(Taches.SEMAINE, 17 * 60)
        assertEquals(0, Taches.aFaire(docs, mardi, 17 * 60 - 1, null).size); assertEquals(1, Taches.aFaire(docs, mardi, 17 * 60, null).size)
        Taches.faire(n, t.id, mardi, true); assertEquals(0, Taches.aFaire(docs, mardi, 20 * 60, null).size); assertEquals(mardi.plusWeeks(1), Taches.prochaine(t, mardi))
        Taches.faire(n, t.id, mardi, false); assertEquals(mardi, Taches.prochaine(t, mardi))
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
        assertEquals(mardi.plusDays(1), Taches.prochaine(t, mardi))
        // Reportée encore, y compris au-delà de la fois suivante.
        Taches.reporter(n, t, mardi.plusDays(1), mardi.plusDays(3)); assertEquals(listOf(3L, 7, 14, 21, 28), jours())
        // Avancée puis reculée : la date laissée n'est pas reprise.
        Taches.reporter(n, t, mardi.plusDays(7), mardi.plusDays(5)); Taches.reporter(n, t, mardi.plusDays(5), mardi.plusDays(6)); assertEquals(listOf(0L, 6, 14, 21, 28), jours())
        Taches.garder(n, t, "Autre nom", Taches.SEMAINE, 2, null, 17 * 60, ""); assertEquals(listOf(0L, 6, 14, 21, 28), jours())
        Taches.garder(n, t, "Autre nom", Taches.SEMAINE, 3, null, 17 * 60, ""); assertEquals(listOf(1L, 8, 15, 22, 29), jours())
    }

    @Test fun `un report d une heure`() {
        creer(Taches.JOUR)
        assertEquals(19 * 60 + 10, Taches.dansUneHeure(t, mardi, 18 * 60 + 10)); assertNull(Taches.dansUneHeure(t, mardi, 23 * 60))
        Taches.reporter(n, t, mardi, mardi, 19 * 60); assertEquals(0, Taches.aFaire(docs, mardi, 18 * 60 + 59, null).size); assertEquals(1, Taches.aFaire(docs, mardi, 19 * 60, null).size)
        assertEquals(0, Taches.le(t, mardi.plusDays(1)))
        // Chaque jour, reporter à demain passe seulement celui-ci.
        Taches.reporter(n, t, mardi, mardi.plusDays(1)); assertEquals((1L..29L).toList(), jours())
        Taches.faire(n, t.id, mardi.plusDays(1), true); assertEquals(mardi.plusDays(2), Taches.prochaine(t, mardi.plusDays(1)))
    }

    @Test fun `tous les quinze jours, modifier le nom garde la bonne semaine et le report`() {
        creer(Taches.QUINZAINE); Taches.reporter(n, t, mardi, mardi.plusDays(2))
        Taches.garder(n, t, "Verre", Taches.QUINZAINE, 2, mardi.plusWeeks(2), 0, ""); assertEquals(listOf(2L, 14, 28), jours())
        Taches.garder(n, t, "Verre", Taches.QUINZAINE, 2, mardi.plusWeeks(1), 0, ""); assertEquals(listOf(7L, 21), jours())
    }
}
