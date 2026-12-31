package maison.services

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.regles.Alertes
import maison.regles.Invites
import maison.regles.WifiInvite
import maison.socle.Central
import maison.socle.ecrire

/** Robots et tondeuse imités sur cet ordinateur : les échanges réels passent par de vraies liaisons. */
class AppareilsTest {
    private val dossier = Files.createTempDirectory("appareils").toFile()
    private val n = Central(dossier, 0)
    private val secrets = HashMap<String, String>()
    private val coffre = object : Coffre {
        override fun lire(nom: String) = secrets[nom]
        override fun garder(nom: String, valeur: String?) { if (valeur == null) secrets.remove(nom) else secrets[nom] = valeur }
    }
    private var maintenant = 1_700_000_000_000L
    private val serveurs = ArrayList<ServerSocket>()

    @AfterTest fun ranger() { serveurs.forEach { it.close() }; n.fermer(); dossier.deleteRecursively() }

    private fun serveur(s: ServerSocket = ServerSocket(0), servir: (Socket) -> Unit): Int {
        serveurs += s
        thread(isDaemon = true) { while (!s.isClosed) { val c = runCatching { s.accept() }.getOrNull() ?: break; thread(isDaemon = true) { c.use { runCatching { servir(it) } } } } }
        return s.localPort
    }

    /** Serveur MQTT minimal : confirme tout et laisse l'appareil répondre. */
    private class Appareil(val s: Socket) {
        private val e = DataInputStream(s.getInputStream())
        var client = ""; var motDePasse = ""; val sujets = CopyOnWriteArrayList<String>()
        fun dire(sujet: String, o: ByteArray, qualite: Int = 0) = paquet(0x30 or (qualite shl 1), court(sujet.toByteArray()) + (if (qualite > 0) byteArrayOf(0, 9) else ByteArray(0)) + o)
        private fun court(o: ByteArray) = byteArrayOf((o.size shr 8).toByte(), o.size.toByte()) + o
        private fun paquet(g: Int, o: ByteArray) = s.getOutputStream().run { var r = o.size; val t = ArrayList<Byte>(); do { val b = r and 127; r = r shr 7; t += (if (r > 0) b or 128 else b).toByte() } while (r > 0); write(byteArrayOf(g.toByte()) + t.toByteArray() + o); flush() }
        fun servir(accepte: (Appareil) -> Boolean, debut: (Appareil) -> Unit, recu: (Appareil, String, ByteArray) -> Unit) {
            while (true) {
                val g = e.read(); if (g < 0 || g == 0xE0) return
                var l = 0; var d = 0; while (true) { val b = e.readUnsignedByte(); l = l or ((b and 127) shl d); d += 7; if (b < 128) break }
                val o = ByteArray(l).also(e::readFully); fun nb(i: Int) = (o[i].toInt() and 255 shl 8) or (o[i + 1].toInt() and 255)
                when (g shr 4) {
                    1 -> { var i = 10; val t = ArrayList<String>(); while (i < l) { t += o.decodeToString(i + 2, i + 2 + nb(i)); i += 2 + nb(i) }; client = t[0]; motDePasse = t[2]; val ok = accepte(this); paquet(0x20, byteArrayOf(0, if (ok) 0 else 5)); if (!ok) return; debut(this) }
                    3 -> { val q = g shr 1 and 3; val s = nb(0); recu(this, o.decodeToString(2, 2 + s), o.copyOfRange(2 + s + if (q > 0) 2 else 0, l)); if (q == 2) paquet(0x50, o.copyOfRange(2 + s, 4 + s)) }
                    6 -> paquet(0x70, o)
                    8 -> { sujets += o.decodeToString(4, 4 + nb(2)); paquet(0x90, o.copyOf(2) + 0) }
                }
            }
        }
    }

