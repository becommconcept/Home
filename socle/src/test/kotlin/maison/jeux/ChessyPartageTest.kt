package maison.jeux

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.jeux.chessy.ArbitreChessy
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Echange
import maison.jeux.chessy.EtatEchange
import maison.jeux.chessy.Attente
import maison.jeux.chessy.EtapePartie
import maison.jeux.chessy.GenrePartie
import maison.jeux.chessy.OrdrePartie
import maison.jeux.chessy.Parties
import maison.jeux.chessy.Pas
import maison.jeux.chessy.Expedition
import maison.jeux.chessy.Foyer
import maison.jeux.chessy.Heros
import maison.jeux.chessy.Objet
import maison.jeux.chessy.PlaceObjet
import maison.jeux.chessy.Rarete
import maison.jeux.chessy.StatChessy
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.RoleChessy
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Lien
import maison.socle.Noeud
import maison.socle.Telephone
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.json

/** Chessy Zombies à travers la vraie liaison chiffrée. */
class ChessyPartageTest {
    private val base = Files.createTempDirectory("chessy").toFile(); private val ouverts = mutableListOf<Noeud>(); @Volatile private var jour = 20_800L; @Volatile private var heure = 1_000_000_000L
    @AfterTest fun ranger() { ouverts.forEach { it.fermer() }; base.deleteRecursively() }
    private fun central(port: Int = 0, version: Int = 12) = Central(File(base, "central"), port, version = version, arbitres = listOf(ArbitreChessy({ jour }, { heure }))).also(ouverts::add)
    private fun telephone(c: Central, profil: String): Telephone {
        val d = File(base, "tel$profil").apply { mkdirs() }; val port = c.port
        if (!Telephone.estInscrit(d)) Telephone.inscrire(d, Adresse("127.0.0.1", port), profil, c.inviter().affiche)
        return Telephone(d) { listOf(Adresse("127.0.0.1", port)) }.also { it.utiliser(profil); ouverts += it }
    }
    private fun attendre(quoi: String, ok: () -> Boolean) { val fin = System.currentTimeMillis() + 8_000; while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long : $quoi" }; Thread.sleep(10) } }
    private fun recus(vararg t: Telephone) = attendre("reçus") { t.all { it.enAttente == 0 && it.lien.value == Lien.CONNECTE } }
    private fun Telephone.moi(p: String) = Chessy.mien(docs.value, p, jour)
    private fun Central.mien(p: String) = Chessy.mien(docs.value, p, jour)
    private fun Telephone.defendre(p: String) {
        val h = moi(p)!!; val f = Chessy.foyer(docs.value, jour, h, p); val d = Chessy.defense(h, f, p, emptyList())
        while (d.combat.issue == null) { val a = d.combat.suivant(mutableListOf()) ?: break; if (a === d.moi) d.jouer(d.combat.conseil(a)) else d.combat.agir(a, d.combat.conseil(a)) }
        if (d.combat.issue == true) d.gagner()
        Chessy.demander(this, OrdreChessy.Defendre(h.version, jour, f, emptyList(), d.gestes, d.vagues))
    }

    @Test fun `trois defenses hors ligne sont validees au retour de l ecran central`() {
        var c = central(); val port = c.port; val a = telephone(c, "1"); val b = telephone(c, "2"); recus(a, b)
        Chessy.demander(a, OrdreChessy.Choisir(0, jour, RoleChessy.TANK)); attendre("héros chez l'autre") { Chessy.heros(b.docs.value)["1"]?.role == RoleChessy.TANK }; recus(a)
        c.fermer(); attendre("coupure") { a.lien.value != Lien.CONNECTE }; repeat(3) { a.defendre("1") }
        val vu = a.moi("1")!!; assertEquals(0, vu.defenses); assertTrue(Chessy.enRoute(a.docs.value)); assertEquals(1, Chessy.heros(b.docs.value).getValue("1").version)
        c = central(port); a.reessayer(); b.reessayer(); recus(a, b); attendre("validées") { Chessy.heros(b.docs.value)["1"]?.version == 4 }
        assertEquals(vu, c.mien("1"), "le téléphone avait déjà le bon résultat"); assertEquals(vu, a.moi("1")); assertTrue(c.docs.value.deType(Chessy.ORDRE).isEmpty())
    }

    @Test fun `personne ne peut changer un heros a la main ni celui d un autre`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); recus(a, b)
        Chessy.demander(a, OrdreChessy.Choisir(0, jour, RoleChessy.TIREUR)); recus(a); attendre("créé") { Chessy.heros(c.docs.value).containsKey("1") }; val h = Chessy.heros(c.docs.value).getValue("1")
        b.ecrire(Chessy.TYPE, "1", "contenu" to "rien"); recus(b); assertEquals(h, Chessy.heros(c.docs.value)["1"])
        Chessy.demander(b, OrdreChessy.Vendre(1, jour, 0)); recus(b); assertNull(Chessy.heros(c.docs.value)["2"]); assertEquals(h, Chessy.heros(c.docs.value)["1"])
        Chessy.demander(a, OrdreChessy.Defendre(1, jour + 40, Foyer(2, 2), emptyList(), emptyList(), 0)); Chessy.demander(a, OrdreChessy.Defendre(1, jour, Foyer(200, 200), emptyList(), emptyList(), 0)); recus(a); assertEquals(h, Chessy.heros(c.docs.value)["1"])
        Chessy.demander(c, OrdreChessy.Choisir(0, jour, RoleChessy.TANK)); assertEquals(1, Chessy.heros(c.docs.value).size)
    }

    @Test fun `le niveau global est la moyenne des heros actifs`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); recus(a, b); listOf(a, b).forEach { Chessy.demander(it, OrdreChessy.Choisir(0, jour, RoleChessy.SOIGNEUR)) }; recus(a, b)
        attendre("deux") { Chessy.heros(a.docs.value).size == 2 }; assertEquals(2, Chessy.foyer(a.docs.value, jour).niveau); assertEquals(Foyer(), Chessy.foyer(a.docs.value, jour + 15)); assertEquals(2, Chessy.foyer(a.docs.value, jour + 15, a.moi("1"), "1").niveau)
    }

    @Test fun `un ecran central trop ancien ne recoit pas la demande`() {
        val c = central(version = 11); val a = telephone(c, "1"); attendre("relié") { a.lien.value == Lien.CONNECTE }; Chessy.demander(a, OrdreChessy.Choisir(0, jour, RoleChessy.TANK)); Thread.sleep(300)
        assertEquals(1, a.enAttente); assertNotNull(a.moi("1")); assertTrue(c.docs.value.deType(Chessy.ORDRE).isEmpty() && Chessy.heros(c.docs.value).isEmpty())
    }

    private val casque = Objet(PlaceObjet.CASQUE, 9, Rarete.RARE, mapOf(StatChessy.BLOCAGE to 8)); private val gants = Objet(PlaceObjet.GANTS, 4)
    /** Deux héros reliés, avec un objet chacun dans leur sac. */
    private fun salon(suite: (Central, Telephone, Telephone) -> Unit) {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); recus(a, b); listOf(a, b).forEach { Chessy.demander(it, OrdreChessy.Choisir(0, jour, RoleChessy.TANK)) }; recus(a, b)
        listOf("1" to casque, "2" to gants).forEach { (qui, o) -> c.ecrire(Chessy.TYPE, qui, "contenu" to json.encodeToJsonElement(Heros.serializer(), Chessy.heros(c.docs.value).getValue(qui).copy(sac = listOf(o)))) }
        attendre("sacs") { listOf(a, b).all { t -> Chessy.heros(t.docs.value).values.count { it.sac.size == 1 } == 2 } }; suite(c, a, b)
    }
    private fun sac(c: Central, qui: String) = Chessy.heros(c.docs.value).getValue(qui).sac
    private fun Telephone.proposer(id: String, o: Objet, d: Objet?) { Chessy.demander(this, OrdreChessy.Proposer(moi("1")!!.version, jour, id, "2", o, d)); recus(this) }
    private fun Telephone.repondre(id: String, oui: Boolean) { attendre("échange vu") { id in Chessy.echanges(docs.value) }; Chessy.demander(this, OrdreChessy.Repondre(moi("2")!!.version, jour, id, oui)); recus(this) }
    private fun Telephone.clore(id: String) { Chessy.demander(this, OrdreChessy.Clore(moi("1")!!.version, jour, id)); recus(this) }

    @Test fun `un echange accepte donne a chacun l objet de l autre`() = salon { c, a, b ->
        a.proposer("e", casque, gants); assertTrue(sac(c, "1").isEmpty(), "mis de côté"); a.proposer("f", casque, null); assertEquals(setOf("e"), Chessy.echanges(c.docs.value).keys, "un objet ne se propose pas deux fois")
        b.repondre("e", true); assertEquals(listOf(casque), sac(c, "2")); b.repondre("e", true); assertEquals(listOf(casque), sac(c, "2"), "une seule fois")
        attendre("accepté") { Chessy.echanges(a.docs.value)["e"]?.etat == EtatEchange.ACCEPTE }; a.clore("e"); assertEquals(listOf(gants), sac(c, "1")); assertTrue(Chessy.echanges(c.docs.value).isEmpty()); a.clore("e"); assertEquals(listOf(gants), sac(c, "1")); assertEquals(c.mien("1"), a.moi("1"))
    }

    @Test fun `un echange refuse ou annule rend l objet et un cadeau ne demande rien`() = salon { c, a, b ->
        a.proposer("e", casque, gants); b.repondre("e", false); attendre("refusé") { Chessy.echanges(a.docs.value)["e"]?.etat == EtatEchange.REFUSE }; a.clore("e"); assertEquals(listOf(casque), sac(c, "1")); assertEquals(listOf(gants), sac(c, "2"))
        a.proposer("f", casque, null); a.clore("f"); assertEquals(listOf(casque), sac(c, "1"))
        a.proposer("g", casque, null); b.repondre("g", true); assertEquals(listOf(gants, casque), sac(c, "2")); attendre("pris") { Chessy.echanges(a.docs.value)["g"]?.etat == EtatEchange.ACCEPTE }; a.clore("g"); assertTrue(sac(c, "1").isEmpty())
    }

    @Test fun `on n accepte pas sans l objet demande et personne n ecrit un echange a la main`() = salon { c, a, b ->
        a.proposer("e", casque, gants); attendre("vu") { "e" in Chessy.echanges(b.docs.value) }; Chessy.demander(b, OrdreChessy.Vendre(b.moi("2")!!.version, jour, 0)); recus(b); b.repondre("e", true)
        assertTrue(sac(c, "2").isEmpty()); assertEquals(EtatEchange.PROPOSE, Chessy.echanges(c.docs.value).getValue("e").etat); assertEquals(c.mien("2"), b.moi("2"), "les demandes suivantes restent valables")
        b.ecrire(Chessy.ECHANGE, "x", "contenu" to json.encodeToJsonElement(Echange.serializer(), Echange("1", "2", casque))); recus(b); assertEquals(setOf("e"), Chessy.echanges(c.docs.value).keys)
    }

    private fun Telephone.creer(p: String) { Chessy.demander(this, OrdreChessy.Choisir(0, jour, RoleChessy.TANK)); recus(this); attendre("créé") { moi(p) != null && !Chessy.enRoute(docs.value) } }

    @Test fun `l expedition suit l horloge de l ecran central`() {
        val c = central(); val a = telephone(c, "1"); recus(a); a.creer("1"); fun h() = c.mien("1")!!
        Chessy.demander(a, OrdreChessy.Partir(1, jour, 5)); recus(a); assertEquals(heure + 12 * Expedition.HEURE, h().expedition?.fin)
        Chessy.demander(a, OrdreChessy.Ouvrir(2, jour, Long.MAX_VALUE / 2)); recus(a); assertNotNull(h().expedition, "l'horloge du téléphone ne compte pas"); assertEquals(3, h().version)
        heure += 12 * Expedition.HEURE; attendre("à jour") { a.moi("1")!!.version == 3 }; val coffre = Chessy.coffre(a.moi("1")!!, jour)
        Chessy.demander(a, OrdreChessy.Ouvrir(3, jour, heure)); recus(a); assertNull(h().expedition); assertEquals(listOf(coffre.objet), h().sac); assertEquals(40 + coffre.pieces, h().pieces)
        attendre("même héros") { a.moi("1") == h() }
    }

    @Test fun `seul un administrateur remet le jeu a zero et chacun peut recommencer`() = salon { c, a, b ->
        c.ecrire("profil", "1", "nom" to "A", "admin" to true); c.ecrire("profil", "2", "nom" to "B"); a.proposer("e", casque, null)
        Chessy.demander(b, OrdreChessy.Reinitialiser(jour = jour)); recus(b); assertEquals(2, Chessy.heros(c.docs.value).size)
        Chessy.demander(a, OrdreChessy.Reinitialiser(jour = jour)); recus(a); assertTrue(Chessy.heros(c.docs.value).isEmpty() && Chessy.echanges(c.docs.value).isEmpty())
        attendre("effacé partout") { listOf(a, b).all { Chessy.heros(it.docs.value).isEmpty() } }; assertNull(b.moi("2"))
        Chessy.demander(b, OrdreChessy.Choisir(7, jour, RoleChessy.TANK)); recus(b); assertTrue(Chessy.heros(c.docs.value).isEmpty(), "une vieille demande ne recrée rien")
        b.creer("2"); assertEquals(1, Chessy.heros(c.docs.value).getValue("2").version)
        Chessy.demander(c, OrdreChessy.Reinitialiser(jour = jour)); assertTrue(Chessy.heros(c.docs.value).isEmpty(), "aussi depuis l'écran central")
    }

    @Test fun `une seule bourse pour toute la famille`() {
        val c = central(); val a = telephone(c, "1"); val b = telephone(c, "2"); recus(a, b); a.creer("1"); b.creer("2"); assertEquals(80, Chessy.bourse(c.docs.value), "chacun apporte ses 40 pièces")
        assertEquals(0, Chessy.heros(c.docs.value).getValue("1").pieces)
        // Une installation d'avant : chacun avait ses pièces, elles s'additionnent.
        val avant = listOf("x" to 120, "y" to 35).associate { (q, p) -> Chessy.heros(c.docs.value).getValue("1").copy(pieces = p).let { h -> c.ecrire(Chessy.TYPE, q, "contenu" to json.encodeToJsonElement(Heros.serializer(), h)).let { c.docs.value.entries.single { e -> e.key.id == q && e.key.type == Chessy.TYPE }.toPair() } } }
        assertEquals(155, Chessy.bourse(avant))
        // Deux achats en même temps, pour une seule bourse : le second est refusé, et la suite reste valable.
        val prix = Chessy.mien(c.docs.value, "1", jour)!!.boutique[0]!!.prix; c.ecrire(Chessy.BOURSE, "commune", "pieces" to prix); attendre("bourse") { listOf(a, b).all { Chessy.bourse(it.docs.value) == prix } }
        Chessy.demander(a, OrdreChessy.Acheter(1, jour, 0, porter = false)); recus(a); assertEquals(0, Chessy.bourse(c.docs.value))
        attendre("vide chez l'autre") { b.moi("2")!!.pieces == 0 }; Chessy.demander(b, OrdreChessy.Acheter(1, jour, 0, porter = false)); recus(b); assertEquals(2, Chessy.heros(c.docs.value).getValue("2").version); assertTrue(sac(c, "2").isEmpty()); assertEquals(1, sac(c, "1").size)
        b.ecrire(Chessy.BOURSE, "commune", "pieces" to 9999); recus(b); assertEquals(0, Chessy.bourse(c.docs.value), "personne ne l'écrit à la main")
    }

    private fun Telephone.ordre(o: OrdrePartie) { Parties.demander(this, o); recus(this) }
    private fun Central.partie() = Parties.partie(docs.value, "p")!!
    /** Chaque téléphone joue quand c'est à lui, d'après ce qu'il a reçu. */
    private fun jouer(c: Central, tels: Map<String, Telephone>, vagues: Int = 2, jusque: Int = 2_000) {
        var faits = 0
        while (c.partie().etape == EtapePartie.EN_COURS && faits++ < jusque) {
            val p = c.partie(); val pas = Parties.pas(c.docs.value, "p"); val qui = when (val t = Parties.rejouer(p, pas, null).attente()) { is Attente.Tour -> t.qui; Attente.Vague -> p.chef!!; Attente.Fin -> error("fini") }
            val t = tels.getValue(qui); attendre("pas reçus") { Parties.pas(t.docs.value, "p").size == pas.size && Parties.partie(t.docs.value, "p")?.etape == EtapePartie.EN_COURS }
            val k = Parties.rejouer(Parties.partie(t.docs.value, "p")!!, Parties.pas(t.docs.value, "p"), qui)
            val suite = when (val x = k.attente()) { is Attente.Tour -> Pas(k.a.combat.conseil(k.a.moi)).also { assertTrue(x.c === k.a.moi) }; else -> Pas(null, (k.a as maison.jeux.chessy.Defense).vagues < vagues) }
            t.ordre(OrdrePartie.Jouer("p", pas.size, suite.texte()))
        }
    }
    private fun aTrois(suite: (Central, Map<String, Telephone>) -> Unit) { val c = central(); val t = listOf("1", "2", "3").associateWith { telephone(c, it) }; recus(*t.values.toTypedArray()); t.forEach { (p, x) -> x.creer(p) }; attendre("tous") { t.values.all { Chessy.heros(it.docs.value).size == 3 } }; suite(c, t) }

    @Test fun `une defense a trois se joue sur trois telephones et chacun prend sa part une fois`() = aTrois { c, t ->
        val (a, b, d) = t.values.toList()
        a.ordre(OrdrePartie.Creer("p", GenrePartie.DEFENSE, listOf("2", "3", "9"), true, false, StatChessy.PV)); assertEquals(listOf("2", "3"), c.partie().invites); attendre("invité") { "p" in Parties.invitations(b.docs.value, "2", heure) }
        a.ordre(OrdrePartie.Lancer("p")); assertEquals(EtapePartie.INVITATION, c.partie().etape, "pas tout seul")
        b.ordre(OrdrePartie.Repondre("p", true)); b.ordre(OrdrePartie.Lancer("p")); assertEquals(EtapePartie.INVITATION, c.partie().etape, "seul l'hôte lance"); d.ordre(OrdrePartie.Repondre("p", true)); a.ordre(OrdrePartie.Lancer("p"))
        assertEquals(listOf("1", "2", "3"), c.partie().joueurs.map { it.qui }); assertEquals(1, c.partie().avec.size)
        b.ordre(OrdrePartie.Creer("q", GenrePartie.DEFENSE, listOf("1"), true, false, StatChessy.PV)); assertNull(Parties.partie(c.docs.value, "q"), "un seul combat à la fois")
        jouer(c, t); assertEquals(EtapePartie.FINIE, c.partie().etape)
        t.forEach { (q, x) ->
            attendre("fini") { Parties.partie(x.docs.value, "p")?.etape == EtapePartie.FINIE || Parties.partie(c.docs.value, "p") == null }; val p = Parties.partie(x.docs.value, "p")!!
            val gains = (Parties.rejouer(p, Parties.pas(x.docs.value, "p"), q).a as maison.jeux.chessy.Defense).gains; val avant = Chessy.bourse(c.docs.value); val h = x.moi(q)!!
            repeat(2) { Chessy.demander(x, OrdreChessy.Encaisser(x.moi(q)!!.version, jour, "p")) }; recus(x)
            val n = Chessy.heros(c.docs.value).getValue(q); assertEquals(h.version + 2, n.version); assertEquals(h.defenses - 1, n.defenses); assertEquals(gains.butin, n.sac); assertEquals(avant + gains.pieces, Chessy.bourse(c.docs.value)); assertEquals(gains.xp.getValue(StatChessy.PV), n.maitrises.getValue(StatChessy.PV).xp)
        }
        assertNull(Parties.partie(c.docs.value, "p"), "tout le monde a pris sa part")
    }

    @Test fun `un joueur qui part ou ne repond plus est remplace par l application`() = aTrois { c, t ->
        val (a, b, d) = t.values.toList(); a.ordre(OrdrePartie.Creer("p", GenrePartie.DEFENSE, listOf("2", "3"), false, false, StatChessy.PV)); listOf(b, d).forEach { it.ordre(OrdrePartie.Repondre("p", true)) }; a.ordre(OrdrePartie.Lancer("p")); assertTrue(c.partie().avec.isEmpty())
        fun tour() = (Parties.rejouer(c.partie(), Parties.pas(c.docs.value, "p"), null).attente() as? Attente.Tour)?.qui
        val qui = tour()!!; val autre = t.entries.first { it.key != qui }.value; autre.ordre(OrdrePartie.Jouer("p", 0, Pas(maison.jeux.chessy.GesteChessy(maison.jeux.chessy.Action.ATTAQUE, 0)).texte())); assertEquals(0, Parties.pas(c.docs.value, "p").size, "pas son tour")
        autre.ordre(OrdrePartie.Presser("p", 0)); assertEquals(0, Parties.pas(c.docs.value, "p").size, "trop tôt"); heure += Parties.PATIENCE; autre.ordre(OrdrePartie.Presser("p", 0)); autre.ordre(OrdrePartie.Presser("p", 0)); assertEquals(1, Parties.pas(c.docs.value, "p").size)
        a.ordre(OrdrePartie.Quitter("p")); d.ordre(OrdrePartie.Quitter("p")); assertEquals("2", c.partie().chef); if (c.partie().etape == EtapePartie.EN_COURS) { assertTrue(tour().let { it == "2" || it == null }); jouer(c, t, 1) }; assertEquals(EtapePartie.FINIE, c.partie().etape)
    }

    @Test fun `une arene face a face ou ensemble et Mme Picazombie`() = aTrois { c, t ->
        val (a, b, _) = t.values.toList()
        a.ordre(OrdrePartie.Creer("p", GenrePartie.ARENE, listOf("2"), true, true, StatChessy.DEGATS)); b.ordre(OrdrePartie.Repondre("p", true, StatChessy.ESQUIVE)); a.ordre(OrdrePartie.Lancer("p")); assertEquals(listOf(0, 1), c.partie().joueurs.map { it.camp }); assertTrue(c.partie().avec.isEmpty() && c.partie().adverses.isEmpty())
        jouer(c, t); val issues = listOf("1", "2").map { Parties.rejouer(c.partie(), Parties.pas(c.docs.value, "p"), it).a.gagne }; assertEquals(setOf(true, false), issues.toSet())
        attendre("fini") { listOf(a, b).all { Parties.partie(it.docs.value, "p")?.etape == EtapePartie.FINIE } }; Chessy.demander(a, OrdreChessy.Encaisser(1, jour, "p")); Chessy.demander(b, OrdreChessy.Encaisser(1, jour, "p")); recus(a, b); listOf("1" to StatChessy.DEGATS, "2" to StatChessy.ESQUIVE).forEach { (q, s) -> assertTrue(Chessy.heros(c.docs.value).getValue(q).maitrises.getValue(s).let { it.xp > 0 || it.rang > 2 }) }
        assertEquals(1, Chessy.heros(c.docs.value).values.sumOf { it.victoires })
    }

    @Test fun `une invitation s oublie et un heros en expedition n est pas invite`() = aTrois { c, t ->
        val (a, b, d) = t.values.toList(); Chessy.demander(d, OrdreChessy.Partir(1, jour, heure, 3)); recus(d); assertEquals(heure + 3 * Expedition.HEURE, Chessy.heros(c.docs.value).getValue("3").expedition?.fin)
        a.ordre(OrdrePartie.Creer("p", GenrePartie.BOSS, listOf("3"), true, false, StatChessy.PV)); assertNull(Parties.partie(c.docs.value, "p")); a.ordre(OrdrePartie.Creer("p", GenrePartie.BOSS, listOf("3", "2"), true, false, StatChessy.PV)); assertEquals(listOf("2"), c.partie().invites)
        b.ordre(OrdrePartie.Repondre("p", false)); assertEquals(listOf("2"), c.partie().refus); heure += Parties.INVITATION + 1; b.ordre(OrdrePartie.Repondre("p", true)); assertNull(Parties.partie(c.docs.value, "p"))
        a.ordre(OrdrePartie.Creer("q", GenrePartie.BOSS, listOf("2"), true, false, StatChessy.PV)); b.ordre(OrdrePartie.Repondre("q", true)); a.ordre(OrdrePartie.Lancer("q")); assertEquals(2, Parties.partie(c.docs.value, "q")!!.avec.size); assertEquals(4, (Parties.partie(c.docs.value, "q")!!.combat("1") as maison.jeux.chessy.Boss).heros.size)
    }
}
