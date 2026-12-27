package maison.app.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import kotlin.random.Random
import maison.app.Bouton
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.d
import maison.app.t
import maison.regles.FlotteNavale
import maison.regles.MoteurNaval
import maison.regles.Naval
import maison.regles.Navire
import maison.regles.OrdreNaval
import maison.regles.PartieNavale
import maison.regles.PhaseNavale

/** Téléphone (PlayerScreen) : tout ce qui se touche est en bas, sous le pouce. */
@Composable
internal fun ColumnScope.PosteDeTir(x: Contexte, p: PartieNavale) {
    val moi = x.moi.orEmpty()
    val sousTitre = when (p.phase) { PhaseNavale.COMBAT -> "Manche ${p.manche}" + (reste(p)?.let { ", $it" } ?: ""); PhaseNavale.PLACEMENT -> "Placement des flottes"; PhaseNavale.SALON -> "Salon"; PhaseNavale.FINIE -> "Partie terminée" }
    BarreNavale("Mer commune", sousTitre, p.code) { ActionsPartie(x, p) }
    val attente = Naval.enRoute(x.docs, p.id)
    val flotte = remember(x.docs) { Naval.flotte(x.docs, p, moi) }
    when {
        p.phase == PhaseNavale.SALON -> SalonTelephone(x, p, attente)
        p.phase == PhaseNavale.PLACEMENT && p.joueur(moi)?.pret == false -> Placement(x, p, flotte, attente)
        p.phase == PhaseNavale.PLACEMENT -> Page(x, { }) {
            Bandeau(if (p.joueur(moi) != null) "Flotte en place. On attend les autres." else "Les joueurs placent leur flotte.", Mer.PRET)
            GrilleNavale(p, joueursNavals(x, p), Modifier.fillMaxWidth(), flotte?.navires.orEmpty())
            Inscrits(x, p)
        }
        else -> Combat(x, p, flotte?.navires.orEmpty(), attente)
    }
}

/** Contenu qui défile, et boutons toujours visibles en bas. */
@Composable
private fun ColumnScope.Page(x: Contexte, bas: @Composable ColumnScope.() -> Unit, contenu: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = d(48, 14)), Arrangement.spacedBy(d(20, 10))) { AvisCentral(x); contenu() }
    Column(Modifier.fillMaxWidth().padding(d(48, 14), d(20, 10)), Arrangement.spacedBy(d(14, 8)), content = bas)
}

@Composable
private fun ColumnScope.SalonTelephone(x: Contexte, p: PartieNavale, attente: Boolean) {
    val inscrit = p.joueur(x.moi.orEmpty()) != null
    Page(x, {
        when {
            !inscrit -> Bouton(if (p.joueurs.size >= PartieNavale.MAX) "Partie complète" else "Rejoindre", Modifier.fillMaxWidth(), fort = true, actif = !attente && p.joueurs.size < PartieNavale.MAX) { Naval.demander(x.noeud, OrdreNaval.Rejoindre(p.id)) }
            p.dirige(x.moi) -> Bouton(if (p.joueurs.size < 2) "En attente d’un autre joueur" else "Lancer la partie", Modifier.fillMaxWidth(), fort = true, actif = !attente && p.joueurs.size >= 2) { Naval.demander(x.noeud, OrdreNaval.Lancer(p.id, p.version)) }
            else -> Note(if (p.createur == null) "La partie se lance depuis l’écran central." else "${x.nom(p.createur!!)} lancera la partie.")
        }
    }) {
        Titre("Joueurs, ${p.joueurs.size} sur ${PartieNavale.MAX}")
        Inscrits(x, p)
        Titre("Réglages")
        ReglagesPartie(x, p)
    }
}

/** Navires en cours de placement : première case doublée, plus un si le navire est vertical ; -1 s'il n'est pas posé. */
private fun cases(etat: Int, longueur: Int, taille: Int) = if (etat < 0) null else MoteurNaval.cases(etat / 2, longueur, etat % 2 == 1, taille)

