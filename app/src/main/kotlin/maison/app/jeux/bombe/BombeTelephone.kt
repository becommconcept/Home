package maison.app.jeux.bombe

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import maison.app.Bouton
import maison.app.Contexte
import maison.app.Corps
import maison.app.Icone
import maison.app.Note
import maison.app.Texte
import maison.app.Titre
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.jeux.commun.ActionsPartie
import maison.app.jeux.commun.Bandeau
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.BoutonSon
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.Page
import maison.app.jeux.commun.Panneau
import maison.app.jeux.commun.Ponctuer
import maison.app.jeux.commun.Salon
import maison.app.jeux.commun.rememberSon
import maison.app.jeux.commun.reste
import maison.app.jeux.territoires.enumerer
import maison.app.t
import maison.jeux.bombe.ActionBombe
import maison.jeux.bombe.Bombe
import maison.jeux.bombe.Choix
import maison.jeux.bombe.Geste
import maison.jeux.bombe.Issue
import maison.jeux.bombe.NoteCarnet
import maison.jeux.bombe.PartieBombe
import maison.jeux.bombe.PhaseBombe
import maison.jeux.bombe.Stock
import maison.jeux.bombe.VueBombe
import maison.jeux.commun.Etape

/** Téléphone (PlayerScreen) : l'action secrète, le carnet et le vote. Les choix sont en bas, sous le pouce. */
@Composable
internal fun ColumnScope.PosteSecret(x: Contexte, p: PartieBombe) {
    val moi = x.moi.orEmpty(); val son = rememberSon(); Ponctuer(p, son) { if (p.joue(moi)) son(p) else null }
    BarreJeu("La Bombe", sousTitre(p), p.code) { if (p.etape != Etape.SALON) BoutonSon(son); ActionsPartie(x, BombeApp, p) }
    if (p.etape == Etape.SALON) return Salon(x, BombeApp, p) { BombeApp.Reglages(x, p) }
    val vue = remember(x.docs) { Bombe.vue(x.docs, p, moi) } ?: VueBombe(); val attente = Bombe.enRoute(x.docs, p.id)
    // Cache ce qui trahirait le joueur si quelqu'un regarde par-dessus son épaule.
    var montrer by rememberSaveable { mutableStateOf(true) }
    when {
        p.phase == PhaseBombe.ACTIONS && p.joue(moi) && moi !in p.prets && vue.stock != null -> Action(x, p, vue, vue.stock!!, attente, montrer) { montrer = !montrer }
        p.phase == PhaseBombe.VOTE && p.joue(moi) && moi !in p.prets -> Vote(x, p, vue, attente, montrer) { montrer = !montrer }
        else -> Page(x, {
            when {
                p.phase == PhaseBombe.ACTIONS && moi in p.prets -> Bouton("Changer d’action", Modifier.fillMaxWidth(), actif = !attente) { Bombe.agir(x.noeud, p, ActionBombe.Reprendre) }
                p.phase == PhaseBombe.FINIE && moi in p.inscrits -> Bouton("Rejouer", Modifier.fillMaxWidth(), fort = true, actif = !attente) { Bombe.recommencer(x.noeud, p) }
                (p.phase == PhaseBombe.RESOLUTION || p.phase == PhaseBombe.VERDICT) && p.dirige(moi) -> Bouton("Continuer", Modifier.fillMaxWidth(), actif = !attente) { Bombe.passer(x.noeud, p) }
                else -> Note(if (p.joue(moi)) "La suite arrive." else "Vous regardez cette partie.")
            }
        }) {
            Bandeau(BombeApp.etat(x, p) + (p.finTour?.takeIf { p.phase == PhaseBombe.ACTIONS || p.phase == PhaseBombe.VOTE }?.let { ", ${reste(it)}" } ?: ""), if (moi in p.prets) Mer.PRET else Mer.CYAN)
            if (montrer) vue.choix?.let { ch -> Corps("Votre choix : ${ch.geste.nom.lowercase()}${ch.zone?.let { ", ${p.zones[it].nom}" }.orEmpty()}") }
            if (p.phase == PhaseBombe.VERDICT) Note(jugement(p), couleur = c.encre)
            Plan(p, vue, montrer)
            Indices(x, p, suspects(x, p), Modifier.fillMaxWidth().heightIn(max = d(500, 240)))
            Points(x, p, suspects(x, p), Modifier.fillMaxWidth().heightIn(max = d(900, 420)))
            if (moi in p.inscrits && p.phase != PhaseBombe.FINIE) Carnet(x, p, vue, montrer) { montrer = !montrer }
        }
    }
}

