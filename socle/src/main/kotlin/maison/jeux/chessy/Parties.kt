package maison.jeux.chessy

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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

enum class GenrePartie(val nom: String) { DEFENSE("Défense du portail"), BOSS("Mme Picazombie"), ARENE("Arène") }
enum class EtapePartie { INVITATION, EN_COURS, FINIE }

/**
 * Combat mené à plusieurs en temps réel, écrit par l'écran central. `contre` : à l'arène, les joueurs se partagent en deux camps.
 * `joueurs`, `avec` et `adverses` sont fixés au lancement : chaque téléphone joue le même combat à partir d'eux et des pas reçus.
 */
@Serializable
data class Partie(
    val genre: GenrePartie, val hote: String, val quand: Long, val jour: Long, val invites: List<String>,
    val presents: Map<String, StatChessy> = emptyMap(), val refus: List<String> = emptyList(), val renforts: Boolean = true, val contre: Boolean = false,
    val etape: EtapePartie = EtapePartie.INVITATION, val graine: Long = 0, val foyer: Foyer = Foyer(),
    val joueurs: List<Joueur> = emptyList(), val avec: List<Allie> = emptyList(), val adverses: List<Allie> = emptyList(),
    val partis: List<String> = emptyList(), val encaisse: List<String> = emptyList(),
) {
    /** Cette personne n'a pas encore répondu. */
    fun attend(qui: String?) = etape == EtapePartie.INVITATION && qui in invites && qui !in presents && qui !in refus
    fun joue(qui: String?) = joueurs.any { it.qui == qui }
    /** Décide entre deux vagues : l'hôte, ou le premier joueur encore là. */
    val chef get() = joueurs.map { it.qui }.let { l -> (listOf(hote) + l).firstOrNull { it in l && it !in partis } }

    /** Le combat vu par cette personne. Un spectateur, comme l'écran central, le voit comme le premier joueur. */
    fun combat(qui: String?): Affrontement {
        val rang = joueurs.indexOfFirst { it.qui == qui }.coerceAtLeast(0)
        return when (genre) {
            GenrePartie.DEFENSE -> Defense(joueurs, rang, foyer, avec, graine, joueurs.map { it.heros.defenses > 0 })
            GenrePartie.BOSS -> Boss(joueurs, rang, foyer, avec, graine)
            GenrePartie.ARENE -> Arene(joueurs, rang, foyer, avec, adverses, graine, joueurs[rang].heros.duels > 0)
        }
    }
}

/** Un pas du combat commun : le geste d'un joueur, ou, sans geste, la décision prise entre deux vagues. */
data class Pas(val geste: GesteChessy?, val encore: Boolean = true) {
    fun texte() = if (geste == null) if (encore) "+00" else "-00" else "${'A' + geste.action.ordinal}${'0' + geste.cible + 1}${geste.role?.ordinal ?: '-'}"
    companion object {
        fun lire(t: String) = t.chunked(3).mapNotNull { runCatching { if (it[0] == '+' || it[0] == '-') Pas(null, it[0] == '+') else Pas(GesteChessy(Action.entries[it[0] - 'A'], it[1] - '0' - 1, it[2].takeIf { c -> c != '-' }?.let { c -> RoleChessy.entries[c - '0'] })) }.getOrNull() }
    }
}

@Serializable
sealed interface OrdrePartie {
    val partie: String
    @Serializable @SerialName("creer") data class Creer(override val partie: String, val genre: GenrePartie, val invites: List<String>, val renforts: Boolean, val contre: Boolean, val stat: StatChessy) : OrdrePartie
    @Serializable @SerialName("repondre") data class Repondre(override val partie: String, val oui: Boolean, val stat: StatChessy = StatChessy.PV) : OrdrePartie
    @Serializable @SerialName("lancer") data class Lancer(override val partie: String) : OrdrePartie
    /** Retire l'invitation pour l'hôte ; en combat, l'application prend le relais du joueur. */
    @Serializable @SerialName("quitter") data class Quitter(override val partie: String) : OrdrePartie
    /** `rang` : nombre de pas déjà joués. Une demande en retard est ainsi sans effet. */
    @Serializable @SerialName("jouer") data class Jouer(override val partie: String, val rang: Int, val pas: String) : OrdrePartie
    /** Un joueur ne répond plus : l'application joue ce tour à sa place. */
    @Serializable @SerialName("presser") data class Presser(override val partie: String, val rang: Int) : OrdrePartie
}

