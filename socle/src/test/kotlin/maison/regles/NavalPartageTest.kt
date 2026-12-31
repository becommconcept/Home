package maison.regles

import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Cle
import maison.socle.Lien
import maison.socle.Noeud
import maison.socle.Telephone
import maison.socle.deType
import maison.socle.ecrire

/** La bataille navale à travers la vraie liaison chiffrée : un écran central et ses téléphones. */
class NavalPartageTest {
    private val base = Files.createTempDirectory("naval").toFile()
    private val ouverts = mutableListOf<Noeud>()
    private var maintenant = 1_000L
    @AfterTest fun ranger() { ouverts.forEach { it.fermer() }; base.deleteRecursively() }

    private fun central(port: Int = 0) = Central(File(base, "central"), port, arbitres = listOf(ArbitreNaval(Random(3)) { maintenant })).also(ouverts::add)
    private fun telephone(c: Central, profil: String): Telephone {
        val d = File(base, "tel$profil").apply { mkdirs() }; val port = c.port
        if (!Telephone.estInscrit(d)) Telephone.inscrire(d, Adresse("127.0.0.1", port), profil, c.inviter().affiche)
        return Telephone(d) { listOf(Adresse("127.0.0.1", port)) }.also { it.utiliser(profil); ouverts += it }
    }
    private fun attendre(quoi: String, ok: () -> Boolean) {
        val fin = System.currentTimeMillis() + 8_000
        while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long : $quoi" }; Thread.sleep(10) }
    }
    private fun Noeud.partie(id: String) = Naval.partie(docs.value, id)
    private fun Noeud.flotte(id: String, moi: String) = partie(id)?.let { Naval.flotte(docs.value, it, moi) }
    private val config = ConfigNavale(flotte = listOf(2, 2))

    private fun lancer(c: Central, vararg t: Telephone): String {
        val id = Naval.creer(t[0], config); attendre("créée") { t.all { it.partie(id) != null } }
        t.drop(1).forEach { Naval.demander(it, OrdreNaval.Rejoindre(id)) }; attendre("inscrits") { c.partie(id)!!.joueurs.size == t.size }
        Naval.demander(t[0], OrdreNaval.Lancer(id, 1)); attendre("placement") { t.all { it.partie(id)?.phase == PhaseNavale.PLACEMENT } }
        return id
    }
    private fun Telephone.placer(id: String, vararg f: List<Int>) = Naval.demander(this, OrdreNaval.Placer(id, partie(id)!!.version, f.toList()))

