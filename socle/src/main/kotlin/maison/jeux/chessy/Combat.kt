package maison.jeux.chessy

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** Rôle d'un héros, décidé par son arme. Valeurs de départ équilibrées par simulation : voir `chessy-zombies.md`. */
enum class RoleChessy(val nom: String, val pv: Double, val degats: Double, val soin: Double, val critique: Double, val esquive: Double, val blocage: Double, val vitesse: Double) {
    TANK("Tank", 213.0, 18.5, 0.0, 5.0, 4.0, 28.0, 90.0),
    EPEISTE("Épéiste", 144.0, 21.0, 0.0, 15.0, 8.0, 10.0, 105.0),
    TIREUR("Tireur", 121.0, 21.5, 0.0, 18.0, 14.0, 3.0, 112.0),
    SOIGNEUR("Soigneur", 193.0, 19.5, 21.0, 6.0, 8.0, 8.0, 100.0);

    /** Stat que fait monter l'arme du rôle. */
    val arme get() = if (this == SOIGNEUR) StatChessy.SOIN else StatChessy.DEGATS
}

/** `seuil` : niveau global à partir duquel il apparaît ; chaque vague repoussée l'avance de 5 niveaux. */
enum class Zombie(val nom: String, val seuil: Int, val pv: Double, val degats: Double, val vitesse: Double, val esquive: Double, val blocage: Double) {
    RODEUR("Rôdeur", 0, 1.0, 1.0, 85.0, 5.0, 5.0),
    COUREUR("Coureur", 10, .7, .75, 125.0, 10.0, 0.0),
    BLINDE("Blindé", 20, .95, 1.0, 74.0, 0.0, 32.0),
    CRACHEUR("Cracheur", 30, .85, .75, 85.0, 5.0, 0.0),
    HURLEUR("Hurleur", 45, .9, .7, 88.0, 8.0, 0.0),
    COLOSSE("Colosse", 0, 1.35, 1.05, 85.0, 0.0, 12.0),
    /** Seule face à l'équipe, une fois par jour : elle n'apparaît jamais dans une vague. */
    PICAZOMBIE("Mme Picazombie", 0, .96, 1.8, 130.0, 4.0, 8.0),
}

/** `energie` : ce que coûte une compétence. Attaque, garde et esquive en rapportent 1, la potion ne coûte rien. Changer de rôle ne prend pas le tour. */
enum class Action { ATTAQUE, GARDE, ESQUIVER, POTION, SIGNATURE, AVANCEE, ULTIME, CHANGER }

/** `niveau` : celui auquel les héros joués par l'application la connaissent. Le joueur, lui, l'apprend dans son arbre de talents. */
class Competence(val nom: String, val energie: Int, val niveau: Int, val effet: String)

fun competence(role: RoleChessy, a: Action): Competence? = when (a) {
    Action.SIGNATURE -> when (role) {
        RoleChessy.TANK -> Competence("Provocation", 2, 0, "80 % des dégâts. Attire les coups et les réduit de 30 % pendant 2 tours.")
        RoleChessy.EPEISTE -> Competence("Entaille", 2, 0, "135 % des dégâts, saignement, et 50 % sur un second ennemi.")
        RoleChessy.TIREUR -> Competence("Tir marqué", 2, 0, "140 % des dégâts, impossible à esquiver. La cible subit 20 % de plus.")
        RoleChessy.SOIGNEUR -> Competence("Lueur", 2, 0, "Soigne le plus blessé et frappe à 50 %.")
    }
    Action.AVANCEE -> when (role) {
        RoleChessy.TANK -> Competence("Rempart", 3, 10, "L’équipe reçoit 25 % de dégâts en moins pendant 2 tours.")
        RoleChessy.EPEISTE -> Competence("Riposte", 3, 10, "Pare le prochain coup et rend 120 % des dégâts.")
        RoleChessy.TIREUR -> Competence("Pluie de flèches", 3, 10, "70 % des dégâts sur tous les ennemis.")
        RoleChessy.SOIGNEUR -> Competence("Purification", 3, 10, "Retire poison et saignement, soigne l’équipe pendant 2 tours.")
    }
    Action.ULTIME -> when (role) {
        RoleChessy.TANK -> Competence("Forteresse", 5, 25, "Bloque tout jusqu’au prochain tour et renvoie la moitié des dégâts.")
        RoleChessy.EPEISTE -> Competence("Tempête d’acier", 5, 25, "Quatre coups à 75 % des dégâts.")
        RoleChessy.TIREUR -> Competence("Œil de faucon", 5, 25, "260 % des dégâts, critique garanti.")
        RoleChessy.SOIGNEUR -> Competence("Second souffle", 5, 25, "Relève un allié à 40 % de ses PV, ou se soigne d’autant. Une fois par vague.")
    }
    else -> null
}

