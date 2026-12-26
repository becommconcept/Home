package maison.regles

import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import maison.socle.Central
import maison.socle.deType
import maison.socle.ecrire

class ReglesTest {
    private val samedi = LocalDate.of(2026, 12, 26)

    @Test fun `decaler plusieurs fois laisse un seul message`() {
        val dossier = Files.createTempDirectory("regles").toFile()
        val n = Central(dossier, 0)
        try {
            Arrivees.regler(n, "p", 6, 18 * 60 + 30)
            assertEquals(Arrivee(1110, 1110), Arrivees.du(n.docs.value, "p", samedi))
            Arrivees.decaler(n, "p", "Léa", samedi, 1140, 1)
            Arrivees.decaler(n, "p", "Léa", samedi, 1155, 2)
            assertTrue(Arrivees.du(n.docs.value, "p", samedi).decalee)
            assertEquals("Léa arrivera à 19:15 au lieu de 18:30", n.docs.value.deType("message").single().texte("texte"))
            Arrivees.decaler(n, "p", "Léa", samedi, null, 3)
            assertFalse(Arrivees.du(n.docs.value, "p", samedi).decalee)
            assertEquals("Léa arrivera à 18:30, comme prévu", n.docs.value.deType("message").single().texte("texte"))
            assertEquals(null, Arrivees.du(n.docs.value, "p", samedi.plusDays(1)).heure)
        } finally { n.fermer(); dossier.deleteRecursively() }
    }

    @Test fun `une tache faite revient la semaine suivante`() {
        val dossier = Files.createTempDirectory("regles").toFile()
        val n = Central(dossier, 0)
        try {
            n.ecrire("tache", "1", "nom" to "Poubelles", "jour" to 6, "fait" to samedi)
            val t = Taches.du(n.docs.value, samedi).single()
            assertTrue(Taches.faite(t, samedi))
            assertFalse(Taches.faite(t, samedi.plusWeeks(1)))
            assertTrue(Taches.du(n.docs.value, samedi.plusDays(1)).isEmpty())
        } finally { n.fermer(); dossier.deleteRecursively() }
    }

    @Test fun `lever et coucher a Paris`() {
        // Le 26 décembre 2026 à Paris : lever vers 08:43, coucher vers 16:58 (UTC+1).
        fun nuit(h: String) = Soleil.estCouche(Instant.parse("2026-12-26T${h}:00Z"), 48.85, 2.35)
        assertTrue(nuit("07:36")); assertFalse(nuit("07:50"))
        assertFalse(nuit("15:51")); assertTrue(nuit("16:05"))
        assertFalse(Soleil.estCouche(Instant.parse("2026-06-21T19:30:00Z"), 48.85, 2.35))
    }
}
