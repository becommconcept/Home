package maison.regles

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.services.BruitVerre
import maison.services.Coffre
import maison.services.DetecteurDeplacement
import maison.services.DetecteurMouvement
import maison.services.Film
import maison.services.Service
import maison.services.Tampon
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Lien
import maison.socle.Noeud
import maison.socle.Telephone
import maison.socle.deType
import maison.socle.ecrire

class AlarmeTest {
    private val base = Files.createTempDirectory("alarme").toFile()
    private var maintenant = 1_800_000_000_000L
    private val central = Central(File(base, "central"), 0, arbitres = listOf(ArbitreAlarme { maintenant }))
    private val tel = File(base, "tel").apply { mkdirs() }.let { d ->
        Telephone.inscrire(d, Adresse("127.0.0.1", central.port), "tel", central.inviter().affiche)
        Telephone(d) { listOf(Adresse("127.0.0.1", central.port)) }.also { it.utiliser("1") }
    }
    @AfterTest fun ranger() { tel.fermer(); central.fermer(); base.deleteRecursively() }

    private val etat get() = Alarme.etat(central.docs.value)
    private val journal get() = central.docs.value.deType(Alarme.JOURNAL).map { it.texte("texte") }
    private fun attendre(quoi: String, ok: () -> Boolean) { val fin = System.currentTimeMillis() + 8_000; while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long : $quoi" }; Thread.sleep(10) } }
    private fun Noeud.dire(o: OrdreAlarme, quand: Long = maintenant) { Alarme.demander(this, o, quand) }
    /** Demande du téléphone, puis attente de son effet. */
    private fun tel(o: OrdreAlarme, ok: () -> Boolean) { attendre("liaison") { tel.lien.value == Lien.CONNECTE }; tel.dire(o); attendre("$o", ok) }
    private fun avancer(ms: Long) { maintenant += ms; central.dire(OrdreAlarme.Tic) }
    private fun reel() { central.dire(OrdreAlarme.Regler(ReglageAlarme(essai = false))) }
    private fun garder(mode: ModeAlarme = ModeAlarme.ABSENCE) { central.dire(OrdreAlarme.Activer(mode)); avancer(Alarme.DEPART); assertEquals(PhaseAlarme.ACTIVE, etat.phase) }

    @Test fun `le depart laisse sortir puis un seul indice previent sans sirene`() {
        reel(); central.dire(OrdreAlarme.Activer(ModeAlarme.ABSENCE))
        central.dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); assertEquals(PhaseAlarme.SORTIE, etat.phase)
        avancer(59_000); assertEquals(PhaseAlarme.SORTIE, etat.phase); avancer(1_000); assertEquals(PhaseAlarme.ACTIVE, etat.phase); assertNull(etat.echeance)
        central.dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); assertEquals(PhaseAlarme.ALERTE, etat.phase)
        val incident = Alarme.incidents(central.docs.value).single(); assertEquals(listOf(Indice.MOUVEMENT), Alarme.indicesDe(incident)); assertEquals(incident.id, etat.incident)
        repeat(20) { maintenant += 10_000; central.dire(OrdreAlarme.Relever(Indice.MOUVEMENT)) }
        assertEquals(PhaseAlarme.ALERTE, etat.phase); assertEquals(1, Alarme.incidents(central.docs.value).size)
        avancer(Alarme.CALME); assertEquals(PhaseAlarme.ACTIVE, etat.phase); assertTrue(Alarme.incidents(central.docs.value).single().oui("fini"))
    }

    @Test fun `deux indices sonnent apres le delai de retour`() {
        reel(); garder()
        central.dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); maintenant += 5_000; central.dire(OrdreAlarme.Relever(Indice.BRIS))
        assertEquals(PhaseAlarme.ALERTE, etat.phase); assertEquals(maintenant + 25_000, etat.echeance)
        avancer(25_000); assertEquals(PhaseAlarme.SIRENE, etat.phase); assertTrue(Alarme.incidents(central.docs.value).single().oui("sirene"))
        avancer(Alarme.DUREE_SIRENE); assertEquals(PhaseAlarme.ACTIVE, etat.phase)
    }

    @Test fun `le mode silencieux est le depart et ne sonne pas`() {
        garder(); central.dire(OrdreAlarme.Relever(Indice.DEPLACE)); central.dire(OrdreAlarme.Relever(Indice.DEBRANCHE)); avancer(Alarme.RETOUR)
        assertEquals(PhaseAlarme.ACTIVE, etat.phase); assertTrue(Alarme.incidents(central.docs.value).single().run { oui("aurait") && !oui("sirene") })
    }

    @Test fun `la nuit et le passage d un robot font oublier les mouvements`() {
        central.dire(OrdreAlarme.Activer(ModeAlarme.NUIT)); avancer(10_000); assertEquals(PhaseAlarme.ACTIVE, etat.phase)
        central.dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); assertEquals(PhaseAlarme.ACTIVE, etat.phase)
        central.dire(OrdreAlarme.Relever(Indice.BRIS)); assertEquals(PhaseAlarme.ALERTE, etat.phase)
        tel(OrdreAlarme.Couper()) { !etat.active }
        central.ecrire(Service.TYPE, "robot-1", "etat" to "travail"); garder()
        central.dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); assertEquals(PhaseAlarme.ACTIVE, etat.phase)
        central.ecrire(Service.TYPE, "robot-1", "etat" to "base"); central.dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); assertEquals(PhaseAlarme.ALERTE, etat.phase)
    }

    @Test fun `l ecran central ne coupe qu avec le code et bloque apres cinq erreurs`() {
        central.dire(OrdreAlarme.Activer(ModeAlarme.ABSENCE)); central.dire(OrdreAlarme.Couper()); assertFalse(etat.active, "Avant la surveillance, pas de code")
        garder(); central.dire(OrdreAlarme.Couper()); central.dire(OrdreAlarme.Couper("1234")); assertTrue(etat.active)
        central.dire(OrdreAlarme.Code("4821")); assertFalse(etat.code, "Pas de changement pendant la surveillance")
        tel(OrdreAlarme.Couper()) { !etat.active }
        central.dire(OrdreAlarme.Code("4821")); assertTrue(etat.code); garder()
        repeat(5) { central.dire(OrdreAlarme.Couper("0000")) }; central.dire(OrdreAlarme.Couper("4821")); assertTrue(etat.active, "Bloqué")
        maintenant += 5 * 60_000; central.dire(OrdreAlarme.Couper("4821")); assertFalse(etat.active)
        assertTrue("Cinq codes faux : saisie bloquée cinq minutes" in journal)
        attendre("journal") { tel.docs.value.deType(Alarme.JOURNAL).size == journal.size }; assertTrue(tel.docs.value.keys.none { it.type == Alarme.SECRET || it.type == Alarme.ORDRE })
    }

    @Test fun `un enregistrement se supprime en composant le code et la suppression est notee`() {
        reel(); central.dire(OrdreAlarme.Code("4821")); assertTrue(etat.code); garder()
        central.dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); assertEquals(PhaseAlarme.ALERTE, etat.phase)
        val inc = Alarme.incidents(central.docs.value).single().id
        central.dire(OrdreAlarme.Couper("4821")); assertFalse(etat.active)
        // Sans code, ou avec un code faux, rien n'est supprimé.
        central.dire(OrdreAlarme.Effacer(inc, "0000")); assertEquals(1, Alarme.incidents(central.docs.value).size)
        // Avec le bon code, l'enregistrement disparaît et la suppression est notée au journal.
        central.dire(OrdreAlarme.Effacer(inc, "4821")); assertTrue(Alarme.incidents(central.docs.value).isEmpty())
        assertTrue("Enregistrement supprimé" in journal)
    }

    @Test fun `un telephone ne peut ni ecrire l etat ni simuler un indice ni agir en retard`() {
        central.ecrire("profil", "1", "nom" to "A"); central.ecrire("profil", "2", "nom" to "B", "admin" to true); garder()
        attendre("liaison") { tel.lien.value == Lien.CONNECTE }
        tel.ecrire(Alarme.TYPE, "maison", "phase" to "COUPEE"); tel.dire(OrdreAlarme.Relever(Indice.BRIS)); tel.dire(OrdreAlarme.Couper(), maintenant - 10 * 60_000)
        attendre("refus") { "Demande arrivée trop tard, ignorée" in journal }; assertEquals(PhaseAlarme.ACTIVE, etat.phase)
        tel(OrdreAlarme.Couper()) { !etat.active }
        // Seul un administrateur règle l'alarme.
        tel.dire(OrdreAlarme.Regler(ReglageAlarme(essai = false))); tel(OrdreAlarme.Activer(ModeAlarme.NUIT)) { etat.active }; assertTrue(Alarme.reglage(central.docs.value).essai)
    }

    @Test fun `la sirene se declenche et s arrete a la main depuis un telephone`() {
        garder(); tel(OrdreAlarme.Sirene) { etat.phase == PhaseAlarme.SIRENE }; assertNotNull(etat.incident)
        central.dire(OrdreAlarme.Taire); assertEquals(PhaseAlarme.SIRENE, etat.phase); tel(OrdreAlarme.Taire) { etat.phase == PhaseAlarme.ACTIVE }
    }

    @Test fun `la camera en direct est reservee aux administrateurs notee et limitee`() {
        fun regards() = Alarme.regards(central.docs.value, maintenant).map { it.texte("qui") }
        central.ecrire("profil", "1", "nom" to "A"); central.ecrire("profil", "2", "nom" to "B", "admin" to true); attendre("liaison") { tel.lien.value == Lien.CONNECTE }
        // Ni un téléphone ni un admin ne s'habilite lui-même ; l'écran central seul le fait, pour un téléphone précis.
        central.ecrire("profil", "1", "admin" to true); tel.dire(OrdreAlarme.Habiliter(mapOf("1" to "t"))); tel.ecrire(Alarme.VOYANTS, "maison", "contenu" to "x"); tel.dire(OrdreAlarme.Regarder("t"))
        tel(OrdreAlarme.Activer(ModeAlarme.NUIT)) { etat.active }; assertTrue(regards().isEmpty()); assertTrue(Alarme.voyants(central.docs.value).isEmpty())
        tel(OrdreAlarme.Couper()) { !etat.active }; central.dire(OrdreAlarme.Habiliter(mapOf("1" to "autre", "2" to "t"))); tel.dire(OrdreAlarme.Regarder("t")); tel(OrdreAlarme.Activer(ModeAlarme.NUIT)) { etat.active }; assertTrue(regards().isEmpty())
        tel(OrdreAlarme.Couper()) { !etat.active }; central.dire(OrdreAlarme.Habiliter(mapOf("1" to "t"))); central.ecrire("profil", "1", "admin" to false); assertFalse(Alarme.peutRegarder(central.docs.value, "1", "t")); central.ecrire("profil", "1", "admin" to true)
        tel(OrdreAlarme.Activer(ModeAlarme.NUIT)) { etat.active }; tel(OrdreAlarme.Regarder("t")) { regards() == listOf("1") }
        maintenant += 60_000; tel.dire(OrdreAlarme.Regarder("t")); tel(OrdreAlarme.Couper()) { !etat.active }; assertTrue(journal.none { it.contains("regardée") }, "La consultation n’est pas inscrite au journal")
        maintenant += Alarme.DUREE_REGARD; assertTrue(regards().isEmpty()); tel(OrdreAlarme.Regarder("t")) { regards().isNotEmpty() }; tel(OrdreAlarme.NePlusRegarder("t")) { regards().isEmpty() }
        tel(OrdreAlarme.Regarder("t")) { regards().isNotEmpty() }; central.dire(OrdreAlarme.Habiliter(emptyMap())); assertTrue(regards().isEmpty())
    }

    @Test fun `le mot de passe des preferences bloque apres cinq erreurs et se secourt`() {
        val range = HashMap<String, String>()
        fun mot() = MotDePasse(object : Coffre { override fun lire(nom: String) = range[nom]; override fun garder(nom: String, valeur: String?) { if (valeur == null) range.remove(nom) else range[nom] = valeur } }) { maintenant }
        val m = mot(); assertFalse(m.defini); assertFalse(m.ouvrir("")); assertFalse(MotDePasse.valable("court"))
        val secours = m.choisir("vigne-2026"); assertTrue(m.defini); assertTrue(m.ouvrir("vigne-2026")); assertFalse(m.ouvrir("Vigne-2026")); assertTrue(range.values.none { "vigne" in it || secours in it })
        repeat(4) { m.ouvrir("faux") }; assertTrue(m.bloque > 0); assertFalse(mot().ouvrir("vigne-2026"), "Bloqué même après un redémarrage"); assertFalse(m.secourir(secours))
        maintenant += 5 * 60_000; assertEquals(0, m.bloque); assertTrue(m.secourir(secours.lowercase())); m.choisir("nouveau-mot"); assertFalse(m.ouvrir("vigne-2026")); assertTrue(m.ouvrir("nouveau-mot")); assertFalse(m.secourir(secours))
    }

    @Test fun `l activation est proposee une fois par absence`() {
        central.dire(OrdreAlarme.Dehors(true)); val quand = etat.proposee; assertTrue(quand > 0); maintenant += 1_000; central.dire(OrdreAlarme.Dehors(true)); assertEquals(quand, etat.proposee)
        garder(); tel(OrdreAlarme.Couper()) { !etat.active }; val apres = etat; central.dire(OrdreAlarme.Dehors(true)); assertEquals(apres, etat)
        central.dire(OrdreAlarme.Dehors(false)); assertEquals(0, etat.proposee)
    }

    @Test fun `les films s ajoutent puis s effacent au bout d une semaine`() {
        garder(); central.dire(OrdreAlarme.Relever(Indice.MOUVEMENT)); val i = etat.incident!!
        val ids = (0..2).map { central.joindre(byteArrayOf(it.toByte())) }; central.dire(OrdreAlarme.Joindre(i, image = ids[0])); ids.drop(1).forEach { central.dire(OrdreAlarme.Joindre(i, film = it)) }
        assertEquals(ids.drop(1), Alarme.films(Alarme.incidents(central.docs.value).single()))
        central.fichiers.nettoyer(central.docs.value.values, System.currentTimeMillis() + 2 * 86_400_000L); assertEquals(3, central.fichiers.presents.value.size)
        avancer(Alarme.CALME); maintenant += Alarme.GARDE_FILMS; Alarme.purger(central, maintenant); assertTrue(Alarme.incidents(central.docs.value).isEmpty())
        central.fichiers.nettoyer(central.docs.value.values, System.currentTimeMillis() + 2 * 86_400_000L); assertTrue(central.fichiers.presents.value.isEmpty())
    }

    private fun image(clarte: Float = 100f, corps: IntRange = IntRange.EMPTY) = FloatArray(32 * 24) { clarte + (it % 7) + if (it % 32 in corps && it / 32 > 6) 60 else 0 }

    @Test fun `un corps qui passe est vu mais pas la lumiere ni le noir`() {
        val d = DetecteurMouvement(2)
        repeat(20) { assertFalse(d.voir(image())) }
        assertFalse(d.voir(image(corps = 3..6))); assertFalse(d.voir(image(corps = 5..8))); assertTrue(d.voir(image(corps = 7..10)))
        val l = DetecteurMouvement(3); repeat(20) { l.voir(image(60f)) }; repeat(20) { assertFalse(l.voir(image(140f)), "Lampe allumée") }
        val n = DetecteurMouvement(3); repeat(20) { n.voir(image(1f)) }; assertTrue(n.noir); repeat(5) { assertFalse(n.voir(image(1f, 3..4))) }
        assertEquals(50f, DetecteurMouvement.reduire(640, 480) { x, _ -> if (x < 320) 50 else 200 }[0])
    }

    @Test fun `un choc n est pas un deplacement`() {
        val d = DetecteurDeplacement(); var t = 0L
        fun pose(x: Float, y: Float, z: Float, fois: Int) = (1..fois).any { t += 200; d.voir(x, y, z, t) }
        assertFalse(pose(0f, 9.8f, 0f, 20)); assertFalse(pose(6f, 9f, 3f, 1)); assertFalse(pose(0f, 9.8f, 0f, 20)); assertTrue(pose(0f, 7f, 7f, 10))
    }

    @Test fun `le film se relit et se reunit`() {
        val a = Film(480, 640, 250_000, List(8) { ByteArray(101 + it) { i -> i.toByte() } }, ByteArray(64_000) { (it % 100).toByte() })
        val b = Film.lire(a.enAvi())!!
        assertEquals(listOf(480, 640, 250_000, 8), listOf(b.largeur, b.hauteur, b.microsParImage, b.images.size)); assertEquals(2_000, b.duree)
        a.images.zip(b.images).forEach { (x, y) -> assertTrue(x.contentEquals(y)) }; assertTrue(a.son.contentEquals(b.son))
        val r = Film.reunir(listOf(a, b))!!; assertEquals(16, r.images.size); assertEquals(128_000, r.son.size)
        assertNull(Film.lire(ByteArray(300))); assertNull(Film.lire(a.enAvi().copyOf(5_000)))
    }

    @Test fun `le tampon ne garde que les dernieres secondes et le verre a son seuil`() {
        val t = Tampon<Int>(10_000); (0..30).forEach { t.ajouter(it * 1_000L, it) }; assertEquals((20..30).toList(), t.prendre().map { it.second }); assertTrue(t.prendre().isEmpty())
        val notes = FloatArray(521); notes[437] = .3f; assertTrue(BruitVerre.reconnu(notes, 2)); assertFalse(BruitVerre.reconnu(notes, 1)); notes[437] = 0f; notes[0] = 1f; assertFalse(BruitVerre.reconnu(notes, 3))
    }
}
