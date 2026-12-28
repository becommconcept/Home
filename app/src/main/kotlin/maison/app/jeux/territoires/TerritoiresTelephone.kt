package maison.app.jeux.territoires

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Contexte
import maison.app.Corps
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.d
import maison.app.jeux.commun.ActionsPartie
import maison.app.jeux.commun.Bandeau
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.BoutonSon
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.Mono
import maison.app.jeux.commun.Page
import maison.app.jeux.commun.Ponctuer
import maison.app.jeux.commun.ProfilJoueur
import maison.app.jeux.commun.Salon
import maison.app.jeux.commun.SonJeu
import maison.app.jeux.commun.profilsJoueurs
import maison.app.jeux.commun.rememberSon
import maison.app.jeux.commun.reste
import maison.app.t
import maison.jeux.commun.Etape
import maison.jeux.territoires.ActionTerritoires
import maison.jeux.territoires.OrdreTroupes
import maison.jeux.territoires.PartieTerritoires
import maison.jeux.territoires.PhaseTerritoires
import maison.jeux.territoires.PlanTerritoires
import maison.jeux.territoires.Territoires
import maison.socle.json

/** Téléphone (PlayerScreen) : la carte se touche, et tout ce qui valide est en bas, sous le pouce. */
@Composable
internal fun ColumnScope.PosteDeCommandement(x: Contexte, p: PartieTerritoires) {
    val moi = x.moi.orEmpty(); val son = rememberSon()
    Ponctuer(p, son) { if (!p.joue(moi)) null else when (p.phase) { PhaseTerritoires.ORDRES -> SonJeu.TOUR; PhaseTerritoires.RESOLUTION -> SonJeu.ASSAUT; PhaseTerritoires.FINIE -> SonJeu.VICTOIRE; else -> null } }
    BarreJeu("Territoires", sousTitre(p), p.code) { if (p.etape != Etape.SALON) BoutonSon(son); ActionsPartie(x, TerritoiresApp, p) }
    if (p.etape == Etape.SALON) return Salon(x, TerritoiresApp, p) { TerritoiresApp.Reglages(x, p) }
    val joueurs = profilsJoueurs(x, p.inscrits); val attente = Territoires.enRoute(x.docs, p.id)
    val donne = remember(x.docs) { Territoires.vue(x.docs, p, moi)?.plan }
    val a = marche(p); val enMarche = enMarche(p, a)
    when {
        p.phase != PhaseTerritoires.ORDRES || !p.joue(moi) -> Page(x, {
            if (p.phase == PhaseTerritoires.FINIE && moi in p.inscrits) Bouton("Rejouer", Modifier.fillMaxWidth(), fort = true, actif = !attente) { Territoires.recommencer(x.noeud, p) }
            else if (p.phase == PhaseTerritoires.RESOLUTION && p.dirige(moi)) Bouton("Tour suivant", Modifier.fillMaxWidth(), actif = !attente) { Territoires.passer(x.noeud, p) }
            else Note(if (p.joue(moi)) "Le tour suivant va commencer." else "Vous regardez cette partie.")
        }) {
            Bandeau(if (enMarche) "Les troupes sont en marche" else TerritoiresApp.etat(x, p), Mer.CYAN)
            CarteAnimee(p, joueurs, a, Modifier.fillMaxWidth())
            if (moi in p.inscrits) Recit(x, p, joueurs, enMarche, Modifier.fillMaxWidth().heightIn(max = d(500, 200)), moi)
            Scores(if (enMarche) avant(p) else p, joueurs, Modifier.fillMaxWidth().heightIn(max = d(900, 420)))
        }
        moi in p.prets || donne != null -> Donnes(x, p, joueurs, donne ?: PlanTerritoires(), attente)
        p.elimine(moi) -> Soutien(x, p, joueurs, attente)
        else -> Ordres(x, p, joueurs, attente)
    }
}

/** Ordres déjà envoyés, que l'on peut reprendre tant que le tour n'est pas joué. */
@Composable
private fun ColumnScope.Donnes(x: Contexte, p: PartieTerritoires, joueurs: Map<String, ProfilJoueur>, plan: PlanTerritoires, attente: Boolean) = Page(x, {
    Bouton("Modifier mes ordres", Modifier.fillMaxWidth(), actif = !attente) { Territoires.agir(x.noeud, p, ActionTerritoires.Reprendre) }
}) {
    Bandeau("Ordres donnés. ${TerritoiresApp.etat(x, p)}" + (p.finTour?.let { ", ${reste(it)}" } ?: ""), Mer.PRET)
    CarteTerritoires(p.secteurs, joueurs, Modifier.fillMaxWidth(), choisi = plan.soutien, ajouts = plan.renforts, fleches = fleches(plan, joueurs[x.moi]?.couleur))
    Scores(p, joueurs, Modifier.fillMaxWidth().heightIn(max = d(900, 420)))
}

