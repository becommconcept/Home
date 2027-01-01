package maison.app.jeux.chessy

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as Fonction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.ChoixAdmin
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Decor
import maison.app.Espace
import maison.app.Icone
import maison.app.LocalInterieure
import maison.app.LocalTemps
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.jeux.commun.Bandeau
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.reste
import maison.app.t
import maison.jeux.chessy.Affrontement
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Coffre
import maison.jeux.chessy.Effets
import maison.jeux.chessy.Parties
import maison.jeux.chessy.StatChessy
import maison.jeux.chessy.Heros
import maison.jeux.chessy.OrdreChessy
import maison.socle.Role

/** Décor de l'accueil du jeu : il remplit tout l'écran, avec la vraie maison au milieu. `poser` place un élément sur la maison, en parts de son image. */
@Composable
private fun SurLaMaison(contenu: @Composable BoxScope.(poser: (Float, Float) -> Modifier) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().background(Mer.FOND)) {
    Image(painterResource(Decor.paysage(LocalTemps.current, true, false)), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    // Plus large que l'écran : les bords du terrain dépassent, la maison se voit en grand.
    val large = min(maxWidth * 1.6f, maxHeight * .8f); val haut = large * (1140f / 1620f)
    val gauche = maxWidth / 2 - large * .53f; val sommet = (maxHeight - haut) * .42f
    MaisonLaNuit(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(gauche, sommet).requiredSize(large, haut))
    val bord = maxWidth
    contenu { x, y -> Modifier.layout { m, c ->
        val p = m.measure(c.copy(minWidth = 0, minHeight = 0)); val marge = 8.dp.roundToPx()
        layout(c.maxWidth, c.maxHeight) { p.place(((gauche + large * x).roundToPx() - p.width / 2).coerceIn(marge, maxOf(marge, bord.roundToPx() - p.width - marge)), (sommet + haut * y).roundToPx() - p.height / 2) }
    } }
}

@Composable
private fun Lieu(nom: String, modifier: Modifier, fond: Color = Mer.CYAN, clic: () -> Unit) = Box(
    modifier.heightIn(min = 48.dp).clickable(role = Fonction.Button, onClick = clic).padding(vertical = 5.dp).clip(CircleShape).background(fond).padding(13.dp, 8.dp), Alignment.Center,
) { Texte(nom, t(28, 14), graisse = 800, couleur = Mer.FOND, lignes = 1) }

/** Une icône du coin, son nom dessous. `nombre` : ce qui attend, en pastille. */
@Composable
private fun Coin(@DrawableRes icone: Int, nom: String, nombre: Int = 0, clic: () -> Unit) = Column(Modifier.width(70.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Fonction.Button, onClick = clic).padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Mer.ARDOISE.copy(alpha = .94f)).border(1.5.dp, Mer.CYAN, CircleShape), Alignment.Center) { Icone(icone, 24.dp, null, Color.White) }
        if (nombre > 0) Box(Modifier.align(Alignment.TopEnd).offset(5.dp, (-3).dp).size(20.dp).clip(CircleShape).background(Mer.OR), Alignment.Center) { Texte("$nombre", t(24, 12), graisse = 800, couleur = Mer.FOND, lignes = 1) }
    }
    Texte(nom, t(24, 12), graisse = 700, lignes = 1)
}

@Composable
private fun Sortir() { val page = LocalInterieure.current; Column(Modifier.width(70.dp).padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) { BoutonRond(R.drawable.ic_fermer, "Quitter le jeu", fond = Mer.FEU, clic = page.retour); Texte("Quitter", t(24, 12), graisse = 700, lignes = 1) } }

@Composable
private fun BoxScope.Etat(x: Contexte, h: Heros, sous: String) = Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Mer.FOND.copy(alpha = .9f), Color.Transparent))).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(16.dp, 12.dp, 16.dp, 24.dp), Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Texte("${h.role.nom}, niveau ${h.niveau}", t(40, 20), graisse = 800, lignes = 1); Note(sous, couleur = Color.White) }
        Pieces(h.pieces)
    }
    if (h.galetteA(System.currentTimeMillis())) Bandeau("Galette des rois : +10 % partout, encore ${reste(h.regal)}", Mer.OR)
    // Du plus proche de sa fin au plus lointain. Le détail est dans « Mon héros ».
    x.moi?.let { Effets.de(x.docs, it, x.maintenant) }?.takeIf { it.isNotEmpty() }?.let { e -> Bandeau("Tâches de la maison : ${texteEffets(e)}", if (e.values.any { it < 0 }) Mer.FEU else Mer.PRET) }
    AvisChessy(x)
}