/** Ce que le combat commun attend. */
sealed interface Attente {
    data class Tour(val qui: String, val c: Combattant) : Attente
    data object Vague : Attente
    data object Fin : Attente
}

/** Fait avancer un combat commun, pas après pas. Tout le reste est joué de la même façon par chaque appareil. */
class Conduite(val a: Affrontement) {
    private var retraite = false
    fun attente(): Attente {
        while (true) {
            if (retraite) return Attente.Fin
            val issue = a.combat.issue
            if (issue == true && a is Defense) { a.gagner(); return Attente.Vague }
            if (issue != null) return Attente.Fin
            val c = a.prochain(mutableListOf()) ?: continue
            a.joueur(c)?.let { return Attente.Tour(it.qui, c) }
            a.laisserJouer(c)
        }
    }
    /** Sans effet si le pas ne répond pas à ce qui est attendu. */
    fun poser(pas: Pas): Boolean = when (val t = attente()) {
        is Attente.Tour -> pas.geste?.let { a.jouer(it, t.c) } != null
        Attente.Vague -> (pas.geste == null).also { if (it) if (pas.encore) (a as Defense).continuer() else retraite = true }
        Attente.Fin -> false
    }
}

object Parties {
    const val TYPE = "chessy_partie"
    const val PAS = "chessy_pas"
    const val ORDRE = "$TYPE$ORDRE_ARBITRE"
    const val JOUEURS = 4
    /** Une invitation sans suite s'oublie après ce délai. */
    const val INVITATION = 15 * 60_000L
    /** Temps laissé à un joueur avant que l'application joue pour lui. L'écran central en exige un peu moins, le temps du trajet. */
    const val PATIENCE = 45_000L
    private const val ABANDON = 3_600_000L
    private const val OUBLI = 3 * 86_400_000L
    private const val CONTENU = "contenu"
    /** L'application choisit ce geste elle-même, avec ses conseils. */
    private val RELAIS = Pas(GesteChessy(Action.ATTAQUE))

    fun lire(d: Doc?): Partie? = d?.takeIf { !it.supprime }?.champs?.get(CONTENU)?.let { runCatching { json.decodeFromJsonElement(Partie.serializer(), it) }.getOrNull() }
    fun partie(docs: Map<Cle, Doc>, id: String) = lire(docs[Cle(TYPE, id)])
    fun parties(docs: Map<Cle, Doc>): Map<String, Partie> = docs.deType(TYPE).mapNotNull { d -> lire(d)?.let { d.id to it } }.toMap()
    fun pas(docs: Map<Cle, Doc>, id: String): List<Pas> = Pas.lire(docs[Cle(PAS, id)]?.takeIf { !it.supprime }?.texte("pas").orEmpty())

    /** Invitations auxquelles cette personne peut encore répondre. */
    fun invitations(docs: Map<Cle, Doc>, qui: String?, maintenant: Long) = parties(docs).filterValues { it.attend(qui) && maintenant - it.quand < INVITATION }
    /** Le combat que cette personne prépare, attend ou mène. */
    fun enCours(docs: Map<Cle, Doc>, qui: String, maintenant: Long) = parties(docs).entries.filter { (_, p) ->
        p.etape == EtapePartie.INVITATION && qui in p.presents && maintenant - p.quand < INVITATION || p.etape == EtapePartie.EN_COURS && p.joue(qui) && qui !in p.partis
    }.maxByOrNull { it.value.quand }
    fun aEncaisser(docs: Map<Cle, Doc>, qui: String) = parties(docs).filterValues { it.etape == EtapePartie.FINIE && it.joue(qui) && qui !in it.encaisse }.keys

    /** Le combat fini, du côté de cette personne. Nul si sa part est déjà prise. */
    fun part(docs: Map<Cle, Doc>, id: String, qui: String): Affrontement? {
        val p = partie(docs, id)?.takeIf { it.etape == EtapePartie.FINIE && it.joue(qui) && qui !in it.encaisse } ?: return null
        return rejouer(p, pas(docs, id), qui).a
    }
    /** Après le dernier pas, le combat continue jusqu'à ce qu'un joueur soit attendu : un saignement ou un zombie peut encore le finir. */
    fun rejouer(p: Partie, pas: List<Pas>, qui: String?) = Conduite(p.combat(qui)).also { c -> pas.forEach(c::poser); c.attente() }

