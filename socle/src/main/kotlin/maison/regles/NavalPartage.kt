package maison.regles

import kotlin.random.Random
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import maison.jeux.commun.Arbitrage
import maison.jeux.commun.Jeu
import maison.jeux.commun.Votes
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.ORDRE_ARBITRE
import maison.socle.json
import maison.socle.nouvelId

/** Action demandée par un joueur ou par l'écran central. Elle ne dit pas qui la demande : l'écran central le sait par la liaison. */
@Serializable
sealed interface OrdreNaval {
    val partie: String

    @Serializable @SerialName("creer") data class Creer(override val partie: String, val config: ConfigNavale) : OrdreNaval
    @Serializable @SerialName("regler") data class Regler(override val partie: String, val config: ConfigNavale) : OrdreNaval
    @Serializable @SerialName("rejoindre") data class Rejoindre(override val partie: String) : OrdreNaval
    /** `qui` : joueur retiré par le créateur ou l'écran central ; nul pour partir soi-même. */
    @Serializable @SerialName("quitter") data class Quitter(override val partie: String, val version: Int, val qui: String? = null) : OrdreNaval
    @Serializable @SerialName("lancer") data class Lancer(override val partie: String, val version: Int) : OrdreNaval
    @Serializable @SerialName("placer") data class Placer(override val partie: String, val version: Int, val flotte: List<List<Int>>) : OrdreNaval
    @Serializable @SerialName("tirer") data class Tirer(override val partie: String, val version: Int, val coup: Int, val case: Int) : OrdreNaval
    @Serializable @SerialName("passer") data class Passer(override val partie: String, val version: Int, val coup: Int) : OrdreNaval
    @Serializable @SerialName("signaler") data class Signaler(override val partie: String, val version: Int, val manche: Int, val case: Int? = null, val reaction: String? = null) : OrdreNaval
    @Serializable @SerialName("recommencer") data class Recommencer(override val partie: String, val version: Int) : OrdreNaval
    @Serializable @SerialName("supprimer") data class Supprimer(override val partie: String) : OrdreNaval
    /** L'heure de fin d'une partie chronométrée est passée. Écran central seulement. */
    @Serializable @SerialName("echeance") data class Echeance(override val partie: String) : OrdreNaval
}

/** Ce qu'un joueur sait de sa propre flotte. `refus` : raison du dernier placement refusé, `navire` celui qui pose problème. */
@Serializable
data class FlotteNavale(val version: Int, val navires: List<Navire> = emptyList(), val refus: String? = null, val navire: Int? = null, val essai: Int = 0)

/** Parties vues par les écrans, et demandes qu'ils envoient. Le format des demandes date d'avant le socle commun et reste inchangé. */
object Naval : Jeu<PartieNavale>("naval", "naval_flotte", PartieNavale.serializer()) {
    /** Partie masquée, connue de tous. */
    const val TYPE = "naval"
    /** Flotte d'un joueur, remise à lui seul. */
    const val FLOTTE = "naval_flotte"
    /** Partie complète, jamais remise à un téléphone. */
    const val SECRET = "naval_secret"
    const val ORDRE = "naval$ORDRE_ARBITRE"

    override fun masquer(p: PartieNavale) = p.masquee()
    fun flotte(docs: Map<Cle, Doc>, partie: PartieNavale, moi: String): FlotteNavale? =
        privee(docs, partie.id, moi, FlotteNavale.serializer())?.takeIf { it.version == partie.version }

    fun demander(n: Noeud, o: OrdreNaval) = envoyer(n, o.partie, json.encodeToJsonElement(o))
    fun creer(n: Noeud, config: ConfigNavale): String = nouvelId().also { demander(n, OrdreNaval.Creer(it, config)) }
    override fun creer(n: Noeud) = creer(n, ConfigNavale())
    override fun rejoindre(n: Noeud, p: PartieNavale) = demander(n, OrdreNaval.Rejoindre(p.id))
    override fun lancer(n: Noeud, p: PartieNavale) = demander(n, OrdreNaval.Lancer(p.id, p.version))
    override fun quitter(n: Noeud, p: PartieNavale, qui: String?) = demander(n, OrdreNaval.Quitter(p.id, p.version, qui))
    override fun passer(n: Noeud, p: PartieNavale) = demander(n, OrdreNaval.Passer(p.id, p.version, p.coup))
    override fun recommencer(n: Noeud, p: PartieNavale) = demander(n, OrdreNaval.Recommencer(p.id, p.version))
    override fun supprimer(n: Noeud, p: PartieNavale) = demander(n, OrdreNaval.Supprimer(p.id))
    override fun sonner(n: Noeud, id: String) = demander(n, OrdreNaval.Echeance(id))

