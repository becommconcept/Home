package maison.app.modules

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import maison.app.jeux.commun.TAUX_SON
import maison.app.jeux.commun.jouerSon

/** Sons du jeu, calculés sur place : aucun fichier à embarquer. */
internal enum class SonNaval(private val duree: Double, private val onde: (t: Double, bruit: Double) -> Double) {
    SONAR(.9, { t, _ -> sin(2 * PI * 1180 * t) * exp(-5 * t) }),
    EAU(.7, { t, b -> b * exp(-7 * t) * .7 + sin(2 * PI * (420 - 330 * t) * t) * exp(-9 * t) * .4 }),
    EXPLOSION(1.1, { t, b -> b * exp(-4.5 * t) + sin(2 * PI * (90 - 35 * t) * t) * exp(-3 * t) }),
    DOUBLE(1.6, { t, b ->
        val u = (t - .22).coerceAtLeast(0.0)
        b * (exp(-7 * t) + if (t > .22) exp(-4 * u) else 0.0) * .8 + sin(2 * PI * 75 * t) * exp(-2.5 * t) + sin(2 * PI * (if ((t * 8).toInt() % 2 == 0) 880 else 660) * t) * .25 * exp(-2 * t)
    }),
    COULE(1.8, { t, b -> sin(2 * PI * (300 - 110 * t) * t) * .6 * exp(-1.6 * t) + b * .35 * exp(-2 * t) + sin(2 * PI * 55 * t) * .6 * exp(-1.5 * t) });

    val echantillons: ShortArray by lazy {
        val hasard = Random(ordinal); var bruit = 0.0
        ShortArray((duree * TAUX).toInt()) { i ->
            // Bruit adouci : grondement plutôt que souffle.
            bruit += (hasard.nextDouble(-1.0, 1.0) - bruit) * if (this == EAU) .6 else .18
            val t = i.toDouble() / TAUX; val fin = ((duree - t) / .05).coerceAtMost(1.0); val debut = (t / .004).coerceAtMost(1.0)
            ((onde(t, bruit * if (this == EAU) 1.0 else 2.2) * .55 * fin * debut).coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
    }

    fun jouer() = jouerSon(echantillons)

    companion object {
        const val TAUX = TAUX_SON
        fun de(e: Evenement) = when {
            e.signal != null -> SONAR
            e.tir!!.touches > 1 -> DOUBLE
            e.tir.coules.isNotEmpty() -> COULE
            e.tir.touches == 1 -> EXPLOSION
            else -> EAU
        }
    }
}
