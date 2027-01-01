package maison.regles

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.json
import maison.socle.nouvelId

/** `code` vide : chaque semaine, comme les activités notées avant que le rythme se choisisse. */
enum class Rythme(val code: String) {
    SEMAINE(""), QUINZAINE("quinzaine"),
    /** Même rang dans le mois, comme le 2e samedi ; le cinquième compte comme le dernier. */
    MOIS("mois"),
    /** Même numéro chaque mois, ou le dernier jour d'un mois trop court. */
    MOIS_DATE("moisdate"),
    UNE_FOIS("unefois"),
    /** Répétition supprimée : seules restent les dates modifiées une à une. */
    ARRETE("arrete");

    companion object { fun de(a: Doc) = entries.find { it.code == a.texte("rythme") } ?: SEMAINE }
}

/**
 * Activité d'une ou de plusieurs personnes, à un rythme choisi. Une date se modifie ou s'annule sans toucher aux autres,
 * et reste telle quelle si la répétition change ensuite.
 */
object Activites {
    const val TYPE = "activite"
    private const val CHANGEMENTS = "changements"
    private const val ANNULEES = "annulees"

    /** Une date modifiée seule. `origine` : la date prévue par la répétition, qui la désigne. */
    @Serializable
    private data class Changement(val origine: String, val date: String, val debut: Int, val fin: Int, val lieu: String = "", val qui: List<String> = emptyList())

    /** Une activité à une date précise. `qui` vide : toute la famille. */
    data class Seance(val activite: Doc, val origine: LocalDate, val date: LocalDate, val debut: Int, val fin: Int, val lieu: String, val qui: List<String>, val modifiee: Boolean, val annulee: Boolean) {
        val nom get() = activite.texte("nom")
    }

    fun toutes(docs: Map<Cle, Doc>) = docs.deType(TYPE).sortedWith(compareBy({ it.nombre("jour") }, { it.nombre("debut") }, { it.texte("nom") }))

    fun qui(a: Doc): List<String> = a.texte("qui").takeIf { it.isNotEmpty() }?.let(::listOf) ?: a.liste("qui")

    /** Première date, absente d'une activité de chaque semaine. */
    fun depuis(a: Doc): LocalDate? = runCatching { LocalDate.parse(a.texte("depuis")) }.getOrNull()

    /** Rang du jour dans son mois, de 1 à 4 ; 5 : le dernier. */
    fun rang(date: LocalDate) = (date.dayOfMonth - 1) / 7 + 1

    /** `depuis` ne sert pas à une activité de chaque semaine. */
    fun noter(n: Noeud, id: String?, nom: String, lieu: String, qui: List<String>, rythme: Rythme, jour: Int, depuis: LocalDate, debut: Int, fin: Int) {
        val libre = rythme == Rythme.SEMAINE || rythme == Rythme.ARRETE
        n.ecrire(
            TYPE, id ?: nouvelId(), "nom" to nom.trim(), "lieu" to lieu.trim(), "qui" to (qui.singleOrNull() ?: qui), "rythme" to rythme.code.ifEmpty { null },
            "depuis" to if (libre) null else "$depuis", "jour" to if (libre) jour else depuis.dayOfWeek.value, "debut" to debut, "fin" to fin,
        )
    }

    /** Vrai si la répétition tombe ce jour-là, sans compter les dates modifiées. */
    fun prevue(a: Doc, date: LocalDate): Boolean {
        val rythme = Rythme.de(a)
        if (rythme == Rythme.SEMAINE) return date.dayOfWeek.value == a.nombre("jour").toInt()
        val depuis = depuis(a) ?: return false
        if (date < depuis) return false
        return when (rythme) {
            Rythme.QUINZAINE -> ChronoUnit.DAYS.between(depuis, date) % 14 == 0L
            Rythme.MOIS -> date.dayOfWeek == depuis.dayOfWeek && if (rang(depuis) == 5) date.plusDays(7).month != date.month else rang(date) == rang(depuis)
            Rythme.MOIS_DATE -> date.dayOfMonth == minOf(depuis.dayOfMonth, date.lengthOfMonth())
            Rythme.UNE_FOIS -> date == depuis
            else -> false
        }
    }