@Composable
private fun Plan(p: PartieBombe, vue: VueBombe, montrer: Boolean, choisie: Int? = null, toucher: ((Int) -> Unit)? = null) =
    PlanBombe(p, Modifier.fillMaxWidth().aspectRatio(p.colonnes.toFloat() * p.colonnes / p.zones.size * if (p.colonnes > 3) 1.02f else 1.25f), choisie, if (montrer) vue.engins else emptyList(), toucher = toucher)

@Composable
private fun ColumnScope.Action(x: Contexte, p: PartieBombe, vue: VueBombe, stock: Stock, attente: Boolean, montrer: Boolean, basculer: () -> Unit) {
    var geste by rememberSaveable(p.version, p.manche) { mutableStateOf<Geste?>(null) }
    var zone by rememberSaveable(p.version, p.manche) { mutableStateOf<Int?>(null) }
    val pret = geste == Geste.OBSERVER || geste != null && zone != null
    Page(x, {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(12, 6))) {
            Geste.entries.forEach { g ->
                val reste = when (g) { Geste.BOMBE -> stock.bombes; Geste.LEURRE -> stock.leurres; Geste.DESAMORCER -> stock.desamorcages; else -> null }
                Outil(g, reste, Bombe.empeche(p, stock, g) == null, g == geste, Modifier.weight(1f)) { geste = g }
            }
        }
        Bouton(when {
            attente -> "Envoi…"
            geste == null -> "Choisissez une action"
            geste == Geste.OBSERVER -> "Ne rien faire cette manche"
            zone == null -> "Touchez une zone"
            else -> when (geste!!) { Geste.BOMBE -> "Poser la bombe : "; Geste.LEURRE -> "Poser le leurre : "; Geste.SCANNER -> "Scanner : "; else -> "Désamorcer : " } + p.zones[zone!!].nom
        }, Modifier.fillMaxWidth(), fort = true, actif = pret && !attente) { Bombe.agir(x.noeud, p, ActionBombe.Agir(Choix(geste!!, zone.takeIf { geste != Geste.OBSERVER }))) }
    }) {
        p.finTour?.let { Bandeau("Plus que ${reste(it)} pour agir", Mer.OR) }
        Note(when (geste) {
            null -> "Choisissez une action en bas, puis touchez une zone."
            Geste.BOMBE -> "Elle explosera dans ${p.config.meche} manches. À vous de ne pas être accusé."
            Geste.LEURRE -> "Il a l’air d’une bombe, mais s’éteint tout seul. Le désamorcer coûte 1 point."
            Geste.SCANNER -> "Vous saurez si c’est une bombe ou un leurre, avec deux auteurs possibles."
            Geste.DESAMORCER -> "Retire l’engin le plus proche d’exploser. Gare aux leurres."
            Geste.OBSERVER -> "Vous passez votre tour, sans que personne le sache."
        }, couleur = c.encre)
        Plan(p, vue, montrer, zone.takeIf { geste != Geste.OBSERVER }) { if (geste != Geste.OBSERVER) zone = it }
        Indices(x, p, suspects(x, p), Modifier.fillMaxWidth().heightIn(max = d(500, 240)))
        Carnet(x, p, vue, montrer, basculer)
        Points(x, p, suspects(x, p), Modifier.fillMaxWidth().heightIn(max = d(900, 420)))
    }
}

@Composable
private fun Outil(g: Geste, reste: Int?, possible: Boolean, la: Boolean, modifier: Modifier, clic: () -> Unit) {
    val forme = RoundedCornerShape(d(24, 14))
    Column(
        modifier.heightIn(min = d(130, 72)).alpha(if (possible) 1f else .38f).clip(forme).background(if (la) Mer.CYAN.copy(alpha = .22f) else Mer.ARDOISE).then(if (la) Modifier.border(d(4, 2), Mer.CYAN, forme) else Modifier)
            .clickable(possible, role = Role.RadioButton, onClick = clic).semantics { selected = la }.padding(d(6, 3), d(12, 8)),
        Arrangement.spacedBy(d(6, 3)), Alignment.CenterHorizontally,
    ) {
        Icone(g.icone, d(48, 25), couleur = if (la) Mer.CYAN else c.encre)
        Texte(g.nom, t(24, 11), graisse = 700, lignes = 1)
        Texte(reste?.let { "reste $it" } ?: " ", t(22, 11), couleur = c.discret, lignes = 1)
    }
}

