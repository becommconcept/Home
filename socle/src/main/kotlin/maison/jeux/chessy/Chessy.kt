package maison.jeux.chessy

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import maison.regles.Profils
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
    @Serializable @SerialName("defense") data class Defendre(override val version: Int, override val jour: Long, val foyer: Foyer, val allies: List<Allie>, val gestes: List<GesteChessy>, val vagues: Int, val debut: Long = 0, val effets: Map<StatChessy, Double> = emptyMap()) : OrdreChessy
    @Serializable @SerialName("duel") data class Affronter(override val version: Int, override val jour: Long, val foyer: Foyer, val adversaire: Allie, val stat: StatChessy, val gestes: List<GesteChessy>, val debut: Long = 0, val effets: Map<StatChessy, Double> = emptyMap()) : OrdreChessy
    /** Mme Picazombie. */
    @Serializable @SerialName("boss") data class Combattre(override val version: Int, override val jour: Long, val foyer: Foyer, val allies: List<Allie>, val gestes: List<GesteChessy>, val debut: Long = 0, val effets: Map<StatChessy, Double> = emptyMap()) : OrdreChessy
    /** Prend sa part d'un combat fini, mené à plusieurs. */
    @Serializable @SerialName("encaisser") data class Encaisser(override val version: Int, override val jour: Long, val partie: String) : OrdreChessy
    /** Départ et retour d'expédition. `quand` est remplacé par l'heure de l'écran central : avancer l'horloge du téléphone ne sert à rien. */
    @Serializable @SerialName("partir") data class Partir(override val version: Int, override val jour: Long, val quand: Long, val heures: Int = Expedition.LONGUE) : OrdreChessy
    @Serializable @SerialName("ouvrir") data class Ouvrir(override val version: Int, override val jour: Long, val quand: Long) : OrdreChessy
    @Serializable @SerialName("manger") data class Manger(override val version: Int, override val jour: Long, val quand: Long) : OrdreChessy
    /** Efface les héros et les échanges de tout le monde. Réservé à un administrateur. */
    @Serializable @SerialName("reinitialiser") data class Reinitialiser(override val version: Int = 0, override val jour: Long) : OrdreChessy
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
    /** Pièces de toute la famille : une seule bourse, tenue par l'écran central. */
    const val BOURSE = "chessy_bourse"
    private const val COMMUNE = "commune"
    private const val PIECES = "pieces"
    val TYPES = setOf(TYPE, ORDRE, ECHANGE, BOURSE, Parties.TYPE, Parties.PAS, Parties.ORDRE)
    private const val CONTENU = "contenu"
    private const val INACTIF = 14L
    const val SAC = 60
    /** Échanges qu'une personne peut avoir en attente. */
    const val ECHANGES = 5
    /** Écart toléré entre le niveau global vu par un téléphone resté hors ligne et celui de l'écran central. */
    private const val ECART = 15
    /** Écart toléré entre l'horloge d'un téléphone et celle de l'écran central. */
    private const val AVANCE = 2 * 60_000L

    private fun lire(d: Doc?): Heros? = d?.takeIf { !it.supprime }?.champs?.get(CONTENU)?.let { runCatching { json.decodeFromJsonElement(Heros.serializer(), it) }.getOrNull() }
    private fun ordre(champs: Doc): OrdreChessy? = champs.champs[CONTENU]?.let { runCatching { json.decodeFromJsonElement(OrdreChessy.serializer(), it) }.getOrNull() }

    /** Héros confirmés par l'écran central, par personne. */
    fun heros(docs: Map<Cle, Doc>): Map<String, Heros> = docs.deType(TYPE).mapNotNull { d -> lire(d)?.let { d.id to it } }.toMap()
    fun echanges(docs: Map<Cle, Doc>): Map<String, Echange> = docs.deType(ECHANGE).mapNotNull { d -> d.champs[CONTENU]?.let { runCatching { json.decodeFromJsonElement(Echange.serializer(), it) }.getOrNull() }?.let { d.id to it } }.toMap()
    fun enRoute(docs: Map<Cle, Doc>) = docs.deType(ORDRE).isNotEmpty()

    /** Avant la première dépense commune, la bourse réunit les pièces que chacun avait. */
    fun bourse(docs: Map<Cle, Doc>): Int = docs[Cle(BOURSE, COMMUNE)]?.takeIf { !it.supprime }?.nombre(PIECES)?.toInt() ?: heros(docs).values.sumOf { it.pieces }
    /** Les règles comptent les pièces sur le héros : il porte la bourse commune le temps d'une demande. */
    private fun avecBourse(h: Heros?, bourse: Int) = h?.copy(pieces = bourse)

    /** Mon héros, avec mes demandes encore en route, tel qu'il est ce jour-là. */
    fun mien(docs: Map<Cle, Doc>, moi: String, jour: Long): Heros? {
        val echanges = echanges(docs); val bourse = bourse(docs); val suite = docs.deType(ORDRE).mapNotNull(::ordre).sortedBy { it.version }
        return suite.fold(avecBourse(lire(docs[Cle(TYPE, moi)]), bourse)) { h, o -> if (o.version == (h?.version ?: 0)) appliquer(h, o, moi, echanges, docs)?.let { if (h == null) it.copy(pieces = it.pieces + bourse) else it } ?: h else h }?.aujourdhui(jour)
    }

    /** Un héros sans combat depuis deux semaines ne compte plus dans le niveau global. */
    fun foyer(docs: Map<Cle, Doc>, jour: Long, mien: Heros? = null, moi: String? = null): Foyer {
        val tous = heros(docs).filterKeys { it != moi && docs[Cle("profil", it)]?.supprime != true }.values.filter { it.jour >= jour - INACTIF } + listOfNotNull(mien)
        return if (tous.isEmpty()) Foyer() else Foyer(tous.map { it.niveau }.average().roundToInt(), tous.maxOf { it.niveau })
    }

    fun graine(h: Heros) = h.graine + h.version * 7919L
    fun defense(h: Heros, foyer: Foyer, nom: String, allies: List<Allie>, debut: Long = 0, effets: Map<StatChessy, Double> = emptyMap()) = Defense(h, foyer, nom, allies, graine(h), h.defenses > 0, debut, effets)
    fun boss(h: Heros, foyer: Foyer, nom: String, allies: List<Allie>, debut: Long = 0, effets: Map<StatChessy, Double> = emptyMap()) = Boss(h, foyer, nom, allies, graine(h), debut, effets)
    fun duel(h: Heros, foyer: Foyer, nom: String, adversaire: Allie, stat: StatChessy, debut: Long = 0, effets: Map<StatChessy, Double> = emptyMap()) = Duel(h, foyer, nom, adversaire, stat, graine(h), h.duels > 0, debut, effets)

    /** Coffre rapporté par l'expédition de `h`, ouvert ce jour-là. Plus la sortie est longue, plus il est riche. Après douze heures, en janvier, il contient une fois sur deux une galette des rois. */
    fun coffre(h: Heros, jour: Long): Coffre {
        val d = Random(graine(h) xor 0xC0FF); val part = (h.expedition?.heures ?: Expedition.LONGUE) / Expedition.LONGUE.toDouble()
        val objet = Heros.tirer(d, (h.niveau * (.4 + .6 * part)).roundToInt(), PlaceObjet.entries[d.nextInt(PlaceObjet.entries.size)], minOf(Rarete.tirer(d), meilleur(h.expedition?.heures ?: Expedition.LONGUE)))
        val janvier = listOfNotNull(h.expedition?.depart, jour).any { LocalDate.ofEpochDay(it).monthValue == 1 }
        return Coffre(objet, max(1, ((3 + d.nextInt(4)) * (10 + h.niveau) * part).roundToInt()), d.nextDouble() < .5 * part && janvier)
    }
    /** Objet le plus rare qu'une sortie de cette durée peut rapporter. */
    fun meilleur(heures: Int) = when { heures < 3 -> Rarete.COMMUN; heures < 6 -> Rarete.PEU_COMMUN; heures < 9 -> Rarete.RARE; else -> Rarete.LEGENDAIRE }
    fun absent(h: Heros) = h.expedition != null

    /** Règles, les mêmes sur le téléphone et sur l'écran central. Nul si la demande est impossible. */
    fun appliquer(avant: Heros?, o: OrdreChessy, qui: String, echanges: Map<String, Echange> = emptyMap(), docs: Map<Cle, Doc> = emptyMap()): Heros? {
        if (avant == null) return (o as? OrdreChessy.Choisir)?.takeIf { it.version == 0 }?.let { Heros(it.role, qui.hashCode() * 1_000_003L, 1, avatar = it.avatar).aujourdhui(it.jour) }
        if (o.version != avant.version || o.jour < avant.jour) return null
        val h = avant.aujourdhui(o.jour)
        if (h.expedition != null && o !is OrdreChessy.Ouvrir && o !is OrdreChessy.Encaisser) return null
        val suite = when (o) {
            is OrdreChessy.Choisir -> if (o.role == h.role) null else h.copy(role = o.role)
            is OrdreChessy.Incarner -> if (h.avatar != null) null else h.copy(avatar = o.avatar)
            is OrdreChessy.Apprendre -> if (h.peutApprendre(o.talent)) h.copy(talents = h.talents + (o.talent to h.talents.rang(o.talent) + 1)) else null
            is OrdreChessy.Defendre -> defendre(h, o)
            is OrdreChessy.Affronter -> affronter(h, o)
            is OrdreChessy.Combattre -> if (h.bossLe(o.jour)) combattre(h, o) else null
            is OrdreChessy.Partir -> if (o.heures !in 1..Expedition.LONGUE) null else h.copy(expedition = Expedition(o.quand + o.heures * Expedition.HEURE, o.jour, o.heures))
            // Sa part est déjà prise, ou le combat n'existe plus : rien ne change, mais la demande compte.
            is OrdreChessy.Encaisser -> Parties.part(docs, o.partie, qui)?.let { encaisser(h, it, o.jour) } ?: h
            // Trop tôt : rien ne change, mais la demande compte.
            is OrdreChessy.Ouvrir -> h.expedition?.let { e -> if (o.quand + AVANCE < e.fin) h else coffre(h, o.jour).let { c ->
                h.copy(expedition = null, sac = ranger(h.sac, listOf(c.objet)), pieces = h.pieces + c.pieces, galettes = h.galettes + if (c.galette) 1 else 0)
            } }
            is OrdreChessy.Manger -> if (h.galettes > 0 && o.quand >= h.regal) h.copy(galettes = h.galettes - 1, regal = o.quand + Heros.REGAL) else null
            is OrdreChessy.Reinitialiser -> null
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
        val d = defense(h, o.foyer, "", o.allies, o.debut, o.effets); d.rejouer(o.gestes, o.vagues)
        return defendu(h, d)
    }
    private fun defendu(h: Heros, d: Defense): Heros {
        val r = h.copy(record = max(h.record, d.vagues))
        if (!d.comptee || h.defenses == 0) return r
        val k = rattrapage(h, d.foyer)
        return d.gains.xp.entries.fold(r) { x, (s, v) -> x.gagner(s, v * k) }
            .copy(defenses = h.defenses - 1, pieces = h.pieces + d.gains.pieces, sac = ranger(h.sac, d.gains.butin), malchance = d.malchanceFinale)
    }

    private fun affronter(h: Heros, o: OrdreChessy.Affronter): Heros {
        val d = duel(h, o.foyer, "", o.adversaire, o.stat, o.debut, o.effets); d.rejouer(o.gestes, 0)
        return entraine(h, d, o.stat, d.comptee)
    }
    private fun entraine(h: Heros, d: Affrontement, stat: StatChessy, comptee: Boolean): Heros {
        val issue = d.gagne; val r = h.copy(victoires = h.victoires + if (issue == true) 1 else 0)
        if (!comptee || h.duels == 0) return r
        // Un abandon use un duel et ne rapporte rien.
        return (if (issue == null) r else r.gagner(stat, Duel.xp(h.niveau, issue) * rattrapage(h, d.foyer))).copy(duels = h.duels - 1)
    }

    private fun combattre(h: Heros, o: OrdreChessy.Combattre): Heros {
        val b = boss(h, o.foyer, "", o.allies, o.debut, o.effets); b.rejouer(o.gestes, 0); return battu(h, b, o.jour)
    }
    private fun battu(h: Heros, b: Boss, jour: Long): Heros {
        val x = b.xp * rattrapage(h, b.foyer); val r = h.gagner(StatChessy.PV, x).gagner(b.moi.role!!.arme, x).copy(boss = jour)
        return if (b.combat.issue == true) r.copy(pieces = h.pieces + b.pieces, sac = ranger(h.sac, listOf(b.butin)), tableaux = h.tableaux + 1) else r
    }

    /** Part d'un joueur dans un combat à plusieurs, aux mêmes conditions que s'il l'avait mené seul. */
    private fun encaisser(h: Heros, a: Affrontement, jour: Long) = when (a) {
        is Defense -> defendu(h, a)
        is Boss -> if (h.bossLe(jour)) battu(h, a, jour) else h
        is Arene -> entraine(h, a, a.stat, a.comptee)
        is Duel -> h
    }

    fun demander(n: Noeud, o: OrdreChessy) { n.ecrire(ORDRE, nouvelId(), CONTENU to json.encodeToJsonElement(OrdreChessy.serializer(), o)) }

    internal fun recevoir(n: Noeud, qui: String, m: Modif, aujourdhui: Long, maintenant: Long) {
        val o = when (val recu = json.decodeFromJsonElement(OrdreChessy.serializer(), m.champs[CONTENU] ?: return)) {
            is OrdreChessy.Partir -> recu.copy(quand = maintenant)
            is OrdreChessy.Ouvrir -> recu.copy(quand = maintenant)
            is OrdreChessy.Manger -> recu.copy(quand = min(recu.quand, maintenant))
            is OrdreChessy.Defendre -> recu.copy(effets = Effets.bornes(recu.effets))
            is OrdreChessy.Affronter -> recu.copy(effets = Effets.bornes(recu.effets))
            is OrdreChessy.Combattre -> recu.copy(effets = Effets.bornes(recu.effets))
            is OrdreChessy.Reinitialiser -> { if (Profils.peutConfigurer(n.docs.value, qui)) effacer(n); return }
            else -> recu
        }
        val bourse = bourse(n.docs.value); val h = avecBourse(lire(n.docs.value[Cle(TYPE, qui)]), bourse)
        // Une horloge en avance ne donne pas de combats en plus.
        if (o.jour > aujourdhui || !plausible(n, qui, h, o)) return
        val echanges = echanges(n.docs.value)
        if (o is OrdreChessy.Proposer && (heros(n.docs.value)[o.pour] == null || n.docs.value.containsKey(Cle(ECHANGE, o.echange)))) return refuser(n, qui, h, o)
        // Un achat impossible : quelqu'un d'autre a dépensé les pièces entre-temps.
        val apres = appliquer(h, o, qui, echanges, n.docs.value) ?: return if (o is OrdreChessy.Acheter) refuser(n, qui, h, o) else Unit
        fun noter(id: String, e: Echange) = n.ecrire(ECHANGE, id, CONTENU to json.encodeToJsonElement(Echange.serializer(), e))
        when (o) {
            is OrdreChessy.Proposer -> if (h != null && proposable(h, o, qui, echanges)) noter(o.echange, Echange(qui, o.pour, o.objet, o.demande))
            is OrdreChessy.Repondre -> echanges[o.echange]?.let { e ->
                if (e.pour == qui && e.etat == EtatEchange.PROPOSE) if (!o.oui) noter(o.echange, e.copy(etat = EtatEchange.REFUSE)) else if (acceptable(h!!, e, qui)) noter(o.echange, e.copy(etat = EtatEchange.ACCEPTE))
            }
            is OrdreChessy.Clore -> if (echanges[o.echange]?.de == qui) n.supprimer(ECHANGE, o.echange)
            is OrdreChessy.Encaisser -> Parties.encaissee(n, o.partie, qui)
            else -> Unit
        }
        // La bourse est écrite même inchangée : elle remplace pour de bon les pièces que chacun avait.
        n.ecrire(BOURSE, COMMUNE, PIECES to if (h == null) bourse + apres.pieces else apres.pieces)
        ecrire(n, qui, apres)
    }

    /** Tout repart de zéro. Une fiche supprimée l'est pour toujours : les héros sont donc vidés, pas supprimés. */
    internal fun effacer(n: Noeud) {
        n.docs.value.deType(TYPE).forEach { n.ecrire(TYPE, it.id, CONTENU to null) }
        n.docs.value.deType(ECHANGE).forEach { n.supprimer(ECHANGE, it.id) }
        n.ecrire(BOURSE, COMMUNE, PIECES to 0); Parties.effacer(n)
    }
    /** Depuis l'écran central, qui a déjà demandé un administrateur. */
    internal fun remettreAZero(n: Noeud, m: Modif) { if (m.champs[CONTENU]?.let { json.decodeFromJsonElement(OrdreChessy.serializer(), it) } is OrdreChessy.Reinitialiser) effacer(n) }

    private fun ecrire(n: Noeud, qui: String, h: Heros) { n.ecrire(TYPE, qui, CONTENU to json.encodeToJsonElement(Heros.serializer(), h.copy(pieces = 0))) }
    /** Demande sans effet, mais comptée. */
    private fun refuser(n: Noeud, qui: String, h: Heros?, o: OrdreChessy) { if (h != null && o.version == h.version && o.jour >= h.jour) ecrire(n, qui, h.copy(version = h.version + 1)) }

    private fun plausible(n: Noeud, qui: String, h: Heros?, o: OrdreChessy): Boolean {
        val vu = when (o) { is OrdreChessy.Defendre -> o.foyer; is OrdreChessy.Affronter -> o.foyer; is OrdreChessy.Combattre -> o.foyer; else -> return true }
        val vrai = foyer(n.docs.value, o.jour, h, qui)
        return abs(vu.niveau - vrai.niveau) <= ECART && vu.meilleur <= vrai.meilleur + ECART
    }
}

/** Autorité du jeu, sur l'écran central seulement. */
class ArbitreChessy(private val aujourdhui: () -> Long = { LocalDate.now().toEpochDay() }, private val maintenant: () -> Long = System::currentTimeMillis) : Arbitre {
    override val ordres = setOf(Chessy.ORDRE, Parties.ORDRE)
    override val proteges = setOf(Chessy.TYPE, Chessy.ECHANGE, Chessy.BOURSE, Parties.TYPE, Parties.PAS)
    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) {
        if (modif.type == Parties.ORDRE) { if (!central && profil != null) Parties.recevoir(n, profil, modif, aujourdhui(), maintenant()) }
        else if (central) Chessy.remettreAZero(n, modif) else if (profil != null) Chessy.recevoir(n, profil, modif, aujourdhui(), maintenant())
    }
}
