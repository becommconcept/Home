package maison.regles

import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire

/** Problème sur un appareil de la maison. Il reste affiché jusqu'à sa résolution et n'est notifié qu'une fois. */
object Alertes {
    const val TYPE = "alerte"

    fun actives(docs: Map<Cle, Doc>) = docs.deType(TYPE).filter { !it.oui("fini") }.sortedBy { it.nombre("quand") }

    /** `grave` : sonne même pendant les heures de silence. Un problème déjà signalé ne sonne pas de nouveau, mais son texte est tenu à jour. */
    fun signaler(n: Noeud, id: String, texte: String, quand: Long, grave: Boolean = false) {
        actives(n.docs.value).find { it.id == id }?.let { if (it.texte("texte") != texte) n.ecrire(TYPE, id, "texte" to texte); return }
        n.ecrire(TYPE, id, "texte" to texte, "grave" to grave, "quand" to quand, "fini" to false)
    }

    fun resoudre(n: Noeud, id: String) {
        if (actives(n.docs.value).any { it.id == id }) n.ecrire(TYPE, id, "fini" to true)
    }

    /** Batterie d'un écran central sur tablette. Sans batterie, `niveau` est nul. */
    fun batterie(n: Noeud, niveau: Int?, branche: Boolean, quand: Long) {
        if (branche || niveau == null) resoudre(n, BATTERIE)
        else if (niveau <= 20) signaler(n, BATTERIE, "Écran central : batterie à $niveau %. Branchez la tablette.", quand)
    }

    private const val BATTERIE = "batterie-central"
}
