package maison.regles

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Lien
import maison.socle.Noeud
import maison.socle.Telephone
import maison.socle.deType
import maison.socle.ecrire

class MisesAJourTest {
    private val base = Files.createTempDirectory("maj").toFile()
    private val ouverts = mutableListOf<Noeud>()
    private val paquet = ByteArray(3_000_000) { (it * 31 % 251).toByte() }

    @AfterTest fun ranger() { ouverts.forEach { it.fermer() }; base.deleteRecursively() }

    private fun central(port: Int = 0, version: Int = 11) = Central(File(base, "central"), port, version = version, arbitres = listOf(ArbitreMisesAJour())).also(ouverts::add)

    private fun telephone(c: Central, profil: String): Telephone {
        val d = File(base, "t$profil").apply { mkdirs() }
        Telephone.inscrire(d, Adresse("127.0.0.1", c.port), "Téléphone $profil", c.inviter().affiche)
        val port = c.port
        return Telephone(d) { listOf(Adresse("127.0.0.1", port)) }.also { ouverts += it; it.utiliser(profil) }
    }

    private fun attendre(quoi: String, ok: () -> Boolean) {
        val fin = System.currentTimeMillis() + 8_000
        while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long : $quoi" }; Thread.sleep(10) }
    }

    private fun Central.famille() { ecrire("profil", "1", "nom" to "A", "admin" to true); ecrire("profil", "2", "nom" to "B") }
    private fun Noeud.courante() = MisesAJour.courante(docs.value)
    private fun proposer(n: Noeud, code: Long = 65) = n.paquets.ajouter(paquet.inputStream()).also { MisesAJour.proposer(n, it, paquet.size.toLong(), code, "0.128", " Du neuf ", 5) }

    @Test fun `un fichier propose par un telephone passe par l ecran central puis arrive sur les autres`() {
        val c = central(); c.famille(); MisesAJour.declarer(c, 64, "0.127", null)
        val a = telephone(c, "1"); val b = telephone(c, "2")
        attendre("profils") { c.profils.value.size == 2 && a.lien.value == Lien.CONNECTE && b.lien.value == Lien.CONNECTE }
        val id = proposer(a)
        attendre("proposition") { c.courante() != null }
        val p = c.courante()!!
        assertEquals("Du neuf", p.note); assertEquals("1", p.par); assertEquals(a.appareil, p.source)
        assertNull(MisesAJour.offre(c.docs.value, true, 64))
        c.reclamer(p.fichier, p.taille, p.source)
        attendre("fichier") { c.paquets.lire(id) != null }
        assertContentEquals(paquet, c.paquets.lire(id)!!.readBytes())
        // L'écran central d'abord, les téléphones seulement quand il a changé de version.
        MisesAJour.controler(c, p, null)
        assertNotNull(MisesAJour.offre(c.docs.value, true, 64)); assertNull(MisesAJour.offre(c.docs.value, false, 64))
        MisesAJour.declarer(c, 65, "0.128", null)
        attendre("offre") { MisesAJour.offre(b.docs.value, false, 64) != null }
        assertNull(MisesAJour.offre(b.docs.value, false, 65))
        b.reclamer(p.fichier, p.taille, Central.ID)
        attendre("arrivée") { b.paquets.lire(id) != null }
        assertContentEquals(paquet, b.paquets.lire(id)!!.readBytes()); assertNull(b.paquets.arrivee.value)
        b.paquets.garder(emptySet()); assertEquals(0, File(base, "t2/paquets").list()!!.size)
    }

    @Test fun `une reception coupee reprend ou elle en etait`() {
        val c = central(); val a = telephone(c, "1"); val id = c.paquets.ajouter(paquet.inputStream())
        attendre("relié") { a.lien.value == Lien.CONNECTE }
        val dossier = File(base, "t1/paquets")
        File(dossier, "$id.partiel").writeBytes(paquet.copyOf(1_000_000)); var mini = Long.MAX_VALUE
        a.couper(); a.reclamer(id, paquet.size.toLong(), Central.ID); mini = minOf(mini, a.paquets.arrivee.value?.recu ?: mini)
        attendre("reprise") { a.reessayer(); a.paquets.lire(id) != null }
        assertTrue(mini >= 1_000_000); assertContentEquals(paquet, a.paquets.lire(id)!!.readBytes())
    }

    @Test fun `un fichier abime ou absent est abandonne puis peut etre redemande`() {
        val c = central(); val a = telephone(c, "1"); attendre("relié") { a.lien.value == Lien.CONNECTE }
        val id = c.paquets.ajouter(paquet.inputStream())
        File(base, "t1/paquets/$id.partiel").writeBytes(ByteArray(1_000_000))
        a.reclamer(id, paquet.size.toLong(), Central.ID); attendre("abîmé") { a.paquets.arrivee.value?.echec == true }; assertNull(a.paquets.lire(id))
        a.reclamer(id, paquet.size.toLong(), Central.ID); attendre("entier") { a.paquets.lire(id) != null }
        a.reclamer("0".repeat(64), 10, Central.ID); attendre("absent") { a.paquets.arrivee.value?.echec == true }
    }

    @Test fun `seul un administrateur propose ou retire une version`() {
        val c = central(); c.famille(); val a = telephone(c, "1"); val b = telephone(c, "2")
        attendre("profils") { c.profils.value.size == 2 }
        proposer(b); b.ecrire(MisesAJour.TYPE, "x", "prete" to true, "code" to 99)
        attendre("refus") { b.enAttente == 0 }; assertNull(c.courante())
        proposer(a); attendre("admin") { c.courante() != null }
        MisesAJour.retirer(b); attendre("traité") { b.enAttente == 0 }; assertNotNull(c.courante())
        proposer(c, 66); assertEquals(66, c.courante()?.code); assertEquals(1, c.docs.value.deType(MisesAJour.TYPE).size)
        MisesAJour.retirer(a); attendre("retirée") { c.courante() == null }
        MisesAJour.declarer(c, 70, "0.130", null); proposer(c, 69); assertNull(c.courante())
    }

    @Test fun `la liste des versions suit les telephones relies`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); MisesAJour.declarer(c, 65, "0.127", null)
        MisesAJour.tenirListe(c, c.appareils.value); MisesAJour.declarer(a, 65, "0.127", "1")
        attendre("version") { MisesAJour.installees(c.docs.value).any { it.profil == "1" && it.code == 65L } }
        assertEquals(listOf("Écran central" to 65L, "Téléphone 1" to 65L, "Téléphone 2" to null), MisesAJour.installees(c.docs.value).map { it.nom to it.code })
        val avant = c.docs.value; MisesAJour.declarer(c, 65, "0.127", null); MisesAJour.tenirListe(c, c.appareils.value); assertEquals(avant, c.docs.value)
        c.oublier(b.appareil); MisesAJour.tenirListe(c, c.appareils.value); assertEquals(2, MisesAJour.installees(c.docs.value).size)
    }

    @Test fun `un ecran central plus ancien ne recoit pas la proposition`() {
        val c = central(version = 10); val a = telephone(c, "1"); attendre("relié") { a.versionCentrale.value == 10 && a.lien.value == Lien.CONNECTE }
        proposer(a); a.ecrire("article", "l", "nom" to "Lait"); attendre("lait") { c.docs.value.deType("article").isNotEmpty() }
        assertEquals(1, a.enAttente); assertTrue(c.docs.value.deType(MisesAJour.ORDRE).isEmpty())
    }
}
