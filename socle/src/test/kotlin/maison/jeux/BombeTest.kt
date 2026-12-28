package maison.jeux

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.jeux.bombe.ActionBombe.Agir
import maison.jeux.bombe.ActionBombe.Reprendre
import maison.jeux.bombe.ActionBombe.Voter
import maison.jeux.bombe.Bombe
import maison.jeux.bombe.Choix
import maison.jeux.bombe.ConfigBombe
import maison.jeux.bombe.Geste
import maison.jeux.bombe.Indice
import maison.jeux.bombe.Issue
import maison.jeux.bombe.PartieBombe
import maison.jeux.bombe.PhaseBombe
import maison.jeux.commun.RegleJeu
import maison.jeux.commun.Salle
import maison.socle.json

class BombeTest {
    private val hasard = Random(4)
    private fun partie(n: Int, c: ConfigBombe = ConfigBombe(), h: Random = hasard) = Bombe.commencer(Bombe.nouvelle(Salle("p", "ABCD", "1", 0, joueurs = (1..n).map { "$it" }), c), 0, h)
    private fun PartieBombe.agir(qui: String, g: Geste, zone: Int? = null) = Bombe.jouer(this, qui, Agir(Choix(g, zone)), 0, hasard)
    /** Joue une manche : ceux qui ne sont pas cités observent. S'arrête au premier vote ou à la manche suivante. */
    private fun PartieBombe.manche(vararg c: Triple<String, Geste, Int>): PartieBombe {
        var p = this; c.forEach { (j, g, z) -> p = p.agir(j, g, z) }
        if (p.phase == PhaseBombe.ACTIONS) p = Bombe.avancer(p, 0, hasard)
        assertEquals(PhaseBombe.RESOLUTION, p.phase); return Bombe.avancer(p, 0, hasard)
    }
    private fun PartieBombe.voter(vararg v: Pair<String, String?>) = v.fold(this) { p, (j, a) -> Bombe.jouer(p, j, Voter(a), 0, hasard) }
    private fun PartieBombe.vue(j: String) = Bombe.vue(this, j)

    @Test fun `la bombe explose apres sa meche et l auteur garde le secret jusqu au verdict`() {
        var p = partie(4).manche(Triple("1", Geste.BOMBE, 0)); assertEquals(listOf(3), p.zones[0].minuteries); assertEquals(1, p.vue("1").stock!!.bombes)
        p = p.manche(); assertEquals(listOf(2), p.zones[0].minuteries); p = p.manche().manche()
        assertEquals(PhaseBombe.VOTE to 0, p.phase to p.enquete); assertTrue(p.zones[0].ruine); assertFalse("auteur" in json.encodeToString(PartieBombe.serializer(), Bombe.masquer(p)))
        assertFailsWith<RegleJeu> { p.voter("2" to "2") }
        p = p.voter("1" to "3", "2" to "1", "3" to "1"); assertFailsWith<RegleJeu> { p.voter("2" to "3") }; p = p.voter("4" to "2")
        assertEquals(PhaseBombe.VERDICT, p.phase); assertTrue(p.verdict!!.demasque); assertEquals(mapOf("1" to 0, "2" to 2, "3" to 2, "4" to -1), p.points)
        p = Bombe.avancer(p, 0, hasard); assertEquals(PhaseBombe.ACTIONS to 5, p.phase to p.manche); assertFailsWith<RegleJeu> { p.agir("2", Geste.SCANNER, 0) }
    }

    @Test fun `un auteur qui n est pas demasque marque`() {
        var p = partie(3).manche(Triple("1", Geste.BOMBE, 0)).manche().manche().manche().voter("1" to null, "2" to "1", "3" to "2")
        // Une accusation juste sur deux ne suffit pas : il en faut plus de la moitié.
        assertFalse(p.verdict!!.demasque); assertEquals(mapOf("1" to 3, "2" to 2, "3" to -1), p.points)
        p = partie(3).manche(Triple("1", Geste.BOMBE, 0)).manche().manche().manche().voter("2" to "1"); p = Bombe.sonner(p, 0, hasard); assertEquals(mapOf("1" to 3, "2" to 2, "3" to 0), p.points)
    }

