package maison.app.modules

import maison.app.SeulEnPage
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import maison.app.defile
import maison.app.Bouton
import maison.app.Carte
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.LocalInterieure
import maison.app.ModuleApp
import maison.app.jeux.commun.avertirSuppression
import maison.app.jeux.commun.JeuMontre
import maison.app.jeux.commun.PartieMontree
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.Vide
import maison.app.Visage
import maison.app.c
import maison.app.d
import maison.app.t
import maison.regles.Coup
import maison.regles.Echecs
import maison.regles.Partie
import maison.regles.Position
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

/** Échecs à deux, face à face sur l'écran central ou chacun sur son appareil. */
@OptIn(ExperimentalLayoutApi::class)
object EchecsApp : ModuleApp, JeuMontre {
    override val module = Module("echecs", "Échecs", Onglet.LOISIRS, setOf(Echecs.TYPE))
    override val icone = R.drawable.ic_echecs
    override val logo = R.drawable.logo_echecs

    private fun actives(x: Contexte) = Echecs.parties(x.docs).filter { it.fin == null && (x.role == Role.CENTRAL || x.moi in listOf(it.blancs, it.noirs)) }
    override fun accueil(x: Contexte) = actives(x).isNotEmpty()
    override fun nouveautes(x: Contexte) = actives(x).map { p -> if (x.moi != null && p.trait == x.moi) "${p.doc.id} ${p.coups.size}" else p.doc.id }.toSet()

    private fun joueur(x: Contexte, p: Partie, blanc: Boolean) = (if (blanc) p.blancs else p.noirs).let { if (it.isEmpty()) if (blanc) "Blancs" else "Noirs" else x.nom(it) }
    private fun affiche(x: Contexte, p: Partie) = "${joueur(x, p, true)} contre ${joueur(x, p, false)}"
    private fun tour(x: Contexte, p: Partie) = when {
        p.fin != null -> p.fin!!.texte
        x.moi != null && p.trait == x.moi -> "À vous de jouer"
        else -> joueur(x, p, p.position.auxBlancs).let { if (p.trait.isEmpty()) "Aux ${it.lowercase()} de jouer" else "À $it de jouer" }
    }

    override fun resume(x: Contexte): Pair<String, String> {
        val p = actives(x).let { l -> l.find { it.trait == x.moi } ?: l.firstOrNull() } ?: return "Jouer aux échecs" to "Sur l’écran central ou entre deux téléphones"
        return tour(x, p) to affiche(x, p)
    }

    override fun enCours(x: Contexte) = actives(x).map { p ->
        PartieMontree("${module.id}/${p.doc.id}", p.doc.nombre("quand"), tour(x, p), listOf(p.blancs, p.noirs).filter { it.isNotEmpty() }, x.moi != null && p.trait == x.moi, x.moi != null && Echecs.entamee(p)) { Echecs.supprimer(x.noeud, p, x.moi) }
    }

    @Composable
    override fun Ecran(x: Contexte) {
        val page = LocalInterieure.current
        val parties = remember(x.docs) { Echecs.parties(x.docs) }
        var ouverte by rememberSaveable(page.id) { mutableStateOf(page.id) }
        val p = parties.find { it.doc.id == ouverte }
        Column(Modifier.defile(), Arrangement.spacedBy(d(18, 10))) {
            if (p != null) { SeulEnPage(); Jeu(x, p, { if (page.id != null) page.retour() else ouverte = null }) { ouverte = it } } else Choix(x, parties) { ouverte = it }
            Espace(20, 12)
        }
    }

