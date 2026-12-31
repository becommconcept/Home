package maison.app.jeux.chessy

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as Fonction
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import maison.app.Bouton
import maison.app.Carte
import maison.app.Contexte
import maison.app.Corps
import maison.app.Decor
import maison.app.Espace
import maison.app.LocalInterieure
import maison.app.LocalTemps
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Visage
import maison.app.VuesMaison
import maison.app.Vide
import maison.app.d
import maison.app.jeux.commun.Bandeau
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.IconesClaires
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.SalleDeJeu
import maison.app.t
import maison.jeux.chessy.Affrontement
import maison.jeux.chessy.Allie
import maison.jeux.chessy.Avatar
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Combattant
import maison.jeux.chessy.Echange
import maison.jeux.chessy.EtatEchange
import maison.jeux.chessy.Heros
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.RoleChessy
import maison.jeux.chessy.Zombie
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role
import maison.socle.Telephone
import maison.socle.versionArbitre

/** Chessy Zombies : chacun fait grandir son héros et défend la maison, sur son téléphone. L'écran central montre où en est le foyer. */
object ChessyApp : ModuleApp {
    override val module = Module(Chessy.TYPE, "Chessy Zombies", Onglet.LOISIRS, Chessy.TYPES)
    override val icone = R.drawable.ic_chessy
    override val logo = R.drawable.logo_chessy
    override val nomCourt = "Zombies"
    override val pleinEcran = true

    /** Rappel des combats du jour, seulement pour qui a joué ces derniers jours. */
    override fun accueil(x: Contexte): Boolean {
        val moi = x.moi?.takeIf { x.role == Role.TELEPHONE } ?: return false
        val h = Chessy.heros(x.docs)[moi] ?: return false
        if (Chessy.echanges(x.docs).values.any { it.attend(moi) }) return true
        return x.aujourdhui.toEpochDay() - h.jour <= 2 && Chessy.mien(x.docs, moi, x.aujourdhui.toEpochDay())!!.let { it.defenses + it.duels > 0 }
    }
    /** Écartée, la tuile ne revient que le lendemain, ou pour un nouvel échange. */
    override fun nouveautes(x: Contexte) = setOf("${x.aujourdhui}") + Chessy.echanges(x.docs).filterValues { it.attend(x.moi) }.keys
    override fun resume(x: Contexte): Pair<String, String> {
        val jour = x.aujourdhui.toEpochDay(); val h = x.moi?.takeIf { x.role == Role.TELEPHONE }?.let { Chessy.mien(x.docs, it, jour) }
            ?: return "Défendre la maison des zombies" to "Niveau du foyer : ${Chessy.foyer(x.docs, jour).niveau}"
        Chessy.echanges(x.docs).values.firstOrNull { it.attend(x.moi) }?.let { return "${x.nom(it.de)} vous propose ${if (it.demande == null) "un cadeau" else "un échange"}" to it.objet.nom(h.role) }
        return "La maison est attaquée" to "${pluriel(h.defenses, "défense")} et ${pluriel(h.duels, "duel")} à jouer"
    }

    @Composable
    override fun Ecran(x: Contexte) = SalleDeJeu {
        IconesClaires()
        Column(Modifier.fillMaxSize().background(Mer.FOND).navigationBarsPadding()) {
            val moi = x.moi
            if (x.role == Role.CENTRAL || moi == null) TableauFoyer(x) else SurTelephone(x, moi)
        }
    }

    /** Combat en cours sur cet appareil. Gardé hors de l'écran : tourner le téléphone ne le perd pas. */
    internal var combat by mutableStateOf<Affrontement?>(null)