    @Test fun `un robot se relie par le compte puis obeit sur le wifi`() {
        var cycle = "none"; var phase = "charge"; var erreur = 0; var base = 301
        val ordres = CopyOnWriteArrayList<String>()
        fun etat() = """{"state":{"reported":{"cleanMissionStatus":{"cycle":"$cycle","phase":"$phase","error":$erreur}}}}""".toByteArray()
        val port = serveur { c -> Appareil(c).servir({ it.client == "BLID1" && it.motDePasse == ":1:secret" }, { it.dire("\$aws/things/BLID1/shadow/update", """{"state":{"reported":{"batPct":87,"bin":{"present":true,"full":false}}}}""".toByteArray()); it.dire("x", etat()); it.dire("x", """{"state":{"reported":{"cap":{"dockComm":1},"dock":{"state":$base}}}}""".toByteArray()) }) { a, sujet, o ->
            assertEquals("cmd", sujet); assertEquals(listOf("#"), a.sujets.toList()); val ordre = json(o)["command"].chaine!!; ordres += ordre
            when (ordre) { "start", "resume" -> { cycle = "clean"; phase = "run" }; "pause" -> phase = "stop"; "stop" -> { cycle = "none"; phase = "stop" }; "dock" -> phase = "hmUsrDock"; "evac" -> phase = "evac" }
            a.dire("x", etat(), 1)
        } }
        val appels = ArrayList<Requete>()
        val reseau = Reseau { r -> appels += r; when {
            "discover" in r.url -> Reponse(200, """{"current_deployment":"v011","deployments":{"v011":{"httpBase":"https://base"}},"gigya":{"api_key":"K","datacenter_domain":"eu1.gigya.com"}}""")
            "gigya.com" in r.url -> Reponse(200, if ("password=bon" in r.corps!!) """{"errorCode":0,"UID":"u","UIDSignature":"s","signatureTimestamp":"1"}""" else """{"errorCode":403042}""")
            else -> Reponse(200, """{"robots":{"BLID1":{"password":":1:secret","name":"Salon","sku":"R960040"},"BLID2":{"password":"x","name":"Cuisine","sku":"m611"}}}""")
        } }
        var adresse = "ancienne"
        val i = Irobot(coffre, reseau, { listOf(RobotVu("BLID1", "Salon", "Roomba", adresse)) }) { Prise { h, _ -> if (h == "bonne") Socket("127.0.0.1", port) else throw IOException("absent") } }
        assertFailsWith<Reconnexion> { i.relier("a@b.c", "faux") }; assertEquals(2, i.relier("a@b.c", "bon")); assertFalse(secrets.values.any { "bon" in it }); assertEquals("https://base/v2/login", appels.last().url)
        // L'adresse change : le robot est retrouvé seul.
        adresse = "bonne"
        val s = ServiceRobot(n, i, "BLID1") { maintenant }; s.tour()
        fun doc() = Service.etat(n.docs.value, s.id)!!
        assertEquals("base", doc().texte("etat")); assertEquals(87, doc().nombre("batterie")); assertEquals("Salon", doc().texte("nom")); assertFalse("BLID1" in doc().toString() || "secret" in doc().toString())
        fun demander(a: String) { Commandes.envoyer(n, s.id, a, null, maintenant); s.tour(); assertEquals("", doc().texte("erreur")) }
        demander(Irobot.LANCER); assertEquals("travail", doc().texte("etat"))
        demander(Irobot.RENTRER); assertEquals("retour", doc().texte("etat")); assertEquals(listOf("start", "pause", "dock"), ordres.toList())
        phase = "run"; demander(Irobot.ARRETER); assertEquals("arret", doc().texte("etat"))
        cycle = "clean"; phase = "stop"; erreur = 2; maintenant += 600_000; s.tour(); assertEquals("pause", doc().texte("etat")); assertEquals("Salon : les brosses sont bloquées, nettoyez-les.", Alertes.actives(n.docs.value).single().texte("texte"))
        // Autre panne sans retour à la normale : l'alerte change de texte, puis s'accorde dès le choix « elle ».
        val signalee = Alertes.actives(n.docs.value).single().nombre("quand")
        erreur = 224; maintenant += 600_000; s.tour(); assertEquals("Salon : il ne reconnaît pas la carte de la maison.", Alertes.actives(n.docs.value).single().texte("texte"))
        ServiceRobot.appeler(n, s.id, true, maintenant); s.tour(); assertEquals("elle ne reconnaît pas la carte de la maison", doc().texte("panne"))
        Alertes.actives(n.docs.value).single().let { assertEquals("Salon : elle ne reconnaît pas la carte de la maison.", it.texte("texte")); assertEquals(signalee, it.nombre("quand")) }
        erreur = 0; demander(Irobot.LANCER); assertEquals("resume", ordres.last()); assertTrue(Alertes.actives(n.docs.value).isEmpty())
        // La base vide le bac, puis son sac est plein.
        cycle = "none"; phase = "charge"; maintenant += 600_000; s.tour(); assertTrue(doc().oui("vidange"))
        demander(Irobot.VIDER); assertEquals("vidange", doc().texte("etat")); assertEquals("evac", ordres.last())
        phase = "charge"; base = 353; maintenant += 50_000; s.tour(); assertEquals("vidange", doc().texte("etat"))
        maintenant += 10_000; s.tour(); assertEquals("base", doc().texte("etat")); assertEquals("Salon : le sac de sa base est plein.", Alertes.actives(n.docs.value).single().texte("texte"))
        // Pendant que l'application iRobot est ouverte, l'écran central ne lit plus.
        base = 301; s.laisser(20 * 60_000); maintenant += 600_000; s.tour(); assertEquals(1, Alertes.actives(n.docs.value).size)
        s.laisser(0); s.tour(); assertTrue(Alertes.actives(n.docs.value).isEmpty())
        assertEquals(1, ServiceRobot.tous(n.docs.value).size)
        i.oublier(); s.oublier(); assertTrue(ServiceRobot.tous(n.docs.value).isEmpty()); assertTrue(secrets.isEmpty())
    }

