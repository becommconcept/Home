package maison.jeux

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.jeux.commun.RegleJeu
import maison.jeux.commun.Salle
import maison.jeux.territoires.ActionTerritoires.Reprendre
import maison.jeux.territoires.ActionTerritoires.Valider
import maison.jeux.territoires.Bataille
import maison.jeux.territoires.Cartographe
import maison.jeux.territoires.Choc
import maison.jeux.territoires.ConfigTerritoires
import maison.jeux.territoires.FinTerritoires
import maison.jeux.territoires.OrdreTroupes
import maison.jeux.territoires.PartieTerritoires
import maison.jeux.territoires.PhaseTerritoires
import maison.jeux.territoires.PlanTerritoires
import maison.jeux.territoires.SecretTerritoires
import maison.jeux.territoires.Secteur
import maison.jeux.territoires.Territoires

class TerritoiresTest {
    private val hasard = Random(4)
    private fun salle(n: Int) = Salle("p", "ABCD", "1", 0, joueurs = (1..n).map { "$it" })
    private fun partie(n: Int, c: ConfigTerritoires = ConfigTerritoires()) = Territoires.commencer(Territoires.nouvelle(salle(n), c), 1_000, hasard)

    /** Secteurs en ligne ou en étoile, tous voisins, pour poser une situation précise. */
    private fun front(vararg s: Pair<String?, Int>, fin: FinTerritoires = FinTerritoires.ELIMINATION, joueurs: Int = 3) = PartieTerritoires(
        salle(joueurs), ConfigTerritoires(fin), PhaseTerritoires.ORDRES, 1, 1,
        s.mapIndexed { i, (m, t) -> Secteur("S$i", 0, 0, emptyList(), s.indices.filter { it != i }, m, t) }, secret = SecretTerritoires(),
    )
    /** Joue un tour. Les renforts vont dans le secteur `puits`, hors du combat étudié. */
    private fun PartieTerritoires.tour(vararg plans: Pair<String, List<OrdreTroupes>>, puits: Map<String, Int> = emptyMap()): PartieTerritoires {
        var p = this
        plans.forEach { (j, o) -> p = Territoires.jouer(p, j, Valider(PlanTerritoires(puits[j]?.let { mapOf(it to renforts(j)) }.orEmpty(), o)), 0, hasard) }
        return if (p.phase == PhaseTerritoires.ORDRES) Territoires.avancer(p, 0, hasard) else p
    }
    private fun o(de: Int, vers: Int, t: Int) = OrdreTroupes(de, vers, t)

    @Test fun `la carte convient de 2 a 6 joueurs`() = repeat(40) { graine ->
        (2..6).forEach { n ->
            val h = Random(graine); val carte = Cartographe.dessiner(Cartographe.taille(n), h); val d = Cartographe.departs(carte, n, h)
            assertEquals(Cartographe.taille(n), carte.size); assertEquals(carte.size, carte.map { it.nom }.toSet().size)
            carte.forEachIndexed { i, s -> assertTrue(s.voisins.size >= 2 && s.voisins.all { i in carte[it].voisins }); assertTrue(s.contour.all { it in 0..1000 }) }
            assertEquals(n, d.size); assertEquals(d.flatten().size, d.flatten().toSet().size); assertTrue(d.all { it.size == 2 && it[1] in carte[it[0]].voisins }, "graine $graine, $n joueurs : $d")
        }
    }

    @Test fun `l attaque doit etre strictement plus nombreuse`() {
        val p = front("1" to 9, "2" to 5, "2" to 1, "3" to 1)
        val gagne = p.tour("1" to listOf(o(0, 1, 6)), puits = mapOf("1" to 0, "2" to 2, "3" to 3))
        // Les renforts du joueur 2, qui n'a rien validé, vont à son secteur le moins gardé : le 2.
        assertEquals("1" to 1, gagne.secteurs[1].let { it.maitre to it.troupes })
        val tient = p.tour("1" to listOf(o(0, 1, 5)), puits = mapOf("1" to 0))
        assertEquals("2" to 1, tient.secteurs[1].let { it.maitre to it.troupes }); assertEquals(Bataille(1, "2", 5, mapOf("1" to 5), "2", 1), tient.rapport!!.batailles.single())
    }

    @Test fun `deux armees qui se croisent se heurtent d abord`() {
        val p = front("1" to 8, "2" to 6, "3" to 1).tour("1" to listOf(o(0, 1, 7)), "2" to listOf(o(1, 0, 4)), "3" to emptyList(), puits = mapOf("1" to 0, "2" to 1))
        assertEquals(listOf(Choc(0, 1, "1", "2", 7, 4)), p.rapport!!.chocs)
        // 7 contre 4 : il en arrive 3, contre 6 + 3 - 4 = 5 en garnison.
        assertEquals("2" to 2, p.secteurs[1].let { it.maitre to it.troupes }); assertEquals("1" to 4, p.secteurs[0].let { it.maitre to it.troupes })
    }

