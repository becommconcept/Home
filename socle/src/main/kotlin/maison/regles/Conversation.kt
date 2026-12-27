package maison.regles

import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ENTRE
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer
import maison.socle.visiblePar

/**
 * Conversation de la famille et conversations à deux. Une donnée privée cite ses deux personnes dans `entre` :
 * l'écran central ne la remet qu'à leurs téléphones. Un message part au bout d'une semaine, sauf s'il est épinglé.
 */
object Conversation {
    const val TYPE = "message"
    const val EFFACEMENT = "effacement"
    const val REACTION = "reaction"
    const val EPINGLE = "epingle"
    const val MASQUE = "masque"
    /** Nom de la conversation de groupe. Les autres portent l'identifiant de l'autre personne. */
    const val FAMILLE = "famille"
    /** L'écran central, commun à tous, a sa propre vue de la conversation de groupe. */
    private const val MAISON = "maison"
    const val SEMAINE = 7 * 86_400_000L
    val EMOJIS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")
    val AUTRES_EMOJIS = listOf("👎", "👏", "🎉", "🔥", "😍", "😘", "😊", "😉", "🤣", "😅", "🤔", "🙄", "😴", "😭", "😡", "😱", "🥳", "🤗", "💪", "👌", "🤞", "👋", "✅", "❌")

    /** Personnes d'une conversation privée, nul pour le groupe. */
    fun pour(moi: String?, avec: String): List<String>? = if (avec == FAMILLE || moi == null) null else listOf(moi, avec).sorted()

    /** Conversation à laquelle appartient un message, vue par cette personne. */
    fun de(m: Doc, moi: String?): String = if (!m.a(ENTRE)) FAMILLE else m.liste(ENTRE).firstOrNull { it != moi } ?: FAMILLE

    fun messages(docs: Map<Cle, Doc>, moi: String?, avec: String = FAMILLE): List<Doc> {
        val pour = pour(moi, avec)
        val avant = docs[Cle(EFFACEMENT, idEffacement(moi, avec))].avant()
        val epingle = idEpingle(docs, moi, avec)
        return docs.deType(TYPE)
            .filter { if (pour == null) !it.a(ENTRE) else it.a(ENTRE) && it.liste(ENTRE).sorted() == pour }
            .filter { (it.nombre("quand") > avant || it.id == epingle) && !efface(it) && docs[Cle(MASQUE, "${it.id}-${moi ?: MAISON}")].let { m -> m == null || m.avant() < it.nombre("quand") } }
            .sortedWith(ORDRE)
    }

    /** Tout ce que cette personne peut lire, groupe et conversations privées. */
    fun toutes(docs: Map<Cle, Doc>, moi: String): List<Doc> =
        (listOf(FAMILLE) + docs.deType(TYPE).filter { it.a(ENTRE) && it.visiblePar(moi) }.map { de(it, moi) }.distinct()).flatMap { messages(docs, moi, it) }.sortedWith(ORDRE)

    /** Vide la conversation pour une seule personne. Le message épinglé reste. */
    fun effacer(n: Noeud, moi: String?, maintenant: Long, avec: String = FAMILLE) {
        n.ecrire(EFFACEMENT, idEffacement(moi, avec), "avant" to maintenant, *aMoi(moi, avec))
    }

    /** Retire un message de sa propre vue. Une annonce automatique qui change ensuite redevient visible. */
    fun masquer(n: Noeud, moi: String?, m: Doc) {
        n.ecrire(MASQUE, "${m.id}-${moi ?: MAISON}", "message" to m.id, "avant" to m.nombre("quand"), *aMoi(moi, de(m, moi)))
    }

    fun peutModifier(m: Doc, moi: String?) = !m.oui("auto") && m.texte("auteur") == moi.orEmpty() && !Sondages.est(m) && !m.a("photo") && !m.a("son")

    /** Chacun supprime ses messages chez tous ; un administrateur, ceux de tout le monde. */
    fun peutSupprimer(docs: Map<Cle, Doc>, m: Doc, moi: String?) =
        !m.oui("auto") && m.texte("auteur") == moi.orEmpty() || Profils.admins(docs).any { it.id == moi }

    fun supprimer(n: Noeud, m: Doc) {
        // Une donnée supprimée ne revient jamais, or une annonce d'arrivée peut encore changer dans la journée.
        if (m.oui("auto")) n.ecrire(TYPE, m.id, "efface" to m.nombre("quand")) else n.supprimer(TYPE, m.id)
    }

    fun modifier(n: Noeud, m: Doc, texte: String) {
        if (texte.isNotBlank() && texte.trim() != m.texte("texte")) n.ecrire(TYPE, m.id, "texte" to texte.trim(), "modifie" to true)
    }