    private fun changements(a: Doc): List<Changement> =
        (a.champs[CHANGEMENTS] as? JsonArray)?.mapNotNull { e -> runCatching { json.decodeFromJsonElement(Changement.serializer(), e).also { LocalDate.parse(it.origine); LocalDate.parse(it.date) } }.getOrNull() }.orEmpty()

    /** De `debut` compris à `fin` exclue. Comprend les dates annulées : elles s'affichent comme telles. */
    fun seances(a: Doc, debut: LocalDate, fin: LocalDate): List<Seance> {
        val changements = changements(a); val annulees = a.liste(ANNULEES)
        val modifiees = changements.map { Seance(a, LocalDate.parse(it.origine), LocalDate.parse(it.date), it.debut, it.fin, it.lieu, it.qui, true, it.origine in annulees) }.filter { it.date >= debut && it.date < fin }
        val deplacees = changements.map { it.origine }.toSet()
        val prevues = generateSequence(debut) { it.plusDays(1) }.takeWhile { it < fin }.filter { prevue(a, it) && "$it" !in deplacees }
            .map { Seance(a, it, it, a.nombre("debut").toInt(), a.nombre("fin").toInt(), a.texte("lieu"), qui(a), false, "$it" in annulees) }
            // Après un changement de rythme, la date modifiée remplace celle qui tomberait en même temps.
            .filter { s -> modifiees.none { !it.annulee && it.date == s.date && it.debut < s.fin && s.debut < it.fin } }
        return (modifiees + prevues).sortedWith(compareBy({ it.date }, { it.debut }))
    }

    fun du(docs: Map<Cle, Doc>, date: LocalDate): List<Seance> = toutes(docs).flatMap { seances(it, date, date.plusDays(1)) }.sortedWith(compareBy({ it.debut }, { it.nom }))

    /** Prochaines dates de cette activité, aujourd'hui compris, sur un an. */
    fun prochaines(a: Doc, aujourdhui: LocalDate): List<Seance> = seances(a, aujourdhui, maxOf(aujourdhui, depuis(a) ?: aujourdhui).plusDays(366))

    fun trouver(docs: Map<Cle, Doc>, id: String, origine: LocalDate): Seance? {
        val a = docs[Cle(TYPE, id)]?.takeIf { !it.supprime } ?: return null
        val date = changements(a).find { it.origine == "$origine" }?.let { LocalDate.parse(it.date) } ?: origine
        return seances(a, date, date.plusDays(1)).find { it.origine == origine }
    }

    private fun garder(n: Noeud, a: Doc, aujourdhui: LocalDate, changer: (List<Changement>, List<String>) -> Pair<List<Changement>, List<String>>) {
        // Part de ce que l'appareil sait maintenant : l'écran a pu s'ouvrir avant un autre changement.
        val actuelle = n.docs.value[a.cle]?.takeIf { !it.supprime } ?: return
        val (changements, annulees) = changer(changements(actuelle), actuelle.liste(ANNULEES))
        // Ce qui est passé ne sert plus.
        val limite = "${aujourdhui.minusDays(7)}"
        val utiles = changements.filter { maxOf(it.origine, it.date) >= limite }
        n.ecrire(
            TYPE, a.id, CHANGEMENTS to JsonArray(utiles.map { json.encodeToJsonElement(Changement.serializer(), it) }),
            ANNULEES to annulees.distinct().filter { o -> o >= limite || utiles.any { it.origine == o } },
        )
    }

    fun annuler(n: Noeud, s: Seance, oui: Boolean, aujourdhui: LocalDate) =
        garder(n, s.activite, aujourdhui) { c, annulees -> c to if (oui) annulees + "${s.origine}" else annulees - "${s.origine}" }

    /** Change cette date seulement. */
    fun modifier(n: Noeud, s: Seance, date: LocalDate, debut: Int, fin: Int, lieu: String, qui: List<String>, aujourdhui: LocalDate) =
        garder(n, s.activite, aujourdhui) { c, annulees -> c.filter { it.origine != "${s.origine}" } + Changement("${s.origine}", "$date", debut, fin, lieu.trim(), qui) to annulees - "${s.origine}" }

    /** La date redevient celle de la répétition. */
    fun retablir(n: Noeud, s: Seance, aujourdhui: LocalDate) =
        garder(n, s.activite, aujourdhui) { c, annulees -> c.filter { it.origine != "${s.origine}" } to annulees - "${s.origine}" }