    @Test fun `une erreur de robot se lit en clair`() {
        assertNull(Irobot.panne(0)); assertEquals("il est coincé, déplacez-le", Irobot.panne(43)); assertEquals("il a été heurté ou déplacé au démarrage", Irobot.panne(16))
        assertEquals("elle est coincée, déplacez-la", Irobot.panne(43, true)); assertEquals("elle ne communique plus avec sa base", Irobot.panneBase(360, true)); assertNull(Irobot.panne(205))
        // Tous les codes des textes de l'application iRobot, y compris les refus de démarrer (201 à 278).
        val connus = listOf(1..48, 52..52, 65..66, 68..69, 73..76, 78..79, 88..89, 98..99, 101..121, 201..204, 206..211, 214..219, 221..228, 231..240, 251..252, 257..257, 265..268, 270..270, 272..274, 278..278, 350..354, 360..360, 1000..1004, 1007..1015, 1019..1019, 8986..8986).flatten()
        for (elle in listOf(false, true)) connus.forEach { val t = Irobot.panne(it, elle)!!; assertFalse(t.contains("code") || t.contains('{'), "$it : $t") }
        assertTrue(Irobot.panne(9999)!!.endsWith("(code 9999)")); assertNull(Irobot.panneBase(301)); assertNull(Irobot.panneBase(null))
    }

    private fun json(o: ByteArray) = maison.socle.json.parseToJsonElement(o.decodeToString())