/** Ce que le joueur a choisi à son tour. `cible` : place de l'ennemi dans le combat, ou -1 pour le plus faible. `role` : celui à prendre, pour un changement. */
@Serializable
data class GesteChessy(val action: Action, val cible: Int = -1, val role: RoleChessy? = null)

/** Un héros ou un zombie pendant un combat. `place` : son rang dans la liste du combat. */
class Combattant(
    val nom: String, role: RoleChessy?, val zombie: Zombie?, val ennemi: Boolean, val niveau: Int,
    pvMax: Double, degats: Double, soin: Double, critique: Double, esquive: Double, blocage: Double, vitesse: Double, val moi: Boolean = false,
    /** Talents du joueur. Nul pour les héros joués par l'application, dont les compétences viennent du niveau. */
    internal val talents: Talents? = null,
) {
    var role = role; private set
    var pvMax = pvMax; private set
    var degats = degats; private set
    var soin = soin; private set
    var critique = critique; private set
    var esquive = esquive; private set
    var blocage = blocage; private set
    var vitesse = vitesse; private set
    var avatar: Avatar? = null; internal set
    /** Le même héros dans chaque rôle. Vide pour qui ne peut pas en changer. */
    internal var formes: Map<RoleChessy, Combattant> = emptyMap()
    /** Tours à attendre avant de pouvoir changer de rôle de nouveau. */
    var bascule = 0; internal set
    fun sait(a: Action): Boolean { val c = role?.let { competence(it, a) } ?: return true; return a == Action.SIGNATURE || (talents?.let { it.rang(Talent.pour(role!!, a)!!) > 0 } ?: (niveau >= c.niveau)) }
    internal fun rang(t: Talent) = if (t.role == role) talents?.rang(t) ?: 0 else 0
    /** Prend un autre rôle : la même part de PV, et un élan d'une énergie. Les postures de l'ancien rôle tombent. */
    internal fun devenir(f: Combattant) {
        val part = pv / this.pvMax; role = f.role; pvMax = f.pvMax; degats = f.degats; soin = f.soin; critique = f.critique; esquive = f.esquive; blocage = f.blocage; vitesse = f.vitesse
        pv = pvMax * part; provoque = 0; riposte = false; forteresse = false; energie = min(5, energie + 1); bascule = Combat.BASCULE
    }
    /** Galette des rois et tâches de la maison : `k` donne le multiple de chaque stat, dans tous les rôles. */
    internal fun renforcer(k: (StatChessy) -> Double) {
        k(StatChessy.PV).let { pvMax *= it; pv *= it }; degats *= k(StatChessy.DEGATS); soin *= k(StatChessy.SOIN); critique *= k(StatChessy.CRITIQUE); esquive *= k(StatChessy.ESQUIVE); blocage *= k(StatChessy.BLOCAGE); vitesse *= k(StatChessy.VITESSE)
        formes.values.forEach { it.renforcer(k) }
    }
    var place = 0; internal set
    var pv = pvMax; internal set
    var energie = 1; internal set
    var potion = true; internal set
    var provoque = 0; internal set
    var marque = 0; internal set
    internal var parMarque = 1.2
    var rempart = 0; internal set
    var forteresse = false; internal set
    var riposte = false; internal set
    var garde = false; internal set
    var pret = false; internal set
    /** Le Colosse et Mme Picazombie préviennent un tour avant de frapper fort. */
    var charge = false; internal set
    var saigne = 0; internal set
    var poison = 0; internal set
    var regenere = 0; internal set
    internal var parSaignement = 0.0; internal var parPoison = 0.0; internal var parSoin = 0.0
    internal var jauge = 0.0; internal var souffle = true; internal var soigne = false; internal var tours = 0; internal var inflige = 0.0
    internal var critiques = 0; internal var esquives = 0; internal var blocages = 0; internal var gestes = 0
    val vivant get() = pv > 0

    /** Remis à neuf avant une vague, sauf les PV et la potion. */
    internal fun preparer() {
        energie = 1; provoque = 0; marque = 0; rempart = 0; bascule = 0; forteresse = false; riposte = false; garde = false; pret = false; charge = false; saigne = 0; poison = 0; regenere = 0
        souffle = true; soigne = false; critiques = 0; esquives = 0; blocages = 0; gestes = 0
    }

    /** Entre deux vagues : la moitié des PV, mais un cinquième pour le soigneur, qui se soigne déjà en combat. */
    internal fun recuperer() { pv = min(pvMax, pv + pvMax * if (role == RoleChessy.SOIGNEUR) .2 else .5) }
}

