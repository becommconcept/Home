package maison.regles

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire

/** Activité d'une personne, chaque semaine le même jour. Une semaine peut être annulée sans toucher aux autres. */
object Activites {
    const val TYPE = "activite"

    fun toutes(docs: Map<Cle, Doc>) = docs.deType(TYPE).sortedWith(compareBy({ it.nombre("jour") }, { it.nombre("debut") }, { it.texte("nom") }))

    fun annulee(a: Doc, date: LocalDate) = "$date" in a.liste("annulees")

    /** Comprend les activités annulées ce jour-là : elles s'affichent barrées. */
    fun du(docs: Map<Cle, Doc>, date: LocalDate) = toutes(docs).filter { it.nombre("jour").toInt() == date.dayOfWeek.value }

    fun annuler(n: Noeud, a: Doc, date: LocalDate, oui: Boolean) {
        // Les anciennes annulations ne servent plus.
        val garde = a.liste("annulees").filter { it >= "${date.minusDays(7)}" && it != "$date" }
        n.ecrire(TYPE, a.id, "annulees" to if (oui) garde + "$date" else garde)
    }

    /** Prochaine date de cette activité, aujourd'hui compris. */
    fun prochaine(a: Doc, aujourdhui: LocalDate): LocalDate = aujourdhui.plusDays(Math.floorMod(a.nombre("jour") - aujourdhui.dayOfWeek.value, 7).toLong())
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
        val activites = Activites.du(docs, date).filter { it.texte("qui") == profil && !Activites.annulee(it, date) }
            .map { Triple(it.texte("nom"), it.nombre("debut").toInt(), it.nombre("fin").toInt()) }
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
