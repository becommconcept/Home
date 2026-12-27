package maison.services

import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.regles.Alertes
import maison.socle.Central

class ServicesTest {
    private val dossier = Files.createTempDirectory("services").toFile()
    private val n = Central(dossier, 0)
    private val secrets = HashMap<String, String>()
    private val coffre = object : Coffre {
        override fun lire(nom: String) = secrets[nom]
        override fun garder(nom: String, valeur: String?) { if (valeur == null) secrets.remove(nom) else secrets[nom] = valeur }
    }
    private var maintenant = 1_700_000_000_000L
    private val appels = ArrayList<Requete>()
    private var reponses: (Requete) -> Reponse = { Reponse(404, "") }
    private val reseau = Reseau { r -> appels += r; reponses(r) }

    @AfterTest fun ranger() { n.fermer(); dossier.deleteRecursively() }

    private var mode = "SMART_CHARGE"
    private var watts = 7200
    private fun ohme(r: Requete) = when {
        "verifyPassword" in r.url -> if ("password=bon+mot" in r.corps!!) Reponse(200, """{"idToken":"j1","refreshToken":"r1"}""") else Reponse(400, "{}")
        "securetoken" in r.url -> Reponse(200, """{"id_token":"j2","refresh_token":"r2"}""")
        r.url.endsWith("/account") -> Reponse(200, """{"cars":[],"chargeDevices":[{"id":"SERIE"}]}""")
        r.url.endsWith("/chargeSessions") -> Reponse(200, """[{"mode":"$mode","sessionId":"S1","power":{"watt":$watts,"amp":31.5},"batterySoc":{"wh":900,"percent":0},"car":{"batterySoc":{"percent":54}},
            "chargerStatus":{"online":true},"appliedRule":{"id":"R1","targetPercent":80,"targetTime":25200},
            "allSessionSlots":[{"startTimeMs":${maintenant - 10},"endTimeMs":${maintenant + 1000}},{"startTimeMs":${maintenant + 1000},"endTimeMs":${maintenant + 5000}},{"startTimeMs":${maintenant + 900000},"endTimeMs":${maintenant + 990000}}]}]""")
        r.url.endsWith("/nextSessionInfo") -> Reponse(200, """{"rule":{"id":"R2","targetPercent":90,"targetTime":21600}}""")
        r.url.endsWith("/settings") -> Reponse(200, """{"chargeRuleConfigType":"CHARGE_RULES_SETTABLE"}""")
        else -> Reponse(200, "")
    }

    @Test fun `ohme se relie lit et obeit`() {
        reponses = ::ohme
        val o = Ohme(coffre, reseau, "CLE", { maintenant }); val s = ServiceOhme(n, o) { maintenant }
        s.tour(); assertTrue(appels.isEmpty())
        assertFailsWith<Reconnexion> { o.relier("a@b.c", "faux") }; assertFalse(o.relie)
        o.relier(" a@b.c ", "bon mot"); assertTrue(o.relie); assertFalse(secrets.values.any { "bon" in it })
        s.tour()
        val e = Service.etat(n.docs.value, "ohme")!!
        assertEquals("charge", e.texte("etat")); assertEquals(54, e.nombre("batterie")); assertEquals(80, e.nombre("objectif")); assertEquals(420, e.nombre("heure")); assertEquals(2, e.liste("creneaux").size)
        assertEquals("Firebase j1", appels.last().entetes["Authorization"])
        val avant = appels.size; s.tour(); assertEquals(avant, appels.size)

        Commandes.envoyer(n, "ohme", "objectif", 100, maintenant); s.tour()
        appels.single { it.methode == "PATCH" }.let { assertEquals("""{"targetPercent":100}""", it.corps); assertTrue(it.url.endsWith("/charge-rules/R1?persist=true&recalculateSession=true")) }
        mode = "STOPPED"; Commandes.envoyer(n, "ohme", "pause", null, maintenant); s.tour()
        assertTrue(appels.any { it.methode == "POST" && it.url.endsWith("/chargeSessions/S1/stop") }); assertTrue(Commandes.enCours(n.docs.value, "ohme").isEmpty())
        assertEquals("pause", Service.etat(n.docs.value, "ohme")!!.texte("etat")); assertEquals(90, Service.etat(n.docs.value, "ohme")!!.nombre("objectif"))
        // Trop vieille : ignorée, et dite.
        Commandes.envoyer(n, "ohme", "reprendre", null, maintenant - 3_600_000); s.tour()
        assertFalse(appels.any { it.url.endsWith("/resume") }); assertTrue(Service.etat(n.docs.value, "ohme")!!.texte("erreur").isNotEmpty())
        Commandes.envoyer(n, "ohme", "reprendre", null, maintenant); s.tour(); assertEquals("", Service.etat(n.docs.value, "ohme")!!.texte("erreur"))
        // Le jeton se renouvelle seul.
        maintenant += 46 * 60_000; s.tour(); assertEquals("Firebase j2", appels.last().entetes["Authorization"]); assertEquals("r2", secrets["ohme"])
        o.oublier(); s.retirer(); assertNull(Service.etat(n.docs.value, "ohme"))
        o.relier("a@b.c", "bon mot"); s.tour(); assertEquals("pause", Service.etat(n.docs.value, "ohme")!!.texte("etat"))
    }