private fun fleches(plan: PlanTerritoires, couleur: Color?) = plan.ordres.map { Fleche(it.de, it.vers, it.troupes, couleur ?: Mer.CYAN) }

@Composable
private fun ColumnScope.Soutien(x: Contexte, p: PartieTerritoires, joueurs: Map<String, ProfilJoueur>, attente: Boolean) {
    var choisi by rememberSaveable(p.version, p.tour) { mutableStateOf<Int?>(null) }
    Page(x, {
        Bouton(choisi?.let { "Soutenir ${p.secteurs[it].nom}" } ?: "Touchez un secteur à soutenir", Modifier.fillMaxWidth(), fort = true, actif = !attente && choisi != null) { Territoires.agir(x.noeud, p, ActionTerritoires.Valider(PlanTerritoires(soutien = choisi))) }
    }) {
        Bandeau("Vous n’avez plus de secteur, mais votre soutien compte : ${Territoires.SOUTIEN} troupes par tour pour le joueur de votre choix.", Mer.OR)
        CarteTerritoires(p.secteurs, joueurs, Modifier.fillMaxWidth(), choisi) { if (p.secteurs[it].maitre != null) choisi = it }
        Scores(p, joueurs, Modifier.fillMaxWidth().heightIn(max = d(900, 420)))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Ordres(x: Contexte, p: PartieTerritoires, joueurs: Map<String, ProfilJoueur>, attente: Boolean) {
    val moi = x.moi.orEmpty(); val couleur = joueurs[moi]?.couleur ?: Mer.CYAN; val dus = p.renforts(moi)
    // Le brouillon survit à la mise en veille du téléphone ; il repart de zéro à chaque tour.
    var brouillon by rememberSaveable(p.version, p.tour) { mutableStateOf(json.encodeToString(PlanTerritoires())) }
    val plan = remember(brouillon) { json.decodeFromString<PlanTerritoires>(brouillon) }
    var deplacer by rememberSaveable(p.version, p.tour) { mutableStateOf(false) }
    var de by rememberSaveable(p.version, p.tour) { mutableStateOf<Int?>(null) }
    var vers by rememberSaveable(p.version, p.tour) { mutableStateOf<Int?>(null) }
    val places = plan.renforts.values.sum(); val restants = dus - places

    /** Troupes qui peuvent encore quitter ce secteur, sans compter l'ordre `sauf`. */
    fun libres(s: Int, q: PlanTerritoires = plan, sauf: Int? = null) = p.secteurs[s].troupes + (q.renforts[s] ?: 0) - 1 - q.ordres.filter { it.de == s && it.vers != sauf }.sumOf { it.troupes }
    fun changer(q: PlanTerritoires) { brouillon = json.encodeToString(q) }
    fun renforcer(s: Int, n: Int) {
        val total = (plan.renforts[s] ?: 0) + n; val q = plan.copy(renforts = if (total > 0) plan.renforts + (s to total) else plan.renforts - s)
        // Un renfort retiré peut manquer à un ordre : les ordres de ce secteur sont alors annulés.
        changer(if (libres(s, q) < 0) q.copy(ordres = q.ordres.filter { it.de != s }) else q)
        if (n > 0 && restants == 1) deplacer = true
    }
    fun ordonner(a: Int, b: Int, n: Int) {
        val o = OrdreTroupes(a, b, n); val place = plan.ordres.indexOfFirst { it.de == a && it.vers == b }
        changer(plan.copy(ordres = when { n <= 0 -> plan.ordres.filterIndexed { i, _ -> i != place }; place < 0 -> plan.ordres + o; else -> plan.ordres.toMutableList().also { it[place] = o } }))
        if (n <= 0) vers = null
    }
    val choisi = plan.ordres.find { it.de == de && it.vers == vers }
    val cibles = if (deplacer && de != null && (libres(de!!) > 0 && plan.ordres.size < Territoires.ORDRES)) p.secteurs[de!!].voisins.toSet() else emptySet()

    Page(x, {
        if (choisi != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
            val max = libres(choisi.de, sauf = choisi.vers)
            BoutonRond(R.drawable.ic_un_de_moins, "Une troupe de moins") { if (choisi.troupes > 1) ordonner(choisi.de, choisi.vers, choisi.troupes - 1) }
            Texte("${choisi.troupes}", t(48, 26), graisse = 800)
            BoutonRond(R.drawable.ic_plus, "Une troupe de plus") { if (choisi.troupes < max) ordonner(choisi.de, choisi.vers, choisi.troupes + 1) }
            Corps(if (p.secteurs[choisi.vers].maitre == moi) "vers ${p.secteurs[choisi.vers].nom}" else "attaquent ${p.secteurs[choisi.vers].nom}", Modifier.weight(1f))
            BoutonRond(R.drawable.ic_corbeille, "Annuler cet ordre") { ordonner(choisi.de, choisi.vers, 0) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(d(14, 8))) {
            Etape("Renforts", "$places sur $dus", !deplacer, Modifier.weight(1f)) { deplacer = false; de = null; vers = null }
            Etape("Ordres", "${plan.ordres.size} sur ${Territoires.ORDRES}", deplacer, Modifier.weight(1f)) { deplacer = true }
        }
        Bouton(if (attente) "Envoi…" else if (restants > 0) "Encore $restants renfort${if (restants > 1) "s" else ""} à placer" else if (plan.ordres.isEmpty()) "Valider sans déplacer de troupe" else "Valider mes ordres", Modifier.fillMaxWidth(), fort = true, actif = !attente && restants == 0) {
            Territoires.agir(x.noeud, p, ActionTerritoires.Valider(plan))
        }
    }) {
        p.finTour?.let { Bandeau("Plus que ${reste(it)} pour donner vos ordres", Mer.OR) }
        Note(when {
            !deplacer && restants > 0 -> "Touchez vos secteurs pour y placer vos renforts."
            !deplacer -> "Tous vos renforts sont placés."
            de == null -> "Touchez un de vos secteurs, puis sa destination."
            choisi != null -> "Réglez le nombre de troupes en bas."
            cibles.isEmpty() -> if (plan.ordres.size >= Territoires.ORDRES) "Vos ${Territoires.ORDRES} ordres sont donnés." else "Une troupe doit rester ici. Choisissez un autre secteur."
            else -> "Où vont les troupes de ${p.secteurs[de!!].nom} ?"
        })
        CarteTerritoires(p.secteurs, joueurs, Modifier.fillMaxWidth(), de, cibles - setOfNotNull(vers), plan.renforts, fleches(plan, couleur)) { s ->
            val sien = p.secteurs[s].maitre == moi
            when {
                !deplacer -> if (sien && restants > 0) renforcer(s, 1)
                // Toucher de nouveau la source la relâche.
                s == de -> { de = null; vers = null }
                vers == null && s in cibles -> { if (plan.ordres.none { it.de == de && it.vers == s }) ordonner(de!!, s, libres(de!!)); vers = s }
                sien -> { de = s; vers = null }
            }
        }
        if (!deplacer) FlowRow(horizontalArrangement = Arrangement.spacedBy(d(12, 8)), verticalArrangement = Arrangement.spacedBy(d(12, 8))) {
            plan.renforts.forEach { (s, n) -> Bouton("${p.secteurs[s].nom} +$n", icone = R.drawable.ic_un_de_moins) { renforcer(s, -1) } }
        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(d(12, 8)), verticalArrangement = Arrangement.spacedBy(d(12, 8))) {
            plan.ordres.forEach { o -> Bouton("${o.troupes} : ${p.secteurs[o.de].nom} vers ${p.secteurs[o.vers].nom}", fort = o == choisi) { de = o.de; vers = o.vers } }
        }
        Scores(p, joueurs, Modifier.fillMaxWidth().heightIn(max = d(900, 420)))
    }
}

/** Une des deux étapes du tour, avec son avancement. */
@Composable
private fun Etape(nom: String, detail: String, la: Boolean, modifier: Modifier, clic: () -> Unit) = Row(
    modifier.heightIn(min = d(84, 48)).clip(RoundedCornerShape(d(24, 14))).background(if (la) Mer.CYAN.copy(alpha = .2f) else Mer.ARDOISE)
        .then(if (la) Modifier.border(d(3, 2), Mer.CYAN, RoundedCornerShape(d(24, 14))) else Modifier).clickable(role = Role.Tab, onClick = clic).padding(horizontal = d(24, 14)),
    Arrangement.SpaceBetween, Alignment.CenterVertically,
) { Corps(nom, graisse = 700); Mono(detail, t(28, 13)) }