    @Test fun `le leurre ressemble a une bombe jusqu au bout`() {
        val c = ConfigBombe(); val a = partie(4, c, Random(1)).manche(Triple("1", Geste.BOMBE, 0)); val b = partie(4, c, Random(1)).manche(Triple("1", Geste.LEURRE, 0))
        assertEquals(a.zones, b.zones); assertEquals(a.indices.map { it.indice }, b.indices.map { it.indice })
        val fin = b.manche().manche().manche(); assertEquals(PhaseBombe.ACTIONS, fin.phase); assertEquals(Indice.LEURRE_ETEINT, fin.indices.single().indice); assertFalse(fin.zones[0].ruine)
    }

    @Test fun `desamorcer a temps ou tomber dans le piege`() {
        var p = partie(4).manche(Triple("1", Geste.BOMBE, 0), Triple("2", Geste.LEURRE, 1)).manche().manche(); assertEquals(listOf(1), p.zones[0].minuteries)
        p = p.manche(Triple("3", Geste.DESAMORCER, 0), Triple("4", Geste.DESAMORCER, 1)); assertEquals(PhaseBombe.ACTIONS, p.phase); assertFalse(p.zones[0].ruine); assertTrue(p.zones[0].minuteries.isEmpty())
        assertEquals(listOf(Indice.DESAMORCAGE to 0, Indice.FAUSSE_ALERTE to 1), p.indices.map { it.indice to it.zone })
        assertEquals(listOf(0, 1, 2, -1), (1..4).map { p.vue("$it").discrets }); assertTrue(p.points.values.all { it == 0 }, "les points publics ne trahissent personne")
        assertEquals(Issue.PIEGE, p.vue("4").carnet.single().issue); assertEquals(1, p.vue("4").stock!!.desamorcages)
    }

    @Test fun `le scanner laisse un doute, toujours le meme`() {
        var p = partie(5).manche(Triple("1", Geste.BOMBE, 0)); repeat(2) { p = p.manche(Triple("2", Geste.SCANNER, 0), Triple("1", Geste.SCANNER, 0)) }
        val vus = p.vue("2").carnet.map { it.trouvailles.single() }; assertTrue(vus.all { it.bombe && it.suspects.size == 2 && "1" in it.suspects && "2" !in it.suspects }); assertEquals(vus[0].suspects, vus[1].suspects)
        assertEquals(listOf("1"), p.vue("1").carnet[0].trouvailles.single().suspects); assertEquals(Indice.SCANNERS to 2, p.indices[0].let { it.indice to it.nombre }); assertTrue(p.vue("3").carnet.isEmpty())
    }

    @Test fun `le temoin cite trois noms dont l auteur, et jamais a moins de quatre suspects`() {
        repeat(20) { val p = Bombe.avancer(partie(4).agir("1", Geste.LEURRE, 2), 0, hasard); val t = p.indices.single(); assertEquals(Indice.TEMOIN, t.indice); assertEquals(3, t.suspects.toSet().size); assertTrue("1" in t.suspects); assertEquals(t.suspects.sorted(), t.suspects) }
        assertTrue(Bombe.avancer(partie(3).agir("1", Geste.LEURRE, 2), 0, hasard).indices.isEmpty())
    }

    @Test fun `les quotas et le calendrier sont respectes`() {
        var p = partie(3, ConfigBombe(manches = 6, bombes = 1)); p = p.agir("1", Geste.BOMBE, 0); assertFailsWith<RegleJeu> { p.agir("1", Geste.LEURRE, 1) }
        p = Bombe.jouer(p, "1", Reprendre, 0, hasard); assertNull(p.finTour); assertEquals(1, p.vue("1").stock!!.bombes); p = p.manche(Triple("1", Geste.BOMBE, 0))
        assertFailsWith<RegleJeu> { p.agir("1", Geste.BOMBE, 1) }; assertFailsWith<RegleJeu> { p.agir("1", Geste.SCANNER) }; assertFailsWith<RegleJeu> { p.agir("1", Geste.SCANNER, 9) }; assertFailsWith<RegleJeu> { p.agir("1", Geste.OBSERVER, 1) }
        p = p.manche().manche(); assertEquals(4, p.manche); assertFalse(p.poseUtile); assertFailsWith<RegleJeu> { p.agir("2", Geste.BOMBE, 1) }
    }

