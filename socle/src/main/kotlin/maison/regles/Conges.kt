package maison.regles

import java.time.LocalDate
import maison.services.Service
import maison.socle.Cle
import maison.socle.Doc

/** Congés scolaires de la zone A, lus par l'écran central. */
object Conges {
    const val ID = "conges"

    /** `fin` est exclue : c'est le jour de la reprise. */
    data class Periode(val debut: LocalDate, val fin: LocalDate, val nom: String) {
        operator fun contains(date: LocalDate) = date >= debut && date < fin
    }

    fun texte(p: Periode) = "${p.debut};${p.fin};${p.nom}"

    fun periodes(docs: Map<Cle, Doc>): List<Periode> = Service.etat(docs, ID)?.liste("periodes").orEmpty().mapNotNull { t ->
        runCatching { t.split(';', limit = 3).let { Periode(LocalDate.parse(it[0]), LocalDate.parse(it[1]), it[2]) } }.getOrNull()
    }
}
