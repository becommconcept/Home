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

/** Demande d'un joueur pour son propre héros. `version` : celle du héros auquel elle s'applique. */
@Serializable
sealed interface OrdreChessy {
    val version: Int
    val jour: Long

    /** Premier héros, ou changement d'arme : ce qui est acquis reste. */
    @Serializable @SerialName("role") data class Choisir(override val version: Int, override val jour: Long, val role: RoleChessy) : OrdreChessy
    @Serializable @SerialName("defense") data class Defendre(override val version: Int, override val jour: Long, val foyer: Foyer, val allies: List<Allie>, val gestes: List<GesteChessy>, val vagues: Int) : OrdreChessy
    @Serializable @SerialName("duel") data class Affronter(override val version: Int, override val jour: Long, val foyer: Foyer, val adversaire: Allie, val stat: StatChessy, val gestes: List<GesteChessy>) : OrdreChessy
    /** `rang` : place dans le sac, ou dans la boutique pour un achat. */
    @Serializable @SerialName("equiper") data class Equiper(override val version: Int, override val jour: Long, val rang: Int) : OrdreChessy
    @Serializable @SerialName("vendre") data class Vendre(override val version: Int, override val jour: Long, val rang: Int) : OrdreChessy
    @Serializable @SerialName("acheter") data class Acheter(override val version: Int, override val jour: Long, val rang: Int) : OrdreChessy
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
    val TYPES = setOf(TYPE, ORDRE)
    private const val CONTENU = "contenu"
    private const val INACTIF = 14L
    private const val SAC = 60
    /** Écart toléré entre le niveau global vu par un téléphone resté hors ligne et celui de l'écran central. */
    private const val ECART = 15

    private fun lire(d: Doc?): Heros? = d?.takeIf { !it.supprime }?.champs?.get(CONTENU)?.let { runCatching { json.decodeFromJsonElement(Heros.serializer(), it) }.getOrNull() }
    private fun ordre(champs: Doc): OrdreChessy? = champs.champs[CONTENU]?.let { runCatching { json.decodeFromJsonElement(OrdreChessy.serializer(), it) }.getOrNull() }

    /** Héros confirmés par l'écran central, par personne. */
    fun heros(docs: Map<Cle, Doc>): Map<String, Heros> = docs.deType(TYPE).mapNotNull { d -> lire(d)?.let { d.id to it } }.toMap()
    fun enRoute(docs: Map<Cle, Doc>) = docs.deType(ORDRE).isNotEmpty()

    /** Mon héros, avec mes demandes encore en route, tel qu'il est ce jour-là. */
    fun mien(docs: Map<Cle, Doc>, moi: String, jour: Long): Heros? {
        val suite = docs.deType(ORDRE).mapNotNull(::ordre).sortedBy { it.version }
        return suite.fold(lire(docs[Cle(TYPE, moi)])) { h, o -> if (o.version == (h?.version ?: 0)) appliquer(h, o, moi) ?: h else h }?.aujourdhui(jour)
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
    fun appliquer(avant: Heros?, o: OrdreChessy, qui: String): Heros? {
        if (avant == null) return (o as? OrdreChessy.Choisir)?.let { Heros(it.role, qui.hashCode() * 1_000_003L, 1).aujourdhui(it.jour) }
        if (o.version != avant.version || o.jour < avant.jour) return null
        val h = avant.aujourdhui(o.jour)
        val suite = when (o) {
            is OrdreChessy.Choisir -> if (o.role == h.role) null else h.copy(role = o.role)
            is OrdreChessy.Defendre -> defendre(h, o)
            is OrdreChessy.Affronter -> affronter(h, o)
            is OrdreChessy.Equiper -> h.sac.getOrNull(o.rang)?.let { n -> h.porter(n).copy(sac = h.sac.mapIndexedNotNull { i, x -> if (i == o.rang) h.porte[n.place] else x }) }
            is OrdreChessy.Vendre -> h.sac.getOrNull(o.rang)?.let { n -> h.copy(sac = h.sac.filterIndexed { i, _ -> i != o.rang }, pieces = h.pieces + n.reprise) }
            is OrdreChessy.Acheter -> h.boutique.getOrNull(o.rang)?.takeIf { it.prix <= h.pieces }?.let { n ->
                h.porter(n).copy(pieces = h.pieces - n.prix, sac = ranger(h.sac, listOfNotNull(h.porte[n.place])), boutique = h.boutique.mapIndexed { i, x -> if (i == o.rang) null else x })
            }
        }
        return suite?.copy(version = h.version + 1)
    }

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
        appliquer(h, o, qui)?.let { n.ecrire(TYPE, qui, CONTENU to json.encodeToJsonElement(Heros.serializer(), it)) }
    }

    private fun plausible(n: Noeud, qui: String, h: Heros?, o: OrdreChessy): Boolean {
        val vu = when (o) { is OrdreChessy.Defendre -> o.foyer; is OrdreChessy.Affronter -> o.foyer; else -> return true }
        val vrai = foyer(n.docs.value, o.jour, h, qui)
        return abs(vu.niveau - vrai.niveau) <= ECART && vu.meilleur <= vrai.meilleur + ECART
    }
}

/** Autorité du jeu, sur l'écran central seulement. */
class ArbitreChessy(private val aujourdhui: () -> Long = { java.time.LocalDate.now().toEpochDay() }) : Arbitre {
    override val ordres = setOf(Chessy.ORDRE)
    override val proteges = setOf(Chessy.TYPE)
    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) { if (!central && profil != null) Chessy.recevoir(n, profil, modif, aujourdhui()) }
}
