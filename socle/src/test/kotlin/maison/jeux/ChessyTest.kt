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
import maison.jeux.chessy.Talent
import maison.jeux.chessy.Avatar
import maison.jeux.chessy.rejouer
import maison.socle.json

class ChessyTest {
    private val jour = 20_800L
    private fun neuf(r: RoleChessy = RoleChessy.EPEISTE, qui: String = "1") = Chessy.appliquer(null, OrdreChessy.Choisir(0, jour, r), qui)!!
    /** Héros dont tous les rangs et l'équipement valent `n` : il est environ au niveau 1,75 n. */
    private fun fort(r: RoleChessy, n: Int) = neuf(r).let { h -> h.copy(maitrises = h.maitrises.mapValues { it.value.copy(rang = n) }, porte = h.porte.mapValues { it.value.copy(niveau = n) }) }

    /** Place tous ses points dans la branche de son rôle, dans l'ordre de l'arbre. */
    private fun Heros.instruit(): Heros { var h = this; while (true) { val t = Talent.branche(role).filter(h::peutApprendre).maxByOrNull { if (it.action != null) 9 else it.besoin } ?: return h; h = h.copy(talents = h.talents + (t to (h.talents[t] ?: 0) + 1)) } }

    /** Joue comme sur un téléphone, avec les conseils du jeu. */
    private fun Affrontement.finir(jusque: Int = 99) {
        while (true) {
            when (combat.issue) { false -> return; true -> { if (this !is Defense) return; gagner(); if (vagues >= jusque) return; continuer() }; null -> Unit }
            val a = prochain(mutableListOf()) ?: continue
            assertTrue(prochain(mutableListOf()) === a); if (a === moi) jouer(combat.conseil(a)) else laisserJouer(a)
        }
    }