    @Test fun `un robot donne son acces apres un appui sur home`() {
        var pret = 0
        val port = serveur { c -> val o = ByteArray(7); DataInputStream(c.getInputStream()).readFully(o); val e = byteArrayOf(0xF0.toByte(), 0, 0xEF.toByte(), 0xCC.toByte(), 0x3B, 0x29, 0)
            when (pret) { 0 -> Unit; 1 -> c.getOutputStream().write(o.copyOf(6) + 3); else -> { val p = ":1:motdepasse".toByteArray(); e[1] = (5 + p.size).toByte(); c.getOutputStream().write(e.copyOf(2)); Thread.sleep(30); c.getOutputStream().write(e.copyOfRange(2, 7) + p) } } }
        val i = Irobot(coffre, { error("sans Internet") }, { emptyList() }) { Prise { _, _ -> Socket("127.0.0.1", port) } }
        val vu = presentation("""{"ver":"3","hostname":"iRobot-ABC","robotname":"Étage","ip":"192.168.1.9","sku":"m611"}""")!!; assertEquals("Braava jet", vu.modele); assertNull(presentation("irobotmcs"))
        assertFailsWith<Reconnexion> { i.relierDirectement(vu) }; pret = 1; assertFailsWith<Refus> { i.relierDirectement(vu) }
        pret = 2; i.relierDirectement(vu); assertEquals(AccesRobot("ABC", ":1:motdepasse", "Étage", "Braava jet", "192.168.1.9"), i.robots.single())
    }

