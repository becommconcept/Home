package maison.app.jeux.commun

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import maison.app.Contexte
import maison.app.Couleurs
import maison.app.LocalCouleurs
import maison.app.LocalNuit

/** Couleurs communes à tous les jeux : fond sombre et contrastes élevés, lisibles à trois mètres. */
internal object Mer {
    val FOND = Color(0xFF0B192C)
    val ARDOISE = Color(0xFF112240)
    val CYAN = Color(0xFF00E5FF)
    val FEU = Color(0xFFFF5252)
    val OR = Color(0xFFFFB300)
    val PRET = Color(0xFF2FD98B)
    val EAU = Color(0xFFBFE9FF)
    val COULEURS = Couleurs(
        FOND, Color(0xFF1A3157), Color(0xFF142747), Color(0xFFE9F3FF), Color(0xFFA3BAD3),
        CYAN, FOND, Color(0xFF26436F), CYAN, Color(0xFF2B4670),
    )
}

/** Un joueur tel que le jeu le voit. Seul lien avec les profils de la maison : la photo vient de `Visage`. */
internal data class ProfilJoueur(val id: String, val nom: String, val couleur: Color)

/** Teintes vives et bien séparées, par nom de couleur de profil. Les couleurs de l'application, faites pour un fond clair, se confondraient ici. */
private val VIVES = mapOf(
    "bleu" to Color(0xFF3D8BFF), "orange" to Color(0xFFFF9330), "vert" to Color(0xFF45D96B), "rose" to Color(0xFFFF6FB5), "jaune" to Color(0xFFFFE04A),
    "violet" to Color(0xFFA97BFF), "turquoise" to Color(0xFF22D3D0), "rouge" to Color(0xFFFF5548), "gris" to Color(0xFFEAF0F6),
)

/** Chacun garde la couleur de son profil, en plus vif ; les autres reçoivent la teinte libre la plus éloignée de celles déjà prises. */
internal fun profilsJoueurs(x: Contexte, ids: List<String>): Map<String, ProfilJoueur> {
    val prises = mutableSetOf<Color>(); val gardees = ids.map { id -> VIVES[x.profil(id)?.texte("couleur")]?.takeIf(prises::add) }
    fun ecart(a: Color, b: Color): Float { val r = a.red - b.red; val v = a.green - b.green; val l = a.blue - b.blue; return r * r + v * v + l * l }
    fun libre() = (VIVES.values - prises).maxBy { c -> prises.minOfOrNull { ecart(c, it) } ?: 0f }.also(prises::add)
    return ids.mapIndexed { i, id -> ProfilJoueur(id, x.nom(id), gardees[i] ?: libre()) }.associateBy { it.id }
}

/** Thème du jeu : les boutons et les cartes de l'application prennent ses couleurs. */
@Composable
internal fun SalleDeJeu(contenu: @Composable () -> Unit) = MaterialTheme(darkColorScheme(primary = Mer.CYAN, surface = Mer.ARDOISE, onSurface = Color.White, surfaceContainerHigh = Mer.ARDOISE)) {
    CompositionLocalProvider(LocalCouleurs provides Mer.COULEURS, LocalNuit provides true, content = contenu)
}

/** Coordonnées et codes, en chasse fixe. */
@Composable
internal fun Mono(texte: String, taille: TextUnit, modifier: Modifier = Modifier, couleur: Color = Mer.CYAN, graisse: Int = 700) =
    Text(texte, modifier, couleur, fontSize = taille, fontWeight = FontWeight(graisse), fontFamily = FontFamily.Monospace, maxLines = 1)
