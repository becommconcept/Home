package maison.regles

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

/**
 * Présence une semaine sur deux, avec un jour d'échange. Une période porte le lundi de la semaine où elle commence.
 * L'alternance se calcule ; on n'enregistre que la règle et les semaines changées à la main.
 */
object Presences {
    const val REGLE = "garde"
    const val SEMAINE = "semaine"
    const val ABSENCE = "absence"
    private val CLE = Cle(REGLE, "regle")

    /** `fin` est exclue : c'est le jour de l'échange suivant. */
    data class Periode(val lundi: LocalDate, val debut: LocalDate, val fin: LocalDate, val la: Boolean, val exception: Boolean)

    fun reglee(docs: Map<Cle, Doc>) = docs[CLE]?.supprime == false

    fun jour(docs: Map<Cle, Doc>) = docs[CLE]?.nombre("jour")?.toInt()?.takeIf { it in 1..7 } ?: DayOfWeek.FRIDAY.value

    fun creer(n: Noeud, aujourdhui: LocalDate, la: Boolean, jour: Int = DayOfWeek.FRIDAY.value) {
        val lundi = lundi(aujourdhui).let { if (aujourdhui.dayOfWeek.value >= jour) it else it.minusWeeks(1) }
        n.ecrire(REGLE, CLE.id, "depart" to lundi, "la" to la, "jour" to jour)
    }

    fun periode(docs: Map<Cle, Doc>, lundi: LocalDate): Periode {
        val normal = habituelle(docs, lundi)
        val s = docs[Cle(SEMAINE, "$lundi")]
        return Periode(lundi, debut(docs, lundi), debut(docs, lundi.plusWeeks(1)), if (s?.a("la") == true) s.oui("la") else normal, s?.a("la") == true)
    }

    fun du(docs: Map<Cle, Doc>, date: LocalDate): Periode {
        // Un échange avancé ou reculé peut déplacer la limite d'une semaine à l'autre.
        val l = lundi(date)
        return periode(docs, if (date >= debut(docs, l)) l else l.minusWeeks(1))
    }

    fun suivantes(docs: Map<Cle, Doc>, date: LocalDate, nombre: Int): List<Periode> =
        du(docs, date).lundi.let { l -> (0L until nombre).map { periode(docs, l.plusWeeks(it)) } }

    /** `suite` : les semaines d'après s'inversent aussi. */
    fun changer(n: Noeud, lundi: LocalDate, la: Boolean, suite: Boolean) {
        val docs = n.docs.value
        if (periode(docs, lundi).la == la) return
        val id = "$lundi"
        if (suite) {
            val normal = habituelle(docs, lundi)
            n.ecrire(SEMAINE, id, "la" to null, "inverse" to (docs[Cle(SEMAINE, id)]?.oui("inverse") == true).let { if (normal == la) it else !it })
        } else n.ecrire(SEMAINE, id, "la" to la.takeIf { it != habituelle(docs, lundi) })
    }

    /** Sans `lundi`, le jour change pour toutes les semaines. */
    fun changerJour(n: Noeud, lundi: LocalDate?, jour: Int) {
        if (lundi == null) n.ecrire(REGLE, CLE.id, "jour" to jour)
        else n.ecrire(SEMAINE, "$lundi", "jour" to jour.takeIf { it != jour(n.docs.value) })
    }

    fun absences(docs: Map<Cle, Doc>, depuis: LocalDate): List<Doc> =
        docs.deType(ABSENCE).filter { it.texte("au") >= "$depuis" }.sortedBy { it.texte("du") }

    fun noterAbsence(n: Noeud, qui: String, du: LocalDate, au: LocalDate) =
        n.ecrire(ABSENCE, champs = arrayOf("qui" to qui, "du" to minOf(du, au), "au" to maxOf(du, au)))

    fun oublierAbsence(n: Noeud, id: String) = n.supprimer(ABSENCE, id)

    fun present(docs: Map<Cle, Doc>, profil: Doc, date: LocalDate): Boolean {
        if (docs.deType(ABSENCE).any { it.texte("qui") == profil.id && "$date" >= it.texte("du") && "$date" <= it.texte("au") }) return false
        return !profil.oui("enfant") || !reglee(docs) || du(docs, date).la
    }

    /** Les enfants à la maison ce jour-là. `avant` diffère de `apres` le jour d'un échange. */
    data class Enfants(val avant: Boolean, val apres: Boolean)

    /** Présence des enfants jour par jour, ou nul si le calendrier n'est pas réglé. Pour l'agenda d'un enfant, donner lui seul. */
    fun enfants(docs: Map<Cle, Doc>, profils: List<Doc>): ((LocalDate) -> Enfants)? {
        val enfants = profils.filter { it.oui("enfant") }
        if (enfants.isEmpty() || !reglee(docs)) return null
        // Un an se calcule d'un coup : autant ne pas parcourir toutes les données de la maison à chaque jour.
        val utiles = docs.filterKeys { it.type == REGLE || it.type == SEMAINE || it.type == ABSENCE }
        fun la(date: LocalDate) = enfants.any { present(utiles, it, date) }
        return { date -> la(date).let { ce -> Enfants(if (du(utiles, date).debut == date) la(date.minusDays(1)) else ce, ce) } }
    }

    private fun habituelle(docs: Map<Cle, Doc>, lundi: LocalDate): Boolean {
        val r = docs[CLE] ?: return true
        val depart = runCatching { LocalDate.parse(r.texte("depart")) }.getOrNull() ?: return true
        val inversions = docs.deType(SEMAINE).count { it.oui("inverse") && it.id <= "$lundi" }
        return r.oui("la") == ((ChronoUnit.WEEKS.between(depart, lundi) + inversions) % 2 == 0L)
    }

    private fun debut(docs: Map<Cle, Doc>, lundi: LocalDate): LocalDate {
        val j = docs[Cle(SEMAINE, "$lundi")]?.nombre("jour")?.takeIf { it in 1..7 } ?: jour(docs).toLong()
        return lundi.plusDays(j - 1)
    }

    private fun lundi(date: LocalDate) = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
}
