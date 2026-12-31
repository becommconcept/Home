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
import maison.jeux.commun.Votes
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
    private val arbitres = listOf(ArbitreNaval(Random(1)) { maintenant }, ArbitreSalle(Territoires, Random(1)) { maintenant }, ArbitreSalle(Bombe, Random(1)) { maintenant }, ArbitreScores(listOf(Naval, Territoires, Bombe)) { maintenant })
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

    @Test fun `supprimer une partie en cours est une defaite`() {
        profils(3)
        // À deux, l'autre gagne, dans les quatre jeux.
        listOf(Naval, Territoires, Bombe).forEach { j -> @Suppress("UNCHECKED_CAST") val jeu = j as Jeu<Seance>; val id = lancer(jeu, "1", "2"); jeu.supprimer(poste("2"), jeu.p(id)!!); assertNull(jeu.p(id)) }
        val e = echecs("1", "2"); "e2e4 e7e5".split(' ').forEach { Echecs.jouer(c, e, Coup.lire(it)!!, 1) }; Echecs.supprimer(c, Echecs.enCours(c.docs.value, "1", "2")!!, "2"); assertNull(Echecs.enCours(c.docs.value, "1", "2"))
        assertEquals(listOf(listOf(1, "1", 12, 4, 0, 0), listOf(2, "2", 0, 0, 0, 4)), table())
        // À trois, seul celui qui supprime perd.
        val t = lancer(Bombe, "1", "2", "3"); Bombe.supprimer(poste("3"), Bombe.p(t)!!)
        assertEquals(listOf(listOf(1, "1", 12, 4, 0, 0), listOf(2, "2", 0, 0, 0, 4), listOf(2, "3", 0, 0, 0, 1)), table())
        // Une partie finie garde son résultat, que l'un ou l'autre la supprime.
        val f = lancer(Bombe, "1", "2"); Bombe.quitter(poste("1"), Bombe.p(f)!!); val avant = table(); Bombe.supprimer(poste("2"), Bombe.p(f)!!); assertNull(Bombe.p(f)); assertEquals(avant, table())
    }

    @Test fun `une partie pas commencee, supprimee par l ecran central ou contre un inconnu ne compte pas`() {
        profils(2); val b = lancer(Bombe, "1", "2"); Bombe.supprimer(c, Bombe.p(b)!!); assertNull(Bombe.p(b)); val s = salon(Bombe, "1", "2"); Bombe.supprimer(poste("1"), Bombe.p(s)!!)
        val v = salon(Naval, "1", "2"); Naval.lancer(poste("2"), Naval.p(v)!!); assertEquals(Etape.EN_COURS, Naval.p(v)!!.etape); Naval.supprimer(poste("2"), Naval.p(v)!!); assertNull(Naval.p(v))
        echecs("1", "2"); Echecs.supprimer(c, Echecs.enCours(c.docs.value, "1", "2")!!, "2")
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

    @Test fun `recommencer n est une defaite que si les autres le votent`() {
        profils(4); fun votes() = Votes.ouverts(c.docs.value, maintenant)
        listOf(Naval, Territoires, Bombe).forEach { j -> @Suppress("UNCHECKED_CAST") val jeu = j as Jeu<Seance>; val id = lancer(jeu, "1", "2"); val v = jeu.p(id)!!.version
            jeu.recommencer(poste("1"), jeu.p(id)!!); assertEquals(v + 1, jeu.p(id)!!.version); assertEquals(listOf("2"), votes().single().votants)
            // Ni l'auteur ni un autre ne vote.
            Votes.repondre(poste("1"), votes()[0], true); Votes.repondre(poste("3"), votes()[0], true); Votes.repondre(c, votes()[0], true); assertTrue(votes()[0].attend("2") && votes()[0].pour.isEmpty())
            Votes.repondre(poste("2"), votes()[0], true); assertTrue(votes().isEmpty()); jeu.supprimer(c, jeu.p(id)!!) }
        assertEquals(listOf(listOf(1, "2", 9, 3, 0, 0), listOf(2, "1", 0, 0, 0, 3)), table())
        // À quatre, il faut plus de la moitié des trois autres ; ceux-ci ne gagnent rien.
        val q = lancer(Bombe, "1", "2", "3", "4"); Bombe.recommencer(poste("1"), Bombe.p(q)!!); val v = votes()[0]
        Votes.repondre(poste("2"), v, true); Votes.repondre(poste("2"), v, true); assertEquals(listOf("2"), votes()[0].pour); Votes.repondre(poste("3"), v, false); assertEquals(1, votes().size); Votes.repondre(poste("4"), v, true)
        assertEquals(listOf(listOf(1, "2", 9, 3, 0, 0), listOf(2, "1", 0, 0, 0, 4)), table())
        // Refusé, ou laissé un jour sans réponse : rien n'est compté.
        Bombe.recommencer(poste("1"), Bombe.p(q)!!); listOf("2", "3").forEach { Votes.repondre(poste(it), votes()[0], false) }; assertTrue(votes().isEmpty())
        Bombe.recommencer(poste("1"), Bombe.p(q)!!); val tard = votes().single(); maintenant += Votes.DUREE; assertTrue(votes().isEmpty()); listOf("2", "3", "4").forEach { Votes.repondre(poste(it), tard, true) }
        assertEquals(4, table().last()[5])
        // Rien à voter depuis l'écran central, ni pour une partie finie.
        maintenant -= Votes.DUREE; c.docs.value.deType(Votes.TYPE).forEach { c.modifier(Modif("s${it.id}", Votes.TYPE, it.id, supprime = true)) }
        Bombe.recommencer(c, Bombe.p(q)!!); while (Bombe.p(q)!!.etape != Etape.FINIE) Bombe.passer(c, Bombe.p(q)!!); Bombe.recommencer(poste("2"), Bombe.p(q)!!); assertEquals(Etape.EN_COURS, Bombe.p(q)!!.etape); assertTrue(votes().isEmpty())
    }

    @Test fun `un telephone ne change pas les scores`() = assertEquals(setOf(Scores.TYPE, Votes.TYPE), arbitres.last().proteges)
}