/** Ramène le navire dans la grille. */
private fun poser(case: Int, longueur: Int, vertical: Boolean, taille: Int): Int {
    val x = (case % taille).coerceAtMost(if (vertical) taille - 1 else taille - longueur); val y = (case / taille).coerceAtMost(if (vertical) taille - longueur else taille - 1)
    return (y * taille + x) * 2 + if (vertical) 1 else 0
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Placement(x: Contexte, p: PartieNavale, flotte: FlotteNavale?, attente: Boolean) {
    val longueurs = p.config.flotte
    var etats by rememberSaveable(p.id, p.version) { mutableStateOf(List(longueurs.size) { -1 }) }
    var choisi by rememberSaveable(p.id, p.version) { mutableIntStateOf(0) }
    var refusVu by rememberSaveable(p.id, p.version) { mutableIntStateOf(0) }
    // Geste en cours : case du navire tenue par le doigt, navire à tourner au lever, navire posé pour la première fois.
    var prise by remember { mutableIntStateOf(0) }
    var tourne by remember { mutableStateOf(false) }
    var neuf by remember { mutableStateOf(false) }
    val navires = etats.mapIndexedNotNull { i, e -> cases(e, longueurs[i], p.taille)?.let { Navire("", i, it) } }
    val refus = flotte?.takeIf { it.refus != null && it.essai > refusVu && !attente }
    val compte = navires.flatMap { it.cases }.groupingBy { it }.eachCount()
    val mauvais = navires.filter { n -> n.cases.any { it in p.recifs || compte.getValue(it) > 1 } }.map { it.numero }.toSet()
    fun changer(i: Int, e: Int) { etats = etats.toMutableList().also { it[i] = e }; refusVu = flotte?.essai ?: 0 }
    fun tourner(i: Int) { val e = etats[i]; if (e >= 0) changer(i, poser(e / 2, longueurs[i], e % 2 == 0, p.taille)) }

    Page(x, {
        Row(horizontalArrangement = Arrangement.spacedBy(d(14, 8))) {
            Bouton("Tourner", Modifier.weight(1f), icone = R.drawable.ic_tourner, actif = etats[choisi] >= 0) { tourner(choisi) }
            Bouton("Au hasard", Modifier.weight(1f)) {
                etats = MoteurNaval.flotteAuHasard(p.taille, p.recifs, longueurs, Random.Default).map { it.first() * 2 + if (it[1] - it[0] == 1) 0 else 1 }; refusVu = flotte?.essai ?: 0
            }
        }
        Bouton(if (attente) "Envoi…" else "Valider ma flotte", Modifier.fillMaxWidth(), fort = true, actif = !attente && navires.size == longueurs.size && mauvais.isEmpty()) {
            Naval.demander(x.noeud, OrdreNaval.Placer(p.id, p.version, navires.sortedBy { it.numero }.map { it.cases }))
        }
    }) {
        when {
            refus != null -> Bandeau("${refus.refus} : déplacez le navire en rouge.".takeIf { refus.navire != null } ?: refus.refus!!, Mer.FEU)
            mauvais.isNotEmpty() -> Bandeau("Un navire touche un récif ou un autre de vos navires.", Mer.FEU)
            else -> Note(if (navires.size < longueurs.size) "Choisissez un navire, puis touchez la grille. Vous pouvez le placer partout, même chez les autres." else "Faites glisser un navire pour le déplacer, touchez-le pour le tourner.")
        }
        // Un appui saisit le navire sous le doigt, ou pose le navire choisi. Un navire déjà choisi, touché sans bouger, tourne.
        GrilleNavale(p, joueursNavals(x, p), Modifier.fillMaxWidth(), navires, fautifs = mauvais + setOfNotNull(refus?.navire), choisi = choisi) { case, doigt ->
            fun amener() {
                val vertical = etats[choisi].let { it >= 0 && it % 2 == 1 }
                val tete = if (vertical) case - minOf(prise, case / p.taille) * p.taille else case - minOf(prise, case % p.taille)
                changer(choisi, poser(tete, longueurs[choisi], vertical, p.taille))
            }
            when (doigt) {
                Doigt.POSE -> {
                    val dessous = navires.lastOrNull { case in it.cases }
                    tourne = dessous != null && dessous.numero == choisi; neuf = false
                    if (dessous != null) { choisi = dessous.numero; prise = dessous.cases.indexOf(case) } else { neuf = etats[choisi] < 0; prise = 0; amener() }
                }
                Doigt.GLISSE -> { tourne = false; amener() }
                Doigt.LEVE -> if (tourne) tourner(choisi) else if (neuf) etats.indexOfFirst { it < 0 }.takeIf { it >= 0 }?.let { choisi = it }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(d(14, 8)), verticalArrangement = Arrangement.spacedBy(d(14, 8))) {
            longueurs.forEachIndexed { i, l -> Silhouette(l, emptySet(), etats[i] >= 0, i == choisi) { choisi = i } }
        }
    }
}

/** Navire vu de dessus : une case par longueur, en feu si elle est touchée. */
@Composable
private fun Silhouette(longueur: Int, touches: Set<Int>, pose: Boolean, choisi: Boolean = false, clic: (() -> Unit)? = null) = Row(
    Modifier.heightIn(min = d(64, if (clic == null) 26 else 44)).clip(RoundedCornerShape(d(20, 12))).background(if (choisi) Mer.CYAN.copy(alpha = .2f) else Mer.ARDOISE)
        .then(if (choisi) Modifier.border(d(3, 2), Mer.CYAN, RoundedCornerShape(d(20, 12))) else Modifier)
        .then(if (clic != null) Modifier.clickable(role = Role.Button, onClick = clic) else Modifier)
        .semantics { contentDescription = "Navire de $longueur cases" + when { touches.size == longueur -> ", coulé"; touches.isNotEmpty() -> ", touché ${touches.size} fois"; pose -> ""; else -> ", à placer" } }
        .padding(d(16, 8), d(10, 6)).alpha(if (touches.size == longueur) .5f else 1f),
    Arrangement.spacedBy(d(5, 3)), Alignment.CenterVertically,
) { repeat(longueur) { i -> Box(Modifier.size(d(30, 14)).clip(RoundedCornerShape(d(8, 4))).then(if (i in touches) Modifier.background(Mer.FEU) else if (pose) Modifier.background(Mer.CYAN) else Modifier.border(d(2, 1), Mer.CYAN, RoundedCornerShape(d(8, 4))))) } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Combat(x: Contexte, p: PartieNavale, miens: List<Navire>, attente: Boolean) {
    val moi = x.moi.orEmpty(); val joueurs = joueursNavals(x, p); val e = evenement(p)
    val inscrit = p.joueur(moi); val monTour = p.actif == moi
    val fantome = inscrit != null && p.elimine(moi) && !inscrit.parti && p.phase == PhaseNavale.COMBAT
    val signalPret = fantome && inscrit!!.signal < p.manche
    var viseur by remember(p.version, p.coup) { mutableStateOf<Int?>(null) }
    var montrer by rememberSaveable { mutableStateOf(true) }
    var sabotage by remember(p.version, p.coup) { mutableStateOf(false) }
    fun tirer(case: Int) = Naval.demander(x.noeud, OrdreNaval.Tirer(p.id, p.version, p.coup, case))
    fun signaler(case: Int?, reaction: String?) = Naval.demander(x.noeud, OrdreNaval.Signaler(p.id, p.version, p.manche, case, reaction))

    Page(x, {
        when {
            p.phase == PhaseNavale.FINIE -> if (inscrit != null) Bouton("Rejouer", Modifier.fillMaxWidth(), fort = true, actif = !attente) { Naval.demander(x.noeud, OrdreNaval.Recommencer(p.id, p.version)) }
            monTour -> {
                val case = viseur
                Bouton(if (attente) "Tir en route…" else if (case == null) "Visez une case" else "Tirer en ${p.nom(case)}", Modifier.fillMaxWidth(), fort = true, actif = !attente && case != null) {
                    if (miens.any { !it.coule && case!! in it.cases }) sabotage = true else tirer(case!!)
                }
            }
            fantome -> {
                Row(Modifier.alpha(if (signalPret && !attente) 1f else .4f), Arrangement.spacedBy(d(14, 8))) {
                    MoteurNaval.REACTIONS.forEach { r -> Box(Modifier.weight(1f).heightIn(min = d(84, 48)).clip(RoundedCornerShape(d(30, 16))).background(Mer.ARDOISE).clickable(signalPret && !attente, "Envoyer cette réaction", Role.Button) { signaler(null, r) }, Alignment.Center) { Texte(r, 22.sp) } }
                }
                Bouton(if (!signalPret) "Prochain signal à la manche suivante" else if (viseur == null) "Visez une case pour un écho" else "Écho sonar en ${p.nom(viseur!!)}", Modifier.fillMaxWidth(), fort = true, actif = signalPret && !attente && viseur != null) { signaler(viseur, null) }
            }
            else -> Note("La visée s’active à votre tour.")
        }
    }) {
        Statut(x, p, joueurs, monTour, fantome)
        // La grille des tirs, avec sa propre flotte par-dessus.
        GrilleNavale(p, joueurs, Modifier.fillMaxWidth(), if (montrer) miens else emptyList(), viseur, evenement = e, glisser = if (!(monTour || signalPret) || attente) null else ({ case, _ -> if (signalPret || p.ciblable(case)) viseur = case }))
        if (miens.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(d(14, 8))) {
            FlowRow(Modifier.weight(1f), Arrangement.spacedBy(d(12, 6)), Arrangement.spacedBy(d(12, 6))) { miens.forEach { n -> Silhouette(n.cases.size, n.cases.indices.filter { n.cases[it] in n.touches }.toSet(), true) } }
            Bouton(if (montrer) "Cacher" else "Montrer") { montrer = !montrer }
        }
        Joueurs(p, joueurs)
        p.tirs.lastOrNull()?.let { Note("${joueurs[it.joueur]?.nom} en ${p.nom(it.case)} : ${effet(it, joueurs)}") }
    }
    if (sabotage && viseur != null) Confirmer("Tirer sur votre navire ?", "L’un de vos navires est en ${p.nom(viseur!!)}. Il sera touché aussi.", "Tirer", { sabotage = false }) { tirer(viseur!!) }
}

@Composable
private fun Statut(x: Contexte, p: PartieNavale, joueurs: Map<String, ProfilJoueur>, monTour: Boolean, fantome: Boolean) {
    val couleur = if (monTour) Mer.CYAN else joueurs[p.actif]?.couleur ?: Mer.OR
    Bandeau(when {
        monTour && p.serie > 0 -> "Touché ! Encore un tir"
        fantome -> "Flotte coulée. ${NavalApp.etat(x, p)}"
        else -> NavalApp.etat(x, p)
    }, couleur)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Joueurs(p: PartieNavale, joueurs: Map<String, ProfilJoueur>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(d(12, 6)), verticalArrangement = Arrangement.spacedBy(d(12, 6))) {
    (p.ordre.ifEmpty { p.joueurs.map { it.id } }).mapNotNull(joueurs::get).forEach { j ->
        Row(
            Modifier.alpha(if (p.elimine(j.id)) .45f else 1f).clip(RoundedCornerShape(d(20, 11))).background(j.couleur.copy(alpha = if (j.id == p.actif) .38f else .14f)).padding(d(16, 9), d(8, 5)),
            Arrangement.spacedBy(d(10, 6)), Alignment.CenterVertically,
        ) { Texte(j.nom, t(28, 13), graisse = 700, lignes = 1); Pions(p, j.id); Mono("${p.joueur(j.id)?.score ?: 0}", t(28, 13), couleur = Color.White) }
    }
}