    @Test fun `une panne courte ne derange pas une longue si`() {
        reponses = ::ohme
        val o = Ohme(coffre, reseau, "CLE", { maintenant }); val s = ServiceOhme(n, o) { maintenant }
        o.relier("a", "bon mot"); s.tour()
        reponses = { throw IOException("coupé") }
        repeat(30) { maintenant += 5 * 60_000; s.tour() }; assertTrue(Alertes.actives(n.docs.value).isEmpty())
        repeat(10) { maintenant += 5 * 60_000; s.tour() }; assertEquals(1, Alertes.actives(n.docs.value).size)
        reponses = ::ohme; maintenant += 5 * 60_000; s.tour(); assertTrue(Alertes.actives(n.docs.value).isEmpty())
        reponses = { if ("securetoken" in it.url) Reponse(400, "{}") else ohme(it) }; maintenant += 46 * 60_000; s.tour()
        assertTrue("reliez" in Alertes.actives(n.docs.value).single().texte("texte"))
    }

    private var valide = "authorization_pending"
    private var groupes = "[]"
    private fun bmw(r: Requete) = when {
        r.url.endsWith("/device/code") -> Reponse(200, """{"user_code":"ABCD","device_code":"D","verification_uri":"https://x","interval":5,"expires_in":300}""")
        r.url.endsWith("/token") -> if ("refresh_token=" in r.corps!!) Reponse(200, """{"access_token":"a2","refresh_token":"r2"}""") else if (valide.isEmpty()) Reponse(200, """{"access_token":"a1","refresh_token":"r1"}""") else Reponse(400, """{"error":"$valide"}""")
        r.url.endsWith("/mappings") -> Reponse(200, """[{"vin":"V2","mappingType":"SECONDARY"},{"vin":"V1","mappingType":"PRIMARY"}]""")
        r.url.endsWith("/containers") -> if (r.methode == "GET") Reponse(200, """{"containers":$groupes}""") else Reponse(201, """{"containerId":"G1"}""")
        "containerId=G0" in r.url -> Reponse(404, """{"exveErrorId":"CU-105"}""")
        "telematicData" in r.url -> Reponse(200, """{"telematicData":{"vehicle.drivetrain.batteryManagement.header":{"value":"71","unit":"%","timestamp":"2026-12-26T10:00:00Z"},
            "vehicle.cabin.door.lock.status":{"value":"SECURED","timestamp":"2026-12-26T10:05:00Z"},"vehicle.drivetrain.electricEngine.charging.status":{"value":"NOCHARGING"},
            "vehicle.drivetrain.electricEngine.kombiRemainingElectricRange":{"value":"312.4","unit":"km"},"vehicle.powertrain.electric.battery.stateOfCharge.target":{"value":null}}}""")
        else -> Reponse(404, "")
    }

