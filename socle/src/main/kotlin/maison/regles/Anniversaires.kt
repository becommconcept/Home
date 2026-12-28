package maison.regles

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

/** Anniversaires notés par la famille, les mêmes sur tous les appareils. L'année de naissance est facultative. */
object Anniversaires {
    const val TYPE = "anniversaire"

    /** `date` : prochaine fois, aujourd'hui compris. `age` : âge fêté ce jour-là, s'il est connu. */
    data class Fete(val id: String, val nom: String, val date: LocalDate, val age: Int?, val annee: Int?, val mois: Int, val jour: Int) {
        fun dans(aujourdhui: LocalDate) = ChronoUnit.DAYS.between(aujourdhui, date)
    }

    fun noter(n: Noeud, id: String?, nom: String, jour: Int, mois: Int, annee: Int?) {
        val champs = arrayOf("nom" to nom.trim(), "jour" to jour, "mois" to mois, "annee" to annee)
        if (id == null) n.ecrire(TYPE, champs = champs) else n.ecrire(TYPE, id, *champs)
    }

    fun retirer(n: Noeud, id: String) = n.supprimer(TYPE, id)

    /** Le plus proche d'abord. */
    fun prochains(docs: Map<Cle, Doc>, aujourdhui: LocalDate): List<Fete> = docs.deType(TYPE).mapNotNull { d ->
        val jour = d.nombre("jour").toInt(); val mois = d.nombre("mois").toInt()
        val annee = d.nombre("annee").toInt().takeIf { it > 0 }
        if (!valide(jour, mois, null)) return@mapNotNull null
        val date = le(jour, mois, aujourdhui.year).let { if (it < aujourdhui) le(jour, mois, aujourdhui.year + 1) else it }
        Fete(d.id, d.texte("nom"), date, annee?.let { date.year - it }?.takeIf { it >= 0 }, annee, mois, jour)
    }.sortedWith(compareBy({ it.date }, { it.nom.lowercase() }))

    private val MOIS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")

    /** Par nom, jour, mois ou année de naissance : « marie », « mars », « 12 mars », « 1956 ». */
    fun chercher(fetes: List<Fete>, texte: String) = fetes.filter { Recherche.trouve(texte, "${it.nom} ${it.jour} ${MOIS[it.mois - 1]} ${it.annee ?: ""}") }

    /** Sans année, le 29 février est accepté. */
    fun valide(jour: Int, mois: Int, annee: Int?) = mois in 1..12 && jour in 1..YearMonth.of(annee ?: 2024, mois).lengthOfMonth()

    /** Né un 29 février, on le fête le 28 les autres années. */
    private fun le(jour: Int, mois: Int, annee: Int) = YearMonth.of(annee, mois).let { it.atDay(minOf(jour, it.lengthOfMonth())) }
}
