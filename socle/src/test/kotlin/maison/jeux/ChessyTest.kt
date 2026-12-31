package maison.jeux

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.jeux.chessy.Action
import maison.jeux.chessy.Affrontement
import maison.jeux.chessy.Allie
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Combat
import maison.jeux.chessy.Defense
import maison.jeux.chessy.Duel
import maison.jeux.chessy.Fait
import maison.jeux.chessy.Foyer
import maison.jeux.chessy.GesteChessy
import maison.jeux.chessy.Heros
import maison.jeux.chessy.Objet
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.PlaceObjet
import maison.jeux.chessy.Rarete
import maison.jeux.chessy.RoleChessy
import maison.jeux.chessy.StatChessy
import maison.jeux.chessy.rejouer
import maison.socle.json

class ChessyTest {
    private val jour = 20_800L
    private fun neuf(r: RoleChessy = RoleChessy.EPEISTE, qui: String = "1") = Chessy.appliquer(null, OrdreChessy.Choisir(0, jour, r), qui)!!
    /** Héros dont tous les rangs et l'équipement valent `n` : il est environ au niveau 1,75 n. */
    private fun fort(r: RoleChessy, n: Int) = neuf(r).let { h -> h.copy(maitrises = h.maitrises.mapValues { it.value.copy(rang = n) }, porte = h.porte.mapValues { it.value.copy(niveau = n) }) }

    /** Joue comme sur un téléphone, avec les conseils du jeu. */
    private fun Affrontement.finir(jusque: Int = 99) {
        while (true) {
            when (combat.issue) { false -> return; true -> { if (this !is Defense) return; gagner(); if (vagues >= jusque) return; continuer() }; null -> Unit }
            val a = prochain(mutableListOf()) ?: continue
            assertTrue(prochain(mutableListOf()) === a); if (a === moi) jouer(combat.conseil(a)) else laisserJouer(a)
        }
    }

    @Test fun `un combat rejoue a partir des gestes donne exactement le meme resultat`() = repeat(60) { g ->
        val r = RoleChessy.entries[g % 4]; val h = fort(r, 1 + g).copy(graine = g * 97L); val f = Foyer(h.niveau, h.niveau); val amis = RoleChessy.entries.filter { it != r }.take(g % 4).map { Allie(it, "a") }
        val a = Chessy.defense(h, f, "Moi", amis); a.finir(3 + g % 6); val b = Chessy.defense(h, f, "", amis); b.rejouer(json.decodeFromString<List<GesteChessy>>(json.encodeToString(a.gestes)), a.vagues)
        assertEquals(a.vagues, b.vagues); assertEquals(a.gains.xp.toMap(), b.gains.xp.toMap()); assertEquals(a.gains.butin.toList(), b.gains.butin.toList())
    }

    @Test fun `une defense rapporte ce que ses vagues valent et pas ce que le telephone annonce`() {
        val h = neuf(); val f = Foyer(h.niveau, h.niveau); val d = Chessy.defense(h, f, "", emptyList()); d.finir(2); assertTrue(d.vagues >= 1); if (d.combat.issue == true) { d.gagner(); assertEquals(2, d.vagues) }
        val n = Chessy.appliquer(h, OrdreChessy.Defendre(h.version, jour, f, emptyList(), d.gestes, 50), "1")!!
        assertEquals(d.vagues, n.record); assertEquals(h.pieces + d.gains.pieces, n.pieces); assertEquals(2, n.defenses); assertEquals(d.gains.xp.getValue(StatChessy.PV), n.maitrises.getValue(StatChessy.PV).xp); assertEquals(h.version + 1, n.version)
        val rien = Chessy.appliquer(h, OrdreChessy.Defendre(h.version, jour, f, emptyList(), emptyList(), 50), "1")!!; assertEquals(0, rien.record); assertEquals(h.pieces, rien.pieces)
        assertNull(Chessy.appliquer(n, OrdreChessy.Defendre(h.version, jour, f, emptyList(), d.gestes, 2), "1"), "une demande déjà traitée est sans effet")
    }

    @Test fun `cinq combats par jour rapportent et deux jours se gardent en reserve`() {
        var h = neuf(); val f = Foyer(2, 2); assertEquals(3 to 2, h.defenses to h.duels)
        repeat(4) { h = Chessy.defense(h, f, "", emptyList()).let { d -> d.finir(1); Chessy.appliquer(h, OrdreChessy.Defendre(h.version, h.jour, f, emptyList(), d.gestes, d.vagues), "1")!! } }
        assertEquals(0, h.defenses); val avant = h.pieces; val d = Chessy.defense(h, f, "", emptyList()); assertFalse(d.comptee); d.finir(2)
        assertEquals(avant, Chessy.appliquer(h, OrdreChessy.Defendre(h.version, h.jour, f, emptyList(), d.gestes, d.vagues), "1")!!.pieces)
        assertEquals(3 to 4, h.aujourdhui(jour + 1).let { it.defenses to it.duels }); assertEquals(9 to 6, h.aujourdhui(jour + 30).let { it.defenses to it.duels }); assertEquals(h, h.aujourdhui(jour - 5))
        assertNull(Chessy.appliquer(h.aujourdhui(jour + 1), OrdreChessy.Choisir(h.version, jour, RoleChessy.TANK), "1"), "on ne revient pas à un jour passé")
    }

