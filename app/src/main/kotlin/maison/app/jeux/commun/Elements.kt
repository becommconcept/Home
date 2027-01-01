package maison.app.jeux.commun

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Contexte
import maison.app.Corps
import maison.app.LocalInterieure
import maison.app.Maison
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Vide
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.t
import maison.jeux.commun.Etape
import maison.jeux.commun.Seance
import maison.socle.Role
import maison.socle.Telephone
import maison.socle.versionArbitre

/** L'heure et la batterie restent lisibles sur le fond sombre, même si Android est en thème clair. */
@Composable
internal fun IconesClaires() {
    val vue = LocalView.current
    DisposableEffect(vue) {
        val fenetre = (vue.context as? android.app.Activity)?.window ?: return@DisposableEffect onDispose {}
        val barres = WindowCompat.getInsetsController(fenetre, vue); val haut = barres.isAppearanceLightStatusBars; val bas = barres.isAppearanceLightNavigationBars
        barres.isAppearanceLightStatusBars = false; barres.isAppearanceLightNavigationBars = false
        onDispose { barres.isAppearanceLightStatusBars = haut; barres.isAppearanceLightNavigationBars = bas }
    }
}

/** Le jeu prend tout l'écran : les barres d'Android se cachent, et reviennent un instant en glissant depuis un bord. */
@Composable
internal fun ToutLEcran() {
    val vue = LocalView.current
    DisposableEffect(vue) {
        val fenetre = (vue.context as? android.app.Activity)?.window ?: return@DisposableEffect onDispose {}
        val barres = WindowCompat.getInsetsController(fenetre, vue); val avant = barres.systemBarsBehavior
        barres.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; barres.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { barres.show(WindowInsetsCompat.Type.systemBars()); barres.systemBarsBehavior = avant }
    }
}

@Composable
internal fun BarreJeu(titre: String, sousTitre: String?, code: String? = null, retour: Boolean = true, droite: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = d(40, 14), vertical = d(20, 8)), Arrangement.spacedBy(d(20, 10)), Alignment.CenterVertically,
) {
    if (retour) BoutonRond(R.drawable.ic_retour, "Retour", clic = LocalInterieure.current.retour)
    Column(Modifier.weight(1f)) {
        Texte(titre, t(46, 21), Modifier.semantics { heading() }, 800, lignes = 1)
        if (sousTitre != null) Texte(sousTitre, t(28, 14), couleur = c.discret, lignes = 1)
    }
    if (code != null) Mono(code, t(60, 22))
    droite()
}

@Composable
internal fun Bandeau(texte: String, couleur: Color, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(d(28, 14))).background(couleur.copy(alpha = .16f)).padding(d(26, 13), d(18, 10)), Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically,
) { Box(Modifier.size(d(16, 9)).clip(CircleShape).background(couleur)); Corps(texte, Modifier.weight(1f), graisse = 700) }

/** Ce qui empêche une demande d'aboutir : liaison coupée, ou écran central à mettre à jour. */
@Composable
internal fun AvisCentral(x: Contexte) {
    val version = (x.noeud as? Telephone)?.versionCentrale?.collectAsState()?.value
    if (version != null && version < VERSION_JEUX) Bandeau("Installez d’abord la même version sur l’écran central : c’est lui qui arbitre la partie.", Mer.OR)
    else if (!LocalInterieure.current.relie) Bandeau("Écran central injoignable. Votre action partira à la reconnexion.", Mer.OR)
}
private val VERSION_JEUX = JEUX.maxOf { versionArbitre(it.jeu.ordre) }

/** Contenu qui défile, et boutons toujours visibles en bas, sous le pouce. */
@Composable
internal fun ColumnScope.Page(x: Contexte, bas: @Composable ColumnScope.() -> Unit, contenu: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = d(48, 14)), Arrangement.spacedBy(d(20, 10))) { AvisCentral(x); contenu() }
    Column(Modifier.fillMaxWidth().padding(d(48, 14), d(20, 10)), Arrangement.spacedBy(d(14, 8)), content = bas)
}

/** Joueurs et réglages avant le début, sur l'écran central comme sur un téléphone. */
@Composable
internal fun <P : Seance> ColumnScope.Salon(x: Contexte, j: JeuApp<P>, p: P, reglages: @Composable () -> Unit) {
    val central = x.role == Role.CENTRAL; val moi = if (central) null else x.moi.orEmpty(); val attente = j.jeu.enRoute(x.docs, p.id); val large = Modifier.fillMaxWidth()
    Page(x, {
        val jumelle = j.jeu.jumelle(x.docs, p)
        when {
            !central && moi !in p.inscrits -> Bouton(if (p.inscrits.size >= Seance.MAX) "Partie complète" else "Rejoindre", large, fort = true, actif = !attente && p.inscrits.size < Seance.MAX) { j.jeu.rejoindre(x.noeud, p) }
            jumelle != null -> DejaEnCours(jumelle)
            else -> Bouton(if (p.inscrits.size < Seance.MIN && !central) "En attente d’un autre joueur" else "Lancer la partie", large, fort = true, actif = !attente && p.inscrits.size >= Seance.MIN) { j.jeu.lancer(x.noeud, p) }
        }
    }) {
        Titre("Joueurs, ${p.inscrits.size} sur ${Seance.MAX}")
        Inscrits(x, p)
        if (p.inscrits.isEmpty()) Vide("Rejoignez la partie depuis vos téléphones : Loisirs, Jeux, ${j.module.nom}.")
        Titre("Réglages")
        reglages()
    }
}

