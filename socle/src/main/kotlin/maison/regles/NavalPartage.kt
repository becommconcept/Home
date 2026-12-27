package maison.regles

import kotlin.random.Random
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import maison.socle.Arbitre
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.ENTRE
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.ORDRE_ARBITRE
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.json
import maison.socle.nouvelId
import maison.socle.supprimer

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

/** Parties vues par les écrans, et demandes qu'ils envoient. Les mêmes appels servent sur l'écran central et sur un téléphone. */
object Naval {
    /** Partie masquée, connue de tous. */
    const val TYPE = "naval"
    /** Flotte d'un joueur, remise à lui seul. */
    const val FLOTTE = "naval_flotte"
    /** Partie complète, jamais remise à un téléphone. */
    const val SECRET = "naval_secret"
    const val ORDRE = "naval$ORDRE_ARBITRE"
    val TYPES = setOf(TYPE, FLOTTE, SECRET, ORDRE)

    private inline fun <reified T> Doc.contenu(): T? = champs["contenu"]?.let { runCatching { json.decodeFromJsonElement<T>(it) }.getOrNull() }

    fun parties(docs: Map<Cle, Doc>): List<PartieNavale> = docs.deType(TYPE).mapNotNull { it.contenu<PartieNavale>() }.sortedByDescending { it.quand }
    fun partie(docs: Map<Cle, Doc>, id: String): PartieNavale? = docs[Cle(TYPE, id)]?.takeIf { !it.supprime }?.contenu()
    fun flotte(docs: Map<Cle, Doc>, partie: PartieNavale, moi: String): FlotteNavale? =
        docs[Cle(FLOTTE, cleFlotte(partie.id, moi))]?.takeIf { !it.supprime }?.contenu<FlotteNavale>()?.takeIf { it.version == partie.version }

    /** Demande de ce téléphone que l'écran central n'a pas encore reçue. */
    fun enRoute(docs: Map<Cle, Doc>, partie: String): Boolean = docs.deType(ORDRE).any { it.texte("partie") == partie }

    fun demander(n: Noeud, o: OrdreNaval) { n.ecrire(ORDRE, nouvelId(), "partie" to o.partie, "contenu" to json.encodeToJsonElement(o)) }
    fun creer(n: Noeud, config: ConfigNavale): String = nouvelId().also { demander(n, OrdreNaval.Creer(it, config)) }

    /** Parties où cette personne doit placer sa flotte ou tirer. */
    fun aJouer(docs: Map<Cle, Doc>, moi: String) = parties(docs).filter { it.actif == moi || it.phase == PhaseNavale.PLACEMENT && it.joueur(moi)?.pret == false }

    internal fun cleFlotte(partie: String, joueur: String) = "$partie.$joueur"
    /** Partie sans masque, lisible sur l'écran central seulement. Les écrans ne doivent pas s'en servir. */
    fun complete(docs: Map<Cle, Doc>, id: String): PartieNavale? = docs[Cle(SECRET, id)]?.takeIf { !it.supprime }?.contenu()
}

/**
 * Autorité de la partie, sur l'écran central seulement. Il reçoit les demandes une par une, applique les règles, puis publie
 * la partie masquée pour tous et sa flotte à chaque joueur.
 */
class ArbitreNaval(private val hasard: Random = Random.Default, private val horloge: () -> Long = System::currentTimeMillis) : Arbitre {
    override val ordres = setOf(Naval.ORDRE)
    override val proteges = setOf(Naval.TYPE, Naval.FLOTTE, Naval.SECRET)

    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) {
        val o = json.decodeFromJsonElement<OrdreNaval>(modif.champs["contenu"] ?: return)
        // Un téléphone sans profil n'est personne.
        if (!central && profil == null) return
        val qui = if (central) null else profil
        val p = Naval.complete(n.docs.value, o.partie)
        if (o is OrdreNaval.Creer) {
            if (Cle(Naval.TYPE, o.partie) in n.docs.value || o.partie.length !in 1..64) return
            val codes = Naval.parties(n.docs.value).map { it.code }.toSet()
            return publier(n, null, MoteurNaval.creer(o.partie, qui, o.config, codes, horloge(), hasard))
        }
        if (p == null) return
        try {
            val suite = appliquer(p, o, qui, central)
            if (suite == null) effacer(n, p) else if (suite != p) publier(n, p, suite)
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
            is OrdreNaval.Lancer -> if (dirige && a(o.version)) MoteurNaval.lancer(p, hasard) else p
            is OrdreNaval.Placer -> if (qui != null && a(o.version)) MoteurNaval.placer(p, qui, o.flotte, horloge(), hasard) else p
            is OrdreNaval.Tirer -> if (qui != null && a(o.version, o.coup)) MoteurNaval.tirer(p, qui, o.case, horloge()) else p
            is OrdreNaval.Passer -> if (dirige && a(o.version, o.coup)) MoteurNaval.passer(p) else p
            is OrdreNaval.Signaler -> if (qui != null && a(o.version) && o.manche == p.manche) MoteurNaval.signaler(p, qui, o.case, o.reaction, horloge()) else p
            is OrdreNaval.Recommencer -> if ((central || p.peutRecommencer(qui)) && a(o.version)) MoteurNaval.recommencer(p, hasard) else p
            is OrdreNaval.Supprimer -> if (dirige) null else p
            is OrdreNaval.Echeance -> if (central) MoteurNaval.echeance(p, horloge()) else p
            is OrdreNaval.Creer -> p
        }
    }

    private fun publier(n: Noeud, avant: PartieNavale?, p: PartieNavale) {
        // Aucun destinataire : cette donnée reste sur l'écran central.
        n.ecrire(Naval.SECRET, p.id, ENTRE to emptyList<String>(), "contenu" to json.encodeToJsonElement(p))
        // La flotte part avant la partie : le téléphone d'un joueur ne montre jamais un tir sans son effet.
        (avant?.joueurs.orEmpty() + p.joueurs).map { it.id }.distinct().forEach { j ->
            val siens = p.navires.filter { it.joueur == j }
            val connue = Naval.flotte(n.docs.value, p, j)
            if (connue == null || connue.navires != siens) ecrireFlotte(n, p.id, j, FlotteNavale(p.version, siens))
        }
        n.ecrire(Naval.TYPE, p.id, "contenu" to json.encodeToJsonElement(p.masquee()))
    }

    private fun ecrireFlotte(n: Noeud, partie: String, joueur: String, f: FlotteNavale) =
        n.ecrire(Naval.FLOTTE, Naval.cleFlotte(partie, joueur), ENTRE to listOf(joueur), "contenu" to json.encodeToJsonElement(f))

    private fun effacer(n: Noeud, p: PartieNavale) {
        n.docs.value.deType(Naval.FLOTTE).filter { it.id.startsWith("${p.id}.") }.forEach { n.supprimer(Naval.FLOTTE, it.id) }
        n.supprimer(Naval.SECRET, p.id)
        n.supprimer(Naval.TYPE, p.id)
    }
}
