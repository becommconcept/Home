package maison.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.ecrire

/** Pièce repérée sur la maison par sa fenêtre. `place` dit où elle est ; son nom se choisit dans les réglages. */
class Piece(val id: String, val place: String, val defaut: String, val lieu: Lieu, val jardin: Boolean, val etage: Boolean)

object Pieces {
    const val TYPE = "piece"
    const val LONGUEUR = 30

    val TOUTES = listOf(
        Piece("1", "Étage, côté véranda, la plus éloignée de la véranda", "Chambre 1", Lieu(214f, -99f, 37f), false, true),
        Piece("2", "Étage, côté véranda, la plus proche de la véranda", "Chambre 2", Lieu(164f, -153f, 39f), false, true),
        Piece("3", "Étage, côté jardin, en haut de l’escalier", "Pièce à vivre", Lieu(-146f, -137f, 46f), true, true),
        Piece("4", "Étage, côté jardin, au milieu", "Salle de bain", Lieu(-6f, -5f, 58f), true, true),
        Piece("5", "Étage, côté jardin, au-dessus du garage", "Chambre 3", Lieu(54f, 50f, 53f), true, true),
        Piece("6", "Rez-de-jardin, au milieu", "Chambre d’amis", Lieu(-73f, -73f, -19f), true, false),
        Piece("7", "Rez-de-jardin, sous l’escalier", "Bureau", Lieu(-146f, -136f, -17f), true, false),
    )

    // Les vrais noms de la famille n'entrent pas dans le code, qui est public : ils sont donnés à la construction.
    private val fournis = BuildConfig.PIECES.split('|').takeIf { it.size == TOUTES.size }

    /** Vide : la pièce n'est pas nommée sur la maison. */
    fun nom(docs: Map<Cle, Doc>, p: Piece): String =
        docs[Cle(TYPE, p.id)]?.takeIf { !it.supprime && it.a("nom") }?.texte("nom") ?: fournis?.get(TOUTES.indexOf(p)) ?: p.defaut

    /** La façade de la pièce est-elle tournée vers nous ? */
    fun visible(p: Piece, vue: Int): Boolean {
        val angle = Math.toRadians(vue * 360.0 / VuesMaison.NOMBRE)
        return (cos(angle) - sin(angle)) * (if (p.jardin) 1 else -1) > .45
    }
}

private fun Rect.croise(a: Offset, b: Offset) = (0..24).any { inflate(6f).contains(a + (b - a) * (it / 24f)) }

/** Place de chaque nom, à l'écart des fenêtres et des autres noms : au-dessus pour l'étage, au-dessous pour le bas. */
internal fun disposerNoms(noms: List<Pair<Piece, Size>>, vue: Int, plafond: Float): Map<Piece, Rect> {
    val fenetres = noms.map { VuesMaison.placer(it.first.lieu, vue) }
    val places = LinkedHashMap<Piece, Rect>()
    noms.forEach { (p, taille) ->
        val f = VuesMaison.placer(p.lieu, vue); val sens = if (p.etage) -1 else 1
        val essais = listOf(sens, -sens).flatMap { s -> (0..12).flatMap { h -> (-9..9).map { l -> Offset(l * 35f, s * (70f + h * 26f)) } } }.sortedBy { abs(it.x) * .8f + abs(it.y) + if (it.y * sens < 0) 150 else 0 }
        fun cadre(e: Offset) = Rect(f + e - Offset(taille.width / 2, taille.height / 2), taille)
        fun libre(r: Rect) = r.left >= 12 && r.right <= 1068 && r.top >= plafond && r.bottom <= 712 && places.values.none { it.inflate(9f).overlaps(r) } && fenetres.none { r.inflate(14f).contains(it) }
        // Un trait ne passe pas sous un autre nom : on ne saurait plus à qui il est.
        fun clair(r: Rect) = places.values.none { it.croise(f, r.center) } && places.none { (q, c) -> r.croise(VuesMaison.placer(q.lieu, vue), c.center) }
        places[p] = cadre(essais.firstOrNull { e -> cadre(e).let { libre(it) && clair(it) } } ?: essais.firstOrNull { libre(cadre(it)) } ?: essais.first())
    }
    return places
}

/** Page des téléphones : la maison à tourner du doigt, ses appareils et ses pièces. */
@Composable
fun Maison3D(x: Contexte, modules: List<ModuleApp>, retour: () -> Unit, ouvrir: (String) -> Unit) {
    val choix = rememberSaveable { mutableStateOf<String?>(null) }
    val reperes = modules.flatMap { it.reperes(x, ouvrir) }
    Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        Entete("Maison en 3D", retour = retour)
        MaisonQuiTourne(LocalTemps.current, LocalNuit.current, 0f, Modifier.fillMaxWidth().aspectRatio(1080f / 760f), reperes, x.docs, choix)
        Column(Modifier.padding(d(48, 20)), Arrangement.spacedBy(d(20, 12))) {
            val r = reperes.find { it.id == choix.value }
            if (r != null) Carte(Modifier.fillMaxWidth()) { r.fiche() }
            else Note("Un doigt tourne la maison, deux doigts l’agrandissent et la déplacent. Touchez une icône pour voir l’état d’un appareil.")
        }
    }
}

/** Réglage commun à tous les appareils. */
@Composable
fun NomsPieces(x: Contexte) = Section("Pièces de la maison") {
    val saisies = remember { mutableStateMapOf<String, String>() }
    Note("Ces noms s’affichent sur la maison en 3D, sur tous les appareils. Un nom vide n’est pas affiché.")
    fun nom(p: Piece) = saisies[p.id] ?: Pieces.nom(x.docs, p)
    var choisie by rememberSaveable { mutableStateOf(Pieces.TOUTES.first().id) }
    val piece = Pieces.TOUTES.first { it.id == choisie }
    Deroulant("Choisir une pièce", Pieces.TOUTES, piece, { nom(it).ifBlank { "Sans nom" } }, { it.place }) { choisie = it.id }
    Champ(nom(piece), { saisies[piece.id] = it.take(Pieces.LONGUEUR) }, "Nom de la pièce", Modifier.fillMaxWidth())
    val changees = Pieces.TOUTES.filter { p -> saisies[p.id]?.let { it.trim() != Pieces.nom(x.docs, p) } == true }
    Bouton(if (changees.size > 1) "Enregistrer les ${changees.size} noms" else "Enregistrer le nom", Modifier.fillMaxWidth(), fort = true, actif = changees.isNotEmpty()) {
        changees.forEach { x.noeud.ecrire(Pieces.TYPE, it.id, "nom" to saisies.getValue(it.id).trim()) }
        saisies.clear()
    }
}
