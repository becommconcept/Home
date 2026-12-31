package maison.jeux.commun

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import maison.regles.Echecs
import maison.regles.Partie
import maison.socle.Arbitre
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire

/** Une ligne du tableau. `rang` est partagé par ceux qui ont autant de points. */
data class LigneScore(val joueur: String, val rang: Int, val points: Int, val victoires: Int, val nuls: Int, val defaites: Int)

/**
 * Résultats de toutes les parties, tous jeux confondus : victoire 3 points, nul 1, défaite 0.
 * Un résultat est gardé à part de sa partie : il reste quand la partie est recommencée ou supprimée.
 */
object Scores {
    const val TYPE = "score"
    const val VICTOIRE = 3
    const val NUL = 1

    fun lundi(jour: LocalDate): LocalDate = jour.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Partie supprimée en cours : une défaite pour qui la supprime, comme s'il la quittait. */
    internal fun supprimee(n: Noeud, jeu: String, p: Seance, qui: String, quand: Long) =
        interrompue(n, "$jeu.${p.id}.${p.version}", jeu, qui, p.presents - qui, p.partis, quand)

    /**
     * Partie arrêtée avant la fin : une défaite pour qui l'arrête et pour ceux déjà partis.
     * À deux, l'autre gagne. À plus, les autres n'ont pas pu finir : la partie ne compte pas pour eux.
     */
    internal fun interrompue(n: Noeud, id: String, jeu: String, qui: String, autres: List<String>, partis: Collection<String>, quand: Long) {
        val autre = autres.singleOrNull()
        ecrire(n, id, jeu, quand, (partis + qui + listOfNotNull(autre)).distinct(), autre, emptyList())
    }

    internal fun ecrire(n: Noeud, id: String, jeu: String, quand: Long, joueurs: List<String>, vainqueur: String?, nuls: List<String>) {
        n.ecrire(TYPE, id, "jeu" to jeu, "quand" to quand, "joueurs" to joueurs, "vainqueur" to vainqueur, "nuls" to nuls)
    }

    /** Tableau de la semaine qui commence ce lundi. Seules les personnes de la maison qui ont fini une partie y figurent. */
    fun semaine(docs: Map<Cle, Doc>, lundi: LocalDate, zone: ZoneId): List<LigneScore> {
        val fin = lundi.plusWeeks(1)
        val resultats = docs.deType(TYPE).filter { Instant.ofEpochMilli(it.nombre("quand")).atZone(zone).toLocalDate().let { j -> j >= lundi && j < fin } }
        val lignes = resultats.flatMap { it.liste("joueurs") }.distinct().filter { docs[Cle("profil", it)]?.supprime == false }.map { j ->
            val siens = resultats.filter { j in it.liste("joueurs") }
            val v = siens.count { it.texte("vainqueur") == j }; val n = siens.count { j in it.liste("nuls") }
            LigneScore(j, 0, v * VICTOIRE + n * NUL, v, n, siens.size - v - n)
        }
        return lignes.map { l -> l.copy(rang = 1 + lignes.count { it.points > l.points }) }
            .sortedWith(compareBy({ it.rang }, { -it.victoires }, { docs[Cle("profil", it.joueur)]?.texte("nom")?.lowercase() }))
    }
}

/**
 * Note le résultat de chaque partie au moment où elle finit, sur l'écran central seulement : un téléphone ne peut pas changer les scores.
 * Une partie n'est comptée qu'une fois, et seulement entre au moins deux personnes connues.
 */
class ArbitreScores(private val jeux: List<Jeu<*>>, private val horloge: () -> Long = System::currentTimeMillis) : Arbitre {
    override val ordres = setOf(Votes.ORDRE)
    override val proteges = setOf(Scores.TYPE, Votes.TYPE)
    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) {
        val d = Doc(modif.type, modif.id, modif.champs)
        if (!central && profil != null) Votes.compter(n, d.texte("vote"), profil, d.oui("defaite"), horloge())
    }

    override fun constater(n: Noeud, doc: Doc) {
        if (doc.supprime) return
        if (doc.type == Echecs.TYPE) {
            val p = Partie(doc); p.fin ?: return
            val joueurs = listOf(p.blancs, p.noirs)
            noter(n, doc.type, doc.id, joueurs, p.gagnantBlanc?.let { if (it) p.blancs else p.noirs }, joueurs)
        } else {
            val p = jeux.find { it.type == doc.type }?.partie(n.docs.value, doc.id) ?: return
            // Quitter une partie en cours, c'est la perdre. Sans gagnant, la partie est nulle pour tous ceux qui sont restés.
            if (p.etape == Etape.FINIE) noter(n, doc.type, "${p.id}.${p.version}", p.inscrits, p.gagnants.singleOrNull(), p.gagnants.ifEmpty { p.presents })
        }
    }

    /** `nuls` : ceux qui se partagent un nul quand il n'y a pas un seul vainqueur. */
    private fun noter(n: Noeud, jeu: String, partie: String, joueurs: List<String>, vainqueur: String?, nuls: List<String>) {
        val id = "$jeu.$partie"
        if (joueurs.filter { it.isNotEmpty() }.distinct().size < 2 || Cle(Scores.TYPE, id) in n.docs.value) return
        Scores.ecrire(n, id, jeu, horloge(), joueurs, vainqueur, if (vainqueur == null) nuls else emptyList())
    }
}
