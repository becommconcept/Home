package maison.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** Petite tuile commune aux appareils : logo, nom, état, détails, puis ce qui ne va pas. */
@Composable
fun TuileAppareil(
    x: Contexte, appli: AppliNative, services: List<String>, nom: String, titre: String, notes: List<String>, souci: String?,
    modifier: Modifier = Modifier, actualiser: () -> Unit, action: (@Composable () -> Unit)? = null,
) = Carte(modifier, marge = d(22, 12)) {
    Row(horizontalArrangement = Arrangement.spacedBy(d(16, 10)), verticalAlignment = Alignment.CenterVertically) {
        LogoNatif(x, appli, services)
        Column(Modifier.weight(1f)) {
            Texte(nom, t(24, 12), couleur = c.discret, lignes = 1)
            Texte(titre, t(34, 17), graisse = 800, lignes = 2)
            Texte(notes.filter { it.isNotEmpty() }.joinToString(". ").replace(" %", "\u00A0%"), t(24, 12), couleur = c.discret)
        }
        BoutonRond(R.drawable.ic_actualiser, "Actualiser $nom", Modifier.size(d(66, 48)), clic = actualiser)
    }
    souci?.let { Espace(8, 5); Texte(it, t(28, 14), graisse = 600) }
    action?.let { Espace(12, 8); it() }
}

/** Deux tuiles par rang sur l'écran central, une seule sur un téléphone. */
@Composable
fun <T> GrilleAppareils(liste: List<T>, tuile: @Composable (T, Modifier) -> Unit) {
    val parRang = if (grand) 2 else 1
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(16, 8))) {
        liste.chunked(parRang).forEach { rang ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(d(16, 8))) {
                rang.forEach { tuile(it, Modifier.weight(1f).fillMaxHeight()) }
                repeat(parRang - rang.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
