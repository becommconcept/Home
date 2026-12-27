package maison.services

import kotlin.math.abs
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ecrire
import maison.socle.enJson
import maison.socle.supprimer

/** Musique en cours sur l'écran central. L'avancée se calcule sur chaque appareil : elle n'est partagée qu'à chaque changement. */
data class EtatMusique(
    val acces: Boolean = true, val appli: String = "", val titre: String = "", val artiste: String = "", val pochette: String = "",
    val lecture: Boolean = false, val position: Long = 0, val duree: Long = 0, val volume: Int = 0,
    val suivant: Boolean = true, val precedent: Boolean = true, val recherche: Boolean = false, val quand: Long = 0,
) {
    val rien get() = appli.isEmpty()
    fun avancee(maintenant: Long): Long = (position + if (lecture) (maintenant - quand).coerceAtLeast(0) else 0).let { if (duree > 0) it.coerceAtMost(duree) else it }
}

object Musique {
    const val ID = "musique"
    const val LIRE = "lire"; const val PAUSE = "pause"; const val SUIVANT = "suivant"; const val PRECEDENT = "precedent"
    const val VOLUME = "volume"; const val OUVRIR = "ouvrir"; const val CHERCHER = "chercher"
    private const val VALABLE = 60_000L

    fun etat(docs: Map<Cle, Doc>): EtatMusique? = Service.etat(docs, ID)?.run {
        EtatMusique(
            oui("acces"), texte("appli"), texte("titre"), texte("artiste"), texte("pochette"), oui("lecture"), nombre("position"), nombre("duree"),
            nombre("volume").toInt(), oui("suivant"), oui("precedent"), oui("recherche"), nombre("quand"),
        )
    }

    fun publier(n: Noeud, e: EtatMusique) {
        val avant = etat(n.docs.value)
        // Une lecture qui avance normalement ne vaut pas une mise à jour de tous les téléphones.
        val suit = avant != null && avant.copy(position = 0, quand = 0) == e.copy(position = 0, quand = 0) && abs(avant.avancee(e.quand) - e.position) < 3_000
        if (suit) return
        val champs = mapOf(
            "acces" to e.acces, "appli" to e.appli, "titre" to e.titre, "artiste" to e.artiste, "pochette" to e.pochette, "lecture" to e.lecture, "position" to e.position,
            "duree" to e.duree, "volume" to e.volume, "suivant" to e.suivant, "precedent" to e.precedent, "recherche" to e.recherche, "quand" to e.quand,
        )
        val doc = n.docs.value[Cle(Service.TYPE, ID)]
        n.ecrire(Service.TYPE, ID, *champs.filter { (k, v) -> doc?.champs?.get(k) != v.enJson() }.map { it.toPair() }.toTypedArray())
    }

    fun demander(n: Noeud, action: String, maintenant: Long, valeur: Int? = null, texte: String? = null) =
        n.ecrire(Commandes.TYPE, champs = arrayOf("service" to ID, "action" to action, "valeur" to valeur, "texte" to texte, "quand" to maintenant))

    /** Rend les demandes à exécuter et les retire. Une demande trop ancienne est abandonnée. */
    fun prendre(n: Noeud, maintenant: Long): List<Doc> {
        val toutes = Commandes.enCours(n.docs.value, ID)
        toutes.forEach { n.supprimer(Commandes.TYPE, it.id) }
        return toutes.filter { abs(maintenant - it.nombre("quand")) < VALABLE }
    }
}
