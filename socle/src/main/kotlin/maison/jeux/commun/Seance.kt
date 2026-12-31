package maison.jeux.commun

import kotlin.random.Random
import kotlinx.serialization.Serializable

/** Où en est une partie, quel que soit le jeu. Chaque jeu a en plus ses propres phases. */
enum class Etape { SALON, EN_COURS, FINIE }

/** GameSession : ce que toutes les parties ont en commun, pour les lister, les rejoindre, les recommencer et les supprimer de la même façon. */
interface Seance {
    /** gameId. */
    val id: String
    /** Code court, montré à l'écran pour distinguer deux parties. */
    val code: String
    /** Nul quand la partie est créée depuis l'écran central. */
    val createur: String?
    val quand: Long
    /** matchVersion : augmente à chaque recommencement. Une action d'une version passée est ignorée. */
    val version: Int
    /** Augmente à chaque changement de phase ou de tour : une action en retard ne compte pas. */
    val coup: Int
    val etape: Etape
    val inscrits: List<String>
    /** Inscrits qui ont quitté la partie en cours. */
    val partis: Set<String>
    /** Instant où l'écran central doit faire avancer la partie de lui-même. */
    val echeance: Long?
    /** Une fois la partie finie : un seul nom pour une victoire, plusieurs pour une égalité, aucun pour une partie nulle. */
    val gagnants: List<String>

    val presents get() = inscrits.filter { it !in partis }
    /** Joue encore dans cette partie. */
    fun joue(qui: String?) = qui != null && qui in inscrits && qui !in partis
    /** Peut lancer, régler, passer un tour ou supprimer. `null` : écran central. */
    fun dirige(qui: String?) = qui == null || qui == createur
    /** Tout inscrit peut lancer la partie depuis son téléphone, sans attendre son créateur. */
    fun peutLancer(qui: String?) = dirige(qui) || joue(qui)
    /** On a vraiment commencé à jouer : supprimer la partie compte alors comme une défaite pour qui la supprime. */
    val entamee get() = etape == Etape.EN_COURS
    /** Une fois la partie lancée, chacun de ses joueurs peut la supprimer : sinon, l'absence du créateur empêcherait d'en ouvrir une autre. */
    fun peutSupprimer(qui: String?) = dirige(qui) || etape == Etape.EN_COURS && joue(qui) || etape == Etape.FINIE && qui in inscrits
    fun peutRecommencer(qui: String?) = when (etape) {
        Etape.SALON -> false
        Etape.FINIE -> qui == null || qui in inscrits
        Etape.EN_COURS -> dirige(qui)
    }

    companion object {
        const val MIN = 2
        const val MAX = 6
        // Sans 0, 1, I, L ni O, qui se confondent de loin.
        private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
        fun nouveauCode(pris: Set<String>, hasard: Random): String {
            var code: String
            do code = (1..4).map { ALPHABET.random(hasard) }.joinToString("") while (code in pris)
            return code
        }
    }
}

/** LobbyState : identité de la partie et joueurs. C'est, avec les réglages, tout ce qui survit à un recommencement. */
@Serializable
data class Salle(
    val id: String, val code: String, val createur: String?, val quand: Long,
    val version: Int = 1, val joueurs: List<String> = emptyList(), val partis: Set<String> = emptySet(),
) {
    fun rejoindre(qui: String): Salle {
        if (qui in joueurs) return this
        exiger(joueurs.size < Seance.MAX) { "La partie est complète." }
        return copy(joueurs = joueurs + qui)
    }

    /** Le salon perd le joueur ; une partie en cours garde son nom et ce qu'il a fait. */
    fun quitter(qui: String, enCours: Boolean): Salle {
        val suivant = joueurs.firstOrNull { it != qui && it !in partis }
        val chef = if (createur == qui) suivant ?: createur else createur
        return if (enCours) copy(createur = chef, partis = partis + qui) else copy(createur = chef, joueurs = joueurs - qui)
    }

    /** Mêmes joueurs, sans ceux qui sont partis, et nouvelle version. */
    fun recommencer(): Salle {
        val restent = joueurs.filter { it !in partis }
        return copy(version = version + 1, joueurs = restent, partis = emptySet(), createur = if (createur == null || createur in restent) createur else restent.firstOrNull())
    }
}

/** Partie d'un jeu bâti sur `Salle`. */
interface SeanceEnSalle : Seance {
    val salle: Salle
    override val id get() = salle.id
    override val code get() = salle.code
    override val createur get() = salle.createur
    override val quand get() = salle.quand
    override val version get() = salle.version
    override val inscrits get() = salle.joueurs
    override val partis get() = salle.partis
}

/** Action contraire aux règles. */
class RegleJeu(message: String) : Exception(message)

internal inline fun exiger(vrai: Boolean, message: () -> String) { if (!vrai) throw RegleJeu(message()) }