    @Test fun `une cle differente est refusee`() {
        fun chiffre(nom: String): ServerSocket {
            val f = File(dossier, nom)
            check(ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-keyalg", "RSA", "-alias", "a", "-dname", "CN=robot", "-storetype", "PKCS12", "-keystore", f.path, "-storepass", "motdepasse").redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor() == 0)
            val m = KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, "motdepasse".toCharArray()) } }
            val k = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(m, "motdepasse".toCharArray()) }
            return SSLContext.getInstance("TLS").apply { init(k.keyManagers, null, null) }.serverSocketFactory.createServerSocket(0)
        }
        val a = serveur(chiffre("a")) { it.getOutputStream().write(7) }; val b = serveur(chiffre("b")) { it.getOutputStream().write(7) }
        val p = PriseChiffree(coffre, "robot")
        repeat(2) { p.ouvrir("127.0.0.1", a).use { assertEquals(7, it.getInputStream().read()) } }
        assertFailsWith<Reconnexion> { p.ouvrir("127.0.0.1", b) }; PriseChiffree.oublier(coffre, "robot"); p.ouvrir("127.0.0.1", b).close()
    }

    @Test fun `la tondeuse lit son etat et confirme les demandes`() {
        var genre = 4; var muette = false; var accepte = 1; var cause = 0; val hotes = ArrayList<String>(); val ordres = CopyOnWriteArrayList<Int>()
        val port = serveur { c -> Appareil(c).servir({ it.motDePasse == "j1" }, {}) { a, sujet, o ->
            if (muette || sujet.endsWith("/ACK")) return@servir
            assertEquals("AA:BB:CC:DD:EE:FF/CMD_ROBOT", sujet); val m = Compact.lire(o); val ordre = Compact.entier(m, 1)!!; assertEquals(ordre, Compact.entier(m, 3))
            if (ordre == 28) { assertEquals(1, Compact.entier(Compact.groupe(m, 2)!!, 1)); a.dire("AA:BB:CC:DD:EE:FF/LOG/STATUS", Compact.ecrire(1 to 1, 3 to genre, 10 to Compact.ecrire(1 to cause), 13 to if (genre == 4) 1 else 0, 17 to Compact.ecrire(1 to 5000, 2 to 88), 18 to Compact.ecrire(1 to 2, 2 to 40, 3 to 15))) }
            else { ordres += ordre; if (accepte == 1) genre = mapOf(1 to 1, 0 to 0, 4 to 2)[ordre]!!; a.dire("CMD_ROBOT_ACK/AA:BB:CC:DD:EE:FF", Compact.ecrire(1 to ordre, 2 to accepte), 2) }
        } }
        val reseau = Reseau { r -> when {
            "verifyPassword" in r.url -> if ("password=bon" in r.corps!!) Reponse(200, """{"idToken":"j1","refreshToken":"r1"}""") else Reponse(400, "{}")
            "securetoken" in r.url -> Reponse(200, """{"id_token":"j1","refresh_token":"r2"}""")
            "garage" in r.url -> { assertEquals("Bearer j1", r.entetes["Authorization"]); Reponse(200, """{"data":[{"type":"devices","attributes":{"name":"Tondeuse","mac_address":"AA:BB:CC:DD:EE:FF","broker_id":"broker1","settings":[{"hibernated":true}]}}]}""") }
            else -> Reponse(404, "")
        } }
        val t = Stiga(coffre, reseau, Stiga.Secrets("K", "", ""), { h, _ -> hotes += h; if ("broker1" in h) throw IOException("inconnu") else Socket("127.0.0.1", port) }) { maintenant }
        val s = ServiceTondeuse(n, t) { maintenant }
        assertFailsWith<Reconnexion> { t.relier("a", "faux") }; assertFalse(t.relie); t.relier("a", "bon"); s.tour()
        fun doc() = Service.etat(n.docs.value, "stiga")!!
        assertEquals("base", doc().texte("etat")); assertEquals(88, doc().nombre("batterie")); assertEquals("robot-mqtt-broker.stiga.com", hotes.first()) // broker1 n'existe pas
        fun demander(a: String) { Commandes.envoyer(n, "stiga", a, null, maintenant); s.tour() }
        demander(Stiga.LANCER); assertEquals("tonte", doc().texte("etat")); assertEquals(40, doc().nombre("avancement")); demander(Stiga.ARRETER); assertEquals("attente", doc().texte("etat")); demander(Stiga.RENTRER); assertEquals("retour", doc().texte("etat")); assertEquals(listOf(1, 0, 4), ordres.toList())
        genre = 6; cause = 0x1B0; maintenant += 3_600_000; accepte = 1; demander(Service.ACTUALISER)
        assertEquals("Tondeuse : elle est soulevée.", Alertes.actives(n.docs.value).single().texte("texte"))
        genre = 255; accepte = 0; demander(Stiga.LANCER); assertTrue("La tondeuse a refusé : elle est soulevée." in doc().texte("erreur"), doc().texte("erreur"))
        genre = 252; demander(Stiga.LANCER); assertTrue("démarrée sur place" in doc().texte("erreur")); assertEquals("bloquee", doc().texte("etat")); assertTrue("Dernière demande : lancer, sans succès" in t.essayer().last())
        genre = 24; cause = 0; demander(Stiga.LANCER); assertTrue("réponse 0, état 24" in doc().texte("erreur"), doc().texte("erreur"))
        muette = true; demander(Stiga.LANCER); assertTrue("hivernage" in doc().texte("erreur"), doc().texte("erreur")); muette = false
        s.oublier(); assertTrue(Alertes.actives(n.docs.value).isEmpty()); assertFalse(t.relie)
    }

    @Test fun `la tondeuse passe par le service en ligne quand la liaison directe echoue`() {
        var action = "DOCKED"; var arrimee = true; var parle = true; var liste = true; var code = 200; val hotes = ArrayList<String>(); val demandes = ArrayList<String>(); var muette = false
        val port = serveur { c -> Appareil(c).servir({ true }, {}) { _, _, _ -> } }
        val reseau = Reseau { r -> when {
            "verifyPassword" in r.url -> Reponse(200, """{"idToken":"j1","refreshToken":"r1"}""")
            "securetoken" in r.url -> Reponse(200, """{"id_token":"j2","refresh_token":"r2"}""")
            "relationships" in r.url -> if (liste) Reponse(200, """{"data":[{"type":"devices","id":"batterie-1","attributes":{"name":"Batterie"}},{"type":"devices","id":"abcd-1234","attributes":{"uuid":"abcd-1234","name":"Jardin","product_code":"A 750","mac_address":"AABBCCDDEEFF","broker_id":"broker2"}}]}""") else Reponse(500, "")
            "integration" in r.url -> Reponse(200, """{"data":[{"id":"abcd-1234","attributes":{"name":"Jardin"}}]}""")
            "mqttstatus" in r.url -> { assertEquals("https://connectivity-production.stiga.com/api/devices/abcd-1234/mqttstatus", r.url); if (code != 200) Reponse(code, "") else Reponse(200, """{"data":{"attributes":{"device_info":{"status":{"description":"{\"hasData\":$parle,\"mowingMode\":\"SCHEDULED\",\"currentAction\":\"$action\",\"isDocked\":$arrimee}"},"battery":{"description":"{\"percentage\":64}"}}}}}""") }
            "/command/" in r.url -> { assertEquals("POST", r.methode); demandes += r.url.substringAfterLast('/'); Reponse(204, "") }
            else -> Reponse(404, "")
        } }
        val t = Stiga(coffre, reseau, Stiga.Secrets("K", "", ""), { h, _ -> hotes += h; if (muette) Socket("127.0.0.1", port) else throw java.net.SocketTimeoutException() }) { maintenant }
        t.relier("a", "b"); assertEquals(EtatTondeuse("Jardin", "base", 64), t.lire()); assertEquals(listOf("robot-mqtt-broker2.stiga.com", "robot-mqtt-broker.stiga.com"), hotes)
        // La liaison directe vient d'échouer : la demande suivante part tout de suite par le service.
        assertEquals("prepare", t.commander(Stiga.LANCER).etat); action = "MOWING"; arrimee = false; assertEquals("tonte", t.lire().etat)
        assertEquals("retour", t.commander(Stiga.ARRETER).etat); assertEquals("retour", t.commander(Stiga.RENTRER).etat); assertEquals(listOf("startsession", "endsession", "endsession"), demandes); assertEquals(2, hotes.size)
        action = "BLOCKED"; assertEquals("elle demande votre aide", t.lire().panne); parle = false; assertEquals("muette", t.lire().etat)
        code = 503; val e = assertFailsWith<Panne> { t.lire() }.message!!; assertTrue("503" in e && "broker2" in e, e)
        code = 200; parle = true; val essai = t.essayer(); assertEquals(5, essai.size); assertTrue("rentrer, acceptée" in essai[4]); assertTrue("A 750" in essai[0] && "la tondeuse répond" in essai[3]); assertFalse(essai.any { "AABB" in it || "abcd" in it })
        // Connectée mais sans réponse de la tondeuse, puis liste complète indisponible.
        muette = true; maintenant += 3_700_000; action = "7"; assertEquals("attente", t.lire().etat)
        liste = false; t.relier("a", "b"); hotes.clear(); assertEquals("Jardin", t.lire().nom); assertTrue(hotes.isEmpty())
    }

    @Test fun `un mot de passe se cree par e-mail`() {
        val appels = ArrayList<Requete>()
        val reseau = Reseau { r -> appels += r; when {
            "discover" in r.url -> Reponse(200, """{"current_deployment":"v011","deployments":{"v011":{"httpBase":"https://base"}},"gigya":{"api_key":"K","datacenter_domain":"us1.gigya.com"}}""")
            "resetPassword" in r.url -> Reponse(200, """{"errorCode":0}""")
            else -> if ("inconnu" in r.corps!!) Reponse(400, """{"error":{"code":400,"message":"EMAIL_NOT_FOUND"}}""") else Reponse(200, "{}")
        } }
        val t = Stiga(coffre, reseau, Stiga.Secrets("K", "", "")); t.motDePasseParMail(" a@b.c "); assertTrue("requestType=PASSWORD_RESET&email=a%40b.c" in appels.last().corps!!); assertFalse(t.relie)
        assertTrue("ne connaît pas" in assertFailsWith<Reconnexion> { t.motDePasseParMail("inconnu@b.c") }.message!!); Ohme(coffre, reseau, "K").motDePasseParMail("a@b.c")
        Irobot(coffre, reseau, { emptyList() }).motDePasseParMail("a@b.c"); assertEquals("https://accounts.us1.gigya.com/accounts.resetPassword", appels.last().url); assertTrue(secrets.isEmpty())
    }

    /** Serveur chiffré d'OpenSSL, avec les mêmes limites que l'appareil réel ; rend ce qu'il reçoit. */
    private fun openssl(vararg options: String): Int {
        val cle = File(dossier, "k.pem"); val certificat = File(dossier, "c.pem")
        fun lancer(vararg c: String) = ProcessBuilder(*c).redirectErrorStream(true).start()
        if (!cle.exists()) check(lancer("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", cle.path, "-out", certificat.path, "-subj", "/CN=robot").also { it.inputStream.readBytes() }.waitFor() == 0)
        val port = ServerSocket(0).use { it.localPort }
        val p = lancer("openssl", "s_server", "-accept", "$port", "-cert", certificat.path, "-key", cle.path, "-tls1_2", "-rev", *options); serveurs += object : ServerSocket() { override fun close() { p.destroy(); super.close() } }
        repeat(50) { if (runCatching { Socket("127.0.0.1", port).close() }.isSuccess) return port; Thread.sleep(50) }
        error("openssl")
    }
    private fun dialoguer(s: Socket) = s.use { it.soTimeout = 300; assertFailsWith<java.net.SocketTimeoutException> { it.getInputStream().read() }; it.soTimeout = 5_000; it.getOutputStream().apply { write("abc\n".toByteArray()); flush() }; assertEquals("cba", it.getInputStream().bufferedReader().readLine()) }

    @Test fun `les anciens robots se relient avec la bibliotheque d'Android`() {
        val android = org.conscrypt.Conscrypt.newProvider()
        for (chiffrement in listOf("AES128-SHA256", "AES256-SHA256", "DHE-RSA-AES128-SHA256", "AES128-SHA")) {
            val port = openssl("-cipher", "$chiffrement:@SECLEVEL=0")
            // Android refuse seul les trois premiers : c'était la panne de la version 0.8.
            if (chiffrement != "AES128-SHA") assertFailsWith<javax.net.ssl.SSLException> { PriseChiffree(coffre, "robot", fournisseur = android).ouvrir("127.0.0.1", port) }
            dialoguer(PriseChiffree(coffre, "robot", ancien = true, fournisseur = android).ouvrir("127.0.0.1", port))
            assertEquals(1, secrets.size)
        }
        secrets.replaceAll { _, _ -> "autre" }; val port = openssl("-cipher", "AES128-SHA256")
        assertFailsWith<Reconnexion> { PriseChiffree(coffre, "robot", ancien = true, fournisseur = android).ouvrir("127.0.0.1", port) }
    }

    @Test fun `la tondeuse presente son certificat meme si le serveur annonce une autre autorite`() {
        val port = openssl("-Verify", "1", "-CAfile", File(dossier, "c.pem").path)
        val autre = File(dossier, "autre.pem"); val cle = File(dossier, "autre.key")
        check(ProcessBuilder("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", cle.path, "-out", autre.path, "-subj", "/CN=application").redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor() == 0)
        fun nu(f: File) = f.readLines().filter { !it.startsWith("-----") }.joinToString("")
        val identite = Stiga.Secrets("K", nu(autre), nu(cle)).identite()!!
        dialoguer(PriseChiffree(coffre, "stiga", identite, parHote = true, fournisseur = org.conscrypt.Conscrypt.newProvider()).ouvrir("127.0.0.1", port))
        assertEquals(setOf("cle-stiga-127.0.0.1"), secrets.keys)
    }

    @Test fun `le qr code du wifi invite vient de la saisie et l'ancienne commande disparait`() {
        secrets["tplink"] = "ancien"; n.ecrire(Service.TYPE, "wifi", "allume" to true); Commandes.envoyer(n, "wifi", "allumer", null, maintenant)
        Invites.regler(n, " Invités ici ", "mot;de:passe"); retirerAncienWifi(n, coffre)
        assertTrue(secrets.isEmpty()); assertNull(Service.etat(n.docs.value, "wifi")); assertTrue(Commandes.enCours(n.docs.value, "wifi").isEmpty())
        assertEquals(WifiInvite("Invités ici", "mot;de:passe"), Invites.reseau(n.docs.value)); assertEquals("""WIFI:T:WPA;S:Invités ici;P:mot\;de\:passe;;""", Invites.reseau(n.docs.value)!!.code)
    }
}
