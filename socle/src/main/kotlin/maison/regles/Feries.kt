package maison.regles

import java.time.LocalDate
import java.time.Month

/** Jours fériés en France, calculés sans Internet. */
object Feries {
    fun nom(date: LocalDate): String? = when (date.month to date.dayOfMonth) {
        Month.JANUARY to 1 -> "Jour de l’An"
        Month.MAY to 1 -> "Fête du Travail"
        Month.MAY to 8 -> "Victoire de 1945"
        Month.JULY to 14 -> "Fête nationale"
        Month.AUGUST to 15 -> "Assomption"
        Month.NOVEMBER to 1 -> "Toussaint"
        Month.NOVEMBER to 11 -> "Armistice de 1918"
        Month.DECEMBER to 25 -> "Noël"
        else -> when (date.toEpochDay() - paques(date.year).toEpochDay()) {
            1L -> "Lundi de Pâques"
            39L -> "Ascension"
            50L -> "Lundi de Pentecôte"
            else -> null
        }
    }

    /** Calcul de Butcher, valable pour le calendrier grégorien. */
    private fun paques(annee: Int): LocalDate {
        val a = annee % 19; val b = annee / 100; val c = annee % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val n = h + l - 7 * ((a + 11 * h + 22 * l) / 451) + 114
        return LocalDate.of(annee, n / 31, n % 31 + 1)
    }
}
