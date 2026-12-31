package maison.jeux.commun

import kotlin.random.Random
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ORDRE_ARBITRE
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.json
import maison.socle.nouvelId

/**
 * Accès aux parties d'un jeu (RealtimeRepository). Il ne connaît que `Noeud` : les mêmes appels servent sur l'écran central,
 * sur un téléphone et dans les essais.
 *
 * Quatre types de données, tous rangés par identifiant de partie :
 * - `type` : partie masquée, pour tous ;
 * - `prive` : ce qu'un joueur a le droit de savoir de plus, remis à lui seul ;
 * - `secret` : partie complète, qui ne quitte jamais l'écran central ;
 * - `ordre` : demande d'un joueur, ni gardée ni diffusée par l'écran central.
 */
abstract class Jeu<P : Seance>(val type: String, val prive: String, private val format: KSerializer<P>) {
    val secret = "${type}_secret"
    val ordre = "$type$ORDRE_ARBITRE"
    val types get() = setOf(type, prive, secret, ordre)

    protected fun <T> Doc.contenu(f: KSerializer<T>): T? = champs[CONTENU]?.let { runCatching { json.decodeFromJsonElement(f, it) }.getOrNull() }
    private fun Map<Cle, Doc>.vif(type: String, id: String) = this[Cle(type, id)]?.takeIf { !it.supprime }

    fun parties(docs: Map<Cle, Doc>): List<P> = docs.deType(type).mapNotNull { it.contenu(format) }.sortedByDescending { it.quand }
    fun partie(docs: Map<Cle, Doc>, id: String): P? = docs.vif(type, id)?.contenu(format)
    /** Autre partie en cours de ce jeu entre les mêmes joueurs : tant qu'elle dure, celle-ci ne peut pas commencer. */
    fun jumelle(docs: Map<Cle, Doc>, p: Seance): P? = p.presents.toSet().let { js -> parties(docs).find { it.id != p.id && it.etape == Etape.EN_COURS && it.presents.toSet() == js } }
    /** Salon où cette personne, ou l'écran central si `qui` est nul, attend déjà des joueurs : il sert au lieu d'en ouvrir un second. */
    fun enAttente(docs: Map<Cle, Doc>, qui: String?): P? = parties(docs).find { it.etape == Etape.SALON && it.createur == qui && it.inscrits == listOfNotNull(qui) }
    /** Partie sans masque, lisible sur l'écran central seulement. Les écrans ne doivent pas s'en servir. */
    fun complete(docs: Map<Cle, Doc>, id: String): P? = docs.vif(secret, id)?.contenu(format)
    protected fun <T> privee(docs: Map<Cle, Doc>, partie: String, joueur: String, f: KSerializer<T>): T? = docs.vif(prive, clePrivee(partie, joueur))?.contenu(f)
    internal fun enJson(p: P): JsonElement = json.encodeToJsonElement(format, p)

    /** Demande de ce téléphone que l'écran central n'a pas encore reçue. */
    fun enRoute(docs: Map<Cle, Doc>, partie: String): Boolean = docs.deType(ordre).any { it.texte("partie") == partie }
    protected fun envoyer(n: Noeud, partie: String, contenu: JsonElement) { n.ecrire(ordre, nouvelId(), "partie" to partie, CONTENU to contenu) }

    /** Seule version à donner aux autres appareils. */
    abstract fun masquer(p: P): P

    // Gestion d'une partie, la même pour tous les jeux.
    abstract fun creer(n: Noeud): String
    abstract fun rejoindre(n: Noeud, p: P)
    abstract fun lancer(n: Noeud, p: P)
    /** `qui` : joueur retiré par le créateur ou l'écran central ; nul pour partir soi-même. */
    abstract fun quitter(n: Noeud, p: P, qui: String? = null)
    /** PASS_TURN : avance sans attendre les absents. */
    abstract fun passer(n: Noeud, p: P)
    /** restartGame. */
    abstract fun recommencer(n: Noeud, p: P)
    /** deleteGame. */
    abstract fun supprimer(n: Noeud, p: P)
    /** L'échéance est passée. Écran central seulement. */
    abstract fun sonner(n: Noeud, id: String)

    companion object {
        internal const val CONTENU = "contenu"
        internal fun clePrivee(partie: String, joueur: String) = "$partie.$joueur"
    }
}

/** Demande d'un appareil. Elle ne dit pas qui la fait : l'écran central le sait par la liaison. `config` et `action` sont propres au jeu. */
@Serializable
sealed interface Demande {
    val partie: String

