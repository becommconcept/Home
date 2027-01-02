package maison.regles

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.services.Bluetooth
import maison.services.Coffre
import maison.services.Commandes
import maison.services.Echange
import maison.services.Panne
import maison.services.Reconnexion
import maison.services.Reponse
import maison.services.Requete
import maison.services.Reseau
import maison.services.Service
import maison.services.ServiceSerrure
import maison.services.Welock
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Lien
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.Telephone
import maison.socle.ecrire
import maison.socle.enJson

class SerrureTest {
    private val base = Files.createTempDirectory("serrure").toFile()
    private var maintenant = 1_800_000_000_000L
    private val arbitre = ArbitreSerrure { maintenant }
    private val central = Central(File(base, "central"), 0, arbitres = listOf(arbitre))
    private val secrets = HashMap<String, String>()
    private val coffre = object : Coffre { override fun lire(nom: String) = secrets[nom]; override fun garder(nom: String, valeur: String?) { if (valeur == null) secrets -= nom else secrets[nom] = valeur } }
    private val appels = ArrayList<Requete>()
    private var ouverture: () -> Reponse = { Reponse(200, """{"code":0,"data":{"command":"${"U1abcDEF1234567".toByteArray().joinToString("") { "%02x".format(it) }}"}}""") }
    private var batterie = 64
    private var defi = byteArrayOf(0x55, 0x30, 0xC8.toByte(), 64)
    private var confirme = true
    private var presente = true
    private var coupe = false
    private val ordres = ArrayList<ByteArray>()
    private var liaisons = 0
    private val bluetooth = object : Bluetooth {
        override fun <T> joindre(adresse: String?, nom: String, faire: (Echange) -> T): T {
            assertEquals("AA:BB:CC:DD:EE:0F" to "WeLockA", adresse to nom)
            if (!presente) throw Panne("Serrure introuvable en Bluetooth"); liaisons++
            val recus = ArrayDeque<ByteArray>()
            return faire(object : Echange {
                override val signal = -67
                override fun ecrire(octets: ByteArray) {
                    if (octets[1].toInt() == 0x30) { recus += byteArrayOf(0x55, 0x31, 1); recus += defi.copyOf().also { if (it.size == 4) it[3] = batterie.toByte() } }
                    else { ordres += octets; if (coupe) throw Panne("coupure"); recus += defi; if (confirme) recus += byteArrayOf(0x55, 0x31, 1) }
                }
                override fun attendre(ms: Long) = recus.removeFirstOrNull()
            })
        }
    }
    private val welock = Welock(coffre, Reseau { r -> appels += r; when {
        r.url.endsWith("/Account/token/welock") -> Reponse(200, if ("password=bon" in r.corps!!) """{"code":0,"data":{"access_token":"j"}}""" else """{"code":1003,"msg":"x"}""")
        r.entetes["Authorization"] != "j" -> Reponse(401, "")
        r.url.endsWith("/Device/GetDevices") -> Reponse(200, """{"code":0,"data":[{"deviceNumber":"BOX","ble":[]},{"deviceNumber":"N 1","deviceName":"Entrée","model":"SECBN51","ble":[{"deviceName":"WeLockA","deviceMac":"aabbccddee0f"}]}]}""")
        else -> ouverture()
    } }, bluetooth) { maintenant }
    private val service = ServiceSerrure(central, welock) { maintenant }
    private val envois get() = ordres.size
    private val etat get() = Serrure.etat(central.docs.value)
    private val journal get() = Serrure.journal(central.docs.value).map { it.texte("texte") }
    private fun tel(nom: String) = File(base, nom).apply { mkdirs() }.let { d ->
        Telephone.inscrire(d, Adresse("127.0.0.1", central.port), nom, central.inviter().affiche); Telephone(d) { listOf(Adresse("127.0.0.1", central.port)) }.also { it.utiliser("1") }
    }
    private val ouverts = ArrayList<Telephone>()
    @AfterTest fun ranger() { ouverts.forEach { it.fermer() }; central.fermer(); base.deleteRecursively() }
    private fun attendre(quoi: String, ok: () -> Boolean) { val fin = System.currentTimeMillis() + 8_000; while (!ok()) { check(System.currentTimeMillis() < fin) { "Trop long : $quoi" }; Thread.sleep(10) } }
    private fun ordre(appareil: String, op: String = "op$maintenant$appareil", quand: Long = maintenant, qui: String? = "1", duCentral: Boolean = false) =
        arbitre.trancher(central, duCentral, qui, appareil, Modif(op, Serrure.ORDRE, "o", mapOf("faire" to "ouvrir".enJson(), "quand" to quand.enJson())))
    private fun pret() { central.ecrire("profil", "1", "nom" to "Un"); central.ecrire("profil", "2", "nom" to "Deux"); welock.relier(" a@b.c ", "bon"); Serrure.habiliter(central, mapOf("1" to "t1")) }

