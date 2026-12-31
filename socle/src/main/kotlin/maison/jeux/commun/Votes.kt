package maison.jeux.commun

import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ORDRE_ARBITRE
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.nouvelId
import maison.socle.supprimer

/** Vote ouvert : `auteur` a recommencé une partie en cours. Les `votants` disent si c'est une défaite pour lui. */
class VoteDefaite(private val doc: Doc) {
    val id get() = doc.id
    val jeu get() = doc.texte("jeu")
    val code get() = doc.texte("code")
    val auteur get() = doc.texte("auteur")
    val quand get() = doc.nombre("quand")
    val votants get() = doc.liste("votants")
    /** Joueurs qui avaient déjà quitté la partie. */
    val partis get() = doc.liste("partis")
    val pour get() = doc.liste("pour")
    val contre get() = doc.liste("contre")
    fun attend(qui: String?) = qui != null && qui in votants && qui !in pour && qui !in contre
    fun concerne(qui: String?) = qui != null && (qui == auteur || qui in votants)
}

/**
 * Recommencer une partie en cours ne change les scores que si plus de la moitié des autres joueurs le votent.
 * La partie repart sans attendre. Sans réponse au bout d'un jour, elle n'est pas comptée.
 */
object Votes {
    const val TYPE = "score_vote"
    /** Réponse d'un joueur, ni gardée ni diffusée. */
    const val ORDRE = "score$ORDRE_ARBITRE"
    const val DUREE = 24 * 3_600_000L

    fun ouverts(docs: Map<Cle, Doc>, maintenant: Long): List<VoteDefaite> =
        docs.deType(TYPE).map(::VoteDefaite).filter { maintenant - it.quand < DUREE }.sortedByDescending { it.quand }

    fun repondre(n: Noeud, v: VoteDefaite, defaite: Boolean) { n.ecrire(ORDRE, nouvelId(), "vote" to v.id, "defaite" to defaite) }

    /** À appeler avec la partie telle qu'elle était avant d'être recommencée. Rien pour l'écran central, qui ne sait pas qui le touche. */
    internal fun ouvrir(n: Noeud, jeu: String, p: Seance, qui: String?, quand: Long) {
        n.docs.value.deType(TYPE).filter { quand - it.nombre("quand") >= DUREE }.forEach { n.supprimer(TYPE, it.id) }
        val votants = p.presents - qui.orEmpty()
        if (!p.entamee || !p.joue(qui) || votants.isEmpty()) return
        n.ecrire(TYPE, "$jeu.${p.id}.${p.version}", "jeu" to jeu, "code" to p.code, "auteur" to qui, "quand" to quand, "votants" to votants, "partis" to p.partis)
    }

    internal fun compter(n: Noeud, id: String, qui: String, defaite: Boolean, maintenant: Long) {
        val v = ouverts(n.docs.value, maintenant).find { it.id == id }?.takeIf { it.attend(qui) } ?: return
        val pour = if (defaite) v.pour + qui else v.pour; val contre = if (defaite) v.contre else v.contre + qui
        when {
            pour.size * 2 > v.votants.size -> { Scores.interrompue(n, id, v.jeu, v.auteur, v.votants, v.partis, v.quand); n.supprimer(TYPE, id) }
            contre.size * 2 >= v.votants.size -> n.supprimer(TYPE, id)
            else -> n.ecrire(TYPE, id, "pour" to pour, "contre" to contre)
        }
    }
}
