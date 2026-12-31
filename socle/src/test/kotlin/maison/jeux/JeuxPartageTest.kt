package maison.jeux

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
import maison.jeux.bombe.ActionBombe
import maison.jeux.bombe.Bombe
import maison.jeux.bombe.Choix
import maison.jeux.bombe.ConfigBombe
import maison.jeux.bombe.Geste
import maison.jeux.bombe.PhaseBombe
import maison.jeux.commun.ArbitreSalle
import maison.jeux.commun.Demande
import maison.jeux.commun.Etape
import maison.jeux.commun.Jeu
import maison.jeux.commun.Scores
import maison.jeux.commun.Seance
import maison.jeux.territoires.ActionTerritoires
import maison.jeux.territoires.PhaseTerritoires
import maison.jeux.territoires.PlanTerritoires
import maison.jeux.territoires.Territoires
import maison.regles.ArbitreNaval
import maison.regles.Naval
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Cle
import maison.socle.Lien
import maison.socle.Noeud
import maison.socle.Telephone
import maison.socle.deType
import maison.socle.ecrire

/** Les jeux à travers la vraie liaison chiffrée : un écran central et ses téléphones. */
class JeuxPartageTest {
    private val base = Files.createTempDirectory("jeux").toFile()
    private val ouverts = mutableListOf<Noeud>()
    @Volatile private var maintenant = 1_000L
    @AfterTest fun ranger() { ouverts.forEach { it.fermer() }; base.deleteRecursively() }

    private fun central(port: Int = 0) = Central(File(base, "central"), port, arbitres = listOf(ArbitreNaval(Random(3)) { maintenant }, ArbitreSalle(Territoires, Random(3)) { maintenant }, ArbitreSalle(Bombe, Random(3)) { maintenant })).also(ouverts::add)
    private fun telephone(c: Central, profil: String): Telephone {
        val d = File(base, "tel$profil").apply { mkdirs() }; val port = c.port
        if (!Telephone.estInscrit(d)) Telephone.inscrire(d, Adresse("127.0.0.1", port), profil, c.inviter().affiche)
        return Telephone(d) { listOf(Adresse("127.0.0.1", port)) }.also { it.utiliser(profil); ouverts += it }
    }
    private fun attendre(quoi: String, ok: () -> Boolean) {
        val fin = System.currentTimeMillis() + 8_000
        while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long : $quoi" }; Thread.sleep(10) }
    }
    private fun <P : Seance> Jeu<P>.chez(n: Noeud, id: String) = partie(n.docs.value, id)
    private fun recus(vararg t: Telephone) = attendre("reçus") { t.all { it.enAttente == 0 && it.lien.value == Lien.CONNECTE } }
    private fun <P : Seance> lancer(jeu: Jeu<P>, c: Central, vararg t: Telephone): String {
        val id = jeu.creer(t[0]); attendre("créée") { t.all { jeu.chez(it, id) != null } }
        t.drop(1).forEach { jeu.rejoindre(it, jeu.chez(it, id)!!) }; attendre("inscrits") { jeu.chez(c, id)!!.inscrits.size == t.size && jeu.chez(t[0], id)!!.inscrits.size == t.size }
        jeu.lancer(t[0], jeu.chez(t[0], id)!!); attendre("lancée") { t.all { jeu.chez(it, id)?.etape == Etape.EN_COURS } }; return id
    }
    private fun Telephone.agir(id: String, g: Geste, zone: Int? = null) = Bombe.agir(this, Bombe.chez(this, id)!!, ActionBombe.Agir(Choix(g, zone)))
    private fun Telephone.valider(id: String, plan: PlanTerritoires = PlanTerritoires()) = Territoires.agir(this, Territoires.chez(this, id)!!, ActionTerritoires.Valider(plan))
    private fun disque(profil: String) = File(base, "tel$profil").walk().filter { it.isFile }.joinToString { it.readText() }