    @Test fun `le telephone habilite ouvre la porte et un autre non`() {
        pret(); service.relire(); val t = tel("un").also(ouverts::add); val intrus = tel("deux").also(ouverts::add)
        Serrure.habiliter(central, mapOf("1" to t.appareil)); attendre("liaison") { t.lien.value == Lien.CONNECTE && intrus.lien.value == Lien.CONNECTE }
        // Même profil choisi, autre téléphone : le profil ne suffit pas.
        Serrure.ouvrir(intrus, maintenant); attendre("refus") { journal.any { "non habilité" in it } }; service.servir(); assertEquals(0, envois)
        // Un téléphone ne peut ni s'habiliter, ni écrire lui-même l'état, ni passer par une commande ordinaire.
        Serrure.habiliter(intrus, mapOf("1" to intrus.appareil)); intrus.ecrire(Serrure.ACCES, "maison", "contenu" to "x"); intrus.ecrire(Serrure.TYPE, "maison", "phase" to "DEMANDEE", "quand" to maintenant)
        Commandes.envoyer(intrus, ServiceSerrure.ID, "ouvrir", null, maintenant); attendre("commande") { Commandes.enCours(central.docs.value, ServiceSerrure.ID).isNotEmpty() }
        service.tour(); service.servir(); assertEquals(0, envois); assertEquals(mapOf("1" to t.appareil), Serrure.acces(central.docs.value))
        Serrure.ouvrir(t, maintenant); attendre("demande") { etat.phase == PhaseSerrure.DEMANDEE }
        service.servir(); service.servir(); assertEquals(1, envois); assertEquals(PhaseSerrure.OUVERTE, etat.phase); assertEquals("1", etat.qui)
        assertEquals("U1abcDEF1234567", ordres.single().decodeToString()); assertEquals("https://clientapi.welock.com.cn/api/Command/UnLock", appels.last().url); assertEquals("deviceNumber=N+1&deviceName=WeLockA&battery=64&randomFactor=200", appels.last().corps); attendre("journal") { Serrure.journal(t.docs.value).any { it.texte("texte") == "Déverrouillage accepté" } }
    }

    @Test fun `une demande tardive repetee ou venue de l ecran central n ouvre rien`() {
        pret()
        ordre("t1", quand = maintenant - 31_000); service.servir(); assertEquals(0, envois); assertEquals(PhaseSerrure.ECHEC, etat.phase)
        ordre("central", op = "c", qui = null, duCentral = true); service.servir(); assertEquals(0, envois)
        ordre("t1", "a"); ordre("t1", "a"); ordre("t1", "b"); service.servir(); ordre("t1", "a"); service.servir(); assertEquals(1, envois)
        // Redémarrage : la demande a attendu trop longtemps.
        maintenant += 100_000; ordre("t1", "d"); maintenant += 31_000; service.servir(); assertEquals(1, envois); assertEquals(PhaseSerrure.ECHEC, etat.phase)
        // Une demande partie juste avant un arrêt n'est pas renvoyée.
        maintenant += 100_000; ordre("t1", "e"); Serrure.publier(central, PhaseSerrure.ENVOYEE, maintenant, "1"); service.servir(); assertEquals(1, envois); assertFalse(Serrure.enCours(etat, maintenant + Serrure.REPONSE))
        // Personne supprimée : plus d'accès.
        maintenant += 100_000; central.ecrire("profil", "9", "nom" to "x"); Serrure.habiliter(central, mapOf("8" to "t8")); ordre("t8", "f", qui = "8"); service.servir(); assertEquals(1, envois)
    }

