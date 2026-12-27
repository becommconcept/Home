package maison.regles

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SaintsTest {
    @Test fun `chaque jour a son saint, meme le 29 fevrier`() {
        val annee = generateSequence(LocalDate.of(2028, 1, 1)) { it.plusDays(1) }.takeWhile { it.year == 2028 }.map(Saints::du).toList()
        assertEquals(366, annee.size); assertTrue(annee.all { it.length > 3 && it.none { c -> c in "*+=," } })
        fun du(m: Int, j: Int) = Saints.du(LocalDate.of(2028, m, j))
        assertEquals("Saint Auguste", du(2, 29)); assertEquals("Saint Aubin", du(3, 1)); assertEquals("Saint Jean", du(12, 27)); assertEquals("Sainte Catherine", du(11, 25)); assertEquals("Saint Sylvestre", du(12, 31))
        assertEquals("Saints Pierre et Paul", du(6, 29)); assertEquals("Assomption", du(8, 15)); assertEquals("Saint Nicolas", du(12, 6)); assertEquals("Saint Robert", du(4, 30)); assertEquals("Saint Jérôme", du(9, 30)); assertEquals("Saint André", du(11, 30)); assertEquals("Saint Martial", du(6, 30))
    }
}