/** Une seule partie à la fois avec les mêmes joueurs : celle en cours est proposée à la place. */
@Composable
private fun DejaEnCours(p: Seance) {
    val page = LocalInterieure.current
    Note("La partie ${p.code} est déjà en cours avec les mêmes joueurs. Finissez-la ou supprimez-la d’abord.")
    Bouton("Ouvrir la partie ${p.code}", Modifier.fillMaxWidth(), fort = true) { page.ouvrir(p.id) }
}

/** Relance une partie finie, ou ouvre celle que ces joueurs ont déjà en cours. */
@Composable
internal fun <P : Seance> Rejouer(x: Contexte, j: JeuApp<P>, p: P, modifier: Modifier = Modifier) {
    val jumelle = j.jeu.jumelle(x.docs, p); val page = LocalInterieure.current
    if (jumelle != null) Bouton("Partie ${jumelle.code} en cours", modifier, fort = true) { page.ouvrir(jumelle.id) }
    else Bouton("Rejouer", modifier, fort = true, actif = !j.jeu.enRoute(x.docs, p.id)) { j.jeu.recommencer(x.noeud, p) }
}

/** Personnes inscrites, avec leur couleur. `statut` : quelques mots, et une couleur pour les faire ressortir. */
@Composable
internal fun Inscrits(x: Contexte, p: Seance, statut: (String) -> Pair<String, Color?>? = { null }) = Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
    val joueurs = profilsJoueurs(x, p.inscrits)
    p.inscrits.forEach { id ->
        Row(horizontalArrangement = Arrangement.spacedBy(d(18, 12)), verticalAlignment = Alignment.CenterVertically) {
            Visage(x, id, d(72, 42)); Box(Modifier.size(d(22, 12)).clip(CircleShape).background(joueurs.getValue(id).couleur))
            Corps(x.nom(id), Modifier.weight(1f), graisse = 700)
            val s = statut(id)
            if (s != null) Texte(s.first, t(30, 15), graisse = 700, couleur = s.second ?: c.discret)
            else if (p.etape == Etape.SALON && id == p.createur) Note("Créateur")
        }
    }
}

@Composable
internal fun Panneau(titre: String, modifier: Modifier, contenu: @Composable ColumnScope.() -> Unit) =
    Column(modifier.clip(RoundedCornerShape(d(26, 14))).background(Mer.ARDOISE).padding(d(24, 12), d(16, 10)), Arrangement.spacedBy(d(6, 6))) { Note(titre); contenu() }

/** Nom d'un joueur et ce qu'il fait. `serre` : tout sur une ligne, quand l'écran central doit montrer cinq ou six joueurs. */
@Composable
internal fun NomEtat(nom: String, etat: String?, fort: Boolean, serre: Boolean, modifier: Modifier) {
    val couleur = if (fort) Mer.PRET else c.discret
    if (serre) Row(modifier, Arrangement.spacedBy(d(12, 6)), Alignment.CenterVertically) {
        Texte(nom, t(30, 15), graisse = 700, lignes = 1); if (etat != null) Texte(etat, t(22, 12), Modifier.weight(1f), couleur = couleur, lignes = 1)
    } else Column(modifier) { Texte(nom, t(32, 15), graisse = 700, lignes = 1); if (etat != null) Texte(etat, t(24, 12), couleur = couleur, lignes = 1) }
}

/** Un réglage à choisir parmi quelques valeurs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choix(titre: String, valeurs: List<Pair<String, T>>, actuel: T, choisir: (T) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(d(12, 7))) {
    Note(titre)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(d(12, 8)), verticalArrangement = Arrangement.spacedBy(d(12, 8))) { valeurs.forEach { (nom, v) -> Bouton(nom, fort = v == actuel) { choisir(v) } } }
}

/** Minutes et secondes jusqu'à cet instant. */
@Composable
internal fun reste(fin: Long): String {
    fun calcul() = ((fin - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0)
    val s by produceState(calcul(), fin) { while (true) { value = calcul(); delay(500) } }
    return "%d:%02d".format(s / 60, s % 60)
}

/** Le plateau reste affiché tant qu'on joue : la mise en veille reprend une demi-heure après le dernier événement. */
@Composable
internal fun GarderAllume(p: Seance) {
    val contexte = LocalContext.current
    LaunchedEffect(p.version, p.etape, p.coup) {
        val maison = contexte.applicationContext as? Maison ?: return@LaunchedEffect
        if (p.etape == Etape.EN_COURS) repeat(60) { maison.toucher(); delay(30_000) } else maison.toucher()
    }
}