    @Composable
    private fun ColumnScope.SurTelephone(x: Contexte, moi: String) {
        val jour = x.aujourdhui.toEpochDay(); val page = LocalInterieure.current
        val h = remember(x.docs, moi, jour) { Chessy.mien(x.docs, moi, jour) }
        val enCours = combat; var incarne by rememberSaveable { mutableStateOf<Avatar?>(null) }
        when {
            enCours != null && h != null -> EcranCombat(x, h, enCours) { combat = null; if (it) page.ouvrir(FICHE) }
            h?.avatar == null && incarne == null -> ChoixAvatar { if (h == null) incarne = it else Chessy.demander(x.noeud, OrdreChessy.Incarner(h.version, jour, it)) }
            h == null || page.id == ROLES -> ChoixRole(x, h, jour, h?.avatar ?: incarne ?: Avatar.GARCON)
            page.id == FICHE -> Fiche(x, h, jour)
            page.id == BOUTIQUE -> Boutique(x, h, jour)
            page.id == TALENTS -> ArbreTalents(x, h, jour)
            page.id == SALON -> Salon(x, h, moi, jour)
            else -> Portail(x, h, moi, jour) { combat = it }
        }
    }

    internal const val FICHE = "heros"
    internal const val BOUTIQUE = "boutique"
    internal const val ROLES = "roles"
    internal const val TALENTS = "talents"
    internal const val SALON = "salon"
}

internal fun pluriel(n: Int, nom: String) = "$n $nom${if (n > 1) "s" else ""}"
internal fun entier(v: Double) = "%,d".format(Locale.FRENCH, Math.round(v))

@DrawableRes
internal fun image(r: RoleChessy, a: Avatar?): Int {
    // Renforts, et héros dont le joueur n'a pas encore choisi : deux de chaque.
    val fille = (a ?: if (r == RoleChessy.TANK || r == RoleChessy.EPEISTE) Avatar.GARCON else Avatar.FILLE) == Avatar.FILLE
    return when (r) {
        RoleChessy.TANK -> if (fille) R.drawable.chessy_tank_fille else R.drawable.chessy_tank_garcon; RoleChessy.EPEISTE -> if (fille) R.drawable.chessy_epeiste_fille else R.drawable.chessy_epeiste_garcon
        RoleChessy.TIREUR -> if (fille) R.drawable.chessy_tireur_fille else R.drawable.chessy_tireur_garcon; RoleChessy.SOIGNEUR -> if (fille) R.drawable.chessy_soigneur_fille else R.drawable.chessy_soigneur_garcon
    }
}
@DrawableRes
internal fun image(c: Combattant, role: RoleChessy? = c.role) = role?.let { image(it, c.avatar) } ?: when (c.zombie!!) {
    Zombie.RODEUR -> R.drawable.chessy_rodeur; Zombie.COUREUR -> R.drawable.chessy_coureur; Zombie.BLINDE -> R.drawable.chessy_blinde
    Zombie.CRACHEUR -> R.drawable.chessy_cracheur; Zombie.HURLEUR -> R.drawable.chessy_hurleur; Zombie.COLOSSE -> R.drawable.chessy_colosse
}

/** Une réponse est attendue de cette personne. */
internal fun Echange.attend(qui: String?) = pour == qui && etat == EtatEchange.PROPOSE

/** Un écran central trop ancien ne valide pas les combats : ils attendent sur le téléphone. */
@Composable
internal fun AvisChessy(x: Contexte) {
    val version = (x.noeud as? Telephone)?.versionCentrale?.collectAsState()?.value
    if (version != null && version < versionArbitre(Chessy.ORDRE)) Bandeau("Installez la même version sur l’écran central : c’est lui qui valide vos gains.", Mer.OR)
    else if (!LocalInterieure.current.relie) Bandeau("Vous pouvez jouer hors de la maison. Vos gains seront validés au retour de la liaison.", Mer.OR)
}

/** La vraie maison, dans le décor du moment, la nuit. */
@Composable
private fun MaisonLaNuit(modifier: Modifier) {
    val assets = LocalContext.current.assets; val ambiance = Decor.ambiance(LocalTemps.current, true)
    val vue by produceState<ImageBitmap?>(null, ambiance) { value = withContext(Dispatchers.IO) { VuesMaison.lire(assets, ambiance, 0) } }
    vue?.let { Image(it, null, modifier, contentScale = ContentScale.Fit) }
}

