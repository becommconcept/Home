package maison.regles

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.json
import maison.socle.supprimer

/**
 * Agenda de la famille. Chaque téléphone partage ce que sa personne a choisi, en une seule donnée remplacée à chaque lecture.
 * Les rendez-vous créés dans l'application sont des données à part : tout le monde peut les changer.
 */
object Agendas {
    const val PARTAGE = "agenda"
    const val COMMUN = "evenement"
    /** Jours lus à l'avance dans l'agenda d'un téléphone. */
    const val JOURS = 366L
    private const val MAX = 1_000

    /** Un même rendez-vous dans deux agendas n'apparaît qu'une fois. `qui` vide : toute la maison. `fin` est exclue. `id` nul : vient d'un téléphone, à modifier là-bas. `activite` et `origine` : une date d'une activité. */
    @Serializable
    data class Evenement(
        val titre: String, val debut: Long, val fin: Long, val entier: Boolean = false, val lieu: String = "",
        val qui: List<String> = emptyList(), val id: String? = null,
        val activite: String? = null, val origine: String? = null,
    )

    /** `cache` : la maison voit seulement « Occupé ». */
    fun partager(n: Noeud, profil: String, evenements: List<Evenement>, cache: Boolean) {
        val liste = evenements.sortedWith(compareBy({ it.debut }, { it.fin }, { it.titre })).take(MAX)
            .map { it.copy(titre = if (cache) "Occupé" else it.titre.take(120), lieu = if (cache) "" else it.lieu.take(120), qui = emptyList(), id = null) }.distinct()
        val neuf = JsonArray(liste.map { json.encodeToJsonElement(Evenement.serializer(), it) })
        val avant = n.docs.value[Cle(PARTAGE, profil)]?.champs?.get("evenements")
        if (avant != neuf && (avant != null || liste.isNotEmpty())) n.ecrire(PARTAGE, profil, "evenements" to neuf)
    }

    /** Le téléphone de cette personne reporte dans son agenda Google les rendez-vous de Maison qui la concernent. */
    fun relier(n: Noeud, profil: String, oui: Boolean) {
        if (relie(n.docs.value, profil) != oui) n.ecrire(PARTAGE, profil, "google" to oui)
    }
    fun relie(docs: Map<Cle, Doc>, profil: String) = docs[Cle(PARTAGE, profil)]?.oui("google") == true

    fun creer(n: Noeud, id: String?, titre: String, debut: Long, fin: Long, entier: Boolean, lieu: String, qui: List<String>) {
        val champs = arrayOf("titre" to titre.trim(), "debut" to debut, "fin" to fin, "entier" to entier, "lieu" to lieu.trim(), "qui" to qui)
        if (id == null) n.ecrire(COMMUN, champs = champs) else n.ecrire(COMMUN, id, *champs)
    }

    fun retirer(n: Noeud, id: String) = n.supprimer(COMMUN, id)

    fun tous(docs: Map<Cle, Doc>): List<Evenement> =
        docs.deType(COMMUN).map { Evenement(it.texte("titre"), it.nombre("debut"), it.nombre("fin"), it.oui("entier"), it.texte("lieu"), it.liste("qui"), it.id) } +
            docs.deType(PARTAGE).flatMap(::partages).groupBy { it.copy(qui = emptyList()) }.map { (e, memes) -> e.copy(qui = memes.flatMap { it.qui }.distinct()) }

    private val lus = ConcurrentHashMap<String, Pair<JsonArray, List<Evenement>>>()
    /** Un an de rendez-vous ne se relit que s'il a changé. */
    private fun partages(d: Doc): List<Evenement> {
        val brut = d.champs["evenements"] as? JsonArray ?: return emptyList()
        lus[d.id]?.let { (avant, liste) -> if (avant === brut) return liste }
        return brut.mapNotNull { e -> runCatching { json.decodeFromJsonElement(Evenement.serializer(), e).copy(qui = listOf(d.id), id = null) }.getOrNull() }.also { lus[d.id] = brut to it }
    }

    /** Jours où il y a au moins un rendez-vous, de `debut` compris à `fin` exclue. */
    fun occupes(evenements: List<Evenement>, debut: LocalDate, fin: LocalDate, zone: ZoneId): Set<LocalDate> = buildSet {
        evenements.forEach { e ->
            var date = maxOf(Instant.ofEpochMilli(e.debut).atZone(zone).toLocalDate(), debut)
            val dernier = Instant.ofEpochMilli(maxOf(e.fin - 1, e.debut)).atZone(zone).toLocalDate()
            while (date <= dernier && date < fin) { add(date); date = date.plusDays(1) }
        }
    }

    /** Ce que montre l'agenda d'une personne : ses rendez-vous et ceux de toute la maison. */
    fun concerne(e: Evenement, profil: String) = e.qui.isEmpty() || profil in e.qui

    /** Agenda commun : les rendez-vous venus d'un téléphone n'apparaissent que dans l'agenda de leur personne. */
    fun communs(evenements: List<Evenement>) = evenements.filter { it.id != null }

    /** Rendez-vous et activités de la journée, ensemble. */
    fun journee(docs: Map<Cle, Doc>, evenements: List<Evenement>, date: LocalDate, zone: ZoneId): List<Evenement> {
        fun ms(minutes: Int) = date.atTime(minutes / 60, minutes % 60).atZone(zone).toInstant().toEpochMilli()
        val activites = Activites.du(docs, date).filter { !it.annulee }
            .map { Evenement(it.nom, ms(it.debut), ms(it.fin), lieu = it.lieu, qui = it.qui, activite = it.activite.id, origine = "${it.origine}") }
        return (du(evenements, date, zone) + activites).sortedWith(compareBy({ !it.entier }, { it.debut }, { it.titre }))
    }

    fun du(evenements: List<Evenement>, date: LocalDate, zone: ZoneId): List<Evenement> {
        val debut = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val fin = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return evenements.filter { it.debut < fin && maxOf(it.fin, it.debut + 1) > debut }.sortedWith(compareBy({ !it.entier }, { it.debut }, { it.titre }))
    }

    /** Heure dans la journée affichée : un rendez-vous de la veille commence à 0:00. */
    fun horaire(e: Evenement, date: LocalDate, zone: ZoneId): String {
        if (e.entier) return "Toute la journée"
        val d = Instant.ofEpochMilli(e.debut).atZone(zone); val f = Instant.ofEpochMilli(e.fin).atZone(zone)
        fun h(t: java.time.ZonedDateTime) = "%02d:%02d".format(t.hour, t.minute)
        return when {
            d.toLocalDate() < date && f.toLocalDate() > date -> "Toute la journée"
            d.toLocalDate() < date -> "Jusqu’à ${h(f)}"
            f.toLocalDate() > date -> "Dès ${h(d)}"
            e.debut == e.fin -> h(d)
            else -> "${h(d)} – ${h(f)}"
        }
    }
}