    @Composable
    private fun Choix(x: Contexte, parties: List<Partie>, ouvrir: (String) -> Unit) {
        val espace = Arrangement.spacedBy(d(12, 8))
        val central = x.role == Role.CENTRAL
        val (actives, finies) = parties.partition { it.fin == null }
        if (actives.isNotEmpty()) Titre("Parties en cours")
        actives.forEach { p -> LignePartie(x, p) { ouvrir(p.doc.id) } }

        // Joueurs de la nouvelle partie, vides pour quelqu'un sans profil devant l'écran central.
        var blancs by rememberSaveable { mutableStateOf("") }
        var noirs by rememberSaveable { mutableStateOf("") }
        var couleur by rememberSaveable { mutableIntStateOf(0) }
        val deja = Echecs.enCours(x.docs, if (central) blancs else x.moi.orEmpty(), noirs)
        Espace(8, 4)
        Titre("Nouvelle partie")
        if (central) {
            Note("Blancs"); Joueurs(x, blancs, "Sans nom", noirs) { blancs = it }
            Note("Noirs"); Joueurs(x, noirs, "Sans nom", blancs) { noirs = it }
            if (deja != null) DejaEnCours(deja, ouvrir)
            else Bouton("Commencer", Modifier.fillMaxWidth(), fort = true) { ouvrir(Echecs.commencer(x.noeud, blancs, noirs, System.currentTimeMillis())) }
        } else {
            val moi = x.moi.orEmpty()
            Note("Contre qui ?")
            if (x.profils.none { it.id != moi }) Vide("Ajoutez d’abord un autre profil.") else Joueurs(x, noirs, null, moi) { noirs = it }
            Note("Votre couleur")
            Row(horizontalArrangement = espace) { listOf("Blancs", "Noirs").forEachIndexed { i, nom -> Bouton(nom, Modifier.weight(1f), fort = couleur == i) { couleur = i } } }
            if (deja != null) DejaEnCours(deja, ouvrir)
            else Bouton("Commencer", Modifier.fillMaxWidth(), fort = true, actif = noirs.isNotEmpty()) {
                ouvrir(Echecs.commencer(x.noeud, if (couleur == 0) moi else noirs, if (couleur == 0) noirs else moi, System.currentTimeMillis()))
            }
        }
        if (finies.isNotEmpty()) {
            Espace(8, 4)
            Titre("Parties terminées")
            finies.take(10).forEach { p -> LignePartie(x, p) { ouvrir(p.doc.id) } }
        }
    }

    /** Une seule partie à la fois entre deux personnes. */
    @Composable
    private fun DejaEnCours(p: Partie, ouvrir: (String) -> Unit) {
        Note("Vous avez déjà une partie en cours ensemble. Finissez-la ou supprimez-la pour en commencer une autre.")
        Bouton("Reprendre la partie", Modifier.fillMaxWidth(), fort = true) { ouvrir(p.doc.id) }
    }

    @Composable
    private fun Joueurs(x: Contexte, choisi: String, sansNom: String?, exclu: String, choisir: (String) -> Unit) =
        FlowRow(horizontalArrangement = Arrangement.spacedBy(d(12, 8)), verticalArrangement = Arrangement.spacedBy(d(12, 8))) {
            if (sansNom != null) Bouton(sansNom, fort = choisi.isEmpty()) { choisir("") }
            x.profils.filter { it.id != exclu }.forEach { p -> Bouton(p.texte("nom"), fort = choisi == p.id) { choisir(p.id) } }
        }

    @Composable
    private fun LignePartie(x: Contexte, p: Partie, clic: () -> Unit) = Carte(Modifier.fillMaxWidth(), clic) {
        Corps(affiche(x, p), graisse = 800)
        Note(resultat(x, p) ?: tour(x, p))
    }

    private fun resultat(x: Contexte, p: Partie) = p.fin?.let { f ->
        val gagnant = p.gagnantBlanc ?: return@let f.texte
        "${f.texte} : " + if ((if (gagnant) p.blancs else p.noirs).isEmpty()) "les ${if (gagnant) "blancs" else "noirs"} gagnent" else "${joueur(x, p, gagnant)} gagne"
    }

