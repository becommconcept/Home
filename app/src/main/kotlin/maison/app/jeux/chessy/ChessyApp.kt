package maison.app.jeux.chessy

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import maison.app.Vide
import maison.app.Visage
import maison.app.VuesMaison
import maison.app.d
import maison.app.jeux.commun.Bandeau
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.IconesClaires
import maison.app.jeux.commun.Mer
import maison.app.jeux.commun.SalleDeJeu
import maison.app.jeux.commun.ToutLEcran
import maison.app.t
import maison.jeux.chessy.Affrontement
import maison.jeux.chessy.Allie
import maison.jeux.chessy.Avatar
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Coffre
import maison.jeux.chessy.Combattant
import maison.jeux.chessy.Echange
import maison.jeux.chessy.EtapePartie
import maison.jeux.chessy.EtatEchange
import maison.jeux.chessy.Heros
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.Parties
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
        h.expedition?.let { return x.maintenant >= it.fin }
        if (Chessy.echanges(x.docs).values.any { it.attend(moi) }) return true
        if (Parties.invitations(x.docs, moi, x.maintenant).isNotEmpty() || Parties.enCours(x.docs, moi, x.maintenant) != null) return true
        return x.aujourdhui.toEpochDay() - h.jour <= 2 && Chessy.mien(x.docs, moi, x.aujourdhui.toEpochDay())!!.let { it.defenses + it.duels > 0 || it.bossLe(x.aujourdhui.toEpochDay()) }
    }
    /** Écartée, la tuile ne revient que le lendemain, ou pour un nouvel échange ou une invitation. */
    override fun nouveautes(x: Contexte) = setOf("${x.aujourdhui}") + Chessy.echanges(x.docs).filterValues { it.attend(x.moi) }.keys + Parties.invitations(x.docs, x.moi, x.maintenant).keys + listOfNotNull(Chessy.heros(x.docs)[x.moi]?.expedition?.let { "coffre ${it.fin}" })
    override fun resume(x: Contexte): Pair<String, String> {
        val jour = x.aujourdhui.toEpochDay(); val h = x.moi?.takeIf { x.role == Role.TELEPHONE }?.let { Chessy.mien(x.docs, it, jour) }
            ?: return "Défendre la maison des zombies" to "Niveau du foyer : ${Chessy.foyer(x.docs, jour).niveau}"
        if (h.expedition != null) return if (x.maintenant >= h.expedition!!.fin) "Votre héros est de retour" to "Il rapporte un coffre à ouvrir" else "Votre héros est en expédition" to "Retour à ${heure(h.expedition!!.fin)}"
        Parties.enCours(x.docs, x.moi, x.maintenant)?.let { return "Un combat vous attend" to it.value.genre.nom }
        Parties.invitations(x.docs, x.moi, x.maintenant).values.firstOrNull()?.let { return "${x.nom(it.hote)} vous invite à jouer" to it.genre.nom }
        Chessy.echanges(x.docs).values.firstOrNull { it.attend(x.moi) }?.let { return "${x.nom(it.de)} vous propose ${if (it.demande == null) "un cadeau" else "un échange"}" to it.objet.nom(h.role) }
        if (h.bossLe(jour)) return "Mme Picazombie attaque la maison" to "Un seul essai aujourd’hui"
        return "La maison est attaquée" to "${pluriel(h.defenses, "défense")} et ${pluriel(h.duels, "duel")} à jouer"
    }

    @Composable
    override fun Ecran(x: Contexte) = SalleDeJeu {
        IconesClaires()
        val moi = x.moi
        if (x.role == Role.CENTRAL || moi == null) Column(Modifier.fillMaxSize().background(Mer.FOND).navigationBarsPadding()) { TableauFoyer(x) }
        else { ToutLEcran(); SurTelephone(x, moi) }
    }

    /** Combat en cours sur cet appareil. Gardé hors de l'écran : tourner le téléphone ne le perd pas. */
    internal var combat by mutableStateOf<Affrontement?>(null)
    /** Renseigné quand ce combat se mène à plusieurs. */
    internal var commun by mutableStateOf<Commun?>(null)
    /** Combat à plusieurs terminé : le héros d'avant, puis celui qui a reçu sa part. */
    internal var bilan by mutableStateOf<Triple<Affrontement, Heros, Heros>?>(null)
    private val reclames = mutableSetOf<String>()

    @Composable
    private fun SurTelephone(x: Contexte, moi: String) {
        val jour = x.aujourdhui.toEpochDay(); val page = LocalInterieure.current
        val h = remember(x.docs, moi, jour) { Chessy.mien(x.docs, moi, jour) }
        val enCours = combat; var incarne by rememberSaveable { mutableStateOf<Avatar?>(null) }
        // Coffre ouvert à l'instant : le héros l'a déjà, il reste à le montrer.
        var coffre by remember { mutableStateOf<Coffre?>(null) }
        // Le jeu a été remis à zéro pendant un combat : il n'y a plus de héros pour le finir.
        LaunchedEffect(h == null) { if (h == null) { combat = null; commun = null; bilan = null } }
        val partie = Parties.enCours(x.docs, moi, x.maintenant)
        // Lancé par l'hôte : le combat s'ouvre chez tout le monde.
        LaunchedEffect(partie?.key, partie?.value?.etape, enCours == null) { if (partie != null && h != null && combat == null && partie.value.etape == EtapePartie.EN_COURS) { bilan = null; commun = Commun(x.noeud, partie.key, moi); combat = partie.value.combat(moi) } }
        // Sa part se prend dès que le combat est fini, même si on l'a quitté avant la fin.
        val finie = Parties.aEncaisser(x.docs, moi).firstOrNull { it !in reclames }
        LaunchedEffect(finie, enCours == null, h == null) {
            if (finie == null || combat != null || h == null) return@LaunchedEffect
            val docs = x.noeud.docs.value; val avant = Chessy.mien(docs, moi, jour) ?: return@LaunchedEffect; val a = Parties.part(docs, finie, moi) ?: return@LaunchedEffect
            val ordre = OrdreChessy.Encaisser(avant.version, jour, finie); val apres = Chessy.appliquer(avant, ordre, moi, docs = docs) ?: return@LaunchedEffect
            reclames += finie; Chessy.demander(x.noeud, ordre); bilan = Triple(a, avant, apres)
        }
        val fini = bilan
        val accueil = h?.avatar != null && enCours == null && fini == null && partie == null && (h.expedition != null && page.id != FOYER || page.id == null)
        if (accueil) { if (h.expedition != null) EnExpedition(x, h, jour) { coffre = it } else Portail(x, h, moi, jour) { combat = it } }
        else Column(Modifier.fillMaxSize().background(Mer.FOND).windowInsetsPadding(WindowInsets.displayCutout).navigationBarsPadding()) {
            when {
                enCours != null && h != null -> EcranCombat(x, h, enCours, commun) { combat = null; commun = null; if (it) page.ouvrir(INVENTAIRE) }
                fini != null -> { val fermer = { equipement: Boolean -> bilan = null; if (equipement) page.ouvrir(INVENTAIRE) }; BackHandler { fermer(false) }; Bilan(fini.first, fini.second, fini.third, fermer) }
                partie != null && h?.avatar != null -> if (partie.value.etape == EtapePartie.INVITATION) PagePartie(x, moi, partie.key, partie.value)
                h?.avatar == null && incarne == null -> ChoixAvatar { if (h == null) incarne = it else Chessy.demander(x.noeud, OrdreChessy.Incarner(h.version, jour, it)) }
                h == null || page.id == ROLES -> ChoixRole(x, h, jour, h?.avatar ?: incarne ?: Avatar.GARCON)
                page.id == FICHE -> Fiche(x, h, jour)
                page.id == BOUTIQUE -> Boutique(x, h, jour)
                page.id == TALENTS -> ArbreTalents(x, h, jour)
                page.id == ECHANGE -> PageEchange(x, h, moi, jour)
                page.id == INVENTAIRE -> Inventaire(x, h, jour)
                else -> PageFoyer(x, h, moi, jour)
            }
        }
        coffre?.let { c -> if (h != null) CoffreOuvert(h, c) { coffre = null } }
    }

    internal const val FICHE = "heros"
    internal const val BOUTIQUE = "boutique"
    internal const val ROLES = "roles"
    internal const val TALENTS = "talents"
    internal const val ECHANGE = "echange"
    internal const val INVENTAIRE = "inventaire"
    internal const val FOYER = "foyer"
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
    Zombie.CRACHEUR -> R.drawable.chessy_cracheur; Zombie.HURLEUR -> R.drawable.chessy_hurleur; Zombie.COLOSSE -> R.drawable.chessy_colosse; Zombie.PICAZOMBIE -> R.drawable.chessy_picazombie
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
internal fun MaisonLaNuit(modifier: Modifier) {
    val assets = LocalContext.current.assets; val ambiance = Decor.ambiance(LocalTemps.current, true)
    val vue by produceState<ImageBitmap?>(null, ambiance) { value = withContext(Dispatchers.IO) { VuesMaison.lire(assets, ambiance, 0) } }
    vue?.let { Image(it, null, modifier, contentScale = ContentScale.Fit) }
}

