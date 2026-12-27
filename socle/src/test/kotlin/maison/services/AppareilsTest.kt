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

/** Robots, tondeuse et boîtier imités sur cet ordinateur : les échanges réels passent par de vraies liaisons. */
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
        var cycle = "none"; var phase = "charge"; var erreur = 0
        val ordres = CopyOnWriteArrayList<String>()
        fun etat() = """{"state":{"reported":{"cleanMissionStatus":{"cycle":"$cycle","phase":"$phase","error":$erreur}}}}""".toByteArray()
        val port = serveur { c -> Appareil(c).servir({ it.client == "BLID1" && it.motDePasse == ":1:secret" }, { it.dire("\$aws/things/BLID1/shadow/update", """{"state":{"reported":{"batPct":87,"bin":{"present":true,"full":false}}}}""".toByteArray()); it.dire("x", etat()) }) { a, sujet, o ->
            assertEquals("cmd", sujet); assertEquals(listOf("#"), a.sujets.toList()); val ordre = json(o)["command"].chaine!!; ordres += ordre
            when (ordre) { "start", "resume" -> { cycle = "clean"; phase = "run" }; "pause" -> phase = "stop"; "stop" -> { cycle = "none"; phase = "stop" }; "dock" -> phase = "hmUsrDock" }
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
        cycle = "clean"; phase = "stop"; erreur = 2; maintenant += 600_000; s.tour(); assertEquals("pause", doc().texte("etat")); assertEquals("Salon : les brosses sont bloquées.", Alertes.actives(n.docs.value).single().texte("texte"))
        erreur = 0; demander(Irobot.LANCER); assertEquals("resume", ordres.last()); assertTrue(Alertes.actives(n.docs.value).isEmpty())
        assertEquals(1, ServiceRobot.tous(n.docs.value).size)
        i.oublier(); s.oublier(); assertTrue(ServiceRobot.tous(n.docs.value).isEmpty()); assertTrue(secrets.isEmpty())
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
            else { ordres += ordre; genre = mapOf(1 to 1, 0 to 0, 4 to 2)[ordre]!!; a.dire("CMD_ROBOT_ACK/AA:BB:CC:DD:EE:FF", Compact.ecrire(1 to ordre, 2 to accepte), 2) }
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
        genre = 255; accepte = 0; demander(Stiga.LANCER); assertTrue(doc().texte("erreur").isNotEmpty())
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
        code = 200; parle = true; val essai = t.essayer(); assertEquals(4, essai.size); assertTrue("A 750" in essai[0] && "la tondeuse répond" in essai[3]); assertFalse(essai.any { "AABB" in it || "abcd" in it })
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

    @Test fun `le reseau invite se commande sans toucher au reste`() {
        val blocs = mutableMapOf("33|1,1,0" to "bEnable 1\r\ncSsid Maison", "33|1,2,0" to "bEnable 0\r\ncSsid Invit%C3%A9s%20ici\r\ncPskSecret mot;de:passe\r\nbSecCheck 1\r\ncUsrPIN 123", "33|2,2,0" to "bEnable 0\r\ncSsid Invités ici\r\ncPskSecret mot;de:passe")
        val ecrits = CopyOnWriteArrayList<String>(); var rates = 0; val table = (0 until 255).map { (33 + it * 7 % 90).toChar() }.joinToString(""); val cle = "Kx7Qp2Lm9Zr4"
        val port = serveur { c ->
            val e = c.getInputStream(); var ouvert = false
            fun ligne() = buildString { while (true) { val b = e.read(); if (b < 0) throw IOException(); if (b == 10) break; if (b != 13) append(b.toChar()) } }
            while (true) {
                val chemin = ligne().split(' ')[1]; var t = 0; while (true) { val l = ligne(); if (l.isEmpty()) break; if (l.startsWith("Content-Length")) t = l.substringAfter(": ").toInt() }
                val corps = String(e.readNBytes(t)); val code = chemin.substringAfter("code=").substringBefore('&'); val id = java.net.URLDecoder.decode(chemin.substringAfter("id=").replace("+", "%2B"), "UTF-8")
                val bon = Tplink.brouiller(cle, Tplink.brouiller("mot du boîtier", "RDpbLfCPsJZ7fiv", TABLE_USINE), table)
                fun rendre(statut: Int, texte: String) { val o = texte.toByteArray(); c.getOutputStream().write("HTTP/1.1 $statut X\r\n".toByteArray()); if (code == "2") c.getOutputStream().write("Transfer-Encoding: chunked\r\n\r\n${o.size.toString(16)}\r\n".toByteArray() + o + "\r\n0\r\n\r\n".toByteArray()) else c.getOutputStream().write("Content-Length: ${o.size}\r\n\r\n".toByteArray() + o) }
                if (code == "7") { if (id == bon) { ouvert = true; rates = 0; rendre(200, "00000\r\n") } else { if (id != "!") rates++; rendre(401, "00007\r\n00003\r\n0000$rates\r\n$cle\r\n$table\r\n00000\r\n") } }
                else if (!ouvert || id != bon) rendre(401, "")
                else if (code == "2") blocs[corps].let { if (it == null) rendre(200, "00005\r\n") else rendre(200, "00000\r\nid $corps\r\n$it\r\n") }
                else if (code == "1") { ecrits += corps; blocs[corps.lines()[0].removePrefix("id ").trim()] = corps.substringAfter("\r\n").trim(); rendre(200, "00000\r\n") } else rendre(200, "00000\r\n")
            }
        }
        assertTrue(Tplink.reconnu(Socket("127.0.0.1", port), "x")); assertEquals(listOf("127.0.0.1"), Voisinage.trouver(port, listOf("127.0.0.1", "127.0.0.2")) { it.endsWith(".1") })
        var ou = emptyList<String>(); val chiffree = Prise { _, _ -> throw java.net.ConnectException() }
        val t = Tplink(coffre, { ou }, chiffree) { h, _ -> if (h == "192.168.1.99") throw java.net.ConnectException() else Socket("127.0.0.1", port) }; val s = ServiceWifi(n, t) { maintenant }
        assertFailsWith<Reconnexion> { t.relier("192.168.1.20", "faux") }; assertFailsWith<Reconnexion> { t.relier("a/b", "x") }; assertFalse(t.relie)
        assertTrue("Aucun boîtier" in assertFailsWith<Panne> { t.relier("", "mot du boîtier") }.message!!); assertTrue("192.168.1.99" in assertFailsWith<Panne> { t.relier("192.168.1.99", "mot du boîtier") }.message!!)
        // L'adresse est trouvée seule, puis retrouvée quand elle change.
        ou = listOf("192.168.1.20"); t.relier("", "mot du boîtier"); assertTrue("192.168.1.20" in secrets["tplink"]!!)
        secrets["tplink"] = secrets["tplink"]!!.replace(".20", ".99"); t.lire(); assertTrue("192.168.1.20" in secrets["tplink"]!!)
        s.tour(); assertFalse(Service.etat(n.docs.value, "wifi")!!.oui("allume"))
        assertEquals(WifiInvite("Invités ici", "mot;de:passe"), Invites.reseau(n.docs.value)); assertEquals("""WIFI:T:WPA;S:Invités ici;P:mot\;de\:passe;;""", Invites.reseau(n.docs.value)!!.code)
        Commandes.envoyer(n, "wifi", ServiceWifi.ALLUMER, null, maintenant); s.tour(); assertTrue(Service.etat(n.docs.value, "wifi")!!.oui("allume"))
        assertEquals("id 33|1,2,0\r\nbEnable 1\r\ncSsid Invit%C3%A9s%20ici\r\ncPskSecret mot;de:passe\r\nbSecCheck 0\r\ncUsrPIN 123\r\n", ecrits[0]); assertEquals(2, ecrits.size); assertEquals("bEnable 1\r\ncSsid Maison", blocs["33|1,1,0"])
        Commandes.envoyer(n, "wifi", ServiceWifi.ETEINDRE, null, maintenant); s.tour(); assertFalse(Service.etat(n.docs.value, "wifi")!!.oui("allume"))
        blocs.remove("33|1,2,0"); blocs.remove("33|2,2,0"); assertTrue("mot de passe accepté" in assertFailsWith<Panne> { t.lire() }.message!!); assertEquals(4, ecrits.size)
        rates = 8; assertTrue("deux heures" in assertFailsWith<Reconnexion> { t.lire() }.message!!)
    }
}

private val TABLE_USINE = "yLwVl0zKqws7LgKPRQ84Mdt708T1qQ3Ha7xv3H7NyU84p21BriUWBU43odz3iP4rBL3cD02KZciXTysVXiV8ngg6vL48rPJyAUw0Hu" +
    "rW20xqxv9aYb4M9wK1Ae0wlro510qXeU07kV57fQMc8L6aLgMLwygtc0F10a0Dg70TOoouyFhdysuRMO51yY5ZlOZZLEal1h0t9YQW0Ko7oBwmCAHoic4HYbUyVeU3sfQ1xtXcPcf1aT303wAQhv66qzW"
