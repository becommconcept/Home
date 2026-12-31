package maison.jeux.chessy

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import maison.socle.Arbitre
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.ORDRE_ARBITRE
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.json
import maison.socle.nouvelId
import maison.socle.supprimer

/** Demande d'un joueur pour son propre héros. `version` : celle du héros auquel elle s'applique. */
@Serializable
sealed interface OrdreChessy {
    val version: Int
    val jour: Long

    /** Premier héros, ou changement d'arme : ce qui est acquis reste. `avatar` ne sert qu'à la création. */
    @Serializable @SerialName("role") data class Choisir(override val version: Int, override val jour: Long, val role: RoleChessy, val avatar: Avatar? = null) : OrdreChessy
    /** Garçon ou fille, pour un héros créé avant ce choix. Refusé ensuite : ce choix est définitif. */
    @Serializable @SerialName("incarner") data class Incarner(override val version: Int, override val jour: Long, val avatar: Avatar) : OrdreChessy
    @Serializable @SerialName("talent") data class Apprendre(override val version: Int, override val jour: Long, val talent: Talent) : OrdreChessy
    @Serializable @SerialName("defense") data class Defendre(override val version: Int, override val jour: Long, val foyer: Foyer, val allies: List<Allie>, val gestes: List<GesteChessy>, val vagues: Int) : OrdreChessy
    @Serializable @SerialName("duel") data class Affronter(override val version: Int, override val jour: Long, val foyer: Foyer, val adversaire: Allie, val stat: StatChessy, val gestes: List<GesteChessy>) : OrdreChessy
    /** `rang` : place dans le sac, ou dans la boutique pour un achat. */
    @Serializable @SerialName("equiper") data class Equiper(override val version: Int, override val jour: Long, val rang: Int) : OrdreChessy
    @Serializable @SerialName("vendre") data class Vendre(override val version: Int, override val jour: Long, val rang: Int) : OrdreChessy
    /** `porter` faux : l'objet va dans le sac, pour l'échanger. */
    @Serializable @SerialName("acheter") data class Acheter(override val version: Int, override val jour: Long, val rang: Int, val porter: Boolean = true) : OrdreChessy
    /** Salon : `objet` quitte le sac et attend la réponse de `pour`. `demande` : ce qui est voulu en retour, ou rien pour un cadeau. */
    @Serializable @SerialName("proposer") data class Proposer(override val version: Int, override val jour: Long, val echange: String, val pour: String, val objet: Objet, val demande: Objet? = null) : OrdreChessy
    @Serializable @SerialName("repondre") data class Repondre(override val version: Int, override val jour: Long, val echange: String, val oui: Boolean) : OrdreChessy
    /** Celui qui a proposé récupère ce qui lui revient, et l'échange disparaît. Avant toute réponse, c'est une annulation. */
    @Serializable @SerialName("clore") data class Clore(override val version: Int, override val jour: Long, val echange: String) : OrdreChessy
}

enum class EtatEchange { PROPOSE, ACCEPTE, REFUSE }

/**
 * Échange du salon, écrit par l'écran central. L'objet proposé y est mis de côté : personne ne change le héros d'un autre, dont
 * des combats joués hors de la maison peuvent encore être en route.
 */
@Serializable
data class Echange(val de: String, val pour: String, val objet: Objet, val demande: Objet? = null, val etat: EtatEchange = EtatEchange.PROPOSE) {
    /** Ce qui revient à celui qui a proposé. */
    val retour get() = if (etat == EtatEchange.ACCEPTE) demande else objet
}

/**
 * Chessy Zombies : un héros par personne, à rendre toujours plus fort.
 *
 * Un combat se joue sur le téléphone, même hors de la maison. Seuls les gestes du joueur partent vers l'écran central, qui rejoue
 * le combat et en tire lui-même les gains : le téléphone n'annonce jamais un résultat. En attendant, le téléphone applique
 * les mêmes règles aux demandes qui n'ont pas encore été reçues.
 */