/** « +10 % partout », ou stat par stat quand elles diffèrent. */
internal fun texteEffets(e: Map<StatChessy, Double>): String = e.entries.groupBy({ it.value }, { it.key }).entries.sortedByDescending { it.key }.joinToString { (v, l) -> "${if (v > 0) "+" else "−"}${Math.round(kotlin.math.abs(v) * 100)} % " + if (l.size == StatChessy.entries.size) "partout" else l.joinToString(" et ") { if (it == StatChessy.PV) "PV" else it.nom.lowercase() } }

/** Accueil du jeu sur un téléphone, sur tout l'écran : les lieux sur la maison, le reste en petites icônes en bas à droite. */
@Composable
internal fun Portail(x: Contexte, h: Heros, moi: String, jour: Long, lancer: (Affrontement) -> Unit) {
    val page = LocalInterieure.current; val foyer = remember(x.docs, h) { Chessy.foyer(x.docs, jour, h, moi) }
    val recus = remember(x.docs) { Chessy.echanges(x.docs).values.count { it.attend(moi) } }; val boss = h.bossLe(jour)
    var prepare by rememberSaveable { mutableStateOf("") }
    SurLaMaison { poser ->
        Image(painterResource(image(h.role, h.avatar)), null, poser(.49f, .66f).size(74.dp))
        Image(painterResource(R.drawable.chessy_rodeur), null, poser(.62f, .86f).size(66.dp)); Image(painterResource(R.drawable.chessy_coureur), null, poser(.43f, .9f).size(66.dp))
        if (boss) {
            Image(painterResource(R.drawable.chessy_picazombie), null, poser(.33f, .6f).size(128.dp).clickable(onClickLabel = "Affronter", role = Fonction.Button) { prepare = "boss" })
            Lieu("Mme Picazombie", poser(.33f, .77f), Mer.OR) { prepare = "boss" }
        }
        Lieu("Expédition", poser(.8f, .68f)) { prepare = "expedition" }
        Lieu("Portail attaqué", poser(.53f, .98f), Mer.FEU) { prepare = "defense" }
        Etat(x, h, "${combien(h.defenses, "défense")}, ${combien(h.duels, "duel")} à jouer")
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(14.dp, 10.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
            Bouton("Défendre", Modifier.weight(1f), fort = true) { prepare = "defense" }
            Column(horizontalAlignment = Alignment.End) {
                Row { Coin(R.drawable.ic_boutique, "Boutique") { page.ouvrir(ChessyApp.BOUTIQUE) }; Coin(R.drawable.ic_heros, "Mon héros") { page.ouvrir(ChessyApp.FICHE) }; Coin(R.drawable.ic_arene, "Arène", h.duels) { prepare = "arene" } }
                Row { Coin(R.drawable.ic_talents, "Talents", h.pointsLibres) { page.ouvrir(ChessyApp.TALENTS) }; Coin(R.drawable.ic_inventaire, "Inventaire", h.galettes) { page.ouvrir(ChessyApp.INVENTAIRE) }; Coin(R.drawable.ic_echange, "Échange", recus) { page.ouvrir(ChessyApp.ECHANGE) } }
                Row { Coin(R.drawable.ic_famille, "Foyer") { page.ouvrir(ChessyApp.FOYER) }; Sortir() }
            }
        }
    }
    val fermer = { prepare = "" }; val partir = { a: Affrontement -> prepare = ""; lancer(a) }
    when (prepare) {
        "defense" -> PreparerDefense(x, h, foyer, moi, fermer, partir); "arene" -> PreparerDuel(x, h, foyer, moi, fermer, partir)
        "boss" -> if (boss) PreparerBoss(x, h, foyer, moi, fermer, partir); "expedition" -> PreparerExpedition(x, h, jour, fermer)
    }
    // Invitation fermée sans répondre : elle ne revient qu'à la prochaine ouverture du jeu.
    var vue by remember { mutableStateOf(emptySet<String>()) }
    Parties.invitations(x.docs, moi, x.maintenant).entries.firstOrNull { it.key !in vue }?.let { (id, p) -> Invitation(x, h, jour, id, p) { vue = vue + id } }
}