    @Test fun `un combat rejoue a partir des gestes donne exactement le meme resultat`() = repeat(60) { g ->
        val r = RoleChessy.entries[g % 4]; val h = fort(r, 1 + g).instruit().copy(graine = g * 97L); val f = Foyer(h.niveau, h.niveau); val amis = RoleChessy.entries.filter { it != r }.take(g % 4).map { Allie(it, "a") }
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
        val h = fort(RoleChessy.EPEISTE, 20).instruit(); val d = Duel(h, Foyer(), "", Allie(RoleChessy.TANK, "x"), StatChessy.PV, 4, true); val faits = mutableListOf<Fait>()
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
            val tenues = RoleChessy.entries.associateWith { r -> fort(r, n).instruit().let { h -> (1..250).map { g -> Defense(h, Foyer(h.niveau, h.niveau), "", emptyList(), g.toLong(), false).also { it.finir() }.vagues }.average() } }
            println("rang $n : $tenues"); assertTrue(tenues.values.all { it in 3.8..11.0 } && tenues.values.max() / tenues.values.min() < 1.4, "rang $n : $tenues")
        }
    }

    @Test fun `garcon ou fille se choisit une seule fois`() {
        val a = Chessy.appliquer(null, OrdreChessy.Choisir(0, jour, RoleChessy.TANK, Avatar.FILLE), "1")!!; assertEquals(Avatar.FILLE, a.avatar)
        assertNull(Chessy.appliquer(a, OrdreChessy.Incarner(a.version, jour, Avatar.GARCON), "1"))
        assertEquals(Avatar.FILLE, Chessy.appliquer(a, OrdreChessy.Choisir(a.version, jour, RoleChessy.TIREUR, Avatar.GARCON), "1")!!.avatar)
        val ancien = neuf(); assertNull(ancien.avatar); val b = Chessy.appliquer(ancien, OrdreChessy.Incarner(1, jour, Avatar.GARCON), "1")!!; assertEquals(Avatar.GARCON, b.avatar); assertNull(Chessy.appliquer(b, OrdreChessy.Incarner(b.version, jour, Avatar.FILLE), "1"))
    }

    @Test fun `un point de talent par niveau et une branche s ouvre peu a peu`() {
        var h = neuf(); assertEquals(1, h.pointsLibres); fun apprendre(t: Talent) = Chessy.appliquer(h, OrdreChessy.Apprendre(h.version, jour, t), "1")
        assertNull(apprendre(Talent.EPEISTE_AVANCEE)); h = apprendre(Talent.EPEISTE_DEGATS)!!; assertEquals(0, h.pointsLibres); assertNull(apprendre(Talent.TANK_PV))
        h = h.copy(maitrises = h.maitrises.mapValues { it.value.copy(rang = 23) }); repeat(4) { h = apprendre(Talent.EPEISTE_DEGATS)!! }; assertNull(apprendre(Talent.EPEISTE_DEGATS), "cinq rangs au plus")
        assertNull(apprendre(Talent.TANK_AVANCEE), "chaque branche a ses points"); h = apprendre(Talent.EPEISTE_AVANCEE)!!; assertNull(apprendre(Talent.EPEISTE_ULTIME)); assertEquals(6, h.places(RoleChessy.EPEISTE)); assertEquals(34, h.pointsLibres)
        val c = h.combattant("", 1); assertTrue(c.sait(Action.AVANCEE)); assertFalse(c.sait(Action.ULTIME)); assertEquals(1.1, c.degats / h.copy(talents = emptyMap()).combattant("", 1).degats, 1e-9)
        assertEquals(h, json.decodeFromString<Heros>(json.encodeToString(h)))
        // Un objet plus faible ne reprend pas les points déjà placés.
        val n = fort(RoleChessy.TANK, 20).copy(sac = listOf(Objet(PlaceObjet.PLASTRON, 1), Objet(PlaceObjet.ARME, 1))); val m = Chessy.appliquer(n, OrdreChessy.Equiper(n.version, jour, 1), "1")!!; assertTrue(m.niveau < n.niveau); assertEquals(n.pointsLibres, m.pointsLibres)
        assertEquals(1, neuf().porter(Objet(PlaceObjet.ARME, 99)).pointsLibres, "un objet prêté ne donne pas de point")
    }

    @Test fun `changer de role en combat garde le tour la part de PV et se rejoue a l identique`() {
        for (g in 1..40) {
            val h = fort(RoleChessy.EPEISTE, 12).copy(graine = g.toLong(), talents = mapOf(Talent.EPEISTE_DEGATS to 5, Talent.TANK_PV to 5, Talent.TANK_AVANCEE to 1)); val f = Foyer(h.niveau, h.niveau); val d = Chessy.defense(h, f, "", emptyList()); var changes = 0
            while (d.vagues < 4) {
                when (d.combat.issue) { false -> break; true -> { d.gagner(); d.continuer() }; null -> Unit }
                val a = d.prochain(mutableListOf()) ?: continue
                if (a !== d.moi) { d.laisserJouer(a); continue }
                val r = if (a.role == RoleChessy.TANK) RoleChessy.SOIGNEUR else RoleChessy.TANK
                if (d.combat.peutChanger(a, r)) {
                    val part = a.pv / a.pvMax; val faits = d.jouer(GesteChessy(Action.CHANGER, role = r)); changes++
                    assertEquals(r, a.role); assertEquals(Fait.Genre.ROLE, faits.single().genre); assertEquals(part, a.pv / a.pvMax, 1e-9); assertTrue(d.prochain(mutableListOf()) === a); assertEquals(r == RoleChessy.TANK, a.sait(Action.AVANCEE))
                    assertTrue(RoleChessy.entries.none { d.combat.peutChanger(a, it) }, "pas deux fois de suite"); assertTrue(d.jouer(GesteChessy(Action.CHANGER, role = RoleChessy.TIREUR)).isEmpty())
                }
                d.jouer(d.combat.conseil(a))
            }
            assertTrue(changes > 0); val b = Chessy.defense(h, f, "", emptyList()); b.rejouer(json.decodeFromString<List<GesteChessy>>(json.encodeToString(d.gestes)), d.vagues)
            assertEquals(d.vagues, b.vagues); assertEquals(d.gains.xp.toMap(), b.gains.xp.toMap()); assertEquals(d.gains.butin.toList(), b.gains.butin.toList())
        }
    }

    @Test fun `changer de role reste utile sans rendre invincible`() {
        for (n in listOf(5, 12, 20)) {
            /** Points partagés entre l'épée et le rôle de secours. */
            fun Heros.partage(b: RoleChessy): Heros { var h = this; while (h.pointsLibres > 0) { val t = Talent.entries.filter { (it.role == b || it.role == h.role) && h.peutApprendre(it) }.minByOrNull { h.places(it.role) } ?: return h; h = h.copy(talents = h.talents + (t to (h.talents[t] ?: 0) + 1)) }; return h }
            fun tenir(secours: RoleChessy) = (1..200).map { g ->
                val h = fort(RoleChessy.EPEISTE, n).let { if (secours == it.role) it.instruit() else it.partage(secours) }; val d = Defense(h, Foyer(h.niveau, h.niveau), "", emptyList(), g.toLong(), false)
                while (true) {
                    when (d.combat.issue) { false -> break; true -> { d.gagner(); d.continuer() }; null -> Unit }
                    val a = d.prochain(mutableListOf()) ?: continue; if (a !== d.moi) { d.laisserJouer(a); continue }
                    val r = if (a.pv < a.pvMax * .5) secours else RoleChessy.EPEISTE
                    if (d.combat.peutChanger(a, r)) d.jouer(GesteChessy(Action.CHANGER, role = r))
                    d.jouer(d.combat.conseil(a))
                }
                d.vagues
            }.average()
val seul = tenir(RoleChessy.EPEISTE); val change = listOf(RoleChessy.TANK, RoleChessy.SOIGNEUR, RoleChessy.TIREUR).associateWith(::tenir); println("rang $n : seul $seul, en changeant $change"); assertTrue(change.values.max() in seul * .9..(seul * 1.6), "rang $n : $seul puis $change")
        }
    }

    @Test fun `un achat peut rester dans le sac`() {
        val h = neuf().copy(pieces = 10_000); val o = h.boutique[0]!!; val n = Chessy.appliquer(h, OrdreChessy.Acheter(h.version, jour, 0, porter = false), "1")!!
        assertEquals(listOf(o), n.sac); assertEquals(h.porte, n.porte); assertEquals(h.pieces - o.prix, n.pieces)
    }
}