    /** Supprime la répétition. Les dates modifiées une à une restent. */
    fun arreter(n: Noeud, a: Doc) { n.ecrire(TYPE, a.id, "rythme" to Rythme.ARRETE.code, "depuis" to null) }

    fun decrire(rythme: Rythme, jour: Int, depuis: LocalDate): String {
        fun nom(j: DayOfWeek) = j.getDisplayName(TextStyle.FULL, Locale.FRENCH)
        fun ieme(i: Int) = if (i == 1) "1er" else "${i}e"
        return when (rythme) {
            Rythme.SEMAINE -> "Chaque ${nom(DayOfWeek.of(jour.coerceIn(1, 7)))}"
            Rythme.QUINZAINE -> "Un ${nom(depuis.dayOfWeek)} sur deux"
            Rythme.MOIS -> "Le ${rang(depuis).let { if (it == 5) "dernier" else ieme(it) }} ${nom(depuis.dayOfWeek)} du mois"
            Rythme.MOIS_DATE -> if (depuis.dayOfMonth == 31) "Le dernier jour du mois" else "Le ${if (depuis.dayOfMonth == 1) "1er" else "${depuis.dayOfMonth}"} de chaque mois"
            Rythme.UNE_FOIS -> "Une seule fois"
            Rythme.ARRETE -> "Sans répétition"
        }
    }
    fun decrire(a: Doc) = decrire(Rythme.de(a), a.nombre("jour").toInt(), depuis(a) ?: LocalDate.EPOCH)
}

/** Une activité ou un rendez-vous qui finit après l'arrivée prévue suggère une autre heure. La personne accepte ou refuse. */
object Retours {
    const val TYPE = "retour"
    private const val TRAJET = 30

    data class Suggestion(val motif: String, val fin: Int, val heure: Int)

    fun suggestion(docs: Map<Cle, Doc>, profil: String, maintenant: Long, zone: ZoneId): Suggestion? {
        val t = Instant.ofEpochMilli(maintenant).atZone(zone)
        val date = t.toLocalDate()
        val arrivee = Arrivees.du(docs, profil, date)
        val prevue = arrivee.heure ?: return null
        val habituelle = arrivee.prevue ?: prevue
        val qui = docs[Cle("profil", profil)]?.takeIf { !it.supprime } ?: return null
        if (!Presences.present(docs, qui, date)) return null
        val activites = Activites.du(docs, date).filter { profil in it.qui && !it.annulee }.map { Triple(it.nom, it.debut, it.fin) }
        val rendezVous = Agendas.du(Agendas.tous(docs), date, zone).filter { profil in it.qui && !it.entier }.mapNotNull { e ->
            val d = Instant.ofEpochMilli(e.debut).atZone(zone); val f = Instant.ofEpochMilli(e.fin).atZone(zone)
            if (d.toLocalDate() != date || f.toLocalDate() != date) null else Triple(e.titre, d.hour * 60 + d.minute, f.hour * 60 + f.minute)
        }
        // Ce qui commence bien après l'arrivée habituelle est une sortie de la maison, pas un retour plus tardif.
        val derniere = (activites + rendezVous).filter { it.second < habituelle + 60 && it.third + TRAJET > prevue + 10 && it.third > it.second }.maxByOrNull { it.third } ?: return null
        val heure = ((derniere.third + TRAJET + 4) / 5 * 5).coerceAtMost(23 * 60 + 55)
        if (heure <= prevue || heure <= t.hour * 60 + t.minute) return null
        val repondu = docs[Cle(TYPE, "$profil-$date")]
        if (repondu?.supprime == false && repondu.nombre("jusqua") >= heure) return null
        return Suggestion(derniere.first, derniere.third, heure)
    }

    /** La personne a répondu, ou a choisi elle-même une heure : cette suggestion ne revient pas. */
    fun repondre(n: Noeud, profil: String, nom: String, s: Suggestion, accepte: Boolean, maintenant: Long, zone: ZoneId) {
        val date = Instant.ofEpochMilli(maintenant).atZone(zone).toLocalDate()
        n.ecrire(TYPE, "$profil-$date", "jusqua" to s.heure)
        if (accepte) Arrivees.decaler(n, profil, nom, date, s.heure, maintenant)
    }
}
