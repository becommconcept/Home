package maison.app

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import maison.regles.Passage
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Lien
import maison.socle.Telephone
import maison.socle.ecrire
import maison.socle.json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vrais échanges chiffrés entre un écran central et un téléphone. */
class PassagesWifiTest {
    private val dossier = Files.createTempDirectory("passages").toFile()
    private val central = Central(File(dossier, "central"), 0)
    private var tel: Telephone? = null

    @After fun ranger() { tel?.fermer(); central.fermer(); dossier.deleteRecursively() }

    private fun attendre(ok: () -> Boolean) { val fin = System.currentTimeMillis() + 8_000; while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long" }; Thread.sleep(10) } }

    @Test fun `seul un administrateur recoit l historique`() = runBlocking {
        val d = File(dossier, "tel").apply { mkdirs() }; val adresse = Adresse("127.0.0.1", central.port)
        listOf("1", "2").forEach { central.ecrire("profil", it, "nom" to "Prénom $it") }; central.ecrire("profil", "2", "admin" to true)
        File(dossier, "central/passages.json").writeText(json.encodeToString(listOf(Passage("a", "Tel", "1", System.currentTimeMillis() - 7_200_000, System.currentTimeMillis() - 3_600_000))))
        val maison = PassagesWifi(); val suivi = maison.demarrer(central, File(dossier, "central")) { false }; attendre { maison.carnet != null }
        Telephone.inscrire(d, adresse, "tel", central.inviter().affiche); val t = Telephone(d) { listOf(adresse) }.also { tel = it }
        val poste = PassagesWifi(); central.ecouter { de, m -> maison.recevoir(central, de, m) }; t.ecouter { de, m -> poste.recevoir(t, de, m) }
        t.utiliser("1"); attendre { central.profils.value.containsValue("1") && t.lien.value == Lien.CONNECTE }
        poste.demander(t).let { (l, s) -> assertNull(l); assertTrue(s!!.contains("administrateur")) }
        t.utiliser("2"); attendre { central.profils.value.values.toList() == listOf("2") && t.lien.value == Lien.CONNECTE }
        poste.demander(t).let { (l, s) -> assertNull(s); assertEquals("1", l!!.single().profil) }
        // Un autre téléphone ne peut pas répondre à la place de l'écran central, et les appels passent toujours.
        assertFalse(poste.recevoir(t, "autre", "passages:[]")); assertFalse(poste.recevoir(t, Central.ID, "{}"))
        // Rien n'est diffusé avec les données partagées.
        assertTrue(t.docs.value.keys.none { it.type.startsWith("passage") })
        suivi.cancel()
    }
}