    fun demander(n: Noeud, o: OrdrePartie) { n.ecrire(ORDRE, nouvelId(), CONTENU to json.encodeToJsonElement(OrdrePartie.serializer(), o)) }

    private fun ecrire(n: Noeud, id: String, p: Partie) { n.ecrire(TYPE, id, CONTENU to json.encodeToJsonElement(Partie.serializer(), p)) }
    private fun oublier(n: Noeud, id: String) { n.supprimer(TYPE, id); if (Cle(PAS, id) in n.docs.value) n.supprimer(PAS, id) }
    internal fun effacer(n: Noeud) = parties(n.docs.value).keys.forEach { oublier(n, it) }
    internal fun encaissee(n: Noeud, id: String, qui: String) {
        val p = partie(n.docs.value, id)?.let { it.copy(encaisse = (it.encaisse + qui).distinct()) } ?: return
        if (p.joueurs.all { it.qui in p.encaisse }) oublier(n, id) else ecrire(n, id, p)
    }

    /** Combats laissés en plan : ils se terminent, puis s'oublient. */
    private fun ranger(n: Noeud, maintenant: Long) = parties(n.docs.value).forEach { (id, p) ->
        val age = maintenant - maxOf(p.quand, n.docs.value[Cle(PAS, id)]?.nombre("quand") ?: 0)
        if (age > OUBLI || p.etape == EtapePartie.INVITATION && age > INVITATION) oublier(n, id) else if (p.etape == EtapePartie.EN_COURS && age > ABANDON) ecrire(n, id, p.copy(etape = EtapePartie.FINIE, quand = maintenant))
    }

    internal fun recevoir(n: Noeud, qui: String, m: Modif, jour: Long, maintenant: Long) {
        val o = json.decodeFromJsonElement(OrdrePartie.serializer(), m.champs[CONTENU] ?: return)
        ranger(n, maintenant)
        val docs = n.docs.value; val heros = Chessy.heros(docs)
        fun libre(x: String) = heros[x]?.let { it.expedition == null } == true && enCours(docs, x, maintenant) == null
        if (o is OrdrePartie.Creer) {
            val invites = o.invites.distinct().filter { it != qui && heros[it]?.expedition == null && it in heros }.take(JOUEURS - 1)
            if (invites.isEmpty() || !libre(qui) || Cle(TYPE, o.partie) in docs) return
            return ecrire(n, o.partie, Partie(o.genre, qui, maintenant, jour, invites, mapOf(qui to o.stat), renforts = o.renforts, contre = o.contre && o.genre == GenrePartie.ARENE))
        }
        val p = partie(docs, o.partie) ?: return
        when (o) {
            is OrdrePartie.Creer -> Unit
            is OrdrePartie.Repondre -> if (p.etape == EtapePartie.INVITATION && qui in p.invites) {
                if (!o.oui) ecrire(n, o.partie, p.copy(presents = p.presents - qui, refus = (p.refus + qui).distinct()))
                else if (qui in p.presents || libre(qui)) ecrire(n, o.partie, p.copy(presents = p.presents + (qui to o.stat), refus = p.refus - qui))
            }
            is OrdrePartie.Lancer -> if (p.etape == EtapePartie.INVITATION && qui == p.hote) lancer(n, o.partie, p, jour, maintenant)
            is OrdrePartie.Quitter -> when (p.etape) {
                EtapePartie.INVITATION -> if (qui == p.hote) oublier(n, o.partie) else if (qui in p.presents) ecrire(n, o.partie, p.copy(presents = p.presents - qui, refus = (p.refus + qui).distinct()))
                EtapePartie.EN_COURS -> if (p.joue(qui) && qui !in p.partis) p.copy(partis = p.partis + qui).let { ecrire(n, o.partie, it); avancer(n, o.partie, it, null, maintenant) }
                EtapePartie.FINIE -> Unit
            }
            is OrdrePartie.Jouer -> if (p.etape == EtapePartie.EN_COURS && p.joue(qui) && qui !in p.partis) {
                val pas = Pas.lire(o.pas).singleOrNull() ?: return
                avancer(n, o.partie, p, { t, rang -> pas.takeIf { rang == o.rang && (t as? Attente.Tour)?.qui.let { q -> q == qui } || rang == o.rang && t == Attente.Vague && p.chef == qui } }, maintenant)
            }
            is OrdrePartie.Presser -> if (p.etape == EtapePartie.EN_COURS && p.joue(qui) && maintenant - maxOf(p.quand, docs[Cle(PAS, o.partie)]?.nombre("quand") ?: 0) >= PATIENCE * 2 / 3)
                avancer(n, o.partie, p, { t, rang -> if (rang != o.rang) null else when (t) { is Attente.Tour -> RELAIS; Attente.Vague -> Pas(null, false); Attente.Fin -> null } }, maintenant)
        }
    }

