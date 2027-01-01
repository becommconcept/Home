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
    private fun central(port: Int = 0, version: Int = 10) = Central(File(base, "central"), port, version = version, arbitres = listOf(ArbitreChessy({ jour }, { heure }))).also(ouverts::add)
    private fun telephone(c: Central, profil: String): Telephone {
        val d = File(base, "tel$profil").apply { mkdirs() }; val port = c.port
        if (!Telephone.estInscrit(d)) Telephone.inscrire(d, Adresse("127.0.0.1", port), profil, c.inviter().affiche)
        return Telephone(d) { listOf(Adresse("127.0.0.1", port)) }.also { it.utiliser(profil); ouverts += it }
    }
    private fun attendre(quoi: String, ok: () -> Boolean) { val fin = System.currentTimeMillis() + 8_000; while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long : $quoi" }; Thread.sleep(10) } }
    private fun recus(vararg t: Telephone) = attendre("reçus") { t.all { it.enAttente == 0 && it.lien.value == Lien.CONNECTE } }
    private fun Telephone.moi(p: String) = Chessy.mien(docs.value, p, jour)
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
        assertEquals(vu, Chessy.heros(c.docs.value)["1"], "le téléphone avait déjà le bon résultat"); assertEquals(vu, a.moi("1")); assertTrue(c.docs.value.deType(Chessy.ORDRE).isEmpty())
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
        val c = central(version = 9); val a = telephone(c, "1"); attendre("relié") { a.lien.value == Lien.CONNECTE }; Chessy.demander(a, OrdreChessy.Choisir(0, jour, RoleChessy.TANK)); Thread.sleep(300)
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
        attendre("accepté") { Chessy.echanges(a.docs.value)["e"]?.etat == EtatEchange.ACCEPTE }; a.clore("e"); assertEquals(listOf(gants), sac(c, "1")); assertTrue(Chessy.echanges(c.docs.value).isEmpty()); a.clore("e"); assertEquals(listOf(gants), sac(c, "1")); assertEquals(Chessy.heros(c.docs.value)["1"], a.moi("1"))
    }

    @Test fun `un echange refuse ou annule rend l objet et un cadeau ne demande rien`() = salon { c, a, b ->
        a.proposer("e", casque, gants); b.repondre("e", false); attendre("refusé") { Chessy.echanges(a.docs.value)["e"]?.etat == EtatEchange.REFUSE }; a.clore("e"); assertEquals(listOf(casque), sac(c, "1")); assertEquals(listOf(gants), sac(c, "2"))
        a.proposer("f", casque, null); a.clore("f"); assertEquals(listOf(casque), sac(c, "1"))
        a.proposer("g", casque, null); b.repondre("g", true); assertEquals(listOf(gants, casque), sac(c, "2")); attendre("pris") { Chessy.echanges(a.docs.value)["g"]?.etat == EtatEchange.ACCEPTE }; a.clore("g"); assertTrue(sac(c, "1").isEmpty())
    }

    @Test fun `on n accepte pas sans l objet demande et personne n ecrit un echange a la main`() = salon { c, a, b ->
        a.proposer("e", casque, gants); attendre("vu") { "e" in Chessy.echanges(b.docs.value) }; Chessy.demander(b, OrdreChessy.Vendre(b.moi("2")!!.version, jour, 0)); recus(b); b.repondre("e", true)
        assertTrue(sac(c, "2").isEmpty()); assertEquals(EtatEchange.PROPOSE, Chessy.echanges(c.docs.value).getValue("e").etat); assertEquals(Chessy.heros(c.docs.value)["2"], b.moi("2"), "les demandes suivantes restent valables")
        b.ecrire(Chessy.ECHANGE, "x", "contenu" to json.encodeToJsonElement(Echange.serializer(), Echange("1", "2", casque))); recus(b); assertEquals(setOf("e"), Chessy.echanges(c.docs.value).keys)
    }

    private fun Telephone.creer(p: String) { Chessy.demander(this, OrdreChessy.Choisir(0, jour, RoleChessy.TANK)); recus(this); attendre("créé") { moi(p) != null && !Chessy.enRoute(docs.value) } }

    @Test fun `l expedition suit l horloge de l ecran central`() {
        val c = central(); val a = telephone(c, "1"); recus(a); a.creer("1"); fun h() = Chessy.heros(c.docs.value).getValue("1")
        Chessy.demander(a, OrdreChessy.Partir(1, jour, 5)); recus(a); assertEquals(heure + Expedition.DUREE, h().expedition?.fin)
        Chessy.demander(a, OrdreChessy.Ouvrir(2, jour, Long.MAX_VALUE / 2)); recus(a); assertNotNull(h().expedition, "l'horloge du téléphone ne compte pas"); assertEquals(3, h().version)
        heure += Expedition.DUREE; attendre("à jour") { a.moi("1")!!.version == 3 }; val coffre = Chessy.coffre(a.moi("1")!!, jour)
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
}