    @Test fun `les attaques simultanees s usent entre elles`() {
        val p = front("1" to 9, "2" to 9, "3" to 2, "3" to 1)
        val puits = mapOf("1" to 0, "2" to 1, "3" to 3)
        val inegal = p.tour("1" to listOf(o(0, 2, 8)), "2" to listOf(o(1, 2, 5)), "3" to emptyList(), puits = puits)
        assertEquals("1" to 1, inegal.secteurs[2].let { it.maitre to it.troupes }); assertTrue(inegal.rapport!!.batailles.single().melee)
        val egal = p.tour("1" to listOf(o(0, 2, 8)), "2" to listOf(o(1, 2, 8)), "3" to emptyList(), puits = puits)
        assertEquals("3" to 2, egal.secteurs[2].let { it.maitre to it.troupes })
    }

    @Test fun `trois joueurs peuvent echanger leurs secteurs en rond`() {
        val p = front("1" to 5, "2" to 5, "3" to 5).tour("1" to listOf(o(0, 1, 7)), "2" to listOf(o(1, 2, 7)), "3" to listOf(o(2, 0, 7)), puits = mapOf("1" to 0, "2" to 1, "3" to 2))
        assertEquals(listOf("3", "1", "2"), p.secteurs.map { it.maitre }); assertEquals(PhaseTerritoires.RESOLUTION, p.phase)
    }

    @Test fun `un plan impossible est refuse`() {
        val p = front("1" to 4, "1" to 1, "2" to 4, "3" to 4)
        fun refuse(plan: PlanTerritoires, qui: String = "1") { assertFailsWith<RegleJeu> { Territoires.jouer(p, qui, Valider(plan), 0, hasard) } }
        refuse(PlanTerritoires(mapOf(2 to 1))); refuse(PlanTerritoires(mapOf(0 to 4))); refuse(PlanTerritoires(mapOf(0 to -1))); refuse(PlanTerritoires(mapOf(99 to 1)))
        refuse(PlanTerritoires(mapOf(0 to Int.MAX_VALUE, 1 to Int.MAX_VALUE, 2 to 5)))
        refuse(PlanTerritoires(ordres = listOf(o(0, 2, 4)))); refuse(PlanTerritoires(ordres = listOf(o(0, 2, 3), o(0, 3, 1)))); refuse(PlanTerritoires(ordres = listOf(o(2, 0, 1)))); refuse(PlanTerritoires(ordres = listOf(o(0, 0, 1))))
        refuse(PlanTerritoires(ordres = listOf(o(0, 2, Int.MAX_VALUE), o(0, 3, Int.MAX_VALUE)))); refuse(PlanTerritoires(soutien = 0))
        val prete = Territoires.jouer(p, "1", Valider(PlanTerritoires(mapOf(0 to 3), listOf(o(0, 2, 6)))), 0, hasard)
        assertFailsWith<RegleJeu> { Territoires.jouer(prete, "1", Valider(PlanTerritoires()), 0, hasard) }
        assertEquals(emptySet(), Territoires.jouer(prete, "1", Reprendre, 0, hasard).let { assertNull(it.finTour); it.prets })
    }

    @Test fun `un joueur elimine soutient sans bloquer le tour`() {
        val p = front("1" to 9, "2" to 1, "3" to 1, null to 2).tour("1" to listOf(o(0, 1, 8)), "3" to emptyList(), puits = mapOf("3" to 2))
        assertEquals(listOf("2"), p.rapport!!.elimines); var q = Territoires.avancer(p, 0, hasard); assertEquals(listOf("1", "3"), q.attendus)
        assertFailsWith<RegleJeu> { Territoires.jouer(q, "2", Valider(PlanTerritoires(soutien = 3)), 0, hasard) }
        q = Territoires.jouer(q, "2", Valider(PlanTerritoires(soutien = 2)), 0, hasard); assertNull(q.finTour); val avant = q.secteurs[2].troupes
        q = q.tour("1" to emptyList(), "3" to emptyList(), puits = mapOf("3" to 2)); assertEquals(avant + 3 + Territoires.SOUTIEN, q.secteurs[2].troupes); assertEquals(mapOf("2" to 2), q.rapport!!.soutiens)
    }