    private fun lancer(n: Noeud, id: String, p: Partie, jour: Long, maintenant: Long) {
        val docs = n.docs.value; val heros = Chessy.heros(docs)
        val noms = p.presents.keys.associateWith { docs[Cle("profil", it)]?.texte("nom").orEmpty() }
        // L'hôte d'abord, puis l'ordre des réponses. Face à face, chacun va à son tour dans un camp puis dans l'autre.
        val joueurs = p.presents.entries.filter { heros[it.key]?.expedition == null && it.key in heros }.mapIndexed { i, (q, stat) ->
            val h = heros.getValue(q).aujourdhui(jour)
            Joueur(q, noms.getValue(q), h.copy(sac = emptyList(), boutique = emptyList(), pieces = 0), maintenant, Effets.de(docs, q, maintenant), stat, if (p.contre) i % 2 else 0)
        }
        if (joueurs.size < 2 || joueurs.none { it.qui == p.hote }) return
        val roles = listOf(RoleChessy.TANK, RoleChessy.SOIGNEUR, RoleChessy.TIREUR, RoleChessy.EPEISTE)
        fun renforts(nombre: Int, sauf: List<RoleChessy>) = (roles.filter { it !in sauf } + roles).take(nombre).map { Allie(it, "${it.nom} en renfort") }
        val camps = listOf(0, 1).map { c -> joueurs.filter { it.camp == c }.map { it.heros.role } }; val taille = maxOf(camps[0].size, camps[1].size)
        val arene = p.genre == GenrePartie.ARENE
        val f = Foyer(joueurs.map { it.heros.niveau }.average().let(Math::round).toInt(), heros.values.filter { it.jour >= jour - 14 }.maxOfOrNull { it.niveau } ?: 1).let { it.copy(meilleur = maxOf(it.meilleur, it.niveau)) }
        ecrire(n, id, p.copy(etape = EtapePartie.EN_COURS, quand = maintenant, jour = jour, graine = maintenant * 31 + id.hashCode(), foyer = if (arene) f else Chessy.foyer(docs, jour), joueurs = joueurs,
            avec = if (arene) renforts(taille - camps[0].size, camps[0]) else if (p.renforts || p.genre == GenrePartie.BOSS) renforts(JOUEURS - joueurs.size, camps[0]) else emptyList(),
            adverses = if (arene) renforts(taille - camps[1].size, camps[1]).map { it.copy(nom = it.nom.removeSuffix(" en renfort")) } else emptyList()))
        avancer(n, id, partie(n.docs.value, id)!!, null, maintenant)
    }

    /** Ajoute un pas s'il convient, puis joue pour ceux qui sont partis, et constate la fin. */
    private fun avancer(n: Noeud, id: String, p: Partie, suivant: ((Attente, Int) -> Pas?)?, maintenant: Long) {
        val pas = pas(n.docs.value, id).toMutableList(); val c = rejouer(p, pas, null); val avant = pas.size
        if (suivant != null) { val x = suivant(c.attente(), pas.size)?.let { if (it === RELAIS) Pas(c.a.combat.conseil((c.attente() as Attente.Tour).c)) else it } ?: return; if (!c.poser(x)) return; pas += x }
        while (true) {
            val t = c.attente()
            if (t is Attente.Tour && t.qui in p.partis && p.chef != null) { val x = Pas(c.a.combat.conseil(t.c)); c.poser(x); pas += x } else break
        }
        if (pas.size != avant) n.ecrire(PAS, id, "pas" to pas.joinToString("") { it.texte() }, "quand" to maintenant)
        if (c.attente() == Attente.Fin || p.chef == null) ecrire(n, id, p.copy(etape = EtapePartie.FINIE, quand = maintenant))
    }
}