/** Ce qui vient de se passer, à montrer dans l'ordre. `de` et `vers` sont des places. */
data class Fait(
    val genre: Genre, val vers: Int, val de: Int = -1, val valeur: Int = 0, val pv: Double = 0.0,
    val critique: Boolean = false, val bloque: Boolean = false, val tir: Boolean = false, val mort: Boolean = false, val texte: String = "", val role: RoleChessy? = null,
) { enum class Genre { ROLE, ACTION, ANNONCE, ETAT, COUP, SAIGNEMENT, POISON, SOIN, ESQUIVE, PARADE, MUR } }

/**
 * Combat au tour par tour, sans écran ni réseau. Le même hasard et les mêmes gestes donnent toujours le même résultat :
 * l'écran central rejoue ainsi chaque combat pour en valider les gains.
 */
class Combat(heros: List<Combattant>, ennemis: List<Combattant>, private val hasard: Random, val duel: Boolean = false) {
    val tous = heros + ennemis
    private var actions = 0
    private val file = ArrayDeque<Combattant>()

    init { tous.forEachIndexed { i, c -> c.place = i; c.preparer(); c.jauge = de() * 30 } }

    private fun de() = hasard.nextDouble()
    private fun chance(pourcent: Double) = de() * 100 < pourcent
    fun vivants(ennemis: Boolean) = tous.filter { it.ennemi == ennemis && it.vivant }
    /** Vrai si les héros ont gagné, faux s'ils ont perdu, nul tant que le combat dure. */
    val issue: Boolean? get() = if (tous.none { it.ennemi && it.vivant }) true else if (tous.none { !it.ennemi && it.vivant }) false else null

    // Fatigue : passé un certain temps, les soins baissent et les dégâts montent. Aucun combat ne peut durer sans fin.
    private val rondes get() = actions.toDouble() / tous.size
    private val ardeur get() = 1 + max(0.0, rondes - 10) * .15
    private val soinsRestants get() = max(0.0, 1 - max(0.0, rondes - 5) * .15)

    /** Les prochains à jouer, si personne ne tombe d'ici là. */
    fun ordre(nombre: Int): List<Combattant> {
        val jauges = tous.map { it.jauge }.toDoubleArray(); val suite = ArrayDeque(file); val rendu = mutableListOf<Combattant>()
        if (issue != null) return rendu
        while (rendu.size < nombre) {
            while (suite.isEmpty()) { tous.forEachIndexed { i, c -> if (c.vivant) jauges[i] += c.vitesse / 10 }; tous.filter { it.vivant && jauges[it.place] >= 100 }.sortedByDescending { jauges[it.place] }.forEach(suite::add) }
            val c = suite.removeFirst(); if (c.vivant) { jauges[c.place] -= 100.0; rendu += c }
        }
        return rendu
    }

