package maison.app.modules

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Champ
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Icone
import maison.app.ModuleApp
import maison.app.Note
import maison.app.Platine
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.app.duree
import maison.app.image
import maison.app.t
import maison.services.EtatMusique
import maison.services.Musique
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

object MusiqueApp : ModuleApp {
    override val module = Module("musique", "Musique", Onglet.LOISIRS, emptySet())
    override val icone = R.drawable.ic_musique

    override fun accueil(x: Contexte) = Musique.etat(x.docs)?.let { !it.rien && it.lecture } == true

    override fun resume(x: Contexte): Pair<String, String> {
        val e = Musique.etat(x.docs)
        if (e == null || e.rien || e.titre.isEmpty()) return "Rien en lecture" to "Musique de l’écran central"
        return e.titre to listOf(e.artiste, if (e.lecture) "" else "en pause").filter { it.isNotEmpty() }.joinToString(", ")
    }

    @Composable
    override fun Ecran(x: Contexte) {
        val e = Musique.etat(x.docs)
        fun demander(action: String, valeur: Int? = null, texte: String? = null) { Musique.demander(x.noeud, action, System.currentTimeMillis(), valeur, texte) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(24, 14))) {
            when {
                e == null -> Vide("L’écran central n’a pas encore partagé sa musique. Mettez aussi son application à jour.")
                !e.acces -> Autorisation(x)
                e.rien -> {
                    Vide("Aucune musique en cours sur l’écran central. Ouvrez Amazon Music, ou un autre lecteur, et lancez un titre : les commandes apparaissent ici.")
                    Ouvrir(x) { demander(Musique.OUVRIR) }
                    if (e.recherche) Recherche { demander(Musique.CHERCHER, texte = it) }
                }
                else -> {
                    Lecture(x, e, ::demander)
                    if (e.recherche) Recherche { demander(Musique.CHERCHER, texte = it) }
                    Ouvrir(x) { demander(Musique.OUVRIR) }
                }
            }
            Espace(20, 12)
        }
    }

    @Composable
    private fun Ouvrir(x: Contexte, demander: () -> Unit) {
        val contexte = LocalContext.current
        var absent by rememberSaveable { mutableStateOf(false) }
        Bouton(if (x.role == Role.CENTRAL) "Ouvrir Amazon Music" else "Ouvrir Amazon Music sur l’écran central", Modifier.fillMaxWidth(), icone = R.drawable.ic_musique) { if (x.role == Role.CENTRAL) absent = !Platine.ouvrir(contexte) else demander() }
        if (absent) Note("Amazon Music n’est pas installé sur cet appareil.")
    }

    @Composable
    private fun Autorisation(x: Contexte) {
        if (x.role == Role.TELEPHONE) return Vide("À autoriser une fois sur l’écran central : Loisirs, puis Musique.")
        val contexte = LocalContext.current
        Titre("Autoriser la musique")
        Corps("Pour montrer et commander la musique, Android demande un accès aux notifications. L’application ne s’en sert que pour les lecteurs de musique.", graisse = 500)
        Bouton("Ouvrir l’autorisation", Modifier.fillMaxWidth(), fort = true) { Platine.autoriser(contexte) }
        if (Build.VERSION.SDK_INT >= 33) Carte(Modifier.fillMaxWidth()) {
            Corps("Si Android refuse (« Paramètre restreint »)")
            Espace(8, 5)
            Note("1. Ouvrez la fiche de l’application.")
            Note("2. Touchez les trois points en haut à droite, puis « Autoriser les paramètres restreints ».")
            Note("3. Revenez ici et ouvrez de nouveau l’autorisation.")
            Espace(16, 10)
            Bouton("Ouvrir la fiche", Modifier.fillMaxWidth()) { Platine.fiche(contexte) }
        }
    }

    @Composable
    private fun Lecture(x: Contexte, e: EtatMusique, demander: (String, Int?, String?) -> Unit) {
        // Heure de l'écran central et heure du téléphone peuvent différer : l'avancée part de l'arrivée de l'information.
        val recu = remember(e) { if (x.role == Role.CENTRAL) e.quand else System.currentTimeMillis() }
        var maintenant by remember(e) { mutableLongStateOf(recu) }
        LaunchedEffect(e) { while (e.lecture && maison.app.Decor.anime) { maintenant = System.currentTimeMillis(); delay(1_000) } }
        val position = e.copy(quand = recu).avancee(maintenant)
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(14, 8)), Alignment.CenterHorizontally) {
            val photo = image(x.noeud, e.pochette, 480)
            val forme = RoundedCornerShape(d(48, 26))
            if (photo != null) Image(photo, null, Modifier.size(d(520, 230)).clip(forme), contentScale = ContentScale.Crop)
            else Box(Modifier.size(d(520, 230)).clip(forme).background(Brush.linearGradient(listOf(Color(0xFF1D5FA8), Color(0xFF8A4F7D)))), Alignment.Center) { Icone(R.drawable.ic_musique, d(200, 92), couleur = Color.White) }
            Espace(14, 8)
            Texte(e.titre.ifEmpty { "Titre inconnu" }, t(54, 24), graisse = 800, lignes = 2)
            if (e.artiste.isNotEmpty()) Corps(e.artiste)
            Note("${e.appli}, sur l’écran central")
        }
        if (e.duree > 0) Column {
            Box(Modifier.fillMaxWidth().height(d(12, 6)).clip(CircleShape).background(c.trait)) { Box(Modifier.fillMaxHeight().fillMaxWidth(position / e.duree.toFloat()).background(c.info)) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Note(duree(position)); Note(duree(e.duree)) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(40, 24), Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (e.precedent) BoutonRond(R.drawable.ic_precedent, "Titre précédent") { demander(Musique.PRECEDENT, null, null) }
            BoutonRond(if (e.lecture) R.drawable.ic_pause else R.drawable.ic_lire, if (e.lecture) "Pause" else "Lecture", Modifier.size(d(130, 72)), fort = true) { demander(if (e.lecture) Musique.PAUSE else Musique.LIRE, null, null) }
            if (e.suivant) BoutonRond(R.drawable.ic_suivant, "Titre suivant") { demander(Musique.SUIVANT, null, null) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
            BoutonRond(R.drawable.ic_son_moins, "Baisser le volume") { demander(Musique.VOLUME, (e.volume - 10).coerceAtLeast(0), null) }
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(d(12, 6)).clip(CircleShape).background(c.trait)) { Box(Modifier.fillMaxHeight().fillMaxWidth(e.volume / 100f).background(c.encre)) }
                Note("Volume ${e.volume} %")
            }
            BoutonRond(R.drawable.ic_son_plus, "Monter le volume") { demander(Musique.VOLUME, (e.volume + 10).coerceAtMost(100), null) }
        }
    }

    @Composable
    private fun Recherche(chercher: (String) -> Unit) {
        var texte by rememberSaveable { mutableStateOf("") }
        fun lancer() { if (texte.isNotBlank()) chercher(texte.trim()); texte = "" }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(12, 8)), Alignment.CenterVertically) {
            Champ(texte, { texte = it }, "Titre, artiste ou album", Modifier.weight(1f), valider = ::lancer)
            BoutonRond(R.drawable.ic_lire, "Chercher et lire", fort = true, clic = ::lancer)
        }
    }
}