private fun combien(n: Int, nom: String) = if (n == 0) "aucun${if (nom == "défense") "e" else ""} $nom" else pluriel(n, nom)
internal fun heure(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))

/** Le héros est dehors : rien à faire que d'attendre, puis ouvrir le coffre. */
@Composable
internal fun EnExpedition(x: Contexte, h: Heros, jour: Long, ouvrir: (Coffre) -> Unit) {
    val fin = h.expedition!!.fin; val minutes = ((fin - x.maintenant + 59_999) / 60_000).coerceAtLeast(0); val page = LocalInterieure.current
    SurLaMaison {
        Column(Modifier.align(BiasAlignment(0f, -.1f)).padding(28.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Mer.FOND.copy(alpha = .9f)).padding(20.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            if (minutes == 0L) {
                Titre("Votre héros est de retour"); Image(painterResource(R.drawable.chessy_coffre), null, Modifier.size(190.dp))
                Bouton("Ouvrir le coffre", Modifier.fillMaxWidth(), fort = true) { val c = Chessy.coffre(h, jour); Chessy.demander(x.noeud, OrdreChessy.Ouvrir(h.version, jour, x.maintenant)); ouvrir(c) }
            } else {
                Titre("En expédition"); Image(painterResource(image(h.role, h.avatar)), null, Modifier.size(170.dp))
                Texte(if (minutes >= 60) "${minutes / 60} h ${"%02d".format(minutes % 60)}" else "$minutes min", t(64, 34), graisse = 800, couleur = Mer.OR, lignes = 1)
                Corps("Retour à ${heure(fin)}, avec un coffre."); Note("D’ici là, votre héros ne peut ni se battre, ni acheter, ni échanger.")
            }
        }
        Etat(x, h, if (minutes == 0L) "De retour à la maison" else "Parti de la maison")
        Row(Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(14.dp, 10.dp)) { Coin(R.drawable.ic_famille, "Foyer") { page.ouvrir(ChessyApp.FOYER) }; Sortir() }
    }
}

@Composable
internal fun CoffreOuvert(h: Heros, c: Coffre, fermer: () -> Unit) = AlertDialog(fermer, confirmButton = { Bouton("Merci", fort = true, clic = fermer) }, title = { Titre("Dans le coffre") }, text = {
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Image(painterResource(if (c.galette) R.drawable.chessy_galette else R.drawable.chessy_coffre), null, Modifier.size(140.dp))
        if (c.galette) Corps("Une galette des rois ! Mangez-la dans l’inventaire, juste avant un combat.", graisse = 800)
        LigneObjet(h, c.objet, false); Corps("+${entier(c.pieces.toDouble())} pièces")
        Note("L’objet est rangé dans l’inventaire.")
    }
})

/** Héros du foyer, et remise à zéro pour un administrateur. */
@Composable
internal fun ColumnScope.PageFoyer(x: Contexte, h: Heros, moi: String, jour: Long) {
    BarreJeu("Le foyer", "Niveau ${Chessy.foyer(x.docs, jour, h, moi).niveau}")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(14.dp)) {
        Classement(x, jour, h, moi)
        Note("Chaque jour, trois défenses et deux duels rapportent de l’expérience. Ceux que vous manquez se gardent deux jours ; ensuite, vous pouvez jouer sans gain.")
        if (x.configure) Reinitialiser(x)
        Espace(16, 12)
    }
}

/** Sur l'écran central, commun à tous, un administrateur se désigne d'abord. */
@Composable
internal fun Reinitialiser(x: Contexte) {
    var etape by rememberSaveable { mutableIntStateOf(0) }; val relie = LocalInterieure.current.relie || x.role == Role.CENTRAL
    Bouton("Réinitialiser le jeu", Modifier.fillMaxWidth(), actif = relie) { etape = if (x.configure) 2 else 1 }
    if (!relie) Note("Il faut être relié à l’écran central.")
    if (etape == 1) AlertDialog({ etape = 0 }, confirmButton = { Bouton("Annuler") { etape = 0 } }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { ChoixAdmin(x) { etape = 2 } } })
    if (etape == 2) Confirmer("Réinitialiser le jeu ?", "Tous les héros du foyer sont effacés, avec leurs niveaux, talents, équipements, pièces et échanges. Chacun recommencera au début. C’est définitif.", "Tout effacer", { etape = 0 }) {
        Chessy.demander(x.noeud, OrdreChessy.Reinitialiser(jour = x.aujourdhui.toEpochDay()))
    }
}
