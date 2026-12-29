package maison.app.modules

import androidx.compose.runtime.key
import maison.socle.Doc
import maison.app.LocalPlace
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Champ
import maison.app.Coche
import maison.app.Contexte
import maison.app.Corps
import maison.app.ModuleApp
import maison.app.R
import maison.app.Trait
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

object CoursesApp : ModuleApp {
    override val module = Module("courses", "Courses", Onglet.FAMILLE, setOf("article"))
    override val icone = R.drawable.ic_courses

    private fun reste(x: Contexte) = x.docs.deType("article").filter { !it.oui("fait") }.sortedBy { it.rev }
    override fun accueil(x: Contexte) = reste(x).isNotEmpty()
    override fun nouveautes(x: Contexte) = reste(x).map { it.id }.toSet()

    override fun resume(x: Contexte): Pair<String, String> {
        val reste = reste(x)
        return when (reste.size) {
            0 -> "Liste vide" to "Rien à acheter"
            1 -> "1 article" to reste[0].texte("nom")
            else -> "${reste.size} articles" to reste.joinToString { it.texte("nom") }
        }
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var saisie by rememberSaveable { mutableStateOf("") }
        val articles = x.docs.deType("article").sortedWith(compareBy({ it.oui("fait") }, { it.texte("nom").lowercase() }))
        fun ajouter() {
            if (saisie.isNotBlank()) x.noeud.ecrire("article", champs = arrayOf("nom" to saisie.trim()))
            saisie = ""
        }
        @Composable fun Article(a: Doc) {
            val fait = a.oui("fait")
            Trait()
            Coche(fait, { x.noeud.ecrire("article", a.id, "fait" to it) }, Modifier.fillMaxWidth()) {
                Corps(a.texte("nom"), couleur = if (fait) c.discret else c.encre)
            }
        }
        val empile = LocalPlace.current != null
        Column(if (empile) Modifier.fillMaxWidth() else Modifier.fillMaxSize(), Arrangement.spacedBy(d(20, 12))) {
            if (articles.isEmpty()) Vide("La liste est vide. Ajoutez un article ci-dessous.")
            if (empile) Column { articles.forEach { key(it.id) { Article(it) } } }
            else LazyColumn(Modifier.weight(1f).fillMaxWidth()) { items(articles, key = { it.id }) { Article(it) } }
            val coches = articles.filter { it.oui("fait") }
            if (coches.isNotEmpty()) Bouton(
                if (coches.size == 1) "Retirer l’article coché" else "Retirer les ${coches.size} articles cochés", Modifier.fillMaxWidth(),
            ) { coches.forEach { x.noeud.supprimer("article", it.id) } }
            Row(Modifier.padding(bottom = d(8, 4)), Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically) {
                Champ(saisie, { saisie = it }, "Ajouter un article", Modifier.weight(1f), valider = ::ajouter)
                BoutonRond(R.drawable.ic_plus, "Ajouter", fort = true, clic = ::ajouter)
            }
        }
    }
}
