package maison.socle

import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiaisonTest {
    private val base = Files.createTempDirectory("maison").toFile()
    private val ouverts = mutableListOf<Noeud>()

    @AfterTest fun ranger() { ouverts.forEach { it.fermer() }; base.deleteRecursively() }

    private fun central(port: Int = 0, horloge: () -> Long = System::currentTimeMillis) =
        Central(File(base, "central"), port, horloge).also(ouverts::add)

    private fun telephone(c: Central, nom: String): Telephone {
        val d = File(base, nom).apply { mkdirs() }
        if (!Telephone.estInscrit(d)) Telephone.inscrire(d, Adresse("127.0.0.1", c.port), nom, c.inviter().affiche)
        val port = c.port
        return Telephone(d) { listOf(Adresse("127.0.0.1", port)) }.also(ouverts::add)
    }

    @Test fun `une donnee privee n arrive que sur les telephones des deux personnes`() {
        val c = central(); val a = telephone(c, "a"); val b = telephone(c, "b"); val t = telephone(c, "t")
        a.utiliser("1"); b.utiliser("2"); t.utiliser("3")
        fun Noeud.secret() = docs.value[Cle("message", "s")]
        c.ecrire("message", "s", "texte" to "Avant", ENTRE to listOf("1", "2"))
        attendre("a et b") { a.secret() != null && b.secret() != null }
        b.ecrire("message", "s", "texte" to "Secret", ENTRE to listOf("1", "2", "3"))
        attendre("modifié") { a.secret()?.texte("texte") == "Secret" }
        assertEquals(listOf("1", "2"), c.secret()?.liste(ENTRE))
        // Un tiers ne le reçoit pas, ne le change pas, et ne le retrouve pas en revenant.
        t.ecrire("message", "s", "texte" to "Changé"); c.ecrire("article", "lait", "nom" to "Lait")
        attendre("t") { t.lait() != null && t.enAttente == 0 }
        assertNull(t.secret()); assertEquals("Secret", c.secret()?.texte("texte"))
        t.couper(); c.ecrire("article", "pain", "nom" to "Pain"); attendre("retour de t") { t.docs.value[Cle("article", "pain")] != null }
        assertNull(t.secret()); assertFalse("Secret" in File(base, "t/copie.jsonl").readText())
        // Le téléphone change de main : le message le quitte, puis suit la personne.
        a.utiliser("3"); assertNull(a.secret()); assertFalse("Secret" in File(base, "a/copie.jsonl").readText())
        c.ecrire("article", "sel", "nom" to "Sel"); attendre("a relié") { a.docs.value[Cle("article", "sel")] != null }; assertNull(a.secret())
        t.utiliser("1"); attendre("t devient 1") { t.secret()?.texte("texte") == "Secret" }
    }

    @Test fun `une donnee privee attend un ecran central qui sait la garder`() {
        val ancien = Central(File(base, "central"), 0, version = 3).also(ouverts::add)
        val a = telephone(ancien, "a"); a.utiliser("1")
        attendre("liaison") { a.lien.value == Lien.CONNECTE && a.centralAncien.value }
        a.ecrire("message", "s", "texte" to "Secret", ENTRE to listOf("1", "2")); a.ecrire("message", "s", "texte" to "Corrigé"); a.ecrire("article", "lait", "nom" to "Lait")
        attendre("lait") { ancien.lait() != null }; a.couper(); Thread.sleep(300)
        attendre("retour") { a.lien.value == Lien.CONNECTE }
        assertNull(ancien.docs.value[Cle("message", "s")]); assertEquals("Corrigé", a.docs.value[Cle("message", "s")]?.texte("texte"))
        val port = ancien.port; ancien.fermer()
        val c = central(port); attendre("parti") { a.reessayer(); c.docs.value[Cle("message", "s")]?.texte("texte") == "Corrigé" }
        assertEquals(listOf("1", "2"), c.docs.value[Cle("message", "s")]?.liste(ENTRE))
    }

    private fun attendre(quoi: String, ok: () -> Boolean) {
        val fin = System.currentTimeMillis() + 8_000
        while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long : $quoi" }; Thread.sleep(10) }
    }

    private fun Noeud.lait() = docs.value[Cle("article", "lait")]

    @Test fun `un changement arrive sur tous les appareils`() {
        val c = central(); val a = telephone(c, "a"); val b = telephone(c, "b")
        a.ecrire("article", "lait", "nom" to "Lait")
        attendre("b") { b.lait()?.texte("nom") == "Lait" }
        c.ecrire("article", "lait", "fait" to true)
        attendre("a et b") { a.lait()?.oui("fait") == true && b.lait()?.oui("fait") == true }
        assertEquals("Lait", a.lait()?.texte("nom"))
    }

    @Test fun `hors ligne les changements attendent puis partent`() {
        val c = central(); val a = telephone(c, "a")
        a.ecrire("article", "lait", "nom" to "Lait")
        attendre("central") { c.lait() != null && a.enAttente == 0 }
        val port = c.port
        c.fermer()
        attendre("coupure") { a.lien.value == Lien.CHERCHE }
        a.ecrire("article", "lait", "nom" to "Lait entier")
        a.ecrire("article", "pain", "nom" to "Pain")
        assertEquals("Lait entier", a.lait()?.texte("nom"))
        a.fermer()

        val c2 = central(port)
        assertEquals("Lait", c2.lait()?.texte("nom"))
        c2.ecrire("article", "lait", "quantite" to 2)
        val a2 = telephone(c2, "a")
        attendre("fusion") { c2.lait()?.texte("nom") == "Lait entier" && c2.docs.value.deType("article").size == 2 && a2.enAttente == 0 }
        attendre("retour") { a2.lait()?.nombre("quantite") == 2L }
        assertEquals("Lait entier", a2.lait()?.texte("nom"))
    }

    @Test fun `une photo arrive entiere meme envoyee hors ligne ou reclamee trop tot`() {
        val c = central(); val a = telephone(c, "a"); val b = telephone(c, "b")
        val photo = ByteArray(300_000) { (it * 31 % 251).toByte() }
        attendre("liaison") { a.lien.value == Lien.CONNECTE && b.lien.value == Lien.CONNECTE }
        b.demander(Fichiers.empreinte(photo))
        val id = a.joindre(photo)
        attendre("central") { c.fichiers.lire(id) != null }
        attendre("b") { b.fichiers.lire(id)?.readBytes().contentEquals(photo) }
        val port = c.port; c.fermer()
        attendre("coupure") { a.lien.value == Lien.CHERCHE }
        val son = a.joindre(byteArrayOf(1, 2, 3))
        a.fermer()
        val c2 = central(port); telephone(c2, "a")
        attendre("envoi au retour") { c2.fichiers.lire(son) != null }
        val d = c2.joindre(byteArrayOf(9)); b.demander(d); b.reessayer()
        attendre("depuis l'écran central") { b.reessayer(); b.fichiers.lire(d) != null }
    }

    @Test fun `un fichier abime ou mal nomme est refuse et les anciens non cites sont retires`() {
        val f = Fichiers(File(base, "f"))
        val r = Reception(f)
        assertFailsWith<IOException> { r.recevoir(Message.Piece("../x", 0, 1, "AA==")) }
        assertFailsWith<IOException> { r.recevoir(Message.Piece("0".repeat(64), 0, 1, "AA==")) }
        val a = f.ajouter(byteArrayOf(1)); val b = f.ajouter(byteArrayOf(2))
        val docs = listOf(Doc("profil", "1", mapOf("photo" to kotlinx.serialization.json.JsonPrimitive(a))))
        f.nettoyer(docs, System.currentTimeMillis()); assertEquals(setOf(a, b), f.presents.value)
        f.nettoyer(docs, System.currentTimeMillis() + 2 * 86_400_000L); assertEquals(setOf(a), f.presents.value)
    }

    @Test fun `le second chemin prend le relais`() {
        val c = central(); telephone(c, "a").fermer()
        val muet = java.net.ServerSocket(0).use { it.localPort }
        val bon = Adresse("127.0.0.1", c.port)
        var chemins = listOf(Adresse("127.0.0.1", muet), bon)
        val a = Telephone(File(base, "a")) { chemins }.also(ouverts::add)
        attendre("relais") { a.voie.value == bon && a.lien.value == Lien.CONNECTE }
        chemins = emptyList(); a.couper()
        attendre("coupure") { a.voie.value == null && a.lien.value == Lien.CHERCHE }
        c.ecrire("article", "lait", "nom" to "Lait")
        chemins = listOf(bon)
        attendre("retour") { a.reessayer(); a.lait() != null }
    }

    @Test fun `un article supprime ne revient pas`() {
        val c = central(); val a = telephone(c, "a")
        c.ecrire("article", "lait", "nom" to "Lait")
        attendre("a") { a.lait() != null }
        c.supprimer("article", "lait")
        a.ecrire("article", "lait", "nom" to "Lait bio")
        attendre("suppression") { a.lait()?.supprime == true && a.enAttente == 0 }
        assertTrue(c.docs.value.deType("article").isEmpty())
    }

    @Test fun `le code sert une fois et expire`() {
        var t = 0L
        val c = central { t }
        val adresse = Adresse("127.0.0.1", c.port)
        val code = c.inviter().code
        Telephone.inscrire(File(base, "x"), adresse, "x", code.lowercase())
        assertFailsWith<CodeRefuse> { Telephone.inscrire(File(base, "y"), adresse, "y", code) }
        val tardif = c.inviter().code
        t += Central.DUREE_CODE + 1
        assertFailsWith<CodeRefuse> { Telephone.inscrire(File(base, "y"), adresse, "y", tardif) }
        assertEquals(listOf("x"), c.appareils.value.map { it.nom })
    }

    @Test fun `cinq mauvais codes annulent l invitation`() {
        val c = central(); val bon = c.inviter().code; val adresse = Adresse("127.0.0.1", c.port)
        val faux = if (bon == "22222222") "33333333" else "22222222"
        repeat(5) { assertFailsWith<CodeRefuse> { Telephone.inscrire(File(base, "y"), adresse, "y", faux) } }
        attendre("annulation") { c.invitation.value == null }
        assertFailsWith<CodeRefuse> { Telephone.inscrire(File(base, "y"), adresse, "y", bon) }
        assertFalse(Telephone.estInscrit(File(base, "y")))
    }

    @Test fun `un appareil oublie est coupe et le sait`() {
        val c = central(); val a = telephone(c, "a")
        attendre("connexion") { c.connectes.value.size == 1 }
        c.oublier(c.appareils.value.single().id)
        attendre("oubli") { a.lien.value == Lien.OUBLIE }
        assertTrue(c.connectes.value.isEmpty())
        c.ecrire("article", "lait", "nom" to "Lait")
        Thread.sleep(200)
        assertNull(a.lait())
    }

    @Test fun `rien de lisible ne circule sur le reseau`() {
        val c = central()
        val vu = java.io.ByteArrayOutputStream()
        val relais = ServerSocket(0)
        fun copier(de: Socket, vers: Socket) = thread(isDaemon = true) {
            runCatching {
                val t = ByteArray(8192)
                while (true) { val n = de.getInputStream().read(t); if (n < 0) break; synchronized(vu) { vu.write(t, 0, n) }; vers.getOutputStream().write(t, 0, n) }
            }
            de.close(); vers.close()
        }
        thread(isDaemon = true) {
            runCatching { while (true) { val x = relais.accept(); val y = Socket("127.0.0.1", c.port); copier(x, y); copier(y, x) } }
        }
        val adresse = Adresse("127.0.0.1", relais.localPort)
        val d = File(base, "z"); val code = c.inviter().code
        Telephone.inscrire(d, adresse, "Zoe", code)
        val z = Telephone(d) { listOf(adresse) }.also(ouverts::add)
        z.ecrire("message", "1", "texte" to "Rendez-vous secret")
        attendre("message") { c.docs.value[Cle("message", "1")] != null && z.enAttente == 0 }
        val brut = synchronized(vu) { vu.toByteArray().toString(Charsets.ISO_8859_1) }
        for (mot in listOf("secret", "Zoe", code, "message")) assertFalse(mot in brut, mot)
        relais.close()
    }

    @Test fun `une coupure pendant l ecriture ne perd que la derniere ligne`() {
        val c = central(); c.ecrire("article", "lait", "nom" to "Lait"); c.fermer()
        File(base, "central/donnees.jsonl").appendText("{\"type\":\"arti")
        val c2 = central()
        assertEquals("Lait", c2.lait()?.texte("nom"))
        c2.ecrire("article", "pain", "nom" to "Pain"); c2.fermer()
        assertEquals(2, central().docs.value.deType("article").size)
    }

    @Test fun `dix telephones en meme temps finissent identiques`() {
        val c = central(); val tous = (1..10).map { telephone(c, "t$it") }
        tous.mapIndexed { i, t -> thread { repeat(20) { n -> t.ecrire("article", "${n % 5}", "t$i" to n) } } }.forEach { it.join() }
        attendre("envois") { tous.all { it.enAttente == 0 } }
        attendre("egalite") { tous.all { it.docs.value == c.docs.value } }
        assertEquals(5, c.docs.value.size)
        assertEquals(10, c.docs.value.getValue(Cle("article", "0")).champs.size)
    }

    @Test fun `les modules se separent par role et refusent les doublons`() {
        val m = Module("courses", "Courses", Onglet.FAMILLE, setOf("article"))
        val n = Module("miroir", "Miroir", Onglet.LOISIRS, emptySet(), setOf(Role.CENTRAL))
        assertEquals(listOf(m, n), Modules(listOf(m, n)).pour(Role.CENTRAL))
        assertEquals(listOf(m), Modules(listOf(m, n)).pour(Role.TELEPHONE))
        assertTrue(Modules(listOf(m)).pour(Role.TELEPHONE, setOf("courses")).isEmpty())
        assertFailsWith<IllegalArgumentException> { Modules(listOf(m, m.copy(id = "autre"))) }
    }

    @Test fun `un passage direct arrive au bon appareil avec sa vraie origine`() {
        val c = central(); val a = telephone(c, "a"); val b = telephone(c, "b")
        attendre("liaison") { a.lien.value == Lien.CONNECTE && b.lien.value == Lien.CONNECTE }
        val recus = java.util.concurrent.CopyOnWriteArrayList<String>()
        listOf(c to "c", a to "a", b to "b").forEach { (n, nom) -> n.ecouter { de, m -> recus += "$nom<${if (de == a.appareil) "a" else if (de == b.appareil) "b" else de}:$m" } }
        assertTrue(a.direct(null, "tous")); attendre("tous") { recus.size == 2 }
        assertEquals(setOf("c<a:tous", "b<a:tous"), recus.toSet()); recus.clear()
        assertTrue(b.direct(a.appareil, "x")); assertTrue(c.direct(b.appareil, "y")); assertTrue(b.direct(Central.ID, "z"))
        attendre("directs") { recus.size == 3 }; assertEquals(setOf("a<b:x", "b<central:y", "c<b:z"), recus.toSet())
        c.fermer(); attendre("coupure") { a.lien.value == Lien.CHERCHE }; assertFalse(a.direct(null, "perdu"))
    }
}