    @Test fun `aucun telephone ne recoit les navires des autres`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val t = telephone(c, "3")
        val id = lancer(c, a, b)
        a.placer(id, listOf(0, 1), listOf(12, 13)); attendre("a prêt") { b.partie(id)!!.joueur("1")!!.pret && a.flotte(id, "1")!!.navires.size == 2 }
        b.placer(id, listOf(0, 1), listOf(24, 25)); attendre("combat") { listOf(a, b, t).all { it.partie(id)?.phase == PhaseNavale.COMBAT } }
        attendre("reçu") { a.enAttente == 0 && b.enAttente == 0 }
        listOf(a to "1", b to "2", t to "3").forEach { (n, moi) ->
            assertTrue(n.partie(id)!!.navires.isEmpty()); assertTrue(n.docs.value.deType(Naval.SECRET).isEmpty())
            assertEquals(if (moi == "3") emptyList() else listOf("$id.$moi"), n.docs.value.deType(Naval.FLOTTE).map { it.id })
            val disque = File(base, "tel$moi").walk().filter { it.isFile && it.name.endsWith("l") }.joinToString { it.readText() }
            assertFalse(Naval.SECRET in disque); listOf("1", "2").filter { it != moi }.forEach { assertFalse("$id.$it" in disque) }
        }
        // Un tir sur la case partagée touche les deux, sans dire qui.
        val actif = c.partie(id)!!.actif!!; val tireur = if (actif == "1") a else b
        fun tirer(coup: Int, case: Int) = Naval.demander(tireur, OrdreNaval.Tirer(id, c.partie(id)!!.version, coup, case))
        tirer(0, 0); attendre("tir") { listOf(a, b).all { it.partie(id)!!.tirs.size == 1 } }
        assertEquals(2, t.also { x -> attendre("t") { x.partie(id)!!.tirs.size == 1 } }.partie(id)!!.tirs[0].touches); assertTrue(b.partie(id)!!.navires.isEmpty())
        assertEquals(setOf(0), a.flotte(id, "1")!!.navires[0].touches); assertEquals(setOf(0), b.flotte(id, "2")!!.navires[0].touches)
        // Le même tir renvoyé, ou celui d'un autre joueur, ne compte pas.
        tirer(0, 5); Naval.demander(if (tireur === a) b else a, OrdreNaval.Tirer(id, 2, 1, 7)); attendre("reçus") { a.enAttente == 0 && b.enAttente == 0 }
        assertEquals(1, c.partie(id)!!.tirs.size)
        tirer(1, 1); attendre("coulés") { t.partie(id)!!.navires.size == 2 }
    }

    @Test fun `un telephone ne peut ni tricher ni diriger la partie d un autre`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val id = lancer(c, a, b); val avant = c.docs.value[Cle(Naval.TYPE, id)]
        b.ecrire(Naval.TYPE, id, "contenu" to null); b.ecrire(Naval.FLOTTE, "$id.1", "contenu" to null); b.ecrire(Naval.SECRET, id, "contenu" to null)
        b.ecrire(Naval.ORDRE, "x", "contenu" to "illisible")
        val t = telephone(c, "3"); Naval.demander(t, OrdreNaval.Supprimer(id)); Naval.demander(b, OrdreNaval.Recommencer(id, 2)); Naval.demander(b, OrdreNaval.Quitter(id, 2, "1")); Naval.demander(b, OrdreNaval.Echeance(id))
        attendre("reçus") { listOf(b, t).all { it.enAttente == 0 && it.lien.value == Lien.CONNECTE } }
        assertEquals(avant, c.docs.value[Cle(Naval.TYPE, id)]); assertNotNull(b.partie(id)); assertTrue(c.docs.value.deType(Naval.ORDRE).isEmpty())
    }

    @Test fun `le refus ne parvient qu au joueur`() {
        val c = central(); val t = (1..3).map { telephone(c, "$it") }; val id = lancer(c, *t.toTypedArray())
        t[0].placer(id, listOf(0, 1), listOf(12, 13)); t[1].placer(id, listOf(0, 1), listOf(24, 25)); attendre("deux prêts") { t[2].partie(id)!!.joueurs.count { it.pret } == 2 }
        t[2].placer(id, listOf(40, 41), listOf(1, 2)); attendre("refus") { t[2].flotte(id, "3")?.refus != null }
        assertEquals(FlotteNavale(2, refus = "Zone saturée", navire = 1, essai = 1), t[2].flotte(id, "3")); assertNull(t[0].docs.value[Cle(Naval.FLOTTE, "$id.3")])
        t[2].placer(id, listOf(40, 41), listOf(2, 3)); attendre("combat") { t.all { it.partie(id)!!.phase == PhaseNavale.COMBAT } }
    }

    @Test fun `deux parties restent separees et une action tardive est ignoree`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val un = lancer(c, a, b); val deux = lancer(c, b, a, telephone(c, "3"))
        a.placer(un, listOf(0, 1), listOf(12, 13)); attendre("placé") { b.partie(un)!!.joueur("1")!!.pret }
        assertFalse(c.partie(deux)!!.joueur("1")!!.pret); assertTrue(c.partie(un)!!.code != c.partie(deux)!!.code)
        Naval.demander(c, OrdreNaval.Recommencer(un, 2)); attendre("manche 3") { a.partie(un)!!.version == 3 }
        assertTrue(a.flotte(un, "1")!!.navires.isEmpty())
        Naval.demander(a, OrdreNaval.Placer(un, 2, listOf(listOf(0, 1), listOf(12, 13)))); attendre("reçu") { a.enAttente == 0 }; assertFalse(c.partie(un)!!.joueur("1")!!.pret)
        Naval.demander(a, OrdreNaval.Supprimer(un)); attendre("supprimée") { b.partie(un) == null && a.partie(un) == null }
        assertNotNull(b.partie(deux)); assertTrue(c.docs.value.values.filter { un in it.id }.all { it.supprime && it.champs.isEmpty() })
        // Une demande tardive ne fait pas renaître la partie.
        Naval.demander(b, OrdreNaval.Creer(un, config)); attendre("reçu") { b.enAttente == 0 }; assertNull(c.partie(un))
    }

    @Test fun `la partie survit a un redemarrage et a une coupure`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val id = lancer(c, a, b)
        a.placer(id, listOf(0, 1), listOf(12, 13)); attendre("placé") { c.partie(id)!!.joueur("1")!!.pret }
        val port = c.port; c.fermer(); attendre("coupé") { b.lien.value == Lien.CHERCHE }
        b.placer(id, listOf(0, 1), listOf(24, 25)); assertTrue(Naval.enRoute(b.docs.value, id))
        central(port); attendre("combat") { a.reessayer(); b.reessayer(); a.partie(id)!!.phase == PhaseNavale.COMBAT && b.partie(id)!!.phase == PhaseNavale.COMBAT && !Naval.enRoute(b.docs.value, id) }
        assertEquals(2, a.flotte(id, "1")!!.navires.size)
    }

    @Test fun `un ecran central trop ancien ne recoit pas les demandes`() {
        val c = Central(File(base, "central"), 0, version = 4).also(ouverts::add); val a = telephone(c, "1")
        attendre("relié") { a.versionCentrale.value == 4 && a.lien.value == Lien.CONNECTE }; Naval.creer(a, config); a.ecrire("article", "l", "nom" to "Lait")
        attendre("article") { c.docs.value[Cle("article", "l")] != null }; assertTrue(c.docs.value.deType(Naval.ORDRE).isEmpty())
    }

    @Test fun `le chrono est arrete par l ecran central`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val id = Naval.creer(c, config.copy(fin = FinNavale.CHRONO, minutes = 1))
        listOf(a, b).forEach { Naval.demander(it, OrdreNaval.Rejoindre(id)) }; attendre("inscrits") { c.partie(id)!!.joueurs.size == 2 }; Naval.demander(c, OrdreNaval.Lancer(id, 1))
        attendre("placement") { listOf(a, b).all { it.partie(id)?.phase == PhaseNavale.PLACEMENT } }
        a.placer(id, listOf(0, 1), listOf(12, 13)); b.placer(id, listOf(0, 1), listOf(24, 25)); attendre("combat") { c.partie(id)!!.phase == PhaseNavale.COMBAT }
        Naval.demander(c, OrdreNaval.Echeance(id)); assertEquals(PhaseNavale.COMBAT, c.partie(id)!!.phase); maintenant += 60_000
        Naval.demander(c, OrdreNaval.Echeance(id)); assertEquals(PhaseNavale.FINIE, c.partie(id)!!.phase)
    }
}
