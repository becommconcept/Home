package maison.services

import java.nio.file.Files
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.regles.Alertes
import maison.regles.Ciel
import maison.regles.Lieu
import maison.regles.Meteos
import maison.regles.Reglages
import maison.socle.Central

class MeteoTest {
    private val dossier = Files.createTempDirectory("meteo").toFile()
    private val n = Central(dossier, 0)
    private val docs get() = n.docs.value
    private val maintenant = 1_798_300_000_000L
    private val appels = ArrayList<String>()

    @AfterTest fun ranger() { n.fermer(); dossier.deleteRecursively() }

    @Test fun `meteo de la commune choisie`() {
        val h = maintenant / 1000 / 3600 * 3600 - 7200
        val reseau = Reseau { r ->
            appels += r.url
            if ("geocoding" in r.url) Reponse(200, """{"results":[{"id":1,"name":"Beaune","latitude":47.02413,"longitude":4.83887,"admin1":"Bourgogne-Franche-Comté","admin2":"Côte-d'Or","country":"France"}]}""")
            else Reponse(200, """{"current":{"time":$h,"interval":900,"temperature_2m":-0.6,"weather_code":73},
                "hourly":{"time":[${(0..47).joinToString { "${h + it * 3600}" }}],"temperature_2m":[${(0..47).joinToString { "$it.4" }}],"weather_code":[${(0..47).joinToString { "71" }}],"precipitation_probability":[${(0..47).joinToString { "null" }}],"snow_depth":[0,0,0.05,${(3..47).joinToString { "0" }}]},
                "daily":{"time":[$h,${h + 86400}],"weather_code":[73,3],"temperature_2m_min":[-2.4,0],"temperature_2m_max":[1.5,4],"precipitation_probability_max":[80,null]}}""")
        }
        val m = Meteo(reseau); val s = ServiceMeteo(n, m, ZoneId.of("Europe/Paris")) { maintenant }
        s.tour(); assertTrue(appels.isEmpty())
        val l = m.chercher("Beaune").single(); assertEquals("Côte-d'Or, Bourgogne-Franche-Comté, France", l.detail)
        Reglages.situer(n, l); assertEquals(Lieu("Beaune", 47.02413, 4.83887), Reglages.lieu(docs))
        s.tour(); assertTrue("latitude=47.024&longitude=4.839&" in appels.last())
        val e = Meteos.etat(docs, maintenant)!!
        assertEquals(Ciel.NEIGE, e.ciel); assertEquals(-1, e.temperature); assertTrue(e.neigeAuSol); assertEquals(24, e.heures.size); assertEquals(2, e.heures[0].temperature)
        assertEquals(listOf(-2 to 2, 0 to 4), e.jours.map { it.min to it.max }); assertEquals(listOf(80, 0), e.jours.map { it.pluie })
        assertNull(Meteos.etat(docs, maintenant + 7 * 3_600_000L))
        val rev = docs.values.maxOf { it.rev }; s.relire(); assertEquals(rev, docs.values.maxOf { it.rev })
    }

    @Test fun `titres de la presse`() {
        val xml = """<?xml version="1.0"?><rss><channel><title>Journal</title><item><title><![CDATA[L’été & l&#039;hiver]]></title><description>&lt;p&gt;Un &lt;b&gt;texte&lt;/b&gt;&amp;nbsp;!&lt;/p&gt;</description><pubDate>Sat, 26 Dec 2026 18:00:00 +0100</pubDate></item>
            <item rdf="x"><title>Deux&#x20AC;</title></item><item><title> </title></item></channel></rss>"""
        val reseau = Reseau { r -> appels += r.url; if (appels.size == 1) Reponse(301, "", "/suite.rss") else Reponse(200, xml) }
        val s = ServiceActualites(n, Actualites(reseau)) { maintenant }; s.tour()
        val t = Actualites.titres(ServiceActualites.etat(docs))
        assertEquals(listOf("L’été & l'hiver", "Deux€"), t.map { it.titre }); assertEquals("Un texte !", t[0].texte.replace('\u00A0', ' ')); assertEquals(1_798_304_400_000L, t[0].quand)
        assertEquals("https://www.francetvinfo.fr/suite.rss", appels[1])
        Reglages.veille(n, Reglages.Veille(actualites = "")); assertNull(ServiceActualites.etat(docs)); s.tour(); assertEquals(2, appels.size)
        assertTrue(Alertes.actives(docs).isEmpty())
    }
}
