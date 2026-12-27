package maison.services

import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import maison.regles.Reglages
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.json

/** Titres de la presse pour l'écran de veille, lus dans les flux publics des journaux. */
class Actualites(private val reseau: Reseau) {
    @Serializable
    data class Titre(val titre: String, val texte: String = "", val quand: Long = 0)

    fun lire(source: String): List<Titre> {
        var url = SOURCES.first { it.id == source }.flux
        repeat(4) {
            val r = reseau.appeler(Requete("GET", url, mapOf("Accept" to "application/rss+xml, application/xml, text/xml")))
            if (r.code in 300..399 && r.suite != null) url = java.net.URL(java.net.URL(url), r.suite).toString().also { if (!it.startsWith("https:")) throw IOException("Adresse refusée") }
            else if (r.bon) return analyser(r.texte).ifEmpty { throw IOException("Aucun titre") }
            else throw IOException("Flux refusé")
        }
        throw IOException("Flux introuvable")
    }

    data class Source(val id: String, val nom: String, val flux: String)

    companion object {
        val SOURCES = listOf(
            Source("franceinfo", "franceinfo", "https://www.francetvinfo.fr/titres.rss"),
            Source("lemonde", "Le Monde", "https://www.lemonde.fr/rss/une.xml"),
        )
        const val MAX = 15

        fun titres(d: Doc?): List<Titre> = (d?.champs?.get("titres") as? JsonArray).orEmpty().mapNotNull { runCatching { json.decodeFromJsonElement(Titre.serializer(), it) }.getOrNull() }

        private val ARTICLE = Regex("<item[ >].*?</item>", RegexOption.DOT_MATCHES_ALL)
        private val ENTITE = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);")
        private val NOMS = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0", "rsquo" to "’", "lsquo" to "‘", "laquo" to "«", "raquo" to "»", "eacute" to "é", "egrave" to "è", "agrave" to "à", "hellip" to "…", "ndash" to "–")

        /** Lecture limitée aux trois champs utiles : rien d'autre dans le flux n'est interprété. */
        internal fun analyser(xml: String): List<Titre> = ARTICLE.findAll(xml).map { a ->
            Titre(champ(a.value, "title").take(220), champ(a.value, "description").take(400), date(champ(a.value, "pubDate")))
        }.filter { it.titre.isNotBlank() }.distinctBy { it.titre }.take(MAX).toList()

        private fun champ(article: String, nom: String): String {
            val brut = Regex("<$nom(?: [^>]*)?>(.*?)</$nom>", RegexOption.DOT_MATCHES_ALL).find(article)?.groupValues?.get(1).orEmpty().trim()
            val texte = if (brut.startsWith("<![CDATA[")) brut.removePrefix("<![CDATA[").removeSuffix("]]>") else decoder(brut)
            return decoder(texte.replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").replace(Regex(" ?\u00A0 ?"), "\u00A0").trim()
        }

        private fun decoder(t: String) = ENTITE.replace(t) { m ->
            val e = m.groupValues[1]
            if (e[0] != '#') NOMS[e] ?: m.value
            else (if (e[1] == 'x' || e[1] == 'X') e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull())?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: ""
        }

        private fun date(t: String) = runCatching { ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.ENGLISH)).toInstant().toEpochMilli() }.getOrDefault(0)
    }
}

class ServiceActualites(n: Noeud, private val actualites: Actualites, horloge: () -> Long = System::currentTimeMillis) : Service(ID, "Le fil d’actualités", n, horloge) {
    private val source get() = Reglages.veille(noeud.docs.value).actualites.takeIf { s -> Actualites.SOURCES.any { it.id == s } }
    override val relie get() = source != null
    /** Des titres absents ne méritent pas d'alerter toute la maison. */
    override val discret get() = true
    override fun executer(action: String, valeur: Int?) = Unit
    override fun rythme(etat: Doc?) = 15 * 60_000L
    override fun lire(): Map<String, Any?> = source!!.let { s ->
        mapOf("retire" to null, "source" to s, "titres" to JsonArray(actualites.lire(s).map { json.encodeToJsonElement(Actualites.Titre.serializer(), it) }))
    }

    companion object {
        const val ID = "actualites"
        fun etat(docs: Map<Cle, Doc>) = Service.etat(docs, ID)?.takeIf { it.texte("source") == Reglages.veille(docs).actualites }
    }
}