    /** Prochain à jouer, une fois passés les effets de début de tour. Nul si le combat vient de finir. */
    fun suivant(faits: MutableList<Fait>): Combattant? {
        while (issue == null) {
            while (file.isEmpty()) { tous.forEach { if (it.vivant) it.jauge += it.vitesse / 10 }; tous.filter { it.vivant && it.jauge >= 100 }.sortedByDescending { it.jauge }.forEach(file::add) }
            val a = file.removeFirst(); if (!a.vivant) continue
            a.jauge -= 100; actions++; a.tours++; a.gestes++; a.soigne = false; a.garde = false; a.pret = false; a.forteresse = false
            if (a.bascule > 0) a.bascule--; if (a.provoque > 0) a.provoque--; if (a.marque > 0) a.marque--; if (a.rempart > 0) a.rempart--
            if (a.saigne > 0) { a.saigne--; blesser(a, a.parSaignement * ardeur, Fait(Fait.Genre.SAIGNEMENT, a.place), faits) }
            if (a.poison > 0 && a.vivant) { a.poison--; blesser(a, a.parPoison * ardeur, Fait(Fait.Genre.POISON, a.place), faits) }
            if (a.regenere > 0 && a.vivant) { a.regenere--; rendre(a, a.parSoin * soinsRestants, a.place, faits) }
            if (a.vivant && issue == null) return a
        }
        return null
    }

    private fun blesser(d: Combattant, x: Double, f: Fait, faits: MutableList<Fait>) { d.pv = max(0.0, d.pv - x); faits += f.copy(valeur = Math.round(x).toInt(), pv = d.pv, mort = !d.vivant) }
    private fun rendre(d: Combattant, x: Double, de: Int, faits: MutableList<Fait>) { val y = min(d.pvMax - d.pv, x); d.pv += y; faits += Fait(Fait.Genre.SOIN, d.place, de, Math.round(y).toInt(), d.pv) }

    private fun frapper(a: Combattant, d: Combattant, force: Double, faits: MutableList<Fait>, plusCritique: Double = 0.0, sur: Boolean = false, certain: Boolean = false, retour: Boolean = false): Double {
        if (!a.vivant || !d.vivant) return 0.0
        val tir = a.role == RoleChessy.TIREUR || a.role == RoleChessy.SOIGNEUR || a.zombie == Zombie.CRACHEUR || a.zombie == Zombie.PICAZOMBIE
        if (!sur && chance(d.esquive + if (d.pret) 20 else 0)) { d.esquives++; faits += Fait(Fait.Genre.ESQUIVE, d.place, a.place, tir = tir); return 0.0 }
        var x = a.degats * force * (.9 + .2 * de()) * ardeur
        if (a.ennemi && tous.any { it.zombie == Zombie.HURLEUR && it.vivant && it !== a }) x *= 1.2
        if (d.riposte) { d.riposte = false; faits += Fait(Fait.Genre.PARADE, d.place, a.place, tir = tir); if (!retour) frapper(d, a, 1.2, faits, retour = true); return 0.0 }
        if (d.forteresse) { d.blocages++; faits += Fait(Fait.Genre.MUR, d.place, a.place, tir = tir); if (!retour) blesser(a, x * .5, Fait(Fait.Genre.COUP, a.place, d.place), faits); return 0.0 }
        val critique = certain || chance(a.critique + plusCritique); if (critique) { x *= 1.6; a.critiques++ }
        if (d.marque > 0) x *= d.parMarque
        val bloque = chance(d.blocage + if (d.garde) 30 else 0); if (bloque) { x *= .5; d.blocages++ }
        if (d.provoque > 0) x *= .7 - .05 * d.rang(Talent.TANK_SIGNATURE); if (d.rempart > 0) x *= .75
        a.inflige += x; blesser(d, x, Fait(Fait.Genre.COUP, d.place, a.place, critique = critique, bloque = bloque, tir = tir), faits)
        return x
    }

    /** Ennemis que `a` peut viser : seulement celui qui provoque, s'il y en a un. */
    fun cibles(a: Combattant): List<Combattant> { val l = vivants(!a.ennemi); return l.filter { it.provoque > 0 }.ifEmpty { l } }
    fun plusFaible(a: Combattant) = cibles(a).minBy { it.pv }
    fun estimer(a: Combattant, force: Double = 1.0) = Math.round(a.degats * force * ardeur).toInt()
    fun peut(a: Combattant, action: Action): Boolean {
        val c = a.role?.let { competence(it, action) }
        return when {
            action == Action.POTION -> a.potion && !duel
            c == null -> true
            else -> a.sait(action) && a.energie >= c.energie && (action != Action.ULTIME || a.role != RoleChessy.SOIGNEUR || a.souffle)
        }
    }

