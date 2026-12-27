package maison.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import maison.regles.Appel
import maison.regles.Participant
import maison.regles.Phase
import maison.services.Commandes
import maison.services.EtatMusique
import maison.services.Musique
import maison.socle.Role
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransAppelsTest : Ecrans() {
    private fun ecran(grand: Boolean, contenu: @Composable (Contexte) -> Unit) {
        exemple()
        val x = Contexte(central, central.docs.value, if (grand) Role.CENTRAL else Role.TELEPHONE, if (grand) null else "1", samedi)
        regle.setContent { Theme(grand, true, heure) { contenu(x) } }
    }

    private val gestes = mutableListOf<String>()

    private fun appel(grand: Boolean, a: Appel) = ecran(grand) { x ->
        Conversation(x, a, !grand, true, { gestes += "micro" }, { gestes += "camera" }, { gestes += "tourner" }, { gestes += "son" }, { gestes += "inviter $it" }, { gestes += "quitter" }, a.depuis + 134_000) { id, m ->
            Box(m.background(Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFF7FA6C9L + id.hashCode() % 90), androidx.compose.ui.graphics.Color(0xFF2C4F78)))))
        }
    }

    private val visio = Appel(
        "a", Phase.EN_COURS, "2", true, listOf(Participant("t2", "2", camera = true), Participant("t3", "3", micro = false, camera = true), Participant("central", "")),
        listOf("4"), camera = true, depuis = 1_000,
    )

    @Test fun telAppeler() { exemple(); afficher(Role.TELEPHONE, depart = "appels"); photo("tel-appels"); regle.onNodeWithContentDescription("Appel visio, Maison").assertExists() }
    @Test @Config(qualifiers = TAB) fun tabAppeler() { exemple(); afficher(Role.CENTRAL, depart = "appels"); photo("tab-appels"); regle.onNodeWithContentDescription("Appel visio, Maison").assertDoesNotExist() }

    @Test fun telSonne() {
        val r = mutableListOf<Boolean>()
        ecran(false) { Sonne(it, Appel("a", Phase.SONNE, "2", true), {}) { v -> r += v } }; photo("tel-sonne")
        regle.onNodeWithText("Sans caméra").performClick(); regle.onNodeWithText("Répondre").performClick(); assertEquals(listOf(false, true), r)
    }

    @Test @Config(qualifiers = TAB) fun tabSonne() { ecran(true) { Sonne(it, Appel("a", Phase.SONNE, "2", true), {}) {} }; photo("tab-sonne") }
    @Test fun telMot() { ecran(false) { MotRapide(it, "2") { m -> gestes += m.orEmpty() } }; photo("tel-mot"); regle.onNodeWithText("J’arrive").performClick(); assertEquals(listOf("J’arrive"), gestes) }

    @Test fun telVisio() {
        appel(false, visio); photo("tel-visio")
        regle.onNodeWithText("Ça sonne chez Prénom 4").assertExists(); regle.onNodeWithText("02:14").assertExists()
        regle.onNodeWithContentDescription("Changer de caméra").performClick(); regle.onNodeWithText("Quitter").performClick(); assertEquals(listOf("tourner", "quitter"), gestes)
    }

    @Test @Config(qualifiers = TAB) fun tabVisio() { appel(true, visio.copy(invites = emptyList())); photo("tab-visio"); regle.onNodeWithText("Ajouter").performClick(); regle.onNodeWithText("Prénom 4").performClick(); assertEquals(listOf("inviter 4"), gestes) }
    @Test fun telAudio() { appel(false, Appel("a", Phase.EN_COURS, "1", false, listOf(Participant("central", "")), depuis = 1_000)); photo("tel-audio"); regle.onNodeWithText("Ajouter").performClick(); photo("tel-ajouter") }
    @Test fun telAppelle() { appel(false, Appel("a", Phase.APPELLE, "1", false, invites = listOf("", "2", "3", "4"))); photo("tel-appelle") }
    @Test fun telFini() { appel(false, Appel("a", Phase.FINI, "1", false, motif = "Pas de réponse")); photo("tel-fini") }

    private fun musique(vararg e: EtatMusique) { exemple(); e.forEach { Musique.publier(central, it) } }

    private fun pochette(): String {
        val b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        Canvas(b).drawRect(0f, 0f, 300f, 300f, Paint().apply { shader = LinearGradient(0f, 0f, 300f, 300f, Color.rgb(181, 101, 43), Color.rgb(47, 125, 107), Shader.TileMode.CLAMP) })
        return central.joindre(Images.jpeg(b))
    }

    private val morceau = EtatMusique(appli = "Amazon Music", titre = "Titre du morceau", artiste = "Artiste", lecture = true, position = 83_000, duree = 214_000, volume = 40, recherche = true, quand = 1)

    @Test fun telMusique() {
        musique(morceau.copy(pochette = pochette())); afficher(Role.TELEPHONE, depart = "musique")
        regle.waitUntil(5_000) { Images.connue(Musique.etat(central.docs.value)!!.pochette, 480) != null }; photo("tel-musique")
        regle.onNodeWithContentDescription("Pause").performScrollTo().performClick(); regle.onNodeWithContentDescription("Monter le volume").performScrollTo().performClick()
        regle.onNodeWithContentDescription("Titre, artiste ou album").performScrollTo().performTextInput("Jazz"); regle.onNodeWithContentDescription("Chercher et lire").performScrollTo().performClick()
        assertEquals(setOf("pause:0:", "volume:50:", "chercher:0:Jazz"), Commandes.enCours(central.docs.value, Musique.ID).map { "${it.texte("action")}:${it.nombre("valeur")}:${it.texte("texte")}" }.toSet())
    }

    @Test @Config(qualifiers = TAB) fun tabMusique() { musique(morceau.copy(pochette = pochette())); afficher(Role.CENTRAL, depart = "musique"); regle.waitUntil(5_000) { Images.connue(Musique.etat(central.docs.value)!!.pochette, 480) != null }; photo("tab-musique") }
    @Test @Config(qualifiers = TAB) fun tabMusiqueAcces() { musique(EtatMusique(acces = false)); afficher(Role.CENTRAL, depart = "musique"); photo("tab-musique-acces") }
    @Test fun telMusiqueRien() { musique(EtatMusique(volume = 40)); afficher(Role.TELEPHONE, depart = "musique"); photo("tel-musique-rien") }
}
