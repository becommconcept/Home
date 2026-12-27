package maison.services

import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import maison.regles.Lieu
import maison.regles.Reglages
import maison.socle.Doc
import maison.socle.Noeud

/** Open-Meteo : gratuit, sans compte ni clé. Seules les coordonnées de la commune partent de la maison. */
class Meteo(private val reseau: Reseau) {
    fun chercher(nom: String): List<Lieu> {
        val r = reseau.appeler(Requete("GET", "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(nom.trim(), "UTF-8")}&count=6&language=fr&format=json"))
        if (!r.bon) throw IOException("Recherche refusée")
        return r.objet()["results"].elements.mapNotNull { l ->
            Lieu(l["name"].chaine ?: return@mapNotNull null, l["latitude"].chaine?.toDoubleOrNull() ?: return@mapNotNull null, l["longitude"].chaine?.toDoubleOrNull() ?: return@mapNotNull null,
                listOfNotNull(l["admin2"].chaine, l["admin1"].chaine, l["country"].chaine).distinct().joinToString())
        }
    }

    fun lire(l: Lieu, maintenant: Long, zone: ZoneId): Map<String, Any?> {
        // Une centaine de mètres de précision suffit largement.
        val r = reseau.appeler(
            Requete(
                "GET", "https://api.open-meteo.com/v1/forecast?latitude=${"%.3f".format(java.util.Locale.ROOT, l.latitude)}&longitude=${"%.3f".format(java.util.Locale.ROOT, l.longitude)}" +
                    "&current=temperature_2m,weather_code&hourly=temperature_2m,weather_code,precipitation_probability,snow_depth" +
                    "&daily=weather_code,temperature_2m_min,temperature_2m_max,precipitation_probability_max&timezone=auto&timeformat=unixtime&forecast_days=7",
            ),
        )
        if (!r.bon) throw IOException("Météo refusée")
        val o = r.objet()
        fun nombre(e: kotlinx.serialization.json.JsonElement?) = e.chaine?.toDoubleOrNull()
        val h = o["hourly"]; val j = o["daily"]
        val heures = h["time"].elements.mapNotNull { it.long }
        val debut = heures.indexOfLast { it * 1000 <= maintenant }.coerceAtLeast(0)
        val code = o["current"]["weather_code"].entier ?: throw IOException("Réponse illisible")
        val temperature = nombre(o["current"]["temperature_2m"]) ?: throw IOException("Réponse illisible")
        val neige = nombre(h["snow_depth"].elements.getOrNull(debut)) ?: 0.0
        return mapOf(
            "retire" to null, "code" to code, "temperature" to temperature.roundToInt(), "neige" to (neige >= 0.02),
            "heures" to (debut until minOf(debut + 24, heures.size)).map { i ->
                "${heures[i] * 1000};${h["weather_code"].elements.getOrNull(i).entier ?: 3};${nombre(h["temperature_2m"].elements.getOrNull(i))?.roundToInt() ?: 0};${h["precipitation_probability"].elements.getOrNull(i).entier ?: 0}"
            },
            "jours" to j["time"].elements.mapIndexedNotNull { i, t ->
                val date = Instant.ofEpochSecond(t.long ?: return@mapIndexedNotNull null).atZone(zone).toLocalDate()
                "$date;${j["weather_code"].elements.getOrNull(i).entier ?: 3};${nombre(j["temperature_2m_min"].elements.getOrNull(i))?.roundToInt() ?: 0};${nombre(j["temperature_2m_max"].elements.getOrNull(i))?.roundToInt() ?: 0};${j["precipitation_probability_max"].elements.getOrNull(i).entier ?: 0}"
            },
        )
    }
}

class ServiceMeteo(n: Noeud, private val meteo: Meteo, private val zone: ZoneId = ZoneId.systemDefault(), private val horloge: () -> Long = System::currentTimeMillis) : Service(ID, "La météo", n, horloge) {
    private val lieu get() = Reglages.lieu(noeud.docs.value)
    override val relie get() = lieu != null
    override fun executer(action: String, valeur: Int?) = Unit
    override fun rythme(etat: Doc?) = 20 * 60_000L
    override fun lire() = meteo.lire(lieu!!, horloge(), zone)

    companion object { const val ID = "meteo" }
}
