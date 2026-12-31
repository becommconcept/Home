package maison.jeux

import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.jeux.bombe.Bombe
import maison.jeux.commun.ArbitreSalle
import maison.jeux.commun.ArbitreScores
import maison.jeux.commun.Etape
import maison.jeux.commun.Jeu
import maison.jeux.commun.Scores
import maison.jeux.commun.Seance
import maison.jeux.territoires.Territoires
import maison.regles.ArbitreNaval
import maison.regles.Coup
import maison.regles.Echecs
import maison.regles.MoteurNaval
import maison.regles.Naval
import maison.regles.OrdreNaval
import maison.socle.Central
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire

/** Une seule partie à la fois entre les mêmes joueurs, et tableau des scores de la semaine. */
class ScoresTest {
    private val base: File = Files.createTempDirectory("scores").toFile()
    private val zone = ZoneId.of("Europe/Paris")
    private val lundi = LocalDate.of(2026, 12, 28)
    private var maintenant = ms(lundi.plusDays(3))
    private val arbitres = listOf(ArbitreNaval(Random(1)), ArbitreSalle(Territoires, Random(1)), ArbitreSalle(Bombe, Random(1)), ArbitreScores(listOf(Naval, Territoires, Bombe)) { maintenant })
    private val c = Central(base, 0, arbitres = arbitres)
    @AfterTest fun ranger() { c.fermer(); base.deleteRecursively() }

    private fun ms(jour: LocalDate, h: Int = 12, m: Int = 0) = jour.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun poste(profil: String): Noeud = object : Noeud by c {
        override fun modifier(modif: Modif) = arbitres.find { modif.type in it.ordres }?.trancher(c, false, profil, modif) ?: c.modifier(modif)
    }
    private fun profils(n: Int) = (1..n).forEach { c.ecrire("profil", "$it", "nom" to "Prénom $it") }
    private fun table(l: LocalDate = lundi) = Scores.semaine(c.docs.value, l, zone).map { listOf(it.rang, it.joueur, it.points, it.victoires, it.nuls, it.defaites) }
    private fun <P : Seance> Jeu<P>.p(id: String) = partie(c.docs.value, id)
    private fun <P : Seance> salon(jeu: Jeu<P>, vararg j: String): String { val id = jeu.creer(poste(j[0])); j.drop(1).forEach { jeu.rejoindre(poste(it), jeu.p(id)!!) }; return id }
    private fun <P : Seance> lancer(jeu: Jeu<P>, vararg j: String): String = salon(jeu, *j).also { jeu.lancer(poste(j[0]), jeu.p(it)!!); if (jeu == Naval) placer(it) }
    private fun placer(id: String) { val p = Naval.p(id)!!; p.inscrits.forEach { Naval.demander(poste(it), OrdreNaval.Placer(id, p.version, MoteurNaval.flotteAuHasard(p.taille, p.recifs, p.config.flotte, Random(it.toInt())))) } }
    private fun echecs(blancs: String, noirs: String) = Echecs.commencer(c, blancs, noirs, maintenant)

    @Test fun `tous les jeux comptent ensemble`() {
        profils(3)
        // Mat du lion : les noirs gagnent, une seule fois même si la partie est touchée ensuite.
        val e = echecs("1", "2"); "f2f3 e7e5 g2g4 d8h4".split(' ').forEach { assertTrue(Echecs.jouer(c, e, Coup.lire(it)!!, 1)) }; c.ecrire(Echecs.TYPE, e, "quand" to 9)
        val nulle = echecs("1", "2"); assertNotEquals(e, nulle); Echecs.repondreNulle(c, nulle, true)
        assertEquals(listOf(listOf(1, "2", 4, 1, 1, 0), listOf(2, "1", 1, 0, 1, 1)), table())
        // Quitter une partie, c'est la perdre ; ici à trois, puis à deux : le dernier gagne.
        listOf(Naval, Territoires, Bombe).forEach { j ->
            @Suppress("UNCHECKED_CAST") val jeu = j as Jeu<Seance>; val id = lancer(jeu, "1", "2", "3"); assertEquals(Etape.EN_COURS, jeu.p(id)!!.etape)
            jeu.quitter(poste("1"), jeu.p(id)!!); jeu.quitter(poste("2"), jeu.p(id)!!); assertEquals(Etape.FINIE to listOf("3"), jeu.p(id)!!.etape to jeu.p(id)!!.gagnants)
        }
        assertEquals(listOf(listOf(1, "3", 9, 3, 0, 0), listOf(2, "2", 4, 1, 1, 3), listOf(3, "1", 1, 0, 1, 4)), table())
    }

    @Test fun `une egalite donne un point a ceux qui la partagent`() {
        profils(3); val id = lancer(Bombe, "1", "2", "3")
        while (Bombe.p(id)!!.etape == Etape.EN_COURS) Bombe.passer(c, Bombe.p(id)!!)
        assertEquals(3, Bombe.p(id)!!.gagnants.size); assertEquals((1..3).map { listOf(1, "$it", 1, 0, 1, 0) }, table())
    }

