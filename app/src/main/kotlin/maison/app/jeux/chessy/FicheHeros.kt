package maison.app.jeux.chessy

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as Fonction
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import maison.app.Bouton
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.LocalInterieure
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Vide
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.reste
import maison.app.t
import maison.jeux.chessy.Action
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Combattant
import maison.jeux.chessy.Effets
import maison.jeux.chessy.Heros
import maison.jeux.chessy.Objet
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.PlaceObjet
import maison.jeux.chessy.Rarete
import maison.jeux.chessy.StatChessy
import maison.jeux.chessy.competence

/** Teinte de chaque rareté, toujours accompagnée de son nom. */
private fun teinte(r: Rarete) = when (r) { Rarete.COMMUN -> Color(0xFFA3BAD3); Rarete.PEU_COMMUN -> Mer.PRET; Rarete.RARE -> Color(0xFF5BA8FF); Rarete.EPIQUE -> Color(0xFFC79BFF); Rarete.LEGENDAIRE -> Mer.OR }

private fun pourcent(v: Double) = String.format(Locale.FRENCH, "%.1f %%", v)
private fun valeur(c: Combattant, s: StatChessy) = when (s) {
    StatChessy.PV -> c.pvMax; StatChessy.DEGATS -> c.degats; StatChessy.SOIN -> c.soin; StatChessy.CRITIQUE -> c.critique; StatChessy.ESQUIVE -> c.esquive; StatChessy.BLOCAGE -> c.blocage; StatChessy.VITESSE -> c.vitesse
}
private val EN_POURCENT = setOf(StatChessy.CRITIQUE, StatChessy.ESQUIVE, StatChessy.BLOCAGE)
private fun stats(h: Heros) = listOf(StatChessy.PV, h.arme, StatChessy.VITESSE, StatChessy.CRITIQUE, StatChessy.ESQUIVE, StatChessy.BLOCAGE)

/** Ce que change cet objet une fois porté. */
private fun ecart(h: Heros, o: Objet): String {
    val avant = h.combattant("", 1); val apres = h.porter(o).combattant("", 1)
    val l = stats(h).mapNotNull { s ->
        val e = valeur(apres, s) - valeur(avant, s); val fin = s in EN_POURCENT
        if (abs(e) < if (fin) .05 else .5) null else (if (e > 0) "+" else "−") + (if (fin) String.format(Locale.FRENCH, "%.1f", abs(e)) else entier(abs(e))) + " " + if (s == StatChessy.PV) "PV" else s.nom.lowercase()
    }
    return if (l.isEmpty()) "Aucun changement si porté" else "Si porté : ${l.joinToString()}"
}

@Composable
internal fun LigneObjet(h: Heros, o: Objet, comparer: Boolean, modifier: Modifier = Modifier, clic: (() -> Unit)? = null) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mer.COULEURS.carte).border(1.dp, teinte(o.rarete), RoundedCornerShape(14.dp))
        .then(if (clic != null) Modifier.clickable(role = Fonction.Button, onClick = clic) else Modifier).padding(14.dp, 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Corps(o.nom(h.role), graisse = 800)
        Note("${o.rarete.nom}, niveau ${o.niveau}" + if (o.bonus.isEmpty()) "" else ", " + o.bonus.entries.joinToString { "+${it.value} ${it.key.nom.lowercase()}" }, couleur = teinte(o.rarete))
        if (comparer) Note(ecart(h, o))
    }
}

@Composable
private fun CaseStat(h: Heros, c: Combattant, s: StatChessy, modifier: Modifier) {
    val m = h.maitrises.getValue(s)
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Mer.COULEURS.carte).padding(12.dp, 9.dp), Arrangement.spacedBy(3.dp)) {
        Note(s.nom); Texte(valeur(c, s).let { if (s in EN_POURCENT) pourcent(it) else entier(it) }, t(40, 20), graisse = 800, lignes = 1)
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Mer.FOND)) { Box(Modifier.fillMaxWidth((m.xp / m.cout).toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(Mer.CYAN)) }
        Texte("rang ${m.rang}", t(24, 13), couleur = Mer.COULEURS.discret, lignes = 1)
    }
}

private fun quand(ms: Long, maintenant: Long): String {
    val z = java.time.ZoneId.systemDefault(); val j = java.time.Instant.ofEpochMilli(ms).atZone(z).toLocalDate(); val ecart = j.toEpochDay() - java.time.Instant.ofEpochMilli(maintenant).atZone(z).toLocalDate().toEpochDay()
    return if (ecart == 0L) "à ${heure(ms)}" else if (ecart == 1L) "à demain ${heure(ms)}" else "au ${j.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH))}"
}

