package maison.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random
import maison.jeux.bombe.Bombe
import maison.jeux.chessy.ArbitreChessy
import maison.jeux.commun.ArbitreSalle
import maison.jeux.commun.ArbitreScores
import maison.jeux.territoires.Territoires
import maison.regles.ArbitreAlarme
import maison.regles.ArbitreNaval
import maison.regles.Naval
import maison.regles.Arrivees
import maison.regles.Taches
import maison.socle.Central
import maison.socle.Invitation
import maison.socle.Lien
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.Role
import maison.socle.deType
import maison.socle.ecrire
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

const val TEL = "w390dp-h844dp-xxhdpi"
const val TAB = "w800dp-h1280dp-xhdpi"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
abstract class Ecrans {
    @get:Rule val regle = createComposeRule()
    protected val dossier = Files.createTempDirectory("ecrans").toFile()
    protected val arbitre = ArbitreNaval(Random(5)) { 1_800_000_000_000 }
    /** Heure de l'arbitre des nouveaux jeux : la vraie, pour que les comptes à rebours affichés aient un sens. */
    private val arbitres = listOf(arbitre, ArbitreSalle(Territoires, Random(5)), ArbitreSalle(Bombe, Random(5)), ArbitreAlarme(), ArbitreChessy({ samedi.toEpochDay() }, { heureChessy }), ArbitreScores(listOf(Naval, Territoires, Bombe)) { heureScores })
    protected var heureScores = System.currentTimeMillis()
    protected var heureChessy = System.currentTimeMillis()
    protected val central = Central(dossier, 0, arbitres = arbitres)
    protected val samedi = LocalDate.of(2026, 12, 26)
    protected val heure = samedi.atTime(17, 50)

    @After fun ranger() { central.fermer(); dossier.deleteRecursively() }

    init { Decor.anime = false }

    protected fun exemple() {
        fun ms(h: Int, m: Int) = samedi.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        (1..4).forEach { central.ecrire("profil", "$it", "nom" to "Prénom $it") }
        Arrivees.regler(central, "2", 6, 18 * 60 + 30)
        Arrivees.regler(central, "3", 6, 17 * 60)
        central.ecrire("message", "a", "texte" to "Je suis à la maison", "auteur" to "3", "quand" to ms(17, 3))
        Arrivees.decaler(central, "2", "Prénom 2", samedi, 19 * 60 + 15, ms(17, 42))
        central.ecrire("message", "b", "texte" to "D’accord, je lance le repas pour 19:30", "auteur" to "1", "quand" to ms(17, 45))
        listOf("Lait", "Pain", "Œufs").forEach { central.ecrire("article", it, "nom" to it) }
        central.ecrire("article", "Pain", "fait" to true)
        central.ecrire(Taches.TYPE, "t1", "nom" to "Sortir les poubelles", "jour" to 6, "qui" to "2")
        central.ecrire(Taches.TYPE, "t2", "nom" to "Mettre la table", "jour" to 6, "qui" to "")
    }

    /** Un module demandé par son nom est affiché sans ses voisins de rubrique, sauf si `seul` est faux. */
    protected fun afficher(role: Role, nuit: Boolean = false, depart: String = ACCUEIL, lien: Lien = Lien.CONNECTE, quand: LocalDateTime = heure, seul: Boolean = true) =
        regle.setContent {
            Theme(role == Role.CENTRAL, nuit, quand) {
                val docs by central.docs.collectAsState()
                val x = Contexte(if (role == Role.TELEPHONE) poste("1") else central, docs, role, if (role == Role.TELEPHONE) "1" else null, quand.toLocalDate(), quand.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                Navigation(x, modulesPour(role, emptySet()).filter { !seul || depart == ACCUEIL || it.module.id == depart.substringBefore('/') }, lien, depart) {}
            }
        }

    /** Téléphone d'une personne : l'écran central sait de qui vient chaque demande de jeu. */
    protected fun poste(profil: String): Noeud = object : Noeud by central {
        override fun modifier(modif: Modif) = arbitres.find { modif.type in it.ordres }?.trancher(central, false, profil, modif) ?: central.modifier(modif)
    }

    protected fun photo(nom: String) {
        regle.waitForIdle()
        val f = File("build/photos/$nom.png").apply { parentFile!!.mkdirs() }
        val vue = (regle.onAllNodes(isRoot()).fetchSemanticsNodes().last().root as ViewRootForTest).view
        val image = Bitmap.createBitmap(vue.width, vue.height, Bitmap.Config.ARGB_8888)
        regle.runOnUiThread { vue.draw(Canvas(image)) }
        f.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