    @Test fun `la semaine va du lundi au dimanche et garde les parties supprimees`() {
        profils(2)
        fun finir(quand: Long, gagnant: Boolean) { maintenant = quand; val id = echecs("1", "2"); Echecs.abandonner(c, id, blancs = !gagnant); Echecs.effacer(c, id) }
        finir(ms(lundi, 0, 0) - 1, true); finir(ms(lundi, 0, 0), false); finir(ms(lundi.plusDays(6), 23, 59), false); finir(ms(lundi.plusDays(7), 0, 0), true)
        assertEquals(listOf(listOf(1, "2", 6, 2, 0, 0), listOf(2, "1", 0, 0, 0, 2)), table())
        assertEquals("1", Scores.semaine(c.docs.value, lundi.minusWeeks(1), zone).first().joueur); assertEquals("1", Scores.semaine(c.docs.value, lundi.plusWeeks(1), zone).first().joueur)
        assertEquals(lundi, Scores.lundi(lundi.plusDays(6))); assertEquals(lundi, Scores.lundi(lundi))
        // Une personne retirée de la maison ne figure plus au tableau.
        c.modifier(Modif("x", "profil", "1", supprime = true)); assertEquals(listOf("2"), table().map { it[1] })
    }

    @Test fun `une partie supprimee en cours ou contre un inconnu ne compte pas`() {
        profils(2); val b = lancer(Bombe, "1", "2"); Bombe.supprimer(poste("2"), Bombe.p(b)!!); assertNull(Bombe.p(b))
        Echecs.abandonner(c, echecs("1", ""), blancs = false); Echecs.abandonner(c, echecs("1", "1"), blancs = false); Echecs.effacer(c, echecs("1", "2"))
        assertTrue(c.docs.value.deType(Scores.TYPE).isEmpty())
    }

    @Test fun `une seule partie a la fois entre les memes joueurs`() {
        listOf(Naval, Territoires, Bombe).forEach { j ->
            @Suppress("UNCHECKED_CAST") val jeu = j as Jeu<Seance>; val id = lancer(jeu, "1", "2")
            // Mêmes joueurs, dans l'autre ordre : la seconde reste au salon.
            val autre = salon(jeu, "2", "1"); jeu.lancer(poste("2"), jeu.p(autre)!!); assertEquals(Etape.SALON, jeu.p(autre)!!.etape); assertEquals(id, jeu.jumelle(c.docs.value, jeu.p(autre)!!)!!.id)
            // Un joueur de plus : ce n'est plus le même groupe.
            jeu.rejoindre(poste("3"), jeu.p(autre)!!); jeu.lancer(poste("2"), jeu.p(autre)!!); assertEquals(Etape.EN_COURS, jeu.p(autre)!!.etape)
            // Un second salon vide n'est pas ouvert.
            val seul = jeu.creer(poste("1")); assertNull(jeu.p(jeu.creer(poste("1")))); jeu.supprimer(poste("1"), jeu.p(seul)!!); assertNotNull(jeu.p(jeu.creer(poste("1"))))
            // Supprimer la première libère la place ; seul un joueur de la partie le peut.
            val suite = salon(jeu, "2", "1"); jeu.supprimer(poste("3"), jeu.p(id)!!); assertNotNull(jeu.p(id)); jeu.supprimer(poste("2"), jeu.p(id)!!); assertNull(jeu.p(id))
            jeu.lancer(poste("2"), jeu.p(suite)!!); assertEquals(Etape.EN_COURS, jeu.p(suite)!!.etape); if (jeu == Naval) placer(suite)
            jeu.quitter(poste("1"), jeu.p(suite)!!); assertEquals(Etape.FINIE, jeu.p(suite)!!.etape)
        }
        val e = echecs("1", "2"); assertEquals(e, echecs("2", "1")); assertNotEquals(e, echecs("1", "3")); assertNotEquals(echecs("", ""), echecs("", ""))
        Echecs.abandonner(c, e, true); assertNotEquals(e, echecs("1", "2"))
    }

    @Test fun `une partie finie ne se rejoue pas pendant une autre`() {
        val id = lancer(Bombe, "1", "2"); while (Bombe.p(id)!!.etape != Etape.FINIE) Bombe.passer(c, Bombe.p(id)!!)
        val autre = lancer(Bombe, "2", "1"); val v = Bombe.p(id)!!.version; Bombe.recommencer(poste("1"), Bombe.p(id)!!); assertEquals(v, Bombe.p(id)!!.version)
        Bombe.supprimer(poste("1"), Bombe.p(autre)!!); Bombe.recommencer(poste("1"), Bombe.p(id)!!); assertEquals(v + 1, Bombe.p(id)!!.version)
    }

    @Test fun `un telephone ne change pas les scores`() = assertEquals(setOf(Scores.TYPE), arbitres.last().proteges)
}
