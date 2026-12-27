package maison.regles

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavalTest {
    private val hasard = Random(7)
    private val petite = ConfigNavale(flotte = listOf(2, 2))

    private fun placement(n: Int, config: ConfigNavale = petite): PartieNavale {
        var p = MoteurNaval.creer("p", "1", config, emptySet(), 0, hasard)
        (2..n).forEach { p = MoteurNaval.rejoindre(p, "$it") }
        return MoteurNaval.lancer(p, hasard).copy(recifs = setOf(90))
    }

    /** Cases d'un navire horizontal. */
    private fun h(p: PartieNavale, x: Int, y: Int, longueur: Int = 2) = MoteurNaval.cases(y * p.taille + x, longueur, false, p.taille)!!
    private fun PartieNavale.pose(qui: String, vararg flotte: List<Int>, quand: Long = 1) = MoteurNaval.placer(this, qui, flotte.toList(), quand, hasard)
    private fun PartieNavale.ordre(vararg o: String) = copy(ordre = o.toList())
    private fun PartieNavale.tir(case: Int) = MoteurNaval.tirer(this, actif!!, case, 5)
    /** Case vide pour perdre un tour. */
    private fun PartieNavale.vide() = tir((0 until taille * taille).last { ciblable(it) && occupants(it).isEmpty() })

    @Test fun `la grille suit le nombre de joueurs`() {
        assertEquals(listOf(12, 12, 15, 15, 15), (2..6).map { placement(it).taille })
        val six = placement(6); assertFailsWith<RegleNavale> { MoteurNaval.rejoindre(six.copy(phase = PhaseNavale.SALON), "7") }
        assertFailsWith<RegleNavale> { MoteurNaval.lancer(MoteurNaval.creer("p", "1", petite, emptySet(), 0, hasard), hasard) }
        repeat(50) { i ->
            val p = MoteurNaval.recommencer(six, Random(i)); assertTrue(p.recifs.size in 2..4); assertTrue(p.recifs.all { p.secteur(it) == null })
            assertEquals(setOf(null, 0, 1, 2, 3, 4, 5), (0 until 225).map(p::secteur).toSet())
        }
        assertEquals("A1", six.nom(0)); assertEquals("O15", six.nom(224))
    }

    @Test fun `deux joueurs se superposent et le troisieme est refuse d un bloc`() {
        val p = placement(3); val c = h(p, 0, 0)
        val deux = p.pose("1", c, h(p, 0, 5)).pose("2", c, h(p, 5, 5)); assertEquals(listOf("1", "2"), deux.occupants(0).map { it.joueur })
        val refus = assertFailsWith<RegleNavale> { deux.pose("3", h(p, 8, 8), h(p, 1, 0)) }
        assertEquals("Zone saturée", refus.message); assertEquals(1, refus.navire); assertTrue(deux.navires.none { it.joueur == "3" })
        assertEquals(PhaseNavale.COMBAT, deux.pose("3", h(p, 8, 8), h(p, 2, 0)).phase)
        // Sans superposition, le deuxième est déjà refusé.
        val seul = placement(2, petite.copy(couches = 1)); assertFailsWith<RegleNavale> { seul.pose("1", c, h(p, 0, 5)).pose("2", c, h(p, 5, 5)) }
    }

    @Test fun `un placement impossible est refuse`() {
        val p = placement(2); val bon = h(p, 0, 0)
        listOf(
            listOf(bon), listOf(bon, h(p, 1, 0)), listOf(bon, listOf(90, 91)), listOf(bon, listOf(11, 12)), listOf(bon, listOf(30, 32)),
            listOf(bon, listOf(-1, 0)), listOf(bon, listOf(143, 155)), listOf(bon, listOf(20, 20)), listOf(bon, h(p, 3, 3, 3)),
        ).forEach { f -> assertFailsWith<RegleNavale>("$f") { p.pose("1", *f.toTypedArray()) } }
        assertFailsWith<RegleNavale> { p.pose("9", bon, h(p, 0, 5)) }
        repeat(200) { val f = MoteurNaval.flotteAuHasard(12, p.recifs, ConfigNavale().flotte, Random(it)); assertEquals(11, f.flatten().toSet().size); assertTrue(f.all { c -> MoteurNaval.droit(c, 12) } && f.flatten().none { c -> c in p.recifs }) }
    }

    @Test fun `l onde de choc touche tous les navires de la case`() {
        val p = placement(3); val c = h(p, 0, 0)
        var q = p.pose("1", c, h(p, 0, 5)).pose("2", c, h(p, 5, 5)).pose("3", h(p, 8, 8), h(p, 8, 9)).ordre("3", "1", "2").tir(0)
        assertEquals(2, q.tirs.last().touches); assertTrue(q.tirs.last().a.isEmpty(), "le brouillard cache les propriétaires"); assertEquals("3", q.actif)
        assertFailsWith<RegleNavale> { q.tir(0) }; assertFailsWith<RegleNavale> { q.tir(90) }
        q = q.tir(1); assertEquals(setOf("1", "2"), q.tirs.last().coules.map { it.joueur }.toSet()); assertEquals(2 + 2 + 6, q.joueur("3")!!.score)
        // Deux tirs réussis au plus par tour.
        assertEquals("1", q.actif); assertEquals(1, q.aFlot("1"))
    }

    @Test fun `par anciennete le tir ne touche que le plus ancien`() {
        val p = placement(2, petite.copy(superposition = Superposition.ANCIENNETE, brouillard = false)); val c = h(p, 0, 0)
        var q = p.pose("2", c, h(p, 0, 5), quand = 10).pose("1", c, h(p, 5, 5), quand = 20).ordre("1", "2").tir(0)
        assertEquals(listOf("2"), q.tirs.last().a); assertTrue(q.ciblable(0)); q = q.tir(0); assertEquals(listOf("1"), q.tirs.last().a); assertFalse(q.ciblable(0))
        q = q.vide(); assertFalse(q.ciblable(q.tirs.last().case))
    }

    @Test fun `a l eau le tour passe et la manche avance apres le dernier`() {
        val p = placement(2); var q = p.pose("1", h(p, 0, 0), h(p, 0, 1)).pose("2", h(p, 5, 5), h(p, 5, 6)).ordre("1", "2")
        q = q.vide(); assertEquals("2" to 1, q.actif to q.manche); q = q.vide(); assertEquals("1" to 2, q.actif to q.manche)
        q = q.tir(5 * 12 + 6); assertEquals("1", q.actif); q = q.vide(); assertEquals("2", q.actif)
        val passe = MoteurNaval.passer(q); assertEquals("1", passe.actif); assertEquals(q.coup + 1, passe.coup)
        assertFailsWith<RegleNavale> { MoteurNaval.tirer(passe, "2", 3, 5) }
    }

    @Test fun `un joueur coule devient spectateur avec un signal par manche`() {
        val p = placement(3); var q = p.pose("1", h(p, 0, 0), h(p, 0, 1)).pose("2", h(p, 5, 0), h(p, 5, 1)).pose("3", h(p, 8, 8), h(p, 8, 9)).ordre("1", "2", "3")
        assertFailsWith<RegleNavale> { MoteurNaval.signaler(q, "2", 4, null, 5) }
        q = q.tir(5).tir(6).vide().vide().tir(17).tir(18); assertTrue(q.elimine("2")); assertEquals("3", q.actif)
        q = MoteurNaval.signaler(q, "2", 4, null, 5); assertFailsWith<RegleNavale> { MoteurNaval.signaler(q, "2", null, "👏", 5) }
        assertFailsWith<RegleNavale> { MoteurNaval.signaler(q.copy(manche = 9), "2", null, "texte", 5) }
        q = q.vide(); assertEquals("1", q.actif); q = MoteurNaval.signaler(q, "2", null, "👏", 6); assertEquals(2, q.signaux.size)
        // Il ne reste que le premier : partie gagnée.
        q = q.tir(8 * 12 + 8).tir(8 * 12 + 9).vide().tir(9 * 12 + 8).tir(9 * 12 + 9); assertEquals(PhaseNavale.FINIE, q.phase); assertEquals(listOf("1"), q.gagnants)
    }

    @Test fun `les derniers navires coules ensemble donnent une partie nulle`() {
        val c = ConfigNavale(flotte = listOf(2)); val p = placement(2, c)
        val q = p.pose("1", h(p, 0, 0)).pose("2", h(p, 0, 0)).ordre("1", "2").tir(0).tir(1)
        assertEquals(PhaseNavale.FINIE, q.phase); assertTrue(q.gagnants.isEmpty())
    }

    @Test fun `au score la partie s arrete a la manche ou a l heure prevue`() {
        fun prete(c: ConfigNavale) = placement(2, c).let { p -> p.pose("1", h(p, 0, 0), h(p, 0, 1)).pose("2", h(p, 5, 5), h(p, 5, 6), quand = 1000).ordre("1", "2") }
        val q = prete(petite.copy(fin = FinNavale.SCORE, manches = 1)).tir(65).vide().vide()
        assertEquals(PhaseNavale.FINIE, q.phase); assertEquals(listOf("1"), q.gagnants)
        val r = prete(petite.copy(fin = FinNavale.CHRONO, minutes = 1)); assertEquals(61_000, r.finPrevue)
        assertEquals(r, MoteurNaval.echeance(r, 60_999)); assertEquals(listOf("1", "2"), MoteurNaval.echeance(r, 61_000).gagnants)
        // Couler son propre navire coûte plus que ses touches n'ont rapporté.
        assertEquals(2 - 8, prete(petite).tir(0).tir(1).joueur("1")!!.score)
    }

    @Test fun `la partie masquee ne montre que les epaves`() {
        val p = placement(2); var q = p.pose("1", h(p, 0, 0), h(p, 0, 1)); assertTrue(q.masquee().navires.isEmpty())
        q = q.pose("2", h(p, 5, 0), h(p, 5, 1)).ordre("1", "2").tir(5); assertTrue(q.masquee().navires.isEmpty())
        q = q.tir(6); assertEquals(listOf(listOf(5, 6)), q.masquee().navires.map { it.cases }); assertEquals(q.aFlot("2"), q.masquee().aFlot("2"))
    }

    @Test fun `recommencer garde les joueurs et efface tout le reste`() {
        val p = placement(4); val q = p.pose("1", h(p, 0, 0), h(p, 0, 1)); val r = MoteurNaval.recommencer(q, hasard)
        assertEquals(q.version + 1, r.version); assertEquals(PhaseNavale.PLACEMENT, r.phase); assertEquals(q.joueurs.map { it.id }, r.joueurs.map { it.id }); assertEquals(q.config, r.config); assertEquals(q.code, r.code)
        assertTrue(r.navires.isEmpty() && r.tirs.isEmpty() && r.joueurs.none { it.pret } && r.ordre.isEmpty())
    }

    @Test fun `un depart ne bloque pas la partie`() {
        val p = placement(4); val q = MoteurNaval.quitter(p, "1", 9, hasard)!!; assertEquals(12, q.taille); assertNotEquals(p.version, q.version); assertEquals("2", q.createur)
        assertNull(MoteurNaval.quitter(MoteurNaval.creer("p", "1", petite, emptySet(), 0, hasard), "1", 9, hasard))
        val t = placement(3).let { it.pose("1", h(it, 0, 0), h(it, 0, 1)).pose("2", h(it, 5, 0), h(it, 5, 1)) }
        assertEquals(PhaseNavale.COMBAT, MoteurNaval.quitter(t, "3", 9, hasard)!!.phase)
        val c = t.pose("3", h(t, 8, 8), h(t, 8, 9)).ordre("1", "2", "3"); val s = MoteurNaval.quitter(c, "1", 9, hasard)!!
        assertEquals("2", s.actif); assertTrue(s.elimine("1")); assertEquals(listOf("3"), MoteurNaval.quitter(s, "2", 9, hasard)!!.gagnants)
    }

    @Test fun `des parties au hasard finissent toujours`() = repeat(60) { graine ->
        val h = Random(graine); val config = ConfigNavale(couches = 1 + graine % 3, superposition = Superposition.entries[graine % 2])
        var p = placement(2 + graine % 5, config)
        p.joueurs.forEach { j ->
            while (p.joueur(j.id)?.pret == false && p.phase == PhaseNavale.PLACEMENT)
                p = runCatching { MoteurNaval.placer(p, j.id, MoteurNaval.flotteAuHasard(p.taille, p.recifs, config.flotte, h), h.nextLong(1000), h) }.getOrDefault(p)
        }
        assertTrue((0 until p.taille * p.taille).all { p.occupants(it).size <= config.couches })
        var n = 0
        while (p.phase == PhaseNavale.COMBAT) {
            assertFalse(p.elimine(p.actif!!)); val libres = (0 until p.taille * p.taille).filter(p::ciblable)
            p = MoteurNaval.tirer(p, p.actif!!, libres.random(h), 5); assertTrue(++n < 700)
        }
        assertTrue(p.gagnants.size <= 1)
    }
}
