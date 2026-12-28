package maison.regles

import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.socle.Central

class AnniversairesTest {
    private val jour = LocalDate.of(2026, 12, 28)

    @Test fun ordreEtAges() {
        val dossier = Files.createTempDirectory("fetes").toFile(); val n = Central(dossier, 0)
        try {
            Anniversaires.noter(n, null, " Hier ", 27, 12, 2000); Anniversaires.noter(n, null, "Aujourd’hui", 28, 12, 1980)
            Anniversaires.noter(n, null, "Bissextile", 29, 2, 2012); Anniversaires.noter(n, null, "Janvier", 2, 1, null)
            val l = Anniversaires.prochains(n.docs.value, jour)
            assertEquals(listOf("Aujourd’hui", "Janvier", "Bissextile", "Hier"), l.map { it.nom })
            assertEquals(listOf(46, null, 15, 27), l.map { it.age }); assertEquals(LocalDate.of(2027, 2, 28), l[2].date); assertEquals(5, l[1].dans(jour))
            // Retirer l'année l'efface vraiment.
            Anniversaires.noter(n, l[0].id, "Aujourd’hui", 28, 12, null); assertNull(Anniversaires.prochains(n.docs.value, jour)[0].age)
            Anniversaires.retirer(n, l[0].id); assertEquals(3, Anniversaires.prochains(n.docs.value, jour).size)
        } finally { n.fermer(); dossier.deleteRecursively() }
    }

    @Test fun dates() {
        assertTrue(Anniversaires.valide(29, 2, null)); assertFalse(Anniversaires.valide(29, 2, 2011)); assertFalse(Anniversaires.valide(31, 4, null)); assertFalse(Anniversaires.valide(0, 1, null))
    }
}