    fun peutChanger(a: Combattant, role: RoleChessy) = a.bascule == 0 && a.role != role && role in a.formes
    /** Changement de rôle. `a` garde son tour. Sans effet s'il est impossible. */
    internal fun changer(a: Combattant, role: RoleChessy?): List<Fait> {
        if (role == null || !peutChanger(a, role)) return emptyList()
        a.devenir(a.formes.getValue(role)); return listOf(Fait(Fait.Genre.ROLE, a.place, a.place, pv = a.pv, texte = role.nom, role = role))
    }

    /** Tour d'un zombie. */
    private fun mordre(a: Combattant, faits: MutableList<Fait>) {
        val l = cibles(a)
        if (a.zombie == Zombie.COLOSSE) {
            val d = l.maxBy { it.inflige }
            if (a.charge) { a.charge = false; faits += Fait(Fait.Genre.ACTION, a.place, a.place, texte = "Coup écrasant"); frapper(a, d, 2.2, faits) }
            else if (a.tours % 3 == 2) { a.charge = true; faits += Fait(Fait.Genre.ANNONCE, a.place, a.place, texte = "Le Colosse prépare un gros coup !") }
            else frapper(a, d, 1.0, faits)
            return
        }
        val d = l[hasard.nextInt(l.size)]
        if (a.zombie == Zombie.PICAZOMBIE) {
            fun peindre(nom: String) { faits += Fait(Fait.Genre.ACTION, a.place, a.place, texte = nom) }
            if (a.charge) { a.charge = false; peindre("Grande fresque"); vivants(!a.ennemi).forEach { frapper(a, it, 1.0, faits) } }
            else when (a.tours % 5) {
                2 -> { peindre("Rouge vif"); if (frapper(a, d, .8, faits) > 0 && d.vivant) { d.saigne = 2; d.parSaignement = a.degats * .2 } }
                3 -> { peindre("Période bleue"); if (frapper(a, d, .8, faits) > 0 && d.vivant) d.energie = max(0, d.energie - 1) }
                4 -> { a.charge = true; faits += Fait(Fait.Genre.ANNONCE, a.place, a.place, texte = "Mme Picazombie prépare une grande fresque !") }
                else -> frapper(a, d, 1.0, faits)
            }
            return
        }
        if (frapper(a, d, 1.0, faits) > 0 && a.zombie == Zombie.CRACHEUR && d.vivant) { d.poison = 2; d.parPoison = a.degats * .25 }
    }

