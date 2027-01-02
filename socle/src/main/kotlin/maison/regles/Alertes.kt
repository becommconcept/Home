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

    /** Celles qui préviennent encore : ni celles d'un appareil mis en pause. */
    fun visibles(docs: Map<Cle, Doc>, maintenant: Long) = actives(docs).filter { Pauses.fin(docs, appareil(it), maintenant) == null }

    /** Appareil d'où vient le problème : un appareil a une alerte à son nom quand il ne répond plus, une autre pour ses pannes. */
    fun appareil(alerte: Doc) = alerte.id.removeSuffix("-panne")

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

/** Alertes d'un appareil neutralisées pour toute la maison, de 1 à 24 heures. Son état reste visible dans sa page. */
object Pauses {
    const val TYPE = "alerte_pause"
    const val HEURES = 24

    /** Fin de la pause, nulle si les alertes sont actives. Une durée impossible, due à une horloge déréglée, est ignorée. */
    fun fin(docs: Map<Cle, Doc>, appareil: String, maintenant: Long): Long? =
        docs[Cle(TYPE, appareil)]?.takeIf { !it.supprime }?.nombre("fin")?.takeIf { it > maintenant && it <= maintenant + (HEURES + 1) * 3_600_000L }

    fun poser(n: Noeud, appareils: Collection<String>, heures: Int, qui: String?, maintenant: Long) =
        appareils.forEach { n.ecrire(TYPE, it, "fin" to maintenant + heures.coerceIn(1, HEURES) * 3_600_000L, "qui" to qui) }

    fun lever(n: Noeud, appareil: String) { n.ecrire(TYPE, appareil, "fin" to 0) }

    /** Prochain moment où un problème toujours présent doit prévenir de nouveau. */
    fun prochaine(docs: Map<Cle, Doc>, maintenant: Long): Long? = Alertes.actives(docs).mapNotNull { fin(docs, Alertes.appareil(it), maintenant) }.minOrNull()
}