object Chessy {
    const val TYPE = "chessy"
    const val ORDRE = "$TYPE$ORDRE_ARBITRE"
    const val ECHANGE = "chessy_echange"
    val TYPES = setOf(TYPE, ORDRE, ECHANGE)
    private const val CONTENU = "contenu"
    private const val INACTIF = 14L
    const val SAC = 60
    /** Échanges qu'une personne peut avoir en attente. */
    const val ECHANGES = 5
    /** Écart toléré entre le niveau global vu par un téléphone resté hors ligne et celui de l'écran central. */
    private const val ECART = 15

    private fun lire(d: Doc?): Heros? = d?.takeIf { !it.supprime }?.champs?.get(CONTENU)?.let { runCatching { json.decodeFromJsonElement(Heros.serializer(), it) }.getOrNull() }
    private fun ordre(champs: Doc): OrdreChessy? = champs.champs[CONTENU]?.let { runCatching { json.decodeFromJsonElement(OrdreChessy.serializer(), it) }.getOrNull() }

    /** Héros confirmés par l'écran central, par personne. */
    fun heros(docs: Map<Cle, Doc>): Map<String, Heros> = docs.deType(TYPE).mapNotNull { d -> lire(d)?.let { d.id to it } }.toMap()
    fun echanges(docs: Map<Cle, Doc>): Map<String, Echange> = docs.deType(ECHANGE).mapNotNull { d -> d.champs[CONTENU]?.let { runCatching { json.decodeFromJsonElement(Echange.serializer(), it) }.getOrNull() }?.let { d.id to it } }.toMap()
    fun enRoute(docs: Map<Cle, Doc>) = docs.deType(ORDRE).isNotEmpty()

    /** Mon héros, avec mes demandes encore en route, tel qu'il est ce jour-là. */
    fun mien(docs: Map<Cle, Doc>, moi: String, jour: Long): Heros? {
        val echanges = echanges(docs); val suite = docs.deType(ORDRE).mapNotNull(::ordre).sortedBy { it.version }
        return suite.fold(lire(docs[Cle(TYPE, moi)])) { h, o -> if (o.version == (h?.version ?: 0)) appliquer(h, o, moi, echanges) ?: h else h }?.aujourdhui(jour)
    }

    /** Un héros sans combat depuis deux semaines ne compte plus dans le niveau global. */
    fun foyer(docs: Map<Cle, Doc>, jour: Long, mien: Heros? = null, moi: String? = null): Foyer {
        val tous = heros(docs).filterKeys { it != moi && docs[Cle("profil", it)]?.supprime != true }.values.filter { it.jour >= jour - INACTIF } + listOfNotNull(mien)
        return if (tous.isEmpty()) Foyer() else Foyer(tous.map { it.niveau }.average().roundToInt(), tous.maxOf { it.niveau })
    }

    fun graine(h: Heros) = h.graine + h.version * 7919L
    fun defense(h: Heros, foyer: Foyer, nom: String, allies: List<Allie>) = Defense(h, foyer, nom, allies, graine(h), h.defenses > 0)
    fun duel(h: Heros, foyer: Foyer, nom: String, adversaire: Allie, stat: StatChessy) = Duel(h, foyer, nom, adversaire, stat, graine(h), h.duels > 0)