    /** Un emoji par personne et par message. Le même une seconde fois le retire. */
    fun reagir(n: Noeud, m: Doc, moi: String?, emoji: String) {
        val id = "${m.id}-${moi ?: MAISON}"
        val avant = n.docs.value[Cle(REACTION, id)]?.texte("emoji")
        n.ecrire(REACTION, id, "message" to m.id, "qui" to moi.orEmpty(), "emoji" to emoji.takeIf { it != avant }, *commePour(m))
    }

    /** Par message : chaque emoji et les personnes qui l'ont mis. */
    fun reactions(docs: Map<Cle, Doc>): Map<String, List<Pair<String, List<String>>>> = docs.deType(REACTION).filter { it.a("emoji") }.sortedBy { it.id }
        .groupBy { it.texte("message") }.mapValues { (_, r) -> r.groupBy({ it.texte("emoji") }, { it.texte("qui") }).toList() }

    fun epingle(docs: Map<Cle, Doc>, moi: String?, avec: String = FAMILLE): Doc? =
        messages(docs, moi, avec).let { l -> idEpingle(docs, moi, avec).let { id -> l.find { it.id == id } } }

    /** Un seul message épinglé par conversation : le nouveau remplace l'ancien. */
    fun epingler(n: Noeud, moi: String?, avec: String, message: String?) {
        val pour = pour(moi, avec)
        n.ecrire(EPINGLE, pour?.joinToString("-") ?: FAMILLE, "message" to message, *(if (pour == null) emptyArray() else arrayOf(ENTRE to pour)))
    }

    /** À faire sur l'écran central : ce qui a plus d'une semaine, ou que plus personne ne voit, est supprimé pour de bon. */
    fun purger(n: Noeud, maintenant: Long) {
        val docs = n.docs.value
        val profils = docs.deType("profil").map { it.id }
        val tous = docs.deType(TYPE)
        val epingles = docs.deType(EPINGLE).map { it.texte("message") }.toSet()
        val avantGroupe = if (profils.isEmpty()) 0 else (profils + null).minOf { docs[Cle(EFFACEMENT, idEffacement(it, FAMILLE))].avant() }
        fun avant(m: Doc) = m.liste(ENTRE).let { p -> if (!m.a(ENTRE)) avantGroupe else if (p.size != 2) 0 else minOf(docs[Cle(EFFACEMENT, idEffacement(p[0], p[1]))].avant(), docs[Cle(EFFACEMENT, idEffacement(p[1], p[0]))].avant()) }
        val partis = tous.filter { it.id !in epingles || efface(it) }.filter {
            val quand = it.nombre("quand")
            // Une annonce d'arrivée peut encore changer dans la journée, et une donnée supprimée ne revient pas.
            quand <= maintenant - SEMAINE || (quand <= avant(it) || efface(it)) && (!it.oui("auto") || quand < maintenant - 2 * 86_400_000L)
        }.map { it.id }.toSet()
        partis.forEach { n.supprimer(TYPE, it) }
        val restants = tous.map { it.id }.toSet() - partis
        listOf(Sondages.VOTE, REACTION, MASQUE).forEach { type -> docs.deType(type).filter { it.texte("message") !in restants }.forEach { n.supprimer(type, it.id) } }
    }

    /** Une réponse, un vote ou un emoji reste entre les mêmes personnes que le message. */
    internal fun commePour(m: Doc): Array<Pair<String, Any?>> = if (m.a(ENTRE)) arrayOf(ENTRE to m.liste(ENTRE)) else emptyArray()

    private fun aMoi(moi: String?, avec: String): Array<Pair<String, Any?>> = if (pour(moi, avec) == null) emptyArray() else arrayOf(ENTRE to listOf(moi))
    private fun idEffacement(moi: String?, avec: String) = if (pour(moi, avec) == null) moi ?: MAISON else "$moi-$avec"
    private fun idEpingle(docs: Map<Cle, Doc>, moi: String?, avec: String) = docs[Cle(EPINGLE, pour(moi, avec)?.joinToString("-") ?: FAMILLE)]?.texte("message")
    private fun efface(m: Doc) = m.a("efface") && m.nombre("efface") >= m.nombre("quand")
    private fun Doc?.avant() = this?.takeIf { !it.supprime }?.nombre("avant") ?: 0
    private val ORDRE = compareBy<Doc>({ it.nombre("quand") }, { it.id })
}

/** Couleurs proposées pour ses propres messages, lisibles avec un texte blanc de jour comme de nuit. */
object CouleursMessages {
    val TOUTES = listOf(
        Triple("bleu", "Bleu", 0xFF1D5FA8), Triple("turquoise", "Turquoise", 0xFF11707C), Triple("vert", "Vert", 0xFF2C7046), Triple("violet", "Violet", 0xFF6B4BA8),
        Triple("rose", "Rose", 0xFFB0396F), Triple("rouge", "Rouge", 0xFFB23A32), Triple("orange", "Orange", 0xFFA5501A), Triple("gris", "Gris", 0xFF4A5A6B),
    )

    fun de(profil: Doc?): Long? = TOUTES.find { it.first == profil?.texte("couleur") }?.third
}