    @Test fun `aucun telephone ne recoit le secret des autres`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val t = telephone(c, "3")
        val bombe = lancer(Bombe, c, a, b); val terre = lancer(Territoires, c, a, b)
        a.agir(bombe, Geste.BOMBE, 4); val mien = Territoires.chez(a, terre)!!.siens("1")[0]; a.valider(terre, PlanTerritoires(mapOf(mien to 3)))
        attendre("prêts") { listOf(a, b, t).all { Bombe.chez(it, bombe)?.prets?.contains("1") == true && Territoires.chez(it, terre)?.prets?.contains("1") == true } }; recus(a, b)
        assertEquals(Choix(Geste.BOMBE, 4), Bombe.vue(a.docs.value, Bombe.chez(a, bombe)!!, "1")!!.choix); assertEquals(mapOf(mien to 3), Territoires.vue(a.docs.value, Territoires.chez(a, terre)!!, "1")!!.plan!!.renforts)
        b.agir(bombe, Geste.OBSERVER); attendre("résolue") { Bombe.chez(b, bombe)!!.phase == PhaseBombe.RESOLUTION && Bombe.chez(t, bombe)!!.phase == PhaseBombe.RESOLUTION }
        attendre("l'auteur suit son engin") { Bombe.vue(a.docs.value, Bombe.chez(a, bombe)!!, "1")!!.engins.singleOrNull()?.zone == 4 }
        listOf(b to "2", t to "3").forEach { (n, moi) ->
            assertNull(Bombe.chez(n, bombe)!!.secret); assertNull(Territoires.chez(n, terre)!!.secret)
            listOf(Bombe, Territoires).forEach { j -> assertTrue(n.docs.value.deType(j.secret).isEmpty()); assertTrue(n.docs.value.deType(j.prive).all { it.id.endsWith(".$moi") }) }
            val d = disque(moi); assertFalse("_secret" in d); assertFalse("$bombe.1" in d || "$terre.1" in d); assertFalse("auteur" in d || "BOMBE" in d || "\"renforts\"" in d, moi)
        }
    }

    @Test fun `un telephone ne peut ni tricher ni diriger la partie d un autre`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val t = telephone(c, "3")
        listOf(Bombe, Territoires).forEach { j ->
            @Suppress("UNCHECKED_CAST") val jeu = j as Jeu<Seance>; val id = lancer(jeu, c, a, b); val avant = c.docs.value[Cle(jeu.type, id)]; val p = jeu.chez(b, id)!!
            b.ecrire(jeu.type, id, "contenu" to null); b.ecrire(jeu.prive, "$id.1", "contenu" to null); b.ecrire(jeu.secret, id, "contenu" to null); b.ecrire(jeu.ordre, "x$id", "contenu" to "illisible")
            jeu.supprimer(t, p); jeu.recommencer(b, p); jeu.quitter(b, p, "1"); jeu.passer(b, p); jeu.sonner(b, id); jeu.rejoindre(t, p); recus(b, t)
            assertEquals(avant, c.docs.value[Cle(jeu.type, id)]); assertTrue(c.docs.value.deType(jeu.ordre).isEmpty())
        }
        // Une personne qui n'est pas inscrite, ou une action d'un autre tour, ne compte pas.
        val id = Bombe.parties(c.docs.value)[0].id; val p = Bombe.chez(c, id)!!
        t.agir(id, Geste.OBSERVER); Bombe.demander(b, Demande.Jouer(id, p.version, p.coup + 1, maison.socle.json.parseToJsonElement("""{"type":"agir","choix":{"geste":"OBSERVER"}}"""))); recus(b, t); assertTrue(Bombe.chez(c, id)!!.prets.isEmpty())
    }

    @Test fun `des parties de trois jeux avancent ensemble sans se melanger`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2")
        val b1 = lancer(Bombe, c, a, b); val d = telephone(c, "3"); val b2 = lancer(Bombe, c, b, a, d); val t1 = lancer(Territoires, c, a, b); val n1 = Naval.creer(a); attendre("navale") { Naval.chez(b, n1) != null }
        assertEquals(2, Bombe.parties(c.docs.value).map { it.code }.toSet().size)
        a.agir(b1, Geste.LEURRE, 1); recus(a); assertEquals(setOf("1"), Bombe.chez(c, b1)!!.prets); assertTrue(Bombe.chez(c, b2)!!.prets.isEmpty()); assertTrue(Territoires.chez(c, t1)!!.prets.isEmpty())
        Bombe.recommencer(c, Bombe.chez(c, b1)!!); attendre("version") { Bombe.chez(a, b1)!!.version == 3 && Bombe.chez(b, b1)!!.version == 3 }
        val neuve = Bombe.chez(a, b1)!!; assertTrue(neuve.prets.isEmpty() && neuve.manche == 1 && neuve.finTour == null); assertEquals(listOf("1", "2"), neuve.inscrits)
        attendre("privé purgé") { Bombe.vue(a.docs.value, neuve, "1")?.let { it.choix == null && it.engins.isEmpty() && it.carnet.isEmpty() } == true }; assertEquals(2, Bombe.chez(c, b2)!!.version)
        Bombe.supprimer(a, neuve); attendre("supprimée") { Bombe.chez(a, b1) == null && Bombe.chez(b, b1) == null }
        assertNotNull(Bombe.chez(b, b2)); assertNotNull(Territoires.chez(b, t1)); assertNotNull(Naval.chez(b, n1)); assertTrue(c.docs.value.values.filter { b1 in it.id && it.type != Scores.TYPE }.all { it.supprime && it.champs.isEmpty() })
        // Une demande tardive ne fait pas renaître la partie.
        Bombe.demander(b, Demande.Creer(b1, maison.socle.json.encodeToJsonElement(ConfigBombe.serializer(), ConfigBombe()))); Bombe.rejoindre(b, neuve); recus(b); assertNull(Bombe.chez(c, b1))
    }

    @Test fun `une action d avant le recommencement est ignoree`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val id = lancer(Territoires, c, a, b); val vieille = Territoires.chez(a, id)!!
        Territoires.recommencer(a, vieille); attendre("version") { Territoires.chez(b, id)!!.version == vieille.version + 1 && Territoires.chez(a, id)!!.version == vieille.version + 1 }
        Territoires.agir(b, vieille, ActionTerritoires.Valider(PlanTerritoires())); Territoires.recommencer(a, vieille); recus(a, b)
        assertTrue(Territoires.chez(c, id)!!.prets.isEmpty()); assertEquals(vieille.version + 1, Territoires.chez(c, id)!!.version)
    }

    @Test fun `la partie survit a une coupure et a un redemarrage de l ecran central`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val id = lancer(Territoires, c, a, b)
        a.valider(id); attendre("prêt") { "1" in Territoires.chez(b, id)!!.prets && Territoires.vue(a.docs.value, Territoires.chez(a, id)!!, "1")?.plan != null }
        val port = c.port; c.fermer(); attendre("coupé") { b.lien.value == Lien.CHERCHE }; b.valider(id); assertTrue(Territoires.enRoute(b.docs.value, id))
        // Le téléphone de 1 redémarre : il retrouve ses ordres.
        a.fermer(); val d = central(port); val a2 = telephone(d, "1"); assertNotNull(Territoires.vue(a2.docs.value, Territoires.chez(a2, id)!!, "1")!!.plan)
        attendre("résolue") { b.reessayer(); a2.reessayer(); listOf(a2, b).all { Territoires.chez(it, id)!!.phase == PhaseTerritoires.RESOLUTION } && !Territoires.enRoute(b.docs.value, id) }
    }

    @Test fun `l ecran central avance seul a l echeance`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); val id = lancer(Bombe, c, a, b)
        assertNull(Bombe.chez(c, id)!!.echeance); a.agir(id, Geste.OBSERVER); attendre("compte à rebours") { Bombe.chez(b, id)!!.echeance == maintenant + 60_000 }
        Bombe.sonner(c, id); assertEquals(PhaseBombe.ACTIONS, Bombe.chez(c, id)!!.phase); maintenant += 60_000
        Bombe.sonner(c, id); assertEquals(PhaseBombe.RESOLUTION, Bombe.chez(c, id)!!.phase); maintenant = Bombe.chez(c, id)!!.echeance!!; Bombe.sonner(c, id); assertEquals(2, Bombe.chez(c, id)!!.manche)
        assertNull(Bombe.chez(c, id)!!.echeance, "une partie abandonnée ne tourne pas seule")
    }

    @Test fun `le salon suit les arrivees, les departs et les reglages`() {
        val c = central(); val t = (1..3).map { telephone(c, "$it") }; val id = Bombe.creer(c, ConfigBombe(manches = 6)); attendre("créée") { t.all { Bombe.chez(it, id) != null } }
        fun p() = Bombe.chez(c, id)!!
        assertNull(p().createur); Bombe.lancer(c, p()); assertEquals(Etape.SALON, p().etape); t.forEach { Bombe.rejoindre(it, p()) }; attendre("trois") { p().inscrits.size == 3 }
        Bombe.regler(c, p(), ConfigBombe(manches = 99)); assertEquals(6, p().config.manches); Bombe.regler(t[0], p(), ConfigBombe(manches = 12)); recus(t[0]); assertEquals(6, p().config.manches)
        Bombe.quitter(c, p(), "2"); assertEquals(setOf("1", "3"), p().inscrits.toSet()); Bombe.lancer(c, p()); assertEquals(Etape.EN_COURS to 6, p().etape to p().config.manches)
        Bombe.quitter(c, p(), "1"); assertEquals(Etape.FINIE, p().etape); Bombe.recommencer(c, p()); assertEquals(Etape.SALON to listOf("3"), p().etape to p().inscrits)
    }

    @Test fun `un ecran central trop ancien ne recoit pas les secrets`() {
        val c = Central(File(base, "central"), 0, version = 5, arbitres = listOf(ArbitreNaval())).also(ouverts::add); val a = telephone(c, "1"); attendre("relié") { a.versionCentrale.value == 5 }
        val id = Bombe.creer(a); val n = Naval.creer(a); attendre("navale") { Naval.chez(a, n) != null }; assertTrue(c.docs.value.deType(Bombe.ordre).isEmpty()); assertTrue(Bombe.enRoute(a.docs.value, id))
    }
}