/** Stats, rôle et compétences. */
@Composable
internal fun ColumnScope.Fiche(x: Contexte, h: Heros, jour: Long) {
    val page = LocalInterieure.current; val c = remember(h) { h.combattant("", 1) }
    BarreJeu("${h.role.nom}, niveau ${h.niveau}", "Record : ${pluriel(h.record, "vague")}") { Pieces(h.pieces) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp)) {
        AvisChessy(x)
        Image(painterResource(image(h.role, h.avatar)), h.role.nom, Modifier.align(Alignment.CenterHorizontally).size(210.dp))
        stats(h).chunked(3).forEach { rang -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { rang.forEach { CaseStat(h, c, it, Modifier.weight(1f)) } } }
        Note("Une stat monte quand on s’en sert en défense, ou quand on la travaille à l’arène.")
        val effets = x.moi?.let { Effets.actifs(x.docs, it, x.maintenant) }.orEmpty()
        if (effets.isNotEmpty()) Titre("Tâches de la maison")
        effets.forEach { e -> Column { Corps(e.tache, graisse = 800); Note(texteEffets(e.stats.associateWith { e.taux }) + if (e.taux > 0) ", jusqu’${quand(e.fin, x.maintenant)}" else ", tâche oubliée hier", couleur = if (e.taux > 0) Mer.PRET else Mer.FEU) } }
        Bouton("Changer de rôle", Modifier.fillMaxWidth()) { page.ouvrir(ChessyApp.ROLES) }
        Bouton(if (h.pointsLibres > 0) "Arbre de talents, ${pluriel(h.pointsLibres, "point")} à placer" else "Arbre de talents", Modifier.fillMaxWidth(), fort = h.pointsLibres > 0) { page.ouvrir(ChessyApp.TALENTS) }
        Titre("Compétences")
        listOf(Action.SIGNATURE, Action.AVANCEE, Action.ULTIME).mapNotNull { competence(h.role, it) }.zip(listOf(true, c.sait(Action.AVANCEE), c.sait(Action.ULTIME))).forEach { (k, sue) -> Column { Corps(k.nom + if (!sue) " (à apprendre)" else "", graisse = 800); Note(k.effet) } }
        Bouton("Ouvrir l’inventaire", Modifier.fillMaxWidth(), fort = true) { page.ouvrir(ChessyApp.INVENTAIRE) }
        Espace(16, 12)
    }
}

/** Galettes, équipement porté et sac. */
@Composable
internal fun ColumnScope.Inventaire(x: Contexte, h: Heros, jour: Long) {
    var touche by remember(h.version) { mutableStateOf<Int?>(null) }
    BarreJeu("Inventaire", "${h.sac.size} dans le sac") { Pieces(h.pieces) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp)) {
        AvisChessy(x)
        val regal = h.galetteA(System.currentTimeMillis())
        if (h.galettes > 0 || regal) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mer.COULEURS.carte).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Image(painterResource(R.drawable.chessy_galette), null, Modifier.size(76.dp))
            Column(Modifier.weight(1f)) { Corps(if (h.galettes > 1) "${h.galettes} galettes des rois" else "Galette des rois", graisse = 800); Note(if (regal) "Toutes vos stats : +10 %, encore ${reste(h.regal)}" else "+10 % à toutes vos stats pendant 10 minutes") }
            if (h.galettes > 0) Bouton("Manger", fort = true, petit = true, actif = !regal) { Chessy.demander(x.noeud, OrdreChessy.Manger(h.version, jour, System.currentTimeMillis())) }
        }
        Titre("Équipement porté")
        PlaceObjet.entries.forEach { p -> h.porte[p]?.let { LigneObjet(h, it, false) } }
        Titre("Sac, ${pluriel(h.sac.size, "objet")}")
        if (h.sac.isEmpty()) Vide("Repoussez des vagues ou partez en expédition pour trouver de l’équipement.")
        h.sac.withIndex().reversed().forEach { (i, o) -> LigneObjet(h, o, true) { touche = i } }
        Espace(16, 12)
    }
    touche?.let { i -> h.sac.getOrNull(i)?.let { o ->
        AlertDialog({ touche = null }, confirmButton = { Bouton("Porter", fort = true) { touche = null; Chessy.demander(x.noeud, OrdreChessy.Equiper(h.version, jour, i)) } },
            dismissButton = { Bouton("Vendre ${entier(o.reprise.toDouble())} pièces") { touche = null; Chessy.demander(x.noeud, OrdreChessy.Vendre(h.version, jour, i)) } },
            title = { Titre(o.nom(h.role)) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Corps("${o.rarete.nom}, niveau ${o.niveau}"); Note(ecart(h, o)); Note("L’objet porté aujourd’hui ira dans votre sac. Pour échanger un objet, passez par « Échange ».") } })
    } }
}

/** Six objets, renouvelés chaque jour. Un achat est porté, ou gardé dans le sac pour l'échanger. */
@Composable
internal fun ColumnScope.Boutique(x: Contexte, h: Heros, jour: Long) {
    BarreJeu("Boutique", "Six objets, renouvelés chaque jour") { Pieces(h.pieces) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp)) {
        AvisChessy(x)
        if (h.boutique.all { it == null }) Vide("Vous avez tout acheté. Revenez demain.")
        h.boutique.forEachIndexed { i, o -> if (o != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LigneObjet(h, o, true)
            Bouton("Acheter et porter, ${entier(o.prix.toDouble())} pièces", Modifier.fillMaxWidth(), actif = h.pieces >= o.prix) { Chessy.demander(x.noeud, OrdreChessy.Acheter(h.version, jour, i)) }
            Bouton("Acheter et garder dans le sac", Modifier.fillMaxWidth(), actif = h.pieces >= o.prix && h.sac.size < Chessy.SAC) { Chessy.demander(x.noeud, OrdreChessy.Acheter(h.version, jour, i, porter = false)) }
        } }
        Note("Quand vous portez un achat, l’ancien objet va dans votre sac. Un objet du sac peut s’échanger avec un autre joueur.")
        Espace(16, 12)
    }
}