@Composable
private fun ColumnScope.Vote(x: Contexte, p: PartieBombe, vue: VueBombe, attente: Boolean, montrer: Boolean, basculer: () -> Unit) {
    var accuse by rememberSaveable(p.version, p.coup) { mutableStateOf<String?>(null) }
    val noms = suspects(x, p)
    Page(x, {
        Row(horizontalArrangement = Arrangement.spacedBy(d(14, 8))) {
            Bouton("M’abstenir", actif = !attente) { Bombe.agir(x.noeud, p, ActionBombe.Voter(null)) }
            Bouton(if (attente) "Envoi…" else accuse?.let { "Accuser ${BombeApp.nom(x, it)}" } ?: "Choisissez un suspect", Modifier.weight(1f), fort = true, actif = !attente && accuse != null) { Bombe.agir(x.noeud, p, ActionBombe.Voter(accuse)) }
        }
    }) {
        Bandeau("${p.zones[p.enquete!!].nom} a explosé" + (p.finTour?.let { ", ${reste(it)} pour voter" } ?: ""), Mer.FEU)
        Titre("Qui a posé la bombe ?")
        (p.suspects - x.moi.orEmpty()).forEach { id ->
            val la = id == accuse; val j = noms.getValue(id); val forme = RoundedCornerShape(d(26, 16))
            Row(
                Modifier.fillMaxWidth().heightIn(min = d(110, 60)).clip(forme).background(if (la) j.couleur.copy(alpha = .28f) else Mer.ARDOISE).then(if (la) Modifier.border(d(4, 2), j.couleur, forme) else Modifier)
                    .clickable(role = Role.RadioButton) { accuse = id }.semantics { selected = la }.padding(d(22, 12), d(12, 8)),
                Arrangement.spacedBy(d(18, 12)), Alignment.CenterVertically,
            ) { if (id == Bombe.INCONNU) Icone(Geste.LEURRE.icone, d(64, 40), couleur = j.couleur) else Visage(x, id, d(72, 40)); Corps(j.nom, Modifier.weight(1f), graisse = 700); Box(Modifier.size(d(22, 12)).clip(CircleShape).background(j.couleur)) }
        }
        Carnet(x, p, vue, montrer, basculer)
    }
}

/** Ce que ce joueur sait seul : ses scanners, ses pinces et ses points secrets. */
@Composable
private fun Carnet(x: Contexte, p: PartieBombe, vue: VueBombe, montrer: Boolean, basculer: () -> Unit) = Panneau("Votre carnet secret", Modifier.fillMaxWidth()) {
    if (montrer) {
        vue.engins.forEach { Texte("${p.zones[it.zone].nom} : ${if (it.bombe) "votre bombe explose" else "votre leurre s’éteint"} dans ${it.reste} manche${if (it.reste > 1) "s" else ""}", t(28, 14), graisse = 700, couleur = Mer.CYAN) }
        vue.carnet.asReversed().forEach { Texte(note(x, p, it), t(28, 14)) }
        if (vue.engins.isEmpty() && vue.carnet.isEmpty()) Note("Vos découvertes s’inscriront ici.")
        if (vue.discrets != 0) Note("Points secrets, dévoilés à la fin : ${if (vue.discrets > 0) "+" else ""}${vue.discrets}")
    }
    Bouton(if (montrer) "Cacher mon jeu" else "Montrer mon jeu", clic = basculer)
}

private fun note(x: Contexte, p: PartieBombe, n: NoteCarnet): String {
    val moi = x.moi
    val texte = when (n.issue) {
        Issue.SCAN -> if (n.trouvailles.isEmpty()) "rien" else n.trouvailles.joinToString(" ; ") { t -> (if (t.bombe) "une bombe" else "un leurre") + if (t.suspects == listOf(moi)) " à vous" else " de ${enumerer(t.suspects.map { BombeApp.nom(x, it) }, "ou de")}" }
        Issue.DESAMORCEE -> "vous avez désamorcé une bombe"
        Issue.PIEGE -> "vous avez pincé un leurre"
        Issue.RIEN -> "il n’y avait rien à désamorcer"
        Issue.POSE_MANQUEE -> "la zone a sauté avant votre pose, engin gardé"
    }
    return "Manche ${n.manche}, ${p.zones[n.zone].nom} : $texte"
}
