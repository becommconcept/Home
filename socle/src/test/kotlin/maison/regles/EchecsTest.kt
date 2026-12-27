package maison.regles

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.socle.Central

class EchecsTest {
    private fun compter(p: Position, n: Int): Long = if (n == 0) 1 else p.coups().sumOf { compter(p.apres(it), n - 1) }

    /** Nombres de positions connus, qui couvrent roques, prises en passant, promotions et clouages. */
    @Test fun `tous les coups permis et eux seuls`() {
        assertEquals(8_902, compter(Position.DEPART, 3))
        assertEquals(97_862, compter(Position.lire("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"), 3))
        assertEquals(43_238, compter(Position.lire("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"), 4))
        assertEquals(9_467, compter(Position.lire("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1"), 3))
        assertEquals(62_379, compter(Position.lire("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8"), 3))
    }

    private fun avec(essai: (Central, String, (String) -> Boolean, () -> Partie) -> Unit) {
        val d = Files.createTempDirectory("echecs").toFile(); val n = Central(d, 0)
        try {
            val id = Echecs.commencer(n, "a", "b", 1)
            essai(n, id, { t -> t.split(' ').all { Echecs.jouer(n, id, Coup.lire(it)!!, 2) } }) { Echecs.parties(n.docs.value).single() }
        } finally { n.fermer(); d.deleteRecursively() }
    }

    @Test fun `une partie jusqu au mat`() = avec { n, id, jouer, partie ->
        assertEquals("a", Echecs.aJouer(n.docs.value, "a").single().trait); assertFalse(jouer("e7e5"))
        assertTrue(jouer("e2e4 e7e5 f1c4 b8c6 d1h5 g8f6")); assertFalse(jouer("h5h8"))
        assertTrue(jouer("h5f7")); val p = partie()
        assertEquals(Partie.Fin.MAT, p.fin); assertEquals(true, p.gagnantBlanc); assertEquals(listOf("e4", "e5", "Fc4", "Cc6", "Dh5", "Cf6", "Dxf7#"), p.notation())
        assertEquals(listOf('p'), p.prises(false)); assertTrue(p.prises(true).isEmpty()); assertFalse(jouer("e8f7")); assertTrue(Echecs.aJouer(n.docs.value, "b").isEmpty())
        Echecs.reprendre(n, p); assertNull(partie().fin); assertEquals(6, partie().coups.size)
        Echecs.abandonner(n, id, blancs = true); assertEquals(false, partie().gagnantBlanc)
    }

    @Test fun `parties nulles`() {
        avec { n, id, jouer, partie ->
            assertTrue(jouer("g1f3 g8f6 f3g1 f6g8 g1f3 g8f6 f3g1")); assertNull(partie().fin); assertTrue(jouer("f6g8")); assertEquals(Partie.Fin.REPETITION, partie().fin)
        }
        avec { n, id, _, partie ->
            Echecs.proposerNulle(n, id, true); assertEquals("blancs", partie().doc.texte("nulle")); Echecs.repondreNulle(n, id, false); assertNull(partie().fin); assertFalse(partie().doc.a("nulle"))
            Echecs.repondreNulle(n, id, true); assertEquals(Partie.Fin.ACCORD, partie().fin); assertNull(partie().gagnantBlanc)
        }
        assertTrue(Position.lire("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1").let { it.coups().isEmpty() && !it.echec })
        assertTrue(Position.lire("7k/8/8/8/8/8/2B5/K7 w - - 0 1").insuffisant); assertFalse(Position.lire("7k/8/8/8/8/8/2P5/K7 w - - 0 1").insuffisant)
    }

    @Test fun `roque passant promotion et precision dans la notation`() = avec { _, _, jouer, partie ->
        assertTrue(jouer("e2e4 a7a6 e4e5 d7d5 e5d6 a6a5 d6c7 a5a4 c7b8n a4a3 g1f3 a3b2 f1e2 b2a1q e1g1 h7h6 b1c3 h6h5 f3d4 h5h4 d4b5"))
        partie().notation().let { assertEquals("exd6", it[4]); assertEquals("cxb8=C", it[8]); assertEquals("bxa1=D", it[13]); assertEquals("0-0", it[14]); assertEquals("Cdb5", it.last()) }
        assertEquals(listOf('R'), partie().prises(true).filter { it == 'R' })
    }
}
