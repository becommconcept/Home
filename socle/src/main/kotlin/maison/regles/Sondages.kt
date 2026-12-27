package maison.regles

import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ENTRE
import maison.socle.deType
import maison.socle.ecrire

/** Un sondage est un message avec des choix. Chaque vote est une donnée à part : deux votes simultanés ne s'écrasent pas. */
object Sondages {
    const val VOTE = "vote"

    data class Ligne(val index: Int, val texte: String, val votants: List<String>)

    fun est(m: Doc) = m.liste("choix").isNotEmpty()

    fun creer(n: Noeud, auteur: String?, question: String, choix: List<String>, plusieurs: Boolean, fin: Long?, maintenant: Long, pour: List<String>? = null) = n.ecrire(
        "message", champs = arrayOf(
            "texte" to question.trim(), "auteur" to auteur, "quand" to maintenant,
            "choix" to choix.map(String::trim).filter(String::isNotEmpty).distinct(), "plusieurs" to plusieurs, "fin" to fin, ENTRE to pour,
        ),
    )

    fun ouvert(m: Doc, maintenant: Long) = !m.oui("clos") && (!m.a("fin") || maintenant < m.nombre("fin"))

    fun terminer(n: Noeud, message: String) { n.ecrire("message", message, "clos" to true) }

    /** Toucher un choix déjà retenu le retire. */
    fun voter(n: Noeud, m: Doc, profil: String, index: Int, maintenant: Long) {
        if (!ouvert(m, maintenant)) return
        val id = "${m.id}-$profil"
        val avant = n.docs.value[Cle(VOTE, id)]?.liste("choix").orEmpty()
        val i = "$index"
        val apres = when {
            i in avant -> avant - i
            m.oui("plusieurs") -> avant + i
            else -> listOf(i)
        }
        n.ecrire(VOTE, id, "message" to m.id, "qui" to profil, "choix" to apres, *Conversation.commePour(m))
    }

    fun resultats(docs: Map<Cle, Doc>, m: Doc): List<Ligne> {
        val votes = docs.deType(VOTE).filter { it.texte("message") == m.id }
        return m.liste("choix").mapIndexed { i, texte -> Ligne(i, texte, votes.filter { "$i" in it.liste("choix") }.map { it.texte("qui") }) }
    }
}