/** Accueil du jeu sur un téléphone : la maison, ses lieux et les combats du jour. */
@Composable
private fun ColumnScope.Portail(x: Contexte, h: Heros, moi: String, jour: Long, lancer: (Affrontement) -> Unit) {
    val page = LocalInterieure.current; val foyer = remember(x.docs, h) { Chessy.foyer(x.docs, jour, h, moi) }
    val recus = remember(x.docs) { Chessy.echanges(x.docs).values.count { it.attend(moi) } }
    var prepare by rememberSaveable { mutableStateOf("") }
    BarreJeu("Chessy Zombies", "${h.role.nom} niveau ${h.niveau}, foyer niveau ${foyer.niveau}") { Pieces(h.pieces) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp)) {
        AvisChessy(x)
        BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF1C2550))) {
            val haut = maxWidth * .78f
            Box(Modifier.fillMaxWidth().size(maxWidth, haut)) {
                MaisonLaNuit(Modifier.fillMaxSize())
                Image(painterResource(R.drawable.chessy_rodeur), null, Modifier.align(BiasAlignment(.2f, 1f)).size(56.dp))
                Image(painterResource(R.drawable.chessy_coureur), null, Modifier.align(BiasAlignment(-.12f, 1f)).size(56.dp))
                Lieu("Boutique", Modifier.align(BiasAlignment(.45f, -.72f))) { page.ouvrir(ChessyApp.BOUTIQUE) }
                Lieu("Mon héros", Modifier.align(BiasAlignment(-.5f, -.1f))) { page.ouvrir(ChessyApp.FICHE) }
                Lieu(if (h.pointsLibres > 0) "Talents : ${h.pointsLibres}" else "Talents", Modifier.align(BiasAlignment(-.7f, -.66f)), if (h.pointsLibres > 0) Mer.OR else Mer.CYAN) { page.ouvrir(ChessyApp.TALENTS) }
                Lieu(if (recus > 0) "Salon : $recus" else "Salon", Modifier.align(BiasAlignment(-.78f, .44f)), if (recus > 0) Mer.OR else Mer.CYAN) { page.ouvrir(ChessyApp.SALON) }
                Lieu("Arène", Modifier.align(BiasAlignment(.72f, .12f))) { prepare = "arene" }
                Lieu("Portail attaqué", Modifier.align(BiasAlignment(.05f, .58f)), Mer.FEU) { prepare = "defense" }
            }
        }
        Titre("Combats du jour")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Compte("Défenses", h.defenses, Heros.DEFENSES, Modifier.weight(1f)); Compte("Duels", h.duels, Heros.DUELS, Modifier.weight(1f))
        }
        Note("Ces combats rapportent de l’expérience. Ceux que vous manquez se gardent deux jours ; ensuite, vous pouvez jouer sans gain.")
        Titre("Le foyer")
        Classement(x, jour, h, moi)
        Espace(12, 8)
    }
    Bouton("Défendre la maison", Modifier.fillMaxWidth().padding(14.dp, 10.dp), fort = true) { prepare = "defense" }
    if (prepare == "defense") PreparerDefense(x, h, foyer, moi, { prepare = "" }) { prepare = ""; lancer(it) }
    if (prepare == "arene") PreparerDuel(x, h, foyer, moi, { prepare = "" }) { prepare = ""; lancer(it) }
}

@Composable
private fun Lieu(nom: String, modifier: Modifier, fond: Color = Mer.CYAN, clic: () -> Unit) = Box(
    modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Fonction.Button, onClick = clic).padding(vertical = 5.dp).clip(CircleShape).background(fond).padding(14.dp, 9.dp), Alignment.Center,
) { Texte(nom, t(28, 14), graisse = 800, couleur = Mer.FOND, lignes = 1) }

