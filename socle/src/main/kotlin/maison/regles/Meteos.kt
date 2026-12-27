package maison.regles

import java.time.LocalDate
import maison.services.ServiceMeteo
import maison.services.Service
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ecrire

enum class Saison { PRINTEMPS, ETE, AUTOMNE, HIVER }

enum class Ciel(val nom: String) {
    CLAIR("Ciel dégagé"), VOILE("Éclaircies"), COUVERT("Couvert"), BROUILLARD("Brouillard"), BRUINE("Bruine"), PLUIE("Pluie"), AVERSES("Averses"), NEIGE("Neige"), ORAGE("Orage");

    val mouille get() = this == BRUINE || this == PLUIE || this == AVERSES || this == ORAGE

    companion object {
        /** Codes de l'Organisation météorologique mondiale. */
        fun de(code: Int) = when (code) {
            0, 1 -> CLAIR
            2 -> VOILE
            45, 48 -> BROUILLARD
            in 51..57 -> BRUINE
            in 61..67 -> PLUIE
            in 71..77, 85, 86 -> NEIGE
            in 80..82 -> AVERSES
            in 95..99 -> ORAGE
            else -> COUVERT
        }
    }
}

/** Commune de la maison, choisie dans les réglages. Elle sert à la météo et aux heures du soleil. */
data class Lieu(val nom: String, val latitude: Double, val longitude: Double, val detail: String = "")

/** Réglages communs à toute la maison. */
object Reglages {
    const val TYPE = "reglage"
    private const val LIEU = "lieu"
    private const val VEILLE = "veille"

    data class Veille(val minutes: Int = 5, val photos: Boolean = true, val actualites: String = "franceinfo")

    fun lieu(docs: Map<Cle, Doc>): Lieu? = docs[Cle(TYPE, LIEU)]?.let {
        Lieu(it.texte("nom"), it.texte("latitude").toDoubleOrNull() ?: return null, it.texte("longitude").toDoubleOrNull() ?: return null)
    }

    fun situer(n: Noeud, l: Lieu) { n.ecrire(TYPE, LIEU, "nom" to l.nom, "latitude" to l.latitude, "longitude" to l.longitude) }

    /** `minutes` à 0 : jamais de veille. `actualites` vide : aucune. */
    fun veille(docs: Map<Cle, Doc>): Veille = docs[Cle(TYPE, VEILLE)].let { d ->
        Veille(if (d?.a("minutes") == true) d.nombre("minutes").toInt() else 5, d?.a("photos") != true || d.oui("photos"), if (d?.a("actualites") == true) d.texte("actualites") else "franceinfo")
    }

    fun veille(n: Noeud, v: Veille) { n.ecrire(TYPE, VEILLE, "minutes" to v.minutes, "photos" to v.photos, "actualites" to v.actualites) }
}

/** Lecture de l'état partagé par l'écran central. */
object Meteos {
    data class Jour(val date: LocalDate, val ciel: Ciel, val min: Int, val max: Int, val pluie: Int)
    data class Heure(val quand: Long, val ciel: Ciel, val temperature: Int, val pluie: Int)
    data class Etat(val ciel: Ciel, val temperature: Int, val neigeAuSol: Boolean, val jours: List<Jour>, val heures: List<Heure>)

    /** Une météo trop vieille ne vaut rien : mieux vaut ne rien afficher. */
    fun etat(docs: Map<Cle, Doc>, maintenant: Long): Etat? {
        val d = Service.etat(docs, ServiceMeteo.ID)?.takeIf { it.a("code") && maintenant - it.nombre("lu") < 6 * 3_600_000L } ?: return null
        return Etat(
            Ciel.de(d.nombre("code").toInt()), d.nombre("temperature").toInt(), d.oui("neige"),
            d.liste("jours").mapNotNull { l -> l.split(';').takeIf { it.size == 5 }?.let { (j, c, a, b, p) -> Jour(LocalDate.parse(j), Ciel.de(c.toInt()), a.toInt(), b.toInt(), p.toInt()) } },
            d.liste("heures").mapNotNull { l -> l.split(';').takeIf { it.size == 4 }?.let { (h, c, t, p) -> Heure(h.toLong(), Ciel.de(c.toInt()), t.toInt(), p.toInt()) } },
        )
    }

    fun saison(date: LocalDate) = when (date.monthValue) { in 3..5 -> Saison.PRINTEMPS; in 6..8 -> Saison.ETE; in 9..11 -> Saison.AUTOMNE; else -> Saison.HIVER }
}