    /** Parties où cette personne doit placer sa flotte ou tirer. */
    fun aJouer(docs: Map<Cle, Doc>, moi: String) = parties(docs).filter { it.actif == moi || it.phase == PhaseNavale.PLACEMENT && it.joueur(moi)?.pret == false }
}

/**
 * Autorité de la partie, sur l'écran central seulement. Il reçoit les demandes une par une, applique les règles, puis publie
 * la partie masquée pour tous et sa flotte à chaque joueur.
 */
class ArbitreNaval(private val hasard: Random = Random.Default, private val horloge: () -> Long = System::currentTimeMillis) : Arbitrage<PartieNavale>(Naval) {
    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) {
        val o = json.decodeFromJsonElement<OrdreNaval>(modif.champs["contenu"] ?: return)
        // Un téléphone sans profil n'est personne.
        if (!central && profil == null) return
        val qui = if (central) null else profil
        val p = Naval.complete(n.docs.value, o.partie)
        if (o is OrdreNaval.Creer) {
            if (!libre(n, o.partie) || jeu.enAttente(n.docs.value, qui) != null) return
            return publier(n, null, MoteurNaval.creer(o.partie, qui, o.config, codes(n), horloge(), hasard))
        }
        if (p == null) return
        // Une seule partie à la fois entre les mêmes joueurs.
        if ((o is OrdreNaval.Lancer || o is OrdreNaval.Recommencer) && jeu.jumelle(n.docs.value, p) != null) return
        try {
            val suite = appliquer(p, o, qui, central)
            if (suite == null) effacer(n, p, qui, horloge()) else if (suite != p) {
                if (o is OrdreNaval.Recommencer) Votes.ouvrir(n, jeu.type, p, qui, horloge())
                publier(n, p, suite)
            }
        } catch (e: RegleNavale) {
            // Seul le joueur apprend le refus, et jamais qui occupe déjà la case.
            if (o is OrdreNaval.Placer && qui != null && p.joueur(qui) != null) {
                val essai = Naval.flotte(n.docs.value, p, qui)?.essai ?: 0
                ecrireFlotte(n, p.id, qui, FlotteNavale(p.version, refus = e.message, navire = e.navire, essai = essai + 1))
            }
        }
    }

    /** Rend la partie inchangée pour une demande tardive ou non permise, nul pour la supprimer. */
    private fun appliquer(p: PartieNavale, o: OrdreNaval, qui: String?, central: Boolean): PartieNavale? {
        val dirige = central || p.dirige(qui)
        fun a(version: Int, coup: Int = p.coup) = version == p.version && coup == p.coup
        return when (o) {
            is OrdreNaval.Regler -> if (dirige) MoteurNaval.regler(p, o.config) else p
            is OrdreNaval.Rejoindre -> if (qui != null) MoteurNaval.rejoindre(p, qui) else p
            is OrdreNaval.Quitter -> {
                val partant = o.qui ?: qui
                if (partant == null || !a(o.version) || partant != qui && !dirige) p else MoteurNaval.quitter(p, partant, horloge(), hasard)
            }
            is OrdreNaval.Lancer -> if ((central || p.peutLancer(qui)) && a(o.version)) MoteurNaval.lancer(p, hasard) else p
            is OrdreNaval.Placer -> if (qui != null && a(o.version)) MoteurNaval.placer(p, qui, o.flotte, horloge(), hasard) else p
            is OrdreNaval.Tirer -> if (qui != null && a(o.version, o.coup)) MoteurNaval.tirer(p, qui, o.case, horloge()) else p
            is OrdreNaval.Passer -> if (dirige && a(o.version, o.coup)) MoteurNaval.passer(p) else p
            is OrdreNaval.Signaler -> if (qui != null && a(o.version) && o.manche == p.manche) MoteurNaval.signaler(p, qui, o.case, o.reaction, horloge()) else p
            is OrdreNaval.Recommencer -> if ((central || p.peutRecommencer(qui)) && a(o.version)) MoteurNaval.recommencer(p, hasard) else p
            is OrdreNaval.Supprimer -> if (central || p.peutSupprimer(qui)) null else p
            is OrdreNaval.Echeance -> if (central) MoteurNaval.echeance(p, horloge()) else p
            is OrdreNaval.Creer -> p
        }
    }

    override fun distribuer(n: Noeud, avant: PartieNavale?, p: PartieNavale) =
        (avant?.joueurs.orEmpty() + p.joueurs).map { it.id }.distinct().forEach { j ->
            val siens = p.navires.filter { it.joueur == j }
            val connue = Naval.flotte(n.docs.value, p, j)
            if (connue == null || connue.navires != siens) ecrireFlotte(n, p.id, j, FlotteNavale(p.version, siens))
        }

    private fun ecrireFlotte(n: Noeud, partie: String, joueur: String, f: FlotteNavale) = remettre(n, partie, joueur, json.encodeToJsonElement(f))
}