    /** Règles, les mêmes sur le téléphone et sur l'écran central. Nul si la demande est impossible. */
    fun appliquer(avant: Heros?, o: OrdreChessy, qui: String, echanges: Map<String, Echange> = emptyMap()): Heros? {
        if (avant == null) return (o as? OrdreChessy.Choisir)?.let { Heros(it.role, qui.hashCode() * 1_000_003L, 1, avatar = it.avatar).aujourdhui(it.jour) }
        if (o.version != avant.version || o.jour < avant.jour) return null
        val h = avant.aujourdhui(o.jour)
        val suite = when (o) {
            is OrdreChessy.Choisir -> if (o.role == h.role) null else h.copy(role = o.role)
            is OrdreChessy.Incarner -> if (h.avatar != null) null else h.copy(avatar = o.avatar)
            is OrdreChessy.Apprendre -> if (h.peutApprendre(o.talent)) h.copy(talents = h.talents + (o.talent to h.talents.rang(o.talent) + 1)) else null
            is OrdreChessy.Defendre -> defendre(h, o)
            is OrdreChessy.Affronter -> affronter(h, o)
            is OrdreChessy.Equiper -> h.sac.getOrNull(o.rang)?.let { n -> h.porter(n).copy(sac = h.sac.mapIndexedNotNull { i, x -> if (i == o.rang) h.porte[n.place] else x }) }
            is OrdreChessy.Vendre -> h.sac.getOrNull(o.rang)?.let { n -> h.copy(sac = h.sac.filterIndexed { i, _ -> i != o.rang }, pieces = h.pieces + n.reprise) }
            is OrdreChessy.Acheter -> h.boutique.getOrNull(o.rang)?.takeIf { it.prix <= h.pieces }?.let { n ->
                (if (o.porter) h.porter(n) else h).copy(pieces = h.pieces - n.prix, sac = ranger(h.sac, listOfNotNull(if (o.porter) h.porte[n.place] else n)), boutique = h.boutique.mapIndexed { i, x -> if (i == o.rang) null else x })
            }
            // Une réponse arrivée trop tard ne change rien, mais compte : les demandes suivantes du joueur restent valables.
            is OrdreChessy.Proposer -> if (proposable(h, o, qui, echanges)) h.copy(sac = h.sac - o.objet) else h
            is OrdreChessy.Repondre -> echanges[o.echange]?.takeIf { o.oui && acceptable(h, it, qui) }?.let { e -> h.copy(sac = (if (e.demande != null) h.sac - e.demande else h.sac) + e.objet) } ?: h
            is OrdreChessy.Clore -> echanges[o.echange]?.takeIf { it.de == qui }?.let { e -> h.copy(sac = h.sac + listOfNotNull(e.retour)) } ?: h
        }
        return suite?.let { it.copy(version = h.version + 1) }
    }

    private fun proposable(h: Heros, o: OrdreChessy.Proposer, qui: String, echanges: Map<String, Echange>) =
        o.pour != qui && o.objet in h.sac && o.echange !in echanges && echanges.values.count { it.de == qui } < ECHANGES
    /** Il faut encore avoir l'objet demandé, et de la place pour un cadeau : rien ne doit se perdre. */
    fun acceptable(h: Heros, e: Echange, qui: String) = e.pour == qui && e.etat == EtatEchange.PROPOSE && if (e.demande != null) e.demande in h.sac else h.sac.size < SAC

    /** Le sac garde les derniers objets trouvés. */
    private fun ranger(sac: List<Objet>, plus: List<Objet>) = (sac + plus).takeLast(SAC)

    /** Moitié plus d'expérience pour qui suit le héros le plus avancé du foyer. */
    fun rattrapage(h: Heros, f: Foyer) = if (h.niveau < f.meilleur) 1.5 else 1.0

    private fun defendre(h: Heros, o: OrdreChessy.Defendre): Heros {
        val d = defense(h, o.foyer, "", o.allies); d.rejouer(o.gestes, o.vagues)
        val r = h.copy(record = max(h.record, d.vagues))
        if (!d.comptee) return r
        val k = rattrapage(h, o.foyer)
        return d.gains.xp.entries.fold(r) { x, (s, v) -> x.gagner(s, v * k) }
            .copy(defenses = h.defenses - 1, pieces = h.pieces + d.gains.pieces, sac = ranger(h.sac, d.gains.butin), malchance = d.malchanceFinale)
    }