@Composable
internal fun Pieces(n: Int) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(d(26, 15)).clip(CircleShape).background(Mer.OR)); Texte(entier(n.toDouble()), t(34, 17), graisse = 800, lignes = 1)
}

/** `reste` peut dépasser le nombre du jour quand des combats manqués sont en réserve. */
@Composable
private fun Compte(nom: String, reste: Int, parJour: Int, modifier: Modifier) = Carte(modifier, marge = 12.dp) {
    Note(nom); Corps(if (reste == 0) "Tout est joué" else "$reste à jouer", graisse = 800, couleur = if (reste == 0) Mer.PRET else Color.White)
    if (reste > parJour) Note("dont ${reste - parJour} en réserve")
}

/** Héros du foyer, du plus fort au plus faible. */
@Composable
private fun Classement(x: Contexte, jour: Long, mien: Heros? = null, moi: String? = null) {
    val heros = remember(x.docs, mien) { (Chessy.heros(x.docs) + listOfNotNull(if (mien != null && moi != null) moi to mien else null)).filterKeys { x.profil(it) != null }.toList().sortedByDescending { it.second.niveau } }
    Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
        if (heros.isEmpty()) Vide("Aucun héros pour l’instant.")
        heros.forEach { (qui, h) ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
                Visage(x, qui, d(76, 42))
                Column(Modifier.weight(1f)) {
                    Corps("${x.nom(qui)}, niveau ${h.niveau}", graisse = 800)
                    Note("${h.role.nom}, record ${pluriel(h.record, "vague")}, ${pluriel(h.victoires, "duel")} ${if (h.victoires > 1) "gagnés" else "gagné"}" + if (jour - h.jour > 14) ", au repos" else "")
                }
                Image(painterResource(image(h.role, h.avatar)), h.role.nom, Modifier.size(d(110, 56)))
            }
        }
    }
}

/** Écran central : personne n'y joue, tout le monde y voit le foyer avancer. */
@Composable
private fun ColumnScope.TableauFoyer(x: Contexte) {
    val jour = x.aujourdhui.toEpochDay(); val heros = Chessy.heros(x.docs)
    BarreJeu("Chessy Zombies", "Niveau du foyer : ${Chessy.foyer(x.docs, jour).niveau}")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = d(48, 20)), Arrangement.spacedBy(d(28, 14))) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(d(36, 20))).background(Color(0xFF1C2550)), Alignment.BottomCenter) {
            MaisonLaNuit(Modifier.fillMaxWidth())
            Row { listOf(R.drawable.chessy_coureur, R.drawable.chessy_rodeur, R.drawable.chessy_blinde).forEach { Image(painterResource(it), null, Modifier.size(d(150, 60))) } }
        }
        if (heros.isEmpty()) Corps("Des zombies approchent. Créez votre héros depuis votre téléphone : Loisirs, Jeux, Chessy Zombies.")
        else { Titre("Les héros de la maison"); Classement(x, jour); Note("Plus le foyer progresse, plus les zombies sont forts et nombreux. On joue depuis son téléphone : Loisirs, Jeux, Chessy Zombies.") }
        Espace(24, 14)
    }
}

/** Alliés d'une défense : d'abord les héros du foyer, puis des renforts. Tous sont joués par l'application. */
internal fun allies(x: Contexte, h: Heros, moi: String, nombre: Int): List<Allie> {
    val siens = Chessy.heros(x.docs).filterKeys { it != moi && x.profil(it) != null }.map { (qui, a) -> Allie(a.role, x.nom(qui), a.avatar) }.sortedBy { it.role == h.role }
    val renforts = listOf(RoleChessy.TANK, RoleChessy.SOIGNEUR, RoleChessy.TIREUR, RoleChessy.EPEISTE).filter { r -> r != h.role && siens.none { it.role == r } }.map { Allie(it, "${it.nom} en renfort") }
    return (siens + renforts + renforts).take(nombre)
}
