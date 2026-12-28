package maison.services

import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.abs
import maison.regles.Conges
import maison.socle.Doc
import maison.socle.Noeud

/** Calendrier scolaire publié par le ministère de l'Éducation nationale : libre, sans compte ni clé. */
class CalendrierScolaire(private val reseau: Reseau) {
    fun lire(depuis: LocalDate): List<Conges.Periode> {
        fun p(texte: String) = URLEncoder.encode(texte, "UTF-8")
        // Le calendrier est donné académie par académie : le regroupement ne garde qu'une ligne par période.
        val r = reseau.appeler(
            Requete(
                "GET", "https://data.education.gouv.fr/api/explore/v2.1/catalog/datasets/fr-en-calendrier-scolaire/records" +
                    "?where=${p("zones='Zone A' and end_date>='$depuis'")}&select=$CHAMPS&group_by=$CHAMPS&limit=100",
            ),
        )
        if (!r.bon) throw IOException("Calendrier scolaire refusé")
        val lignes = r.objet()["results"].elements.filter { it["population"].chaine != "Enseignants" }
        return lignes.mapNotNull { l ->
            val nom = l["description"].chaine ?: return@mapNotNull null
            val debut = jour(l["start_date"].chaine) ?: return@mapNotNull null
            val fin = jour(l["end_date"].chaine) ?: return@mapNotNull null
            // La rentrée suivante n'est pas encore fixée : l'été s'arrête en attendant au 1er septembre.
            if (nom.startsWith("Début des Vacances d", true)) Conges.Periode(debut, LocalDate.of(debut.year, 9, 1), "Vacances d’été")
            else Conges.Periode(debut, maxOf(fin, debut.plusDays(1)), propre(nom))
        }.distinct().sortedBy { it.debut }.ifEmpty { throw IOException("Calendrier scolaire vide") }
    }

    private fun propre(nom: String) = nom.replace('\'', '’').replace("Hiver", "hiver").replace("Été", "été").replace("Printemps", "printemps")
    /** Les dates sont publiées à minuit, heure de Paris, mais écrites en temps universel. */
    private fun jour(texte: String?) = runCatching { OffsetDateTime.parse(texte!!).atZoneSameInstant(PARIS).toLocalDate() }.getOrNull()

    private companion object {
        const val CHAMPS = "description,population,start_date,end_date"
        val PARIS: ZoneId = ZoneId.of("Europe/Paris")
    }
}

/** Relu tous les trois mois, même si l'écran central a redémarré entre-temps. */
class ServiceConges(n: Noeud, private val calendrier: CalendrierScolaire, private val zone: ZoneId = ZoneId.systemDefault(), private val horloge: () -> Long = System::currentTimeMillis) : Service(Conges.ID, "Le calendrier scolaire", n, horloge) {
    override val relie get() = etat()?.let { abs(horloge() - it.nombre("lu")) >= TROIS_MOIS } != false
    override val discret get() = true
    override fun executer(action: String, valeur: Int?) = Unit
    override fun rythme(etat: Doc?) = 60 * 60_000L
    override fun lire(): Map<String, Any?> {
        // Le mois en cours s'affiche en entier : une période tout juste finie doit y rester.
        val depuis = Instant.ofEpochMilli(horloge()).atZone(zone).toLocalDate().withDayOfMonth(1).minusMonths(3)
        return mapOf("retire" to null, "periodes" to calendrier.lire(depuis).map(Conges::texte))
    }

    companion object { const val TROIS_MOIS = 90 * 86_400_000L }
}