    @Composable
    private fun Jeu(x: Contexte, p: Partie, fermer: () -> Unit, ouvrir: (String) -> Unit) {
        val central = x.role == Role.CENTRAL
        val blanc = if (central) null else p.blancs == x.moi
        val participe = central || x.moi in listOf(p.blancs, p.noirs)
        val monTour = p.fin == null && participe && (central || blanc == p.position.auxBlancs)
        var choisie by remember(p.coups.size) { mutableStateOf<Int?>(null) }
        var promotion by remember(p.coups.size) { mutableStateOf<Coup?>(null) }
        var abandon by rememberSaveable { mutableStateOf(false) }
        var suppression by rememberSaveable { mutableStateOf(false) }
        val coups = remember(p) { p.position.coups() }
        val bas = blanc != false
        val espace = Arrangement.spacedBy(d(12, 8))
        fun jouer(m: Coup) { Echecs.jouer(x.noeud, p.doc.id, m, System.currentTimeMillis()); choisie = null }

        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(18, 10)), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Texte(resultat(x, p) ?: tour(x, p), t(46, 22), graisse = 800)
                if (p.fin == null && p.position.echec) Note("Échec au roi")
            }
            Bouton("Parties", clic = fermer)
        }
        Camp(x, p, !bas)
        Plateau(p.position, bas, p.dernier, choisie, coups.filter { it.de == choisie }.map { it.vers }.toSet()) { case ->
            if (!monTour) return@Plateau
            val choix = coups.filter { it.de == choisie && it.vers == case }
            when {
                choix.size == 1 -> jouer(choix[0])
                choix.size > 1 -> promotion = choix[0]
                else -> choisie = case.takeIf { it != choisie && p.position[it]?.isUpperCase() == p.position.auxBlancs }
            }
        }
        Camp(x, p, bas)

        val offre = p.doc.texte("nulle")
        // L'écran central répond pour les deux camps ; un téléphone, pour le sien seulement.
        if (p.fin == null && offre.isNotEmpty() && participe) Carte(Modifier.fillMaxWidth()) {
            val mienne = blanc != null && offre == (if (blanc) "blancs" else "noirs")
            Corps(if (mienne) "Partie nulle proposée." else "${joueur(x, p, offre == "blancs")} : partie nulle ?")
            Espace(12, 8)
            Row(horizontalArrangement = espace) {
                if (!mienne) Bouton("Accepter", Modifier.weight(1f), fort = true) { Echecs.repondreNulle(x.noeud, p.doc.id, true) }
                Bouton(if (mienne) "Retirer" else "Refuser", Modifier.weight(1f)) { Echecs.repondreNulle(x.noeud, p.doc.id, false) }
            }
        }
        if (participe && p.fin == null) FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
            // Entre deux téléphones, un coup joué est joué.
            if (central && p.coups.isNotEmpty()) Bouton("Reprendre le coup", icone = R.drawable.ic_annuler) { Echecs.reprendre(x.noeud, p) }
            val camp = blanc ?: p.position.auxBlancs
            if (offre.isEmpty() && p.coups.isNotEmpty()) Bouton("Proposer la nulle") { Echecs.proposerNulle(x.noeud, p.doc.id, camp) }
            Bouton("Abandonner") { abandon = true }
            Bouton("Supprimer la partie", icone = R.drawable.ic_corbeille) { suppression = true }
        }
        if (participe && p.fin != null) FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
            Bouton("Revanche", fort = true) { ouvrir(Echecs.commencer(x.noeud, p.noirs, p.blancs, System.currentTimeMillis())) }
            Bouton("Effacer la partie", icone = R.drawable.ic_corbeille) { Echecs.effacer(x.noeud, p.doc.id); fermer() }
        }
        if (p.coups.isNotEmpty()) Note(remember(p) { p.notation() }.chunked(2).mapIndexed { i, c -> "${i + 1}. ${c.joinToString(" ")}" }.joinToString("   "))

        promotion?.let { m ->
            AlertDialog({ promotion = null }, confirmButton = {}, title = { Titre("Transformer le pion en") }, text = {
                Row(horizontalArrangement = espace) {
                    listOf('q', 'r', 'b', 'n').forEach { g ->
                        Piece(if (p.position.auxBlancs) g.uppercaseChar() else g, d(130, 62), Modifier.clip(RoundedCornerShape(d(20, 12))).background(SOMBRE).clickable { jouer(m.copy(promotion = g)); promotion = null })
                    }
                }
            })
        }
        if (suppression) Confirmer("Supprimer la partie ?", avertirSuppression(!central && Echecs.entamee(p)), "Supprimer", { suppression = false }) { Echecs.supprimer(x.noeud, p, if (central) null else x.moi); fermer() }
        if (abandon) {
            val camp = blanc ?: p.position.auxBlancs
            Confirmer("Abandonner la partie ?", "La victoire ira à l’adversaire.", "Abandonner", { abandon = false }) { Echecs.abandonner(x.noeud, p.doc.id, camp) }
        }
    }

    /** Nom d'un joueur et pièces qu'il a prises. */
    @Composable
    private fun Camp(x: Contexte, p: Partie, blanc: Boolean) = Row(Modifier.fillMaxWidth().heightIn(min = d(64, 36)), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
        val qui = if (blanc) p.blancs else p.noirs
        if (qui.isEmpty()) Piece(if (blanc) 'K' else 'k', d(60, 34)) else Visage(x, qui, d(60, 34))
        Corps(joueur(x, p, blanc), graisse = if (p.fin == null && p.position.auxBlancs == blanc) 800 else 500)
        Row(Modifier.weight(1f), Arrangement.End) { p.prises(!blanc).forEach { Piece(it, d(34, 17)) } }
    }

    private val CLAIR = Color(0xFFEAF0E2)
    private val SOMBRE = Color(0xFF7D9B76)
    private val DERNIER = Color(0x88F2C14E)
    private val CHOISIE = Color(0xAAE0A021)

    @Composable
    private fun Plateau(p: Position, blancsEnBas: Boolean, dernier: Coup?, choisie: Int?, cibles: Set<Int>, toucher: (Int) -> Unit) =
        Column(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(d(24, 12)))) {
            val menace = p.roiMenace
            for (l in 0..7) Row(Modifier.weight(1f).fillMaxWidth()) {
                for (k in 0..7) {
                    val case = if (blancsEnBas) (7 - l) * 8 + k else l * 8 + 7 - k
                    val piece = p[case]
                    Box(
                        Modifier.weight(1f).fillMaxHeight().background(if ((case % 8 + case / 8) % 2 == 0) SOMBRE else CLAIR)
                            .background(when { case == choisie -> CHOISIE; case == menace -> Color(0x99C62F3B); dernier != null && (case == dernier.de || case == dernier.vers) -> DERNIER; else -> Color.Transparent })
                            .clickable { toucher(case) }.semantics { contentDescription = Coup.nomCase(case) + (piece?.let { " ${NOMS[it.uppercaseChar()]} ${if (it.isUpperCase()) "blanc" else "noir"}" } ?: "") },
                        Alignment.Center,
                    ) {
                        if (piece != null) Piece(piece, null)
                        if (case in cibles) Canvas(Modifier.fillMaxSize()) {
                            if (piece == null) drawCircle(Color(0x66122033), size.minDimension * .16f)
                            else drawCircle(Color(0x88122033), size.minDimension * .43f, style = Stroke(size.minDimension * .08f))
                        }
                    }
                }
            }
        }

    private val NOMS = mapOf('K' to "roi", 'Q' to "dame", 'R' to "tour", 'B' to "fou", 'N' to "cavalier", 'P' to "pion")

    /** Silhouettes dans un carré de 48. */
    private val FORMES = mapOf(
        'P' to "M24,9 A6.5,6.5 0 0,1 28.500,20.200 L32,23 H28 C28.500,29 31,33 35,37 H13 C17,33 19.500,29 20,23 H16 L19.500,20.200 A6.5,6.5 0 0,1 24,9 Z M11,37 H37 V42 H11 Z",
        'R' to "M12,8 H17 V12 H21.5 V8 H26.5 V12 H31 V8 H36 V17 L32,20 L33,33 L36,37 H12 L15,33 L16,20 L12,17 Z M10,37 H38 V42 H10 Z",
        'N' to "M20,12 L18,6 L25,10 C35,12 38,23 37,37 H14 C14,29 24,27 23,21 C20,23 18,23 16,26 L11,25 L10,21 L16,14 Z M11,37 H39 V42 H11 Z",
        'B' to "M24,5 A3,3 0 0,1 26,10.200 C33,15 35,23 30,29 H18 C13,23 15,15 22,10.200 A3,3 0 0,1 24,5 Z M18,29 H30 L31.500,33 L35,37 H13 L16.500,33 Z M10,37 H38 V42 H10 Z",
        'Q' to "M8,13 L16,23 L17,9 L22,21 L24,7 L26,21 L31,9 L32,23 L40,13 L35,31 L36,37 H12 L13,31 Z M10,37 H38 V42 H10 Z",
        'K' to "M22.500,4 H25.500 V7 H28.500 V10 H25.500 V14 C28,12 38,12 38,21 C38,26 34,29 34,33 L35,37 H13 L14,33 C14,29 10,26 10,21 C10,12 20,12 22.500,14 V10 H19.500 V7 H22.500 Z M10,37 H38 V42 H10 Z",
    )
    private val DETAILS = mapOf('B' to "M24,15 V23 M20,19 H28", 'N' to "M20,17 L20.1,17", 'K' to "M24,14 V29", 'Q' to "M14,31 H34", 'R' to "M16,20 H32")
    private val traces = HashMap<String, Path>()
    private fun trace(t: String) = traces.getOrPut(t) { PathParser().parsePathString(t).toPath() }

    @Composable
    private fun Piece(piece: Char, taille: Dp?, modifier: Modifier = Modifier) = Canvas(modifier.then(if (taille != null) Modifier.size(taille) else Modifier.fillMaxSize())) {
        val genre = piece.uppercaseChar(); val blanche = piece.isUpperCase()
        val fond = if (blanche) Color.White else Color(0xFF1B2433); val bord = if (blanche) Color(0xFF1B2433) else Color(0xFFDCE4EC)
        scale(size.minDimension / 48f, Offset.Zero) {
            val forme = trace(FORMES.getValue(genre))
            drawPath(forme, fond)
            drawPath(forme, if (blanche) bord else Color(0xFF05080D), style = Stroke(1.8f, join = StrokeJoin.Round))
            DETAILS[genre]?.let { drawPath(trace(it), bord, style = Stroke(if (genre == 'N') 3f else 1.8f, cap = StrokeCap.Round)) }
        }
    }
}