    @Test fun `un echec se dit et un silence n est pas pris pour un refus`() {
        pret(); fun essai() { maintenant += 20_000; ordre("t1", "e$maintenant"); service.servir() }
        presente = false; essai(); assertEquals(PhaseSerrure.ECHEC, etat.phase); assertEquals("Serrure introuvable en Bluetooth.", etat.motif); presente = true
        val bonne = ouverture
        ouverture = { Reponse(200, """{"code":10202}""") }; essai(); assertEquals(PhaseSerrure.ECHEC, etat.phase); assertTrue("10202" in etat.motif)
        ouverture = { throw java.net.UnknownHostException() }; essai(); assertTrue("Internet" in etat.motif)
        // Un ordre d'une forme inconnue, ou obtenu trop tard, n'est pas envoyé.
        ouverture = { Reponse(200, """{"code":0,"data":{"command":"5544"}}""") }; essai(); assertTrue("forme inconnue" in etat.motif)
        ouverture = { maintenant += 46_000; bonne() }; essai(); assertTrue("trop de temps" in etat.motif)
        ouverture = bonne; defi = ByteArray(19).also { it[0] = 0x55; it[1] = 0x30 }; essai(); assertTrue("ne sait pas encore lire (5530" in etat.motif); defi = byteArrayOf(0x55, 0x30, 7, 64)
        assertEquals(0, envois)
        confirme = false; essai(); assertEquals(PhaseSerrure.INCERTAINE, etat.phase); coupe = true; essai(); assertEquals(PhaseSerrure.INCERTAINE, etat.phase); assertEquals(2, envois)
        // La serrure est encore ouverte : une demande rapprochée est ignorée.
        coupe = false; confirme = true; essai(); assertEquals(PhaseSerrure.OUVERTE, etat.phase); maintenant += 5_000; ordre("t1", "vite"); service.servir(); assertEquals(3, envois)
    }

    @Test fun `la serrure se relie et donne ses piles`() {
        assertEquals("WELOCK refuse cette adresse e-mail ou ce mot de passe", assertFailsWith<Reconnexion> { welock.relier("a@b.c", "faux") }.message); assertFalse(welock.relie)
        pret(); val avant = appels.size; service.relire(); val d = Service.etat(central.docs.value, ServiceSerrure.ID)!!
        // Lire les piles n'ouvre rien et ne se connecte pas au compte.
        assertEquals(avant, appels.size); assertEquals(0, envois); assertEquals(1, liaisons)
        assertEquals("Entrée", d.texte("nom")); assertEquals(64, d.nombre("batterie")); assertEquals(-67, d.nombre("signal")); assertFalse(central.docs.value.values.any { "bon" in it.toString() || "WeLockA" in it.toString() })
        batterie = 15; service.relire(); assertEquals("Entrée : piles à 15 %, à changer bientôt.", Alertes.actives(central.docs.value).single().texte("texte"))
        service.oublier(); assertTrue(secrets.isEmpty()); assertNull(Service.etat(central.docs.value, ServiceSerrure.ID)); assertTrue(Alertes.actives(central.docs.value).isEmpty())
    }

    @Test fun `les alertes d un appareil se taisent pour tous puis reviennent`() {
        Alertes.signaler(central, "robot-1-panne", "Salon : bloqué.", maintenant); Alertes.signaler(central, "robot-1", "Salon ne répond plus.", maintenant); Alertes.signaler(central, "stiga-panne", "Tondeuse bloquée.", maintenant)
        fun vues() = Alertes.visibles(central.docs.value, maintenant).map { it.id }
        Pauses.poser(central, listOf("robot-1"), 3, "1", maintenant); assertEquals(listOf("stiga-panne"), vues()); assertEquals(maintenant + 3 * 3_600_000, Pauses.prochaine(central.docs.value, maintenant))
        maintenant += 3 * 3_600_000L; assertEquals(3, vues().size); assertNull(Pauses.prochaine(central.docs.value, maintenant))
        Pauses.poser(central, listOf("robot-1", "stiga"), 99, null, maintenant); assertTrue(vues().isEmpty()); assertEquals(maintenant + 24 * 3_600_000, Pauses.fin(central.docs.value, "stiga", maintenant))
        Pauses.lever(central, "stiga"); assertEquals(listOf("stiga-panne"), vues())
        central.ecrire(Pauses.TYPE, "stiga", "fin" to maintenant + 99 * 3_600_000L); assertEquals(listOf("stiga-panne"), vues())
    }
}
