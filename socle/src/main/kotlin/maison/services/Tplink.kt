package maison.services

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import maison.regles.Invites
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.json
import kotlinx.serialization.Serializable

/** Réseau invité tel que le boîtier le décrit. */
data class ReseauInvite(val allume: Boolean, val nom: String, val cle: String)

/**
 * Boîtiers CPL TP-Link, par leur page de réglage locale. Elle n'est pas documentée : une mise à jour du boîtier peut la changer.
 * Seul l'interrupteur du réseau invité est modifié ; le reste du bloc est renvoyé tel que lu.
 */
class Tplink(
    private val coffre: Coffre,
    private val chercher: () -> List<String> = ::chercherBoitiers,
    private val priseChiffree: Prise = PriseChiffree(coffre, NOM, parHote = true),
    private val prise: Prise = PriseLocale,
) {
    @Serializable
    private data class Acces(val adresses: List<String>, val motDePasse: String)
    private val acces get() = coffre.lire(NOM)?.let { runCatching { json.decodeFromString<Acces>(it) }.getOrNull() }

    val relie get() = acces != null
    /** Sans adresse, le boîtier est cherché sur le Wi-Fi. */
    fun relier(adresses: String, motDePasse: String) {
        val l = adresses.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (l.isEmpty()) {
            val trouves = etape("Recherche du boîtier sur le Wi-Fi") { chercher() }
            if (trouves.isEmpty()) throw Panne("Aucun boîtier TP-Link trouvé sur le Wi-Fi. Vérifiez que cette tablette est sur le même réseau que lui, ou saisissez son adresse")
            // Seuls les boîtiers qui ont ce mot de passe et un réseau invité sont gardés.
            val essais = trouves.map { a -> a to runCatching { lire(Acces(listOf(a), motDePasse)) } }
            val bons = essais.filter { it.second.isSuccess }.map { it.first }
            if (bons.isEmpty()) throw (essais.map { it.second.exceptionOrNull()!! }.let { l -> l.firstOrNull { it is Reconnexion } ?: l.first() })
            coffre.garder(NOM, json.encodeToString(Acces(bons, motDePasse)))
            return
        }
        if (l.any { !Regex("[A-Za-z0-9.-]{1,60}").matches(it) }) throw Reconnexion("Adresse non reconnue")
        lire(Acces(l, motDePasse))
        coffre.garder(NOM, json.encodeToString(Acces(l, motDePasse)))
    }
    fun oublier() { acces?.adresses?.forEach { PriseChiffree.oublier(coffre, NOM, it) }; coffre.garder(NOM, null) }

    fun lire(): ReseauInvite = avecAcces { lire(it) }

    /** Un boîtier peut changer d'adresse après une coupure : il est alors cherché de nouveau, une fois. */
    private fun <T> avecAcces(faire: (Acces) -> T): T {
        val a = acces ?: throw Reconnexion("Boîtier non relié")
        return try { faire(a) } catch (e: Panne) {
            if (generateSequence<Throwable>(e) { it.cause }.none { it is Absent }) throw e
            val neuves = runCatching(chercher).getOrDefault(emptyList())
            if (a.adresses.size != 1 || neuves.size != 1 || neuves == a.adresses) throw e
            val b = a.copy(adresses = neuves)
            faire(b).also { coffre.garder(NOM, json.encodeToString(b)) }
        }
    }

    /** Le boîtier n'a pas répondu à cette adresse. */
    private class Absent(cause: IOException) : IOException(expliquer(cause), cause)
    /** Un appareil a répondu, mais pas comme un boîtier de ce type. */
    private class Inconnu : IOException("ce n’est pas la page de réglage attendue")

    /** Les boîtiers récents renvoient parfois vers une page chiffrée. */
    private fun session(hote: String, motDePasse: String): Session = etape("Boîtier TP-Link à l’adresse $hote") {
        fun ouvrir(p: Prise, port: Int, schema: String): Session = Session(try { p.ouvrir(hote, port) } catch (e: IOException) { throw if (e is Reconnexion) e else Absent(e) }, hote, schema, motDePasse)
        try { ouvrir(prise, 80, "http") } catch (e: IOException) {
            if (e !is Absent && e !is Inconnu) throw e
            try { ouvrir(priseChiffree, 443, "https") } catch (autre: IOException) { throw if (autre is Absent) e else autre }
        }
    }

    private fun lire(a: Acces): ReseauInvite {
        val blocs = a.adresses.flatMap { session(it, a.motDePasse).use { s -> invites(s) } }
        val choisi = blocs.firstOrNull { it.valeur(ACTIF) == "1" } ?: blocs.first()
        return ReseauInvite(blocs.any { it.valeur(ACTIF) == "1" }, choisi.valeur("cSsid").orEmpty(), choisi.valeur("cPskSecret").orEmpty())
    }

    fun commander(allumer: Boolean) {
        avecAcces { a -> a.adresses.forEach { adresse -> session(adresse, a.motDePasse).use { s ->
            invites(s).filter { it.valeur(ACTIF) != if (allumer) "1" else "0" }.forEach { b ->
                s.appeler(1, b.changer(mapOf(ACTIF to if (allumer) "1" else "0", "bSecCheck" to if (allumer) "0" else "1")).envoi())
            }
        } } }
    }

    /** Réseaux invités de chaque bande. Leur place varie selon le boîtier : la première qui porte un nom de réseau est la bonne. */
    private fun invites(s: Session): List<Bloc> {
        for (rang in 2..6) {
            val trouves = listOf(1, 2).mapNotNull { bande -> runCatching { s.appeler(2, "33|$bande,$rang,0") }.getOrElse { if (it is Refus) null else throw it }?.let { Bloc.lire(it, "33|$bande,$rang,0") } }
                .filter { !it.valeur("cSsid").isNullOrEmpty() && it.valeur(ACTIF) in setOf("0", "1") }
            if (trouves.isNotEmpty()) return trouves
        }
        throw Panne("Boîtier trouvé et mot de passe accepté, mais son réseau invité n’est pas reconnu. Allumez-le une fois dans l’application tpPLC, puis réessayez")
    }

    /** Lignes « champ valeur » d'une partie des réglages. */
    internal class Bloc(private val entete: String, private val lignes: List<String>) {
        fun valeur(champ: String) = lignes.firstOrNull { it.substringBefore(' ') == champ }?.substringAfter(' ', "")?.trim()?.let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }
        fun changer(c: Map<String, String>) = Bloc(entete, lignes.map { l -> val k = l.substringBefore(' '); c[k]?.let { "$k $it" } ?: l })
        fun envoi() = (listOf(entete) + lignes).joinToString("\r\n") + "\r\n"

        companion object {
            fun lire(corps: String, id: String): Bloc? {
                val l = corps.split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }
                val debut = l.indexOf("id $id"); if (debut < 0) return null
                return Bloc(l[debut], l.drop(debut + 1).takeWhile { !it.startsWith("id ") })
            }
        }
    }

    /** Le boîtier lie l'identification à la liaison ouverte : tout passe par la même. */
    private class Session(private val s: Socket, private val hote: String, private val schema: String, motDePasse: String) : Closeable {
        private val entree = BufferedInputStream(s.getInputStream())
        private val id: String

        init {
            try {
                val (code, corps) = poster("/?code=7&asyn=0&id=!", "")
                var l = lignes(corps)
                if (code != 401 || l.size < 5) throw Inconnu()
                // Dix essais ratés bloquent le boîtier deux heures : on s'arrête avant.
                if (l[1].toIntOrNull() == 1 || l[1].toIntOrNull() in setOf(3, 5) && (l[2].toIntOrNull() ?: 0) >= 8) throw Reconnexion("Le boîtier est bloqué après trop d’essais. Attendez deux heures")
                fun essayer(): Pair<String, Pair<Int, String>> = coder(brouiller(l[3], brouiller(motDePasse, CLE, TABLE), l[4])).let { it to poster("/?code=7&asyn=0&id=$it", "") }
                var (essai, retour) = essayer()
                // Une autre personne vient de se présenter au boîtier : la clé a changé, on recommence une seule fois.
                val neuf = lignes(retour.second)
                if (retour.first == 401 && neuf.size >= 5 && neuf.subList(3, 5) != l.subList(3, 5)) { l = neuf; essayer().let { essai = it.first; retour = it.second } }
                id = essai
                val reponse = retour.first
                if (reponse == 401 || reponse == 403) throw Reconnexion("Boîtier trouvé à l’adresse $hote, mais il refuse ce mot de passe. C’est celui de sa page de réglage, choisi à la première ouverture, pas forcément celui du compte TP-Link")
                if (reponse != 200) throw IOException("Le boîtier ne répond pas comme prévu")
            } catch (e: Throwable) { runCatching { s.close() }; throw e }
        }

        /** Même écriture que la page du boîtier. */
        private fun coder(t: String) = listOf("+" to "%20", "%21" to "!", "%27" to "'", "%28" to "(", "%29" to ")", "%7E" to "~").fold(URLEncoder.encode(t, "UTF-8")) { r, (a, b) -> r.replace(a, b) }

        /** Rend le contenu, sans la ligne d'état. Seules la lecture (2), l'écriture (1) et la déconnexion (11) servent. */
        fun appeler(code: Int, corps: String): String {
            require(code in setOf(1, 2, 11))
            val (statut, texte) = poster("/?code=$code&asyn=0&id=$id", corps)
            if (statut == 401) throw IOException("Le boîtier est utilisé ailleurs")
            val etat = lignes(texte).firstOrNull()?.takeIf { l -> l.all { it.isDigit() } }?.toIntOrNull() ?: 0
            if (statut != 200 || etat != 0) throw Refus(if (statut != 200) statut else etat, "")
            return texte
        }

        override fun close() { runCatching { appeler(11, "") }; runCatching { s.close() } }

        private fun lignes(t: String) = t.replace("\r", "").split('\n').filter { it.isNotEmpty() }

        private fun poster(chemin: String, corps: String): Pair<Int, String> {
            val o = corps.toByteArray()
            s.getOutputStream().apply {
                write(("POST $chemin HTTP/1.1\r\nHost: $hote\r\nAccept: text/plain, */*; q=0.01\r\nContent-Type: text/plain;charset=UTF-8\r\nContent-Length: ${o.size}\r\n" +
                    "Origin: $schema://$hote\r\nReferer: $schema://$hote/\r\nX-Requested-With: XMLHttpRequest\r\nConnection: keep-alive\r\n\r\n").toByteArray() + o)
                flush()
            }
            val code = ligne().split(' ').getOrNull(1)?.toIntOrNull() ?: throw Inconnu()
            var taille = -1; var morceaux = false
            while (true) {
                val l = ligne().lowercase(); if (l.isEmpty()) break
                if (l.startsWith("content-length:")) taille = l.substringAfter(':').trim().toIntOrNull() ?: -1
                if (l.startsWith("transfer-encoding:") && "chunked" in l) morceaux = true
            }
            val texte = when {
                morceaux -> buildString { while (true) { val n = ligne().substringBefore(';').trim().toIntOrNull(16) ?: throw IOException("Réponse illisible"); if (n == 0) { ligne(); break }; append(String(lireExact(n), Charsets.ISO_8859_1)); ligne() } }.toByteArray(Charsets.ISO_8859_1)
                taille >= 0 -> lireExact(taille)
                else -> entree.readBytes()
            }
            return code to texte.decodeToString()
        }

        private fun ligne(): String = buildString { while (true) { val b = entree.read(); if (b < 0) throw IOException("Liaison coupée"); if (b == '\n'.code) break; if (b != '\r'.code) append(b.toChar()); if (length > 8192) throw IOException("Réponse illisible") } }
        private fun lireExact(n: Int): ByteArray { if (n > 1_000_000) throw IOException("Réponse trop longue"); val o = ByteArray(n); var f = 0; while (f < n) { val l = entree.read(o, f, n - f); if (l < 0) throw IOException("Liaison coupée"); f += l }; return o }
    }

    companion object {
        /** Vrai si l'appareil répond comme un boîtier de ce type. Aucun mot de passe n'est envoyé. */
        internal fun reconnu(s: Socket, hote: String): Boolean = s.use {
            it.soTimeout = 3_000
            it.getOutputStream().apply { write("POST /?code=7&asyn=0&id=! HTTP/1.1\r\nHost: $hote\r\nContent-Type: text/plain;charset=UTF-8\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); flush() }
            val e = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            if (e.readLine()?.split(' ')?.getOrNull(1) != "401") return@use false
            while (!e.readLine().isNullOrEmpty()) Unit
            // Un code d'erreur sur cinq chiffres, parfois après la taille du morceau.
            (1..2).any { Regex("\\d{5}").matches(e.readLine().orEmpty().trim()) }
        }

        private const val NOM = "tplink"
        private const val ACTIF = "bEnable"
        private const val CLE = "RDpbLfCPsJZ7fiv"
        private const val TABLE = "yLwVl0zKqws7LgKPRQ84Mdt708T1qQ3Ha7xv3H7NyU84p21BriUWBU43odz3iP4rBL3cD02KZciXTysVXiV8ngg6vL48rPJyAUw0Hu" +
            "rW20xqxv9aYb4M9wK1Ae0wlro510qXeU07kV57fQMc8L6aLgMLwygtc0F10a0Dg70TOoouyFhdysuRMO51yY5ZlOZZLEal1h0t9YQW" +
            "0Ko7oBwmCAHoic4HYbUyVeU3sfQ1xtXcPcf1aT303wAQhv66qzW"

        /** Mélange fait par la page du boîtier avant d'envoyer le mot de passe. */
        internal fun brouiller(a: String, b: String, table: String): String {
            if (table.isEmpty()) throw IOException("Réponse incomplète")
            return buildString { for (i in 0 until maxOf(a.length, b.length)) append(table[((a.getOrNull(i)?.code ?: 187) xor (b.getOrNull(i)?.code ?: 187)) % table.length]) }
        }
    }
}

/** Boîtiers TP-Link du Wi-Fi, par leur page simple puis par leur page chiffrée. */
fun chercherBoitiers(): List<String> {
    val oubli = object : Coffre { override fun lire(nom: String): String? = null; override fun garder(nom: String, valeur: String?) = Unit }
    return Voisinage.trouver(80) { Tplink.reconnu(PriseLocale.ouvrir(it, 80), it) }
        .ifEmpty { Voisinage.trouver(443) { Tplink.reconnu(PriseChiffree(oubli, "recherche").ouvrir(it, 443), it) } }
}

class ServiceWifi(private val n: Noeud, val tplink: Tplink, horloge: () -> Long = System::currentTimeMillis) : Service(ID, "Wi-Fi invité", n, horloge) {
    override val relie get() = tplink.relie
    override val discret get() = true
    override fun executer(action: String, valeur: Int?) = tplink.commander(action == ALLUMER)
    /** Le boîtier n'accepte qu'une personne à la fois : on le dérange peu. */
    override fun rythme(etat: Doc?) = 30 * 60_000L
    override fun lire(): Map<String, Any?> = tplink.lire().let { r ->
        // Le QR code s'affiche aussi sur les téléphones, d'où le partage du nom et du mot de passe des invités.
        Invites.recevoir(n, r.nom, r.cle)
        mapOf("retire" to null, "allume" to r.allume)
    }

    companion object { const val ID = "wifi"; const val ALLUMER = "allumer"; const val ETEINDRE = "eteindre" }
}