    /** Joue le tour de `a`. Un geste impossible devient une attaque simple. */
    fun agir(a: Combattant, geste: GesteChessy): List<Fait> {
        val faits = mutableListOf<Fait>()
        val role = a.role ?: return faits.also { mordre(a, it) }
        var d = cibles(a).find { it.place == geste.cible } ?: plusFaible(a)
        val action = if (peut(a, geste.action)) geste.action else Action.ATTAQUE
        val c = competence(role, action)
        if (c == null) {
            if (action == Action.POTION) { a.potion = false; rendre(a, a.pvMax * .25, a.place, faits); return faits }
            a.energie = min(5, a.energie + 1)
            when (action) {
                Action.GARDE -> { a.garde = true; faits += Fait(Fait.Genre.ETAT, a.place, a.place, texte = "En garde") }
                Action.ESQUIVER -> { a.pret = true; faits += Fait(Fait.Genre.ETAT, a.place, a.place, texte = "Prêt à esquiver") }
                else -> frapper(a, d, 1.0, faits)
            }
            return faits
        }
        a.energie -= c.energie; faits += Fait(Fait.Genre.ACTION, a.place, a.place, texte = c.nom)
        val amis = vivants(a.ennemi); val second = vivants(!a.ennemi).filter { it !== d }.minByOrNull { it.pv }
        when (role) {
            RoleChessy.TANK -> when (action) {
                Action.SIGNATURE -> { a.provoque = 2; frapper(a, d, .8, faits) }
                Action.AVANCEE -> amis.forEach { it.rempart = if (it === a) 3 else 2 }
                else -> a.forteresse = true
            }
            RoleChessy.EPEISTE -> when (action) {
                Action.SIGNATURE -> { if (frapper(a, d, 1.35, faits) > 0) { d.saigne = 2; d.parSaignement = a.degats * (.2 + .05 * a.rang(Talent.EPEISTE_SIGNATURE)) }; second?.let { frapper(a, it, .5, faits) } }
                Action.AVANCEE -> a.riposte = true
                else -> for (i in 1..4) { if (issue != null) break; if (!d.vivant) d = plusFaible(a); frapper(a, d, .75, faits) }
            }
            RoleChessy.TIREUR -> when (action) {
                Action.SIGNATURE -> { frapper(a, d, 1.4, faits, plusCritique = 10.0, sur = true); d.marque = 2; d.parMarque = 1.2 + .05 * a.rang(Talent.TIREUR_SIGNATURE); second?.let { frapper(a, it, .35, faits) } }
                Action.AVANCEE -> vivants(!a.ennemi).forEach { frapper(a, it, .7, faits) }
                else -> frapper(a, d, 2.6, faits, certain = true)
            }
            RoleChessy.SOIGNEUR -> when (action) {
                Action.SIGNATURE -> {
                    // Un héros déjà soigné depuis son dernier tour ne reçoit presque plus rien : quatre soigneurs ne sont pas invincibles.
                    val b = amis.minBy { it.pv / it.pvMax }
                    rendre(b, a.soin * 1.6 * (1 + .06 * a.rang(Talent.SOIGNEUR_SIGNATURE)) * soinsRestants * (if (b === a) .75 else 1.0) * (if (b.soigne) .35 else 1.0), a.place, faits); b.soigne = true
                    frapper(a, d, .5, faits)
                }
                Action.AVANCEE -> amis.forEach { it.poison = 0; it.saigne = 0; it.marque = 0; it.regenere = 2; it.parSoin = a.soin * .6; rendre(it, a.soin * .6 * soinsRestants, a.place, faits) }
                else -> { a.souffle = false; val b = tous.find { it.ennemi == a.ennemi && !it.vivant } ?: a; rendre(b, b.pvMax * .4, a.place, faits) }
            }
        }
        return faits
    }

    /** Choix de l'application pour un allié, un adversaire d'arène, ou le joueur en mode automatique. */
    fun conseil(a: Combattant): GesteChessy {
        val role = a.role ?: return GesteChessy(Action.ATTAQUE)
        val etat = a.pv / a.pvMax; val adverses = vivants(!a.ennemi); val amis = vivants(a.ennemi)
        fun si(x: Action) = peut(a, x)
        val action = when {
            role != RoleChessy.TANK && adverses.any { it.charge } -> if (etat < .35 && si(Action.POTION)) Action.POTION else Action.ESQUIVER
            etat < .3 && si(Action.POTION) -> Action.POTION
            role == RoleChessy.SOIGNEUR -> when {
                si(Action.ULTIME) && (etat < .5 || tous.any { it.ennemi == a.ennemi && !it.vivant }) -> Action.ULTIME
                si(Action.AVANCEE) && amis.count { it.pv / it.pvMax < .7 } > 1 -> Action.AVANCEE
                si(Action.SIGNATURE) && amis.any { it.pv / it.pvMax < .75 } -> Action.SIGNATURE
                else -> Action.ATTAQUE
            }
            role == RoleChessy.TANK -> if (si(Action.ULTIME) && etat < .6) Action.ULTIME else if (si(Action.SIGNATURE) && a.provoque == 0) Action.SIGNATURE else Action.ATTAQUE
            role == RoleChessy.TIREUR && adverses.size >= 3 && a.sait(Action.AVANCEE) -> if (si(Action.AVANCEE)) Action.AVANCEE else Action.ATTAQUE
            else -> if (si(Action.SIGNATURE)) Action.SIGNATURE else Action.ATTAQUE
        }
        return GesteChessy(action)
    }

    companion object {
        /** Un changement de rôle, puis deux tours avant le suivant. */
        const val BASCULE = 3
    }
}
