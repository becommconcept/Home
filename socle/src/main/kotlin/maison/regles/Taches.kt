package maison.regles

import java.time.LocalDate
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.deType

/** Une tâche revient chaque semaine le même jour ; `fait` retient la date où elle a été cochée. */
object Taches {
    const val TYPE = "tache"

    fun du(docs: Map<Cle, Doc>, date: LocalDate): List<Doc> =
        docs.deType(TYPE).filter { it.nombre("jour").toInt() == date.dayOfWeek.value }.sortedBy { it.texte("nom").lowercase() }

    fun faite(tache: Doc, date: LocalDate) = tache.texte("fait") == date.toString()
}