    @Test fun `une explosion emporte les autres engins et rend celui qu on voulait poser`() {
        var p = partie(4, ConfigBombe(manches = 9)).manche(Triple("1", Geste.BOMBE, 0)).manche(Triple("2", Geste.BOMBE, 0)).manche(); assertEquals(listOf(1, 2), p.zones[0].minuteries)
        p = p.manche(Triple("3", Geste.BOMBE, 0)); assertEquals(PhaseBombe.VOTE, p.phase); assertTrue(p.zones[0].minuteries.isEmpty()); assertTrue(p.vue("2").engins.isEmpty())
        assertEquals(2, p.vue("3").stock!!.bombes); assertEquals(Issue.POSE_MANQUEE, p.vue("3").carnet.single().issue)
    }

    @Test fun `deux explosions donnent deux votes`() {
        var p = partie(3).manche(Triple("1", Geste.BOMBE, 4), Triple("2", Geste.BOMBE, 2)).manche().manche().manche(); assertEquals(2, p.enquete)
        p = Bombe.avancer(Bombe.avancer(p, 0, hasard), 0, hasard); assertEquals(PhaseBombe.VOTE to 4, p.phase to p.enquete); p = Bombe.avancer(Bombe.avancer(p, 0, hasard), 0, hasard); assertEquals(PhaseBombe.ACTIONS, p.phase)
    }

    @Test fun `a deux, un inconnu joue sans voter ni gagner`() {
        val p = partie(2); assertTrue(p.inconnu); assertEquals(listOf("1", "2", Bombe.INCONNU), p.suspects); assertEquals(listOf("1", "2"), p.attendus)
        var poses = 0; repeat(30) { g -> var q = partie(2, h = Random(g)); while (q.phase != PhaseBombe.FINIE) q = Bombe.avancer(q, 0, hasard); poses += q.bilan.size; assertTrue(q.bilan.all { it.auteur == Bombe.INCONNU }); assertFalse(Bombe.INCONNU in q.gagnants || Bombe.INCONNU in q.points) }
        assertTrue(poses > 60)
    }

    @Test fun `un depart ne trahit pas ses engins et ne bloque personne`() {
        var p = partie(3).manche(Triple("1", Geste.BOMBE, 0)).agir("2", Geste.OBSERVER).agir("3", Geste.OBSERVER)
        p = Bombe.partir(p, p.salle.quitter("1", true), "1", 0, hasard); assertEquals(PhaseBombe.RESOLUTION, p.phase); assertEquals(listOf(2), p.zones[0].minuteries); assertEquals("2", p.createur)
        p = Bombe.partir(p, p.salle.quitter("2", true), "2", 0, hasard); assertEquals(PhaseBombe.FINIE to listOf("3"), p.phase to p.gagnants)
    }

    @Test fun `des parties au hasard vont au bout sans rien laisser voir`() = repeat(150) { graine ->
        val h = Random(graine); var p = partie(2 + graine % 5, h = h); var garde = 0
        while (p.phase != PhaseBombe.FINIE) {
            check(garde++ < 200); val public = json.encodeToString(PartieBombe.serializer(), Bombe.masquer(p))
            assertFalse("\"secret\"" in public || "\"numero\"" in public); if (p.phase != PhaseBombe.VERDICT) assertFalse("auteur" in public)
            val coup = p.coup
            for (j in p.attendus) if (p.coup == coup && h.nextInt(10) > 0) p = if (p.phase == PhaseBombe.VOTE) Bombe.jouer(p, j, Voter((p.suspects - j).random(h)), 0, h) else {
                val s = p.vue(j).stock!!; val g = Geste.entries.filter { Bombe.empeche(p, s, it) == null }.random(h); val z = p.zones.indices.filter { !p.zones[it].ruine }.randomOrNull(h)
                Bombe.jouer(p, j, Agir(if (g == Geste.OBSERVER || z == null) Choix(Geste.OBSERVER) else Choix(g, z)), 0, h)
            }
            if (p.coup == coup) p = Bombe.avancer(p, 0, h)
        }
        assertNull(p.secret); assertTrue(p.gagnants.isNotEmpty()); p.presents.forEach { j -> assertTrue(p.bilan.count { it.auteur == j && it.bombe } <= 2) }; assertNotNull(p.points)
    }
}
