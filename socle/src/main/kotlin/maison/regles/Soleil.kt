package maison.regles

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/** Affichage de nuit quand le soleil est couché. Précision d'environ une minute, suffisante pour l'affichage. */
object Soleil {
    fun estCouche(instant: Instant, latitude: Double, longitude: Double): Boolean {
        val t = instant.atOffset(ZoneOffset.UTC)
        val jours = t.toEpochSecond() / 86400.0 - 10957.5 // depuis J2000
        val rad = PI / 180
        val moyenne = (357.529 + 0.98560028 * jours) * rad
        val lambda = (280.459 + 0.98564736 * jours + 1.915 * sin(moyenne) + 0.020 * sin(2 * moyenne)) * rad
        val obliquite = 23.439 * rad
        val declinaison = asin(sin(obliquite) * sin(lambda))
        val ascension = kotlin.math.atan2(cos(obliquite) * sin(lambda), cos(lambda))
        val sideral = (280.46061837 + 360.98564736629 * jours + longitude) * rad
        val hauteur = asin(sin(latitude * rad) * sin(declinaison) + cos(latitude * rad) * cos(declinaison) * cos(sideral - ascension))
        return hauteur / rad < -0.833
    }
}