    @Test fun `bmw se relie puis respecte sa limite`() {
        reponses = ::bmw
        val b = Bmw(coffre, reseau) { maintenant }; val s = ServiceBmw(n, b) { maintenant }
        var a = b.demander(" client "); assertEquals("ABCD", a.code); assertTrue("client_id=client&" in appels[0].corps!!)
        assertFalse(b.verifier(a).first); valide = "slow_down"; a = b.verifier(a).second; assertEquals(10, a.attente)
        valide = "expired_token"; assertFailsWith<Reconnexion> { b.verifier(a) }
        valide = ""; assertTrue(b.verifier(a).first); s.tour()
        val e = Service.etat(n.docs.value, "bmw")!!
        assertEquals(71, e.nombre("batterie")); assertEquals(312, e.nombre("autonomie")); assertTrue(e.oui("verrouillee")); assertFalse(e.oui("charge")); assertFalse(e.a("cible"))
        assertEquals("V1", secrets["bmw-voiture"]); assertEquals("G1", secrets["bmw-groupe"]); assertFalse(n.docs.value.values.any { "V1" in it.toString() })
        assertTrue("streaming" in appels[0].corps!!); assertEquals("https://x?user_code=ABCD", a.page)
        assertTrue(Bmw.plausible(" 12345678-abcd-abcd-abcd-1234567890ab ")); assertFalse(Bmw.plausible("a@b.c"))
        // Une journée entière reste sous la limite, même avec des demandes répétées.
        appels.clear(); val fin = maintenant + 86_400_000L
        while (maintenant < fin) { maintenant += 60_000; Commandes.envoyer(n, "bmw", Service.ACTUALISER, null, maintenant); s.tour() }
        assertTrue(appels.count { "api-cardata" in it.url } <= 90, "${appels.count { "api-cardata" in it.url }}")
        assertTrue(Alertes.actives(n.docs.value).isEmpty())
    }

    @Test fun `un refus de bmw dit pourquoi et la lecture reessaie vite`() {
        val b = Bmw(coffre, reseau) { maintenant }; val s = ServiceBmw(n, b) { maintenant }
        reponses = { Reponse(400, """{"error":"invalid_client","error_description":"x"}""") }
        assertTrue("400, invalid_client" in assertFailsWith<Reconnexion> { b.demander("c") }.message!!)
        // Accès au flux absent : la demande repart sans lui.
        reponses = { if ("streaming" in it.corps.orEmpty()) Reponse(400, """{"error":"invalid_scope"}""") else bmw(it) }
        valide = ""; assertTrue(b.verifier(b.demander("c")).first)
        reponses = { if ("api-cardata" in it.url) Reponse(403, """{"exveErrorId":"CU-104"}""") else bmw(it) }
        s.tour(); assertEquals("Demande refusée (403, CU-104)", s.probleme); assertNull(Service.etat(n.docs.value, "bmw"))
        reponses = ::bmw; maintenant += 5 * 60_000; s.tour(); assertNull(s.probleme); assertEquals(71, Service.etat(n.docs.value, "bmw")!!.nombre("batterie"))
    }

    @Test fun `bmw reprend son groupe et le refait s il a disparu`() {
        reponses = ::bmw; valide = ""; groupes = """[{"containerId":"G5","name":"Maison","state":"ACTIVE"}]"""
        val b = Bmw(coffre, reseau) { maintenant }; b.verifier(b.demander("c")); b.lire(); assertEquals("G5", secrets["bmw-groupe"])
        groupes = "[]"; secrets["bmw-groupe"] = "G0"; b.lire(); assertEquals("G1", secrets["bmw-groupe"])
    }

    @Test fun `la musique ne se partage qu'aux changements et une demande ne sert qu'une fois`() {
        val e = EtatMusique(appli = "Lecteur", titre = "Titre 1", lecture = true, position = 1_000, duree = 200_000, volume = 40, quand = maintenant)
        Musique.publier(n, e); val rev = Service.etat(n.docs.value, Musique.ID)!!.rev
        maintenant += 30_000; Musique.publier(n, e.copy(position = 31_200, quand = maintenant)); assertEquals(rev, Service.etat(n.docs.value, Musique.ID)!!.rev)
        assertEquals(31_000, Musique.etat(n.docs.value)!!.avancee(maintenant)); assertEquals(200_000, e.avancee(maintenant + 900_000))
        Musique.publier(n, e.copy(position = 90_000, quand = maintenant)); assertEquals(90_000, Musique.etat(n.docs.value)!!.position)
        Musique.publier(n, e.copy(lecture = false, position = 90_500, quand = maintenant)); assertEquals(90_500, Musique.etat(n.docs.value)!!.avancee(maintenant + 5_000))
        Musique.demander(n, Musique.CHERCHER, maintenant - 120_000, texte = "vieux"); Musique.demander(n, Musique.VOLUME, maintenant, 60)
        assertEquals(listOf(60L), Musique.prendre(n, maintenant).map { it.nombre("valeur") }); assertTrue(Musique.prendre(n, maintenant).isEmpty())
    }
}