@Composable
internal fun Pieces(n: Int) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(d(26, 15)).clip(CircleShape).background(Mer.OR)); Texte(entier(n.toDouble()), t(34, 17), graisse = 800, lignes = 1)
}

/** Héros du foyer, du plus fort au plus faible. */
@Composable
internal fun Classement(x: Contexte, jour: Long, mien: Heros? = null, moi: String? = null) {
    val heros = remember(x.docs, mien) { (Chessy.heros(x.docs) + listOfNotNull(if (mien != null && moi != null) moi to mien else null)).filterKeys { x.profil(it) != null }.toList().sortedByDescending { it.second.niveau } }
    Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
        if (heros.isEmpty()) Vide("Aucun héros pour l’instant.")
        heros.forEach { (qui, h) ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
                Visage(x, qui, d(76, 42))
                Column(Modifier.weight(1f)) {
                    Corps("${x.nom(qui)}, niveau ${h.niveau}", graisse = 800)
                    Note("${h.role.nom}, record ${pluriel(h.record, "vague")}, ${pluriel(h.victoires, "duel")} ${if (h.victoires > 1) "gagnés" else "gagné"}" + (if (h.tableaux > 0) ", Mme Picazombie battue ${h.tableaux} fois" else "") + if (h.expedition != null) ", en expédition" else if (jour - h.jour > 14) ", au repos" else "")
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
        else { Titre("Les héros de la maison"); Classement(x, jour); Note("Plus le foyer progresse, plus les zombies sont forts et nombreux. On joue depuis son téléphone : Loisirs, Jeux, Chessy Zombies."); Reinitialiser(x) }
        Espace(24, 14)
    }
}

/** Alliés d'une défense : d'abord les héros du foyer présents à la maison, puis des renforts. Tous sont joués par l'application. */
internal fun allies(x: Contexte, h: Heros, moi: String, nombre: Int): List<Allie> {
    val siens = Chessy.heros(x.docs).filter { (qui, a) -> qui != moi && x.profil(qui) != null && a.expedition == null }.map { (qui, a) -> Allie(a.role, x.nom(qui), a.avatar) }.sortedBy { it.role == h.role }
    val renforts = listOf(RoleChessy.TANK, RoleChessy.SOIGNEUR, RoleChessy.TIREUR, RoleChessy.EPEISTE).filter { r -> r != h.role && siens.none { it.role == r } }.map { Allie(it, "${it.nom} en renfort") }
    return (siens + renforts + renforts).take(nombre)
}
