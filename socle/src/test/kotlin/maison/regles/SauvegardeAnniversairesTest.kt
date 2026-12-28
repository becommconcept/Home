package maison.regles

import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.regles.SauvegardeAnniversaires.Copie
import maison.regles.SauvegardeAnniversaires.Ligne
import maison.socle.Central

class SauvegardeAnniversairesTest {
    private val zone = ZoneOffset.UTC
    private fun ms(a: Int, m: Int, j: Int) = LocalDate.of(a, m, j).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun avec(essai: (Central) -> Unit) {
        val dossier = Files.createTempDirectory("sauvegarde").toFile(); val n = Central(dossier, 0)
        try { essai(n) } finally { n.fermer(); dossier.deleteRecursively() }
    }

    @Test fun recherche() = avec { n ->
        Anniversaires.noter(n, null, "Élodie", 12, 3, 1956); Anniversaires.noter(n, null, "Marie-Zoé", 2, 1, null); Anniversaires.noter(n, null, "Marc", 20, 3, 2001)
        val tous = Anniversaires.prochains(n.docs.value, LocalDate.of(2026, 12, 28))
        fun noms(t: String) = Anniversaires.chercher(tous, t).map { it.nom }.toSet()
        assertEquals(3, noms(" ").size); assertEquals(setOf("Élodie"), noms("elo")); assertEquals(setOf("Marie-Zoé"), noms("ZOE"))
        assertEquals(setOf("Élodie", "Marc"), noms("mars")); assertEquals(setOf("Élodie"), noms("12 mars")); assertEquals(setOf("Marie-Zoé"), noms("2")); assertEquals(setOf("Marie-Zoé"), noms("02 janv"))
        assertEquals(setOf("Élodie"), noms("1956")); assertEquals(emptySet(), noms("Paul"))
    }

    @Test fun unMoisPasse() {
        assertTrue(SauvegardeAnniversaires.due(0, ms(2026, 12, 28), zone))
        assertFalse(SauvegardeAnniversaires.due(ms(2027, 1, 31), ms(2027, 2, 27), zone)); assertTrue(SauvegardeAnniversaires.due(ms(2027, 1, 31), ms(2027, 2, 28), zone))
    }

    @Test fun fichier() {
        val c = Copie(5, listOf(Ligne("a", "L’aîné \"é\"", 29, 2), Ligne("b", "B", 1, 1, 1990)))
        assertEquals(listOf(c), SauvegardeAnniversaires.lire(SauvegardeAnniversaires.ecrire(listOf(c))))
        assertNull(SauvegardeAnniversaires.lire("")); assertNull(SauvegardeAnniversaires.lire("{\"copies\":[]}")); assertNull(SauvegardeAnniversaires.lire("{\"contenu\":\"autre\",\"copies\":[]}"))
        // Une date impossible, notée à la main dans le fichier, est laissée de côté.
        assertEquals(listOf("B"), SauvegardeAnniversaires.lire(SauvegardeAnniversaires.ecrire(listOf(c.copy(anniversaires = listOf(Ligne("a", "A", 31, 4), c.anniversaires[1])))))!![0].anniversaires.map { it.nom })
    }

    @Test fun copiesGardees() {
        val a = Ligne("a", "A", 1, 1); val b = Ligne("b", "B", 2, 2)
        var l = emptyList<Copie>()
        (1..14).forEach { l = SauvegardeAnniversaires.ajouter(l, Copie(ms(2026 + (it - 1) / 12, (it - 1) % 12 + 1, 5), listOf(a, b)), zone) }
        assertEquals(12, l.size); assertEquals(ms(2027, 2, 5), l[0].quand)
        // Le même mois : remplacée, sauf si un anniversaire a disparu.
        l = SauvegardeAnniversaires.ajouter(listOf(l[0]), Copie(ms(2027, 2, 6), listOf(a, b)), zone); assertEquals(1, l.size)
        assertEquals(2, SauvegardeAnniversaires.ajouter(l, Copie(ms(2027, 2, 7), listOf(a)), zone).size)
    }

    @Test fun importation() = avec { n ->
        Anniversaires.noter(n, "a", "A", 1, 1, 1990); Anniversaires.noter(n, "b", "B", 2, 2, null); Anniversaires.noter(n, "c", "C", 3, 3, null)
        val copie = Copie(1, SauvegardeAnniversaires.lignes(n.docs.value))
        Anniversaires.retirer(n, "a"); Anniversaires.noter(n, "b", "B", 5, 2, null); Anniversaires.noter(n, "d", "D", 4, 4, null)
        val e = SauvegardeAnniversaires.importer(n, copie, false)
        assertEquals(listOf("A"), e.absents.map { it.nom }); assertEquals(1, e.differents.size); assertEquals(1, e.identiques)
        // Le retiré revient, le modifié et le nouveau restent.
        assertEquals(listOf("A" to 1, "B" to 5, "C" to 3, "D" to 4), SauvegardeAnniversaires.lignes(n.docs.value).map { it.nom to it.jour })
        // Une seconde importation n'ajoute rien.
        assertTrue(SauvegardeAnniversaires.comparer(n.docs.value, copie).absents.isEmpty())
        SauvegardeAnniversaires.importer(n, copie, true); assertEquals(2, SauvegardeAnniversaires.lignes(n.docs.value).single { it.nom == "B" }.jour)
        assertEquals(4, SauvegardeAnniversaires.lignes(n.docs.value).size)
    }
}