    @Test fun `les trois fins de partie`() {
        val majorite = front("1" to 9, "1" to 1, null to 1, "2" to 1, "3" to 1, fin = FinTerritoires.MAJORITE).tour("1" to listOf(o(0, 2, 5)), puits = mapOf("1" to 0))
        assertEquals(PhaseTerritoires.FINIE to listOf("1"), majorite.phase to majorite.gagnants)
        val limite = front("1" to 9, "1" to 1, null to 1, "2" to 1, "2" to 1, fin = FinTerritoires.MAJORITE, joueurs = 2).copy(tour = 12).tour("1" to emptyList()); assertEquals(PhaseTerritoires.FINIE to listOf("1"), limite.phase to limite.gagnants)
        val dernier = front("1" to 9, "2" to 1, joueurs = 2).tour("1" to listOf(o(0, 1, 8)), "2" to emptyList()); assertEquals(listOf("1"), dernier.gagnants)
        val chrono = front("1" to 3, "2" to 4, "1" to 1, "2" to 1, fin = FinTerritoires.CHRONO).copy(finPartie = 500)
        assertEquals(500, chrono.echeance); assertEquals(listOf("2"), Territoires.sonner(chrono, 500, hasard).gagnants)
        assertEquals(listOf("1", "2"), Territoires.sonner(front("1" to 3, "2" to 3).copy(finPartie = 1), 5, hasard).gagnants)
    }

    @Test fun `un depart rend les secteurs neutres`() {
        val p = partie(3); val q = Territoires.partir(p, p.salle.quitter("1", true), "1", 0, hasard)
        assertEquals("2", q.createur); assertEquals(PhaseTerritoires.ORDRES, q.phase); assertTrue(q.siens("1").isEmpty()); assertEquals(p.secteurs.sumOf { it.troupes }, q.secteurs.sumOf { it.troupes })
        assertEquals(listOf("3"), Territoires.partir(q, q.salle.quitter("2", true), "2", 0, hasard).gagnants)
    }

    /** Des parties entières au hasard : jamais de secteur vide, jamais de troupe créée, et toujours une fin possible. */
    @Test fun `des parties au hasard restent coherentes`() {
        repeat(150) { graine ->
            val h = Random(graine); var p = Territoires.commencer(Territoires.nouvelle(salle(2 + graine % 5), ConfigTerritoires(FinTerritoires.entries[graine % 2])), 0, h)
            repeat(60) {
                if (p.phase == PhaseTerritoires.FINIE) return@repeat
                val avant = p.secteurs.sumOf { it.troupes }; val venus = p.enVie.sumOf(p::renforts)
                p.enVie.toList().forEach { j ->
                    if (p.phase != PhaseTerritoires.ORDRES || h.nextInt(12) == 0) return@forEach
                    val cible = p.siens(j).random(h); val ordres = p.siens(j).shuffled(h).take(4).mapNotNull { s ->
                        val libres = p.secteurs[s].troupes + (if (s == cible) p.renforts(j) else 0) - 1; if (libres < 1) null else o(s, p.secteurs[s].voisins.random(h), h.nextInt(1, libres + 1))
                    }
                    p = Territoires.jouer(p, j, Valider(PlanTerritoires(mapOf(cible to p.renforts(j)), ordres)), 0, h)
                }
                if (p.phase == PhaseTerritoires.ORDRES) p = Territoires.avancer(p, 0, h)
                assertTrue(p.secteurs.all { it.troupes >= 1 }); assertTrue(p.secteurs.sumOf { it.troupes } <= avant + venus + p.rapport!!.batailles.size)
                if (p.phase == PhaseTerritoires.RESOLUTION) p = Territoires.avancer(p, 0, h)
            }
            if (p.phase == PhaseTerritoires.FINIE) assertTrue(p.gagnants.isNotEmpty())
        }
    }

    /** Joueurs simples mais décidés : renforts au front, attaque du voisin le plus faible. Sert à régler le rythme du jeu. */
    @Test fun `la majorite est atteignable sans etre immediate`() = (2..4).forEach { n ->
        val tours = (1..40).map { graine ->
            val h = Random(graine); var p = Territoires.commencer(Territoires.nouvelle(salle(n), ConfigTerritoires(tours = 100)), 0, h)
            while (p.phase != PhaseTerritoires.FINIE && p.tour < 100) {
                for (j in p.enVie) if (p.phase == PhaseTerritoires.ORDRES) {
                    val front = p.siens(j).flatMap { s -> p.secteurs[s].voisins.filter { p.secteurs[it].maitre != j }.map { s to it } }.shuffled(h).sortedBy { (s, v) -> p.secteurs[v].troupes - p.secteurs[s].troupes }
                    val (s, v) = front.first(); val utiles = front.drop(1).filter { it.first != s && it.second != v && p.secteurs[it.first].troupes - 1 > p.secteurs[it.second].troupes }.distinctBy { it.first }.take(3)
                    p = Territoires.jouer(p, j, Valider(PlanTerritoires(mapOf(s to p.renforts(j)), (utiles + (s to v)).map { (a, b) -> o(a, b, p.secteurs[a].troupes - 1 + if (a == s) p.renforts(j) else 0) })), 0, h)
                }
                if (p.phase == PhaseTerritoires.RESOLUTION) p = Territoires.avancer(p, 0, h)
            }
            p.tour
        }.sorted()
        // Une partie équilibrée peut durer : d'où la limite de tours, vérifiée dans l'essai des fins de partie.
        assertTrue(tours[0] in 2..12, "$n joueurs : $tours")
    }
}
