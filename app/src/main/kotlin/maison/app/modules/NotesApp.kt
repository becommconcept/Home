package maison.app.modules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.delay
import maison.app.Bouton
import maison.app.Carte
import maison.app.Champ
import maison.app.ChampLong
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Titre
import maison.app.Vide
import maison.app.d
import maison.regles.Notes
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.ecrire
import maison.socle.nouvelId
import maison.socle.supprimer

@OptIn(ExperimentalLayoutApi::class)
object NotesApp : ModuleApp {
    override val module = Module("notes", "Notes", Onglet.FAMILLE, setOf(Notes.TYPE))
    override val icone = R.drawable.ic_note

    private fun titre(n: Doc) = n.texte("titre").ifBlank { n.texte("texte").lineSequence().firstOrNull { it.isNotBlank() }?.take(60) ?: "Note sans titre" }

    private fun pour(x: Contexte, n: Doc): String {
        val p = n.liste("pour")
        return when {
            Notes.TOUS in p -> "Toute la maison"
            p.isEmpty() -> if (n.texte("auteur") == x.moi.orEmpty()) "Pour moi seul" else x.nom(n.texte("auteur"))
            else -> "Partagée avec " + (p + n.texte("auteur")).filter { it != x.moi }.joinToString(transform = x::nom)
        }
    }

    override fun accueil(x: Contexte) = Notes.visibles(x.docs, x.moi).isNotEmpty()

    override fun resume(x: Contexte): Pair<String, String> {
        val n = Notes.visibles(x.docs, x.moi)
        return if (n.isEmpty()) "Aucune note" to "En écrire une" else titre(n[0]) to if (n.size == 1) pour(x, n[0]) else "${n.size} notes"
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var ouverte by rememberSaveable { mutableStateOf<String?>(null) }
        val notes = Notes.visibles(x.docs, x.moi)
        val note = notes.find { it.id == ouverte }
        if (note != null) return Editeur(x, note) { ouverte = null }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(20, 12))) {
            Bouton("Nouvelle note", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_plus) {
                val pour = if (x.moi == null) listOf(Notes.TOUS) else emptyList()
                ouverte = x.noeud.ecrire(Notes.TYPE, nouvelId(), "auteur" to x.moi, "pour" to pour, "quand" to System.currentTimeMillis())
            }
            if (notes.isEmpty()) Vide("Aucune note pour l’instant.")
            notes.forEach { n ->
                Carte(Modifier.fillMaxWidth(), { ouverte = n.id }) {
                    Corps(titre(n), graisse = 700)
                    if (n.texte("titre").isNotBlank() && n.texte("texte").isNotBlank()) Note(n.texte("texte").take(90).replace('\n', ' '))
                    Note(pour(x, n))
                }
            }
            Espace(20, 12)
        }
    }

    @Composable
    private fun Editeur(x: Contexte, n: Doc, fermer: () -> Unit) {
        var titre by rememberSaveable(n.id) { mutableStateOf(n.texte("titre")) }
        var texte by rememberSaveable(n.id) { mutableStateOf(n.texte("texte")) }
        // Dernier texte connu des autres appareils : ce qui n'a pas été retouché ici suit leurs changements.
        var base by rememberSaveable(n.id) { mutableStateOf(titre to texte) }
        var retirer by rememberSaveable { mutableStateOf(false) }
        var retiree by rememberSaveable { mutableStateOf(false) }
        fun garder() {
            if (retiree || titre to texte == base) return
            val champs = listOfNotNull(("titre" to titre).takeIf { titre != base.first }, ("texte" to texte).takeIf { texte != base.second })
            base = titre to texte
            x.noeud.ecrire(Notes.TYPE, n.id, *champs.toTypedArray(), "quand" to System.currentTimeMillis())
        }
        fun finir() {
            garder()
            if (titre.isBlank() && texte.isBlank()) { retiree = true; x.noeud.supprimer(Notes.TYPE, n.id) }
            fermer()
        }
        LaunchedEffect(n.texte("titre"), n.texte("texte")) {
            val recu = n.texte("titre") to n.texte("texte")
            if (titre == base.first) titre = recu.first
            if (texte == base.second) texte = recu.second
            base = recu
        }
        LaunchedEffect(titre, texte) { delay(800); garder() }
        val sortie by rememberUpdatedState(::garder)
        DisposableEffect(n.id) { onDispose { sortie() } }
        BackHandler(onBack = ::finir)

        val mienne = n.texte("auteur") == x.moi.orEmpty()
        val pour = n.liste("pour")
        val espace = Arrangement.spacedBy(d(12, 8))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(d(20, 12))) {
            Champ(titre, { titre = it }, "Titre", Modifier.fillMaxWidth(), action = ImeAction.Next)
            Carte(Modifier.fillMaxWidth()) { ChampLong(texte, { texte = it }, "Écrire la note", Modifier.fillMaxWidth().heightIn(min = d(420, 200))) }
            if (mienne) {
                Titre("Partager avec")
                fun partager(liste: List<String>) = x.noeud.ecrire(Notes.TYPE, n.id, "pour" to liste)
                FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                    if (x.moi != null) Bouton("Moi seul", fort = pour.isEmpty()) { partager(emptyList()) }
                    Bouton("Toute la maison", fort = Notes.TOUS in pour) { partager(listOf(Notes.TOUS)) }
                    x.profils.filter { it.id != x.moi }.forEach { p ->
                        Bouton(p.texte("nom"), fort = p.id in pour) { partager((pour - Notes.TOUS).let { if (p.id in it) it - p.id else it + p.id }) }
                    }
                }
                Note("Les personnes choisies peuvent aussi modifier la note.")
            } else Note(pour(x, n))
            Row(horizontalArrangement = espace) {
                if (mienne) Bouton("Supprimer", Modifier.weight(1f)) { retirer = true }
                Bouton("Terminé", Modifier.weight(1f), fort = true, clic = ::finir)
            }
            Espace(20, 12)
        }
        if (retirer) Confirmer("Supprimer cette note ?", "Elle disparaît de tous les appareils.", "Supprimer", { retirer = false }) { retiree = true; x.noeud.supprimer(Notes.TYPE, n.id); fermer() }
    }
}
