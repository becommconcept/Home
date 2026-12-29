package maison.regles

import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.services.Voisinage
import maison.socle.Voisin

class PassagesTest {
    private val dossier = Files.createTempDirectory("passages").toFile()
    private var maintenant = 1_800_000_000_000
    private var repond = false
    private val sondes = mutableListOf<String>()
    private val famille = setOf("1", "2")
    private fun carnet() = CarnetPassages(dossier, { maintenant }) { sondes += it; repond }
    private var c = carnet()
    private val minute = 60_000L

    @AfterTest fun ranger() { dossier.deleteRecursively() }

    private fun voisin(appareil: String = "a", profil: String? = "1", vu: Long = maintenant, adresse: String = "192.168.1.20") = Voisin(appareil, "Tel $appareil", profil, adresse, vu)
    /** Un relevé toutes les trente secondes, comme sur l'écran central. */
    private fun durer(minutes: Int, qui: () -> List<Voisin>) = repeat(minutes * 2) { maintenant += 30_000; c.relever(qui(), famille) }

    @Test fun `une arrivee et un depart donnent un passage`() {
        val debut = maintenant; c.relever(listOf(voisin()), famille); durer(60) { listOf(voisin()) }
        assertNull(c.passages.value.single().fin); val depart = maintenant
        durer(4) { emptyList() }; assertNull(c.passages.value.single().fin)
        durer(3) { emptyList() }; val p = c.passages.value.single()
        assertEquals(debut to depart, p.debut to p.fin); assertNull(p.adresse); assertEquals("Tel a", p.telephone)
        durer(1) { listOf(voisin()) }; assertEquals(2, c.passages.value.size)
    }

    @Test fun `une courte absence ne coupe pas le passage`() {
        c.relever(listOf(voisin()), famille); durer(4) { emptyList() }; durer(2) { listOf(voisin()) }
        assertNull(c.passages.value.single().fin)
    }

    @Test fun `le depart est l heure du dernier signe et non celle de la coupure`() {
        c.relever(listOf(voisin()), famille); val dernier = maintenant
        durer(2) { listOf(voisin(vu = dernier)) }; durer(6) { emptyList() }
        assertEquals(dernier, c.passages.value.single().fin)
    }

    @Test fun `un telephone endormi mais present reste compte`() {
        c.relever(listOf(voisin()), famille); repond = true; durer(120) { emptyList() }
        assertNull(c.passages.value.single().fin); assertEquals(setOf("192.168.1.20"), sondes.toSet())
        repond = false; val depart = maintenant; durer(6) { emptyList() }; assertEquals(depart, c.passages.value.single().fin)
        // L'adresse, peut-être donnée à un autre, ne suffit pas sans fin.
        c.relever(listOf(voisin()), famille); repond = true; durer(13 * 60) { emptyList() }; assertTrue(c.passages.value.all { it.fin != null })
    }

    @Test fun `l ecran central redemarre`() {
        c.relever(listOf(voisin()), famille); durer(10) { listOf(voisin()) }; val arret = maintenant
        maintenant += 2 * minute; c = carnet(); durer(3) { emptyList() }; durer(1) { listOf(voisin()) }
        assertNull(c.passages.value.single().fin)
        // Longue panne : on ne prétend pas savoir ce qui s'est passé entre-temps.
        val panne = maintenant; maintenant += 60 * minute; c = carnet(); assertEquals(panne, c.passages.value.single().fin); assertTrue(panne > arret)
        // Redémarrage pendant lequel la personne est partie.
        c.relever(listOf(voisin("b", "2")), famille); val vu = maintenant; maintenant += minute; c = carnet(); durer(7) { emptyList() }
        assertEquals(vu, c.passages.value.last().fin)
    }

    @Test fun `chacun a ses heures`() {
        c.relever(listOf(voisin(), voisin("b", "2"), voisin("t", null), voisin("x", "inconnu")), famille); assertEquals(listOf("1", "2"), c.passages.value.map { it.profil })
        // Le téléphone change de main.
        maintenant += minute; c.relever(listOf(voisin(profil = "2"), voisin("b", "2")), famille)
        assertEquals(listOf("1" to maintenant, "2" to null, "2" to null), c.passages.value.map { it.profil to it.fin })
        // Une personne retirée emporte son historique.
        c.relever(emptyList(), setOf("1")); assertEquals(listOf("1"), c.passages.value.map { it.profil }); assertTrue("\"2\"" !in File(dossier, "passages.json").readText())
    }

    @Test fun `l historique est garde quatre vingt dix jours et sans adresse`() {
        c.relever(listOf(voisin()), famille); assertEquals("192.168.1.20", c.passages.value.single().adresse); assertNull(c.pourAdministrateur().single().adresse)
        durer(6) { emptyList() }; maintenant += CarnetPassages.GARDE - 10 * minute; c.relever(emptyList(), famille); assertEquals(1, c.passages.value.size)
        maintenant += 20 * minute; c.relever(emptyList(), famille); assertTrue(c.passages.value.isEmpty())
    }

    @Test fun `un fichier abime n empeche pas de repartir`() {
        File(dossier, "passages.json").writeText("[{"); File(dossier, "passages-pouls.txt").writeText("?"); c = carnet(); c.relever(listOf(voisin()), famille); assertEquals(1, carnet().passages.value.size)
    }

    @Test fun `un appareil qui refuse la connexion est bien la`() {
        assertTrue(Voisinage.repond("127.0.0.1")); ServerSocket(0).close(); assertTrue(!Voisinage.repond("adresse.invalid"))
    }
}
