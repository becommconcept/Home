package maison.regles

import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

/** Conversation de la famille. Chacun l'efface pour lui quand il veut ; elle reste chez les autres. */
object Conversation {
    const val TYPE = "message"
    const val EFFACEMENT = "effacement"
    /** L'écran central, commun à tous, a sa propre vue. */
    private const val MAISON = "maison"

    fun messages(docs: Map<Cle, Doc>, moi: String?): List<Doc> {
        val avant = docs[Cle(EFFACEMENT, moi ?: MAISON)]?.takeIf { !it.supprime }?.nombre("avant") ?: 0
        return docs.deType(TYPE).filter { it.nombre("quand") > avant }.sortedWith(compareBy({ it.nombre("quand") }, { it.id }))
    }

    fun effacer(n: Noeud, moi: String?, maintenant: Long) { n.ecrire(EFFACEMENT, moi ?: MAISON, "avant" to maintenant) }

    /** À faire sur l'écran central : ce que plus personne ne voit est supprimé pour de bon, photos comprises. */
    fun purger(n: Noeud, maintenant: Long) {
        val docs = n.docs.value
        val profils = docs.deType("profil").map { it.id }
        if (profils.isEmpty()) return
        val avant = (profils + MAISON).minOf { p -> docs[Cle(EFFACEMENT, p)]?.takeIf { !it.supprime }?.nombre("avant") ?: 0 }
        val partis = docs.deType(TYPE).filter { it.nombre("quand") <= avant }
            // Une annonce d'arrivée peut encore changer dans la journée, et une donnée supprimée ne revient pas.
            .filter { !it.oui("auto") || it.nombre("quand") < maintenant - 2 * 86_400_000L }
        val ids = partis.map { it.id }.toSet()
        partis.forEach { n.supprimer(TYPE, it.id) }
        if (ids.isNotEmpty()) docs.deType(Sondages.VOTE).filter { it.texte("message") in ids }.forEach { n.supprimer(Sondages.VOTE, it.id) }
    }
}
