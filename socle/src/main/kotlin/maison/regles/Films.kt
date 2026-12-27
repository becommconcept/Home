package maison.regles

import java.time.LocalDate
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire

/** Films et séries à voir ensemble. L'envie de chacun est une donnée à part : deux réponses simultanées ne s'écrasent pas. */
object Films {
    const val TYPE = "film"
    const val ENVIE = "envie"

    data class Titre(val doc: Doc, val envies: List<String>) {
        val serie get() = doc.oui("serie")
        val saison get() = doc.nombre("saison").toInt().coerceAtLeast(1)
        val episode get() = doc.nombre("episode").toInt().coerceAtLeast(1)
    }

    /** Le plus demandé d'abord, puis le plus ancien. */
    fun aVoir(docs: Map<Cle, Doc>): List<Titre> {
        val envies = docs.deType(ENVIE).filter { it.oui("oui") }.groupBy({ it.texte("film") }, { it.texte("qui") })
        return docs.deType(TYPE).filter { !it.a("vu") }.map { Titre(it, envies[it.id].orEmpty().sorted()) }
            .sortedWith(compareBy({ -it.envies.size }, { it.doc.nombre("quand") }, { it.doc.id }))
    }

    fun vus(docs: Map<Cle, Doc>): List<Doc> = docs.deType(TYPE).filter { it.a("vu") }.sortedByDescending { it.texte("vu") }

    /** Proposer un titre, c'est déjà en avoir envie. */
    fun proposer(n: Noeud, titre: String, serie: Boolean, qui: String?, maintenant: Long) {
        val id = n.ecrire(TYPE, champs = arrayOf("titre" to titre.trim(), "serie" to serie, "saison" to 1.takeIf { serie }, "episode" to 1.takeIf { serie }, "auteur" to qui, "quand" to maintenant))
        if (qui != null) envie(n, id, qui, true)
    }

    fun envie(n: Noeud, film: String, qui: String, oui: Boolean) { n.ecrire(ENVIE, "$film-$qui", "film" to film, "qui" to qui, "oui" to oui) }

    /** Un film passe dans les titres vus ; une série avance d'un épisode. */
    fun vu(n: Noeud, t: Titre, date: LocalDate) {
        if (t.serie) n.ecrire(TYPE, t.doc.id, "episode" to t.episode + 1) else finir(n, t.doc.id, date)
    }

    fun saisonSuivante(n: Noeud, t: Titre) { n.ecrire(TYPE, t.doc.id, "saison" to t.saison + 1, "episode" to 1) }
    fun finir(n: Noeud, id: String, date: LocalDate) { n.ecrire(TYPE, id, "vu" to date) }
    fun remettre(n: Noeud, id: String) { n.ecrire(TYPE, id, "vu" to null) }
}
