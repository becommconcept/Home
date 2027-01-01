package maison.jeux.chessy

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import maison.regles.Taches
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.deType

/** Ce qu'une tâche de la maison change au héros : `taux` positif quand elle est faite, négatif quand elle a été oubliée. `fin` : heure où cela s'arrête. */
data class Effet(val tache: String, val stats: Set<StatChessy>, val taux: Double, val fin: Long)

/** Bonus et malus des tâches ménagères sur les stats, lus dans les tâches elles-mêmes. */
object Effets {
    const val TAUX = .10
    private const val MOINS = -.30
    private const val PLUS = .50

    fun stats(t: Doc): Set<StatChessy> = Taches.stats(t).let { l -> if (Taches.TOUTES in l) StatChessy.entries.toSet() else StatChessy.entries.filter { it.name in l }.toSet() }

    /** Une tâche pour tout le monde profite à tout le monde. */
    fun actifs(docs: Map<Cle, Doc>, qui: String, maintenant: Long): List<Effet> {
        val zone = ZoneId.systemDefault(); val jour = Instant.ofEpochMilli(maintenant).atZone(zone).toLocalDate()
        fun nuit(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        return docs.deType(Taches.TYPE).filter { it.texte("qui").let { q -> q.isEmpty() || q == qui } }.sortedBy { it.id }.flatMap { t ->
            val stats = stats(t); val fin = Taches.finBonus(t)
            listOfNotNull(
                Effet(t.texte("nom"), stats, TAUX, fin).takeIf { stats.isNotEmpty() && maintenant < fin },
                Effet(t.texte("nom"), stats.ifEmpty { StatChessy.entries.toSet() }, -TAUX, nuit(jour.plusDays(1))).takeIf { Taches.oubliee(docs, t, qui, jour) },
            )
        }
    }

    fun de(docs: Map<Cle, Doc>, qui: String, maintenant: Long): Map<StatChessy, Double> = actifs(docs, qui, maintenant).let { l -> bornes(StatChessy.entries.associateWith { s -> l.filter { s in it.stats }.sumOf { it.taux } }) }

    internal fun bornes(e: Map<StatChessy, Double>) = e.mapValues { (it.value.coerceIn(MOINS, PLUS) * 100).roundToInt() / 100.0 }.filterValues { it != 0.0 }
}