    @Test fun `un duel perdu rapporte moitie moins et un abandon rien`() {
        val f = Foyer(2, 2); val vus = mutableSetOf<Boolean>()
        for (g in 1..60) {
            val h = neuf().copy(graine = g.toLong()); val d = Chessy.duel(h, f, "", Allie(RoleChessy.TANK, "x"), StatChessy.CRITIQUE); d.finir(); val gagne = d.combat.issue!!; vus += gagne
            val n = Chessy.appliquer(h, OrdreChessy.Affronter(h.version, jour, f, Allie(RoleChessy.TANK, "x"), StatChessy.CRITIQUE, d.gestes), "1")!!
            assertEquals(Duel.xp(h.niveau, gagne), n.maitrises.getValue(StatChessy.CRITIQUE).xp); assertEquals(1, n.duels); assertEquals(if (gagne) 1 else 0, n.victoires)
            val parti = Chessy.appliquer(h, OrdreChessy.Affronter(h.version, jour, f, Allie(RoleChessy.TANK, "x"), StatChessy.CRITIQUE, d.gestes.dropLast(1)), "1")!!
            assertEquals(0.0, parti.maitrises.getValue(StatChessy.CRITIQUE).xp); assertEquals(1, parti.duels)
        }
        assertEquals(setOf(true, false), vus)
    }

    @Test fun `le sac la boutique et l equipement`() {
        val casque = Objet(PlaceObjet.CASQUE, 9, Rarete.RARE, mapOf(StatChessy.BLOCAGE to 8)); var h = neuf().copy(sac = listOf(casque), pieces = 10_000)
        val pv = h.combattant("", 1).pvMax; h = Chessy.appliquer(h, OrdreChessy.Equiper(h.version, jour, 0), "1")!!; assertEquals(casque, h.porte[PlaceObjet.CASQUE]); assertEquals(1, h.sac.single().niveau); assertTrue(h.combattant("", 1).pvMax > pv); assertEquals(9, h.points(StatChessy.BLOCAGE))
        h = Chessy.appliquer(h, OrdreChessy.Vendre(h.version, jour, 0), "1")!!; assertTrue(h.sac.isEmpty()); assertTrue(h.pieces > 10_000); assertNull(Chessy.appliquer(h, OrdreChessy.Vendre(h.version, jour, 0), "1"))
        assertEquals(6, h.boutique.size); val o = h.boutique[2]!!; val n = Chessy.appliquer(h, OrdreChessy.Acheter(h.version, jour, 2), "1")!!; assertEquals(o, n.porte[o.place]); assertNull(n.boutique[2]); assertEquals(h.pieces - o.prix, n.pieces)
        assertNull(Chessy.appliquer(n, OrdreChessy.Acheter(n.version, jour, 2), "1")); assertNull(Chessy.appliquer(h.copy(pieces = 0), OrdreChessy.Acheter(h.version, jour, 1), "1"))
        assertEquals(600, Objet(PlaceObjet.ARME, 20, Rarete.RARE).prix)
    }

    @Test fun `un heros en retard est releve et le Colosse vient toutes les huit vagues`() {
        val h = neuf(); assertEquals(.8 * Heros.puissance(100) / Heros.puissance(h.niveau), h.combattant("", 100).pvMax / h.combattant("", 1).pvMax, 1e-9)
        val d = Defense(fort(RoleChessy.TANK, 200), Foyer(1, 1), "", emptyList(), 3, true); while (d.vagues < 7) { d.finir(d.vagues + 1); d.continuer() }
        assertEquals("Colosse", d.combat.tous.last().nom); assertEquals(listOf(1, 1, 2, 3, 4, 4), listOf(0, 29, 30, 60, 90, 300).map(Defense::parHeros))
    }

    @Test fun `garde riposte et forteresse tiennent leurs promesses`() {
        val h = fort(RoleChessy.EPEISTE, 20); val d = Duel(h, Foyer(), "", Allie(RoleChessy.TANK, "x"), StatChessy.PV, 4, true); val faits = mutableListOf<Fait>()
        var pare = false
        while (d.combat.issue == null) { val a = d.combat.suivant(faits) ?: break; if (a === d.moi) faits += d.jouer(GesteChessy(if (d.combat.peut(a, Action.AVANCEE)) Action.AVANCEE else Action.GARDE)) else { val avant = d.moi.riposte; val f = d.combat.agir(a, GesteChessy(Action.ATTAQUE)); if (avant && f.any { it.genre == Fait.Genre.PARADE }) { pare = true; assertTrue(f.none { it.genre == Fait.Genre.COUP && it.vers == d.moi.place }) } } }
        assertTrue(pare); assertFalse(d.combat.peut(d.moi, Action.POTION)); assertNotNull(d.combat.issue)
    }

    @Test fun `aucun role ne domine en duel ni en defense`() {
        for (a in RoleChessy.entries) for (b in RoleChessy.entries) if (a != b) {
            var gagnes = 0; repeat(1500) { i -> val c = Combat(listOf(Heros.combattant(a, "", false, 1, 1.0, 1.0, { 0 })), listOf(Heros.combattant(b, "", true, 1, 1.0, 1.0, { 0 })), Random(i), true)
                while (c.issue == null) { val x = c.suivant(mutableListOf()) ?: break; c.agir(x, c.conseil(x)) }; if (c.issue == true) gagnes++ }
            assertTrue(gagnes / 1500.0 in .40..(.60), "$a contre $b : ${gagnes / 15} %")
        }
        for (n in listOf(1, 10, 20, 38, 55)) {
            val tenues = RoleChessy.entries.associateWith { r -> fort(r, n).let { h -> (1..250).map { g -> Defense(h, Foyer(h.niveau, h.niveau), "", emptyList(), g.toLong(), false).also { it.finir() }.vagues }.average() } }
            assertTrue(tenues.values.all { it in 3.8..8.0 } && tenues.values.max() / tenues.values.min() < 1.4, "rang $n : $tenues")
        }
    }
}