    @Serializable @SerialName("creer") data class Creer(override val partie: String, val config: JsonElement) : Demande
    @Serializable @SerialName("regler") data class Regler(override val partie: String, val config: JsonElement) : Demande
    @Serializable @SerialName("rejoindre") data class Rejoindre(override val partie: String) : Demande
    @Serializable @SerialName("quitter") data class Quitter(override val partie: String, val version: Int, val qui: String? = null) : Demande
    @Serializable @SerialName("lancer") data class Lancer(override val partie: String, val version: Int) : Demande
    @Serializable @SerialName("jouer") data class Jouer(override val partie: String, val version: Int, val coup: Int, val action: JsonElement) : Demande
    @Serializable @SerialName("passer") data class Passer(override val partie: String, val version: Int, val coup: Int) : Demande
    @Serializable @SerialName("recommencer") data class Recommencer(override val partie: String, val version: Int) : Demande
    @Serializable @SerialName("supprimer") data class Supprimer(override val partie: String) : Demande
    @Serializable @SerialName("echeance") data class Echeance(override val partie: String) : Demande
}

/**
 * Jeu bâti sur `Salle`. Un nouveau jeu n'écrit que ses règles : le salon, les droits, le recommencement, la suppression,
 * le masquage et les demandes en retard sont traités ici et dans `ArbitreSalle`.
 *
 * `P` : partie, `C` : réglages, `A` : action d'un joueur, `V` : ce qu'un joueur est seul à voir.
 */
abstract class JeuEnSalle<P : SeanceEnSalle, C, A, V>(
    type: String, format: KSerializer<P>, private val formatConfig: KSerializer<C>, private val formatAction: KSerializer<A>, formatVue: KSerializer<V>,
) : Jeu<P>(type, "${type}_prive", format) {
    private val formatPrive = Vue.serializer(formatVue)

    protected abstract val reglagesParDefaut: C
    abstract fun reglagesValables(c: C): Boolean

    // Règles, sans réseau ni écran. Elles lèvent `RegleJeu` pour une action impossible.
    /** Partie neuve, dans son salon. */
    abstract fun nouvelle(salle: Salle, config: C): P
    abstract fun reglages(p: P): C
    /** Passe du salon à la première phase de jeu. */
    abstract fun commencer(p: P, quand: Long, hasard: Random): P
    abstract fun jouer(p: P, qui: String, action: A, quand: Long, hasard: Random): P
    /** `salle` tient déjà compte du départ. */
    abstract fun partir(p: P, salle: Salle, qui: String, quand: Long, hasard: Random): P
    abstract fun avancer(p: P, quand: Long, hasard: Random): P
    /** N'est appelé qu'une fois l'échéance atteinte. */
    abstract fun sonner(p: P, quand: Long, hasard: Random): P
    abstract fun vue(p: P, qui: String): V

    internal fun lireConfig(e: JsonElement): C = json.decodeFromJsonElement(formatConfig, e)
    internal fun lireAction(e: JsonElement): A = json.decodeFromJsonElement(formatAction, e)
    internal fun vueEnJson(p: P, qui: String): JsonElement = json.encodeToJsonElement(formatPrive, Vue(p.version, vue(p, qui)))

    /** Ce que ce joueur est seul à voir, ou nul si cela date d'avant un recommencement. */
    fun vue(docs: Map<Cle, Doc>, p: P, moi: String): V? = privee(docs, p.id, moi, formatPrive)?.takeIf { it.version == p.version }?.contenu

    fun demander(n: Noeud, d: Demande) = envoyer(n, d.partie, json.encodeToJsonElement(Demande.serializer(), d))
    fun creer(n: Noeud, config: C): String = nouvelId().also { demander(n, Demande.Creer(it, json.encodeToJsonElement(formatConfig, config))) }
    override fun creer(n: Noeud) = creer(n, reglagesParDefaut)
    fun regler(n: Noeud, p: P, config: C) = demander(n, Demande.Regler(p.id, json.encodeToJsonElement(formatConfig, config)))
    fun agir(n: Noeud, p: P, action: A) = demander(n, Demande.Jouer(p.id, p.version, p.coup, json.encodeToJsonElement(formatAction, action)))
    override fun rejoindre(n: Noeud, p: P) = demander(n, Demande.Rejoindre(p.id))
    override fun lancer(n: Noeud, p: P) = demander(n, Demande.Lancer(p.id, p.version))
    override fun quitter(n: Noeud, p: P, qui: String?) = demander(n, Demande.Quitter(p.id, p.version, qui))
    override fun passer(n: Noeud, p: P) = demander(n, Demande.Passer(p.id, p.version, p.coup))
    override fun recommencer(n: Noeud, p: P) = demander(n, Demande.Recommencer(p.id, p.version))
    override fun supprimer(n: Noeud, p: P) = demander(n, Demande.Supprimer(p.id))
    override fun sonner(n: Noeud, id: String) = demander(n, Demande.Echeance(id))
}

/** Donnée privée d'un joueur, marquée de la version de la partie. */
@Serializable
internal data class Vue<V>(val version: Int, val contenu: V)