    private fun affronter(h: Heros, o: OrdreChessy.Affronter): Heros {
        val d = duel(h, o.foyer, "", o.adversaire, o.stat); d.rejouer(o.gestes, 0)
        val issue = d.combat.issue; val r = h.copy(victoires = h.victoires + if (issue == true) 1 else 0)
        if (!d.comptee) return r
        // Un abandon use un duel et ne rapporte rien.
        return (if (issue == null) r else r.gagner(o.stat, Duel.xp(h.niveau, issue) * rattrapage(h, o.foyer))).copy(duels = h.duels - 1)
    }

    fun demander(n: Noeud, o: OrdreChessy) { n.ecrire(ORDRE, nouvelId(), CONTENU to json.encodeToJsonElement(OrdreChessy.serializer(), o)) }

    internal fun recevoir(n: Noeud, qui: String, m: Modif, aujourdhui: Long) {
        val o = json.decodeFromJsonElement(OrdreChessy.serializer(), m.champs[CONTENU] ?: return)
        val h = lire(n.docs.value[Cle(TYPE, qui)])
        // Une horloge en avance ne donne pas de combats en plus.
        if (o.jour > aujourdhui || !plausible(n, qui, h, o)) return
        val echanges = echanges(n.docs.value)
        if (o is OrdreChessy.Proposer && (heros(n.docs.value)[o.pour] == null || n.docs.value.containsKey(Cle(ECHANGE, o.echange)))) return refuser(n, qui, h, o)
        val apres = appliquer(h, o, qui, echanges) ?: return
        fun noter(id: String, e: Echange) = n.ecrire(ECHANGE, id, CONTENU to json.encodeToJsonElement(Echange.serializer(), e))
        when (o) {
            is OrdreChessy.Proposer -> if (h != null && proposable(h, o, qui, echanges)) noter(o.echange, Echange(qui, o.pour, o.objet, o.demande))
            is OrdreChessy.Repondre -> echanges[o.echange]?.let { e ->
                if (e.pour == qui && e.etat == EtatEchange.PROPOSE) if (!o.oui) noter(o.echange, e.copy(etat = EtatEchange.REFUSE)) else if (acceptable(h!!, e, qui)) noter(o.echange, e.copy(etat = EtatEchange.ACCEPTE))
            }
            is OrdreChessy.Clore -> if (echanges[o.echange]?.de == qui) n.supprimer(ECHANGE, o.echange)
            else -> Unit
        }
        ecrire(n, qui, apres)
    }

    private fun ecrire(n: Noeud, qui: String, h: Heros) { n.ecrire(TYPE, qui, CONTENU to json.encodeToJsonElement(Heros.serializer(), h)) }
    /** Demande sans effet, mais comptée. */
    private fun refuser(n: Noeud, qui: String, h: Heros?, o: OrdreChessy) { if (h != null && o.version == h.version && o.jour >= h.jour) ecrire(n, qui, h.copy(version = h.version + 1)) }

    private fun plausible(n: Noeud, qui: String, h: Heros?, o: OrdreChessy): Boolean {
        val vu = when (o) { is OrdreChessy.Defendre -> o.foyer; is OrdreChessy.Affronter -> o.foyer; else -> return true }
        val vrai = foyer(n.docs.value, o.jour, h, qui)
        return abs(vu.niveau - vrai.niveau) <= ECART && vu.meilleur <= vrai.meilleur + ECART
    }
}

/** Autorité du jeu, sur l'écran central seulement. */
class ArbitreChessy(private val aujourdhui: () -> Long = { java.time.LocalDate.now().toEpochDay() }) : Arbitre {
    override val ordres = setOf(Chessy.ORDRE)
    override val proteges = setOf(Chessy.TYPE, Chessy.ECHANGE)
    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) { if (!central && profil != null) Chessy.recevoir(n, profil, modif, aujourdhui()) }
}
