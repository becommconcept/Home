package maison.app.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.absoluteValue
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
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Trait
import maison.app.Vide
import maison.app.Visage
import maison.app.d
import maison.app.t
import maison.regles.Films
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.ecrire
import maison.socle.supprimer

@OptIn(ExperimentalLayoutApi::class)
object FilmsApp : ModuleApp {
    override val module = Module("films", "Films et séries", Onglet.LOISIRS, setOf(Films.TYPE, Films.ENVIE))
    override val icone = R.drawable.ic_film

    override fun accueil(x: Contexte) = Films.aVoir(x.docs).isNotEmpty()

    private fun envies(n: Int) = when (n) { 0 -> "Personne ne l’a demandé"; 1 -> "1 envie"; else -> "$n envies" }

    override fun resume(x: Contexte): Pair<String, String> {
        val liste = Films.aVoir(x.docs)
        val t = liste.firstOrNull() ?: return "Rien à voir ensemble" to "Proposer un titre"
        return t.doc.texte("titre") to envies(t.envies.size) + if (liste.size == 1) "" else ", ${liste.size} titres dans la liste"
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var titre by rememberSaveable { mutableStateOf("") }
        var serie by rememberSaveable { mutableStateOf(false) }
        var qui by rememberSaveable { mutableStateOf<String?>(null) }
        var options by rememberSaveable { mutableStateOf<String?>(null) }
        var vus by rememberSaveable { mutableStateOf(false) }
        val liste = Films.aVoir(x.docs)
        val deja = Films.vus(x.docs)
        fun proposer() { if (titre.isNotBlank()) Films.proposer(x.noeud, titre, serie, x.moi, System.currentTimeMillis()); titre = "" }
        val espace = Arrangement.spacedBy(d(12, 8))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(18, 10))) {
            Row(horizontalArrangement = espace, verticalAlignment = Alignment.CenterVertically) {
                Champ(titre, { titre = it }, "Proposer un titre", Modifier.weight(1f), valider = ::proposer)
                BoutonRond(R.drawable.ic_plus, "Proposer", fort = true, clic = ::proposer)
            }
            Row(horizontalArrangement = espace) {
                Bouton("Film", Modifier.weight(1f), fort = !serie) { serie = false }
                Bouton("Série", Modifier.weight(1f), fort = serie) { serie = true }
            }
            Espace(8, 4)
            if (liste.isEmpty()) Vide("Ajoutez un film ou une série à regarder ensemble. Le titre le plus demandé passe en tête.")
            liste.forEach { t ->
                Carte(Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(d(24, 14)), verticalAlignment = Alignment.CenterVertically) {
                        Affiche(t)
                        Column(Modifier.weight(1f)) {
                            Texte(t.doc.texte("titre"), t(38, 18), graisse = 800)
                            Note(if (t.serie) "Série, saison ${t.saison}, épisode ${t.episode}" else "Film")
                            Espace(8, 5)
                            if (t.envies.isEmpty()) Note(envies(0))
                            else FlowRow(horizontalArrangement = Arrangement.spacedBy(d(8, 5)), verticalArrangement = Arrangement.spacedBy(d(8, 5))) { t.envies.forEach { Visage(x, it, d(60, 32)) } }
                        }
                        BoutonRond(R.drawable.ic_crayon, "Autres choix pour ${t.doc.texte("titre")}") { options = t.doc.id }
                    }
                    Espace(18, 10)
                    val envie = x.moi != null && x.moi in t.envies
                    Row(horizontalArrangement = espace) {
                        Bouton("J’ai envie", Modifier.weight(1f), fort = envie, icone = R.drawable.ic_coeur) { if (x.moi == null) qui = t.doc.id else Films.envie(x.noeud, t.doc.id, x.moi, !envie) }
                        Bouton(if (t.serie) "Épisode vu" else "Vu", Modifier.weight(1f)) { Films.vu(x.noeud, t, x.aujourdhui) }
                    }
                }
            }
            if (deja.isNotEmpty()) {
                Espace(10, 6)
                Bouton(if (vus) "Cacher les titres déjà vus" else "Déjà vus (${deja.size})", Modifier.fillMaxWidth()) { vus = !vus }
                if (vus) deja.forEach { f ->
                    Trait()
                    Row(Modifier.fillMaxWidth(), espace, Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Corps(f.texte("titre"))
                            Note((if (f.oui("serie")) "Série, " else "Film, ") + "vu le ${DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH).format(LocalDate.parse(f.texte("vu")))}")
                        }
                        Bouton("Revoir") { Films.remettre(x.noeud, f.id) }
                    }
                }
            }
            Espace(20, 12)
        }
        // L'écran central est commun : on touche le titre, puis son prénom.
        liste.find { it.doc.id == qui }?.let { t ->
            AlertDialog({ qui = null }, confirmButton = {}, dismissButton = { Bouton("Fermer") { qui = null } }, title = { Titre("Qui a envie de voir « ${t.doc.texte("titre")} » ?") }, text = {
                FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                    x.profils.forEach { p -> Bouton(p.texte("nom"), fort = p.id in t.envies) { Films.envie(x.noeud, t.doc.id, p.id, p.id !in t.envies) } }
                }
            })
        }
        liste.find { it.doc.id == options }?.let { t ->
            AlertDialog({ options = null }, confirmButton = {}, dismissButton = { Bouton("Annuler") { options = null } }, title = { Titre(t.doc.texte("titre")) }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(d(16, 10))) {
                    if (t.serie) {
                        Bouton("Passer à la saison ${t.saison + 1}", Modifier.fillMaxWidth()) { Films.saisonSuivante(x.noeud, t); options = null }
                        if (t.episode > 1) Bouton("Revenir à l’épisode ${t.episode - 1}", Modifier.fillMaxWidth()) { x.noeud.ecrire(Films.TYPE, t.doc.id, "episode" to t.episode - 1); options = null }
                        Bouton("Série terminée", Modifier.fillMaxWidth()) { Films.finir(x.noeud, t.doc.id, x.aujourdhui); options = null }
                    }
                    Bouton("Retirer de la liste", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { x.noeud.supprimer(Films.TYPE, t.doc.id); options = null }
                }
            })
        }
    }

    private val TEINTES = listOf(0xFF1D5FA8 to 0xFF12325C, 0xFF8A4F7D to 0xFF3F2145, 0xFFB5652B to 0xFF5A2B12, 0xFF2F7D6B to 0xFF123F38, 0xFF6B6FB5 to 0xFF2C2F63)

    /** Affiche dessinée : l'application n'a pas de catalogue d'images. */
    @Composable
    private fun Affiche(f: Films.Titre) {
        val (haut, bas) = TEINTES[(f.doc.texte("titre").hashCode() % TEINTES.size).absoluteValue]
        Box(Modifier.width(d(110, 62)).height(d(156, 88)).clip(RoundedCornerShape(d(16, 9))).background(Brush.verticalGradient(listOf(Color(haut), Color(bas)))), Alignment.Center) {
            Icone(if (f.serie) R.drawable.ic_visio else R.drawable.ic_film, d(56, 30), couleur = Color.White)
        }
    }
}
