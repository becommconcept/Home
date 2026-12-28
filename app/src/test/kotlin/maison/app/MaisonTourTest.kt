package maison.app

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import maison.regles.Saison
import maison.services.Irobot
import maison.services.Ohme
import maison.services.Service
import maison.services.ServiceOhme
import maison.services.ServiceTondeuse
import maison.services.Stiga
import maison.socle.Role
import maison.socle.ecrire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

class MaisonTourTest : Ecrans() {
    @Test fun leTourSeReferme() {
        assertEquals(0, VuesMaison.vue(0f))
        assertEquals(0, VuesMaison.vue(36f))
        assertEquals(35, VuesMaison.vue(-1f))
        assertEquals(1, VuesMaison.vue(73.2f))
        assertEquals(36f, VuesMaison.repos(30f), 0f)
        assertEquals(0f, VuesMaison.repos(-10f), 0f)
    }

    @Test fun toutesLesVuesExistent() {
        val assets = RuntimeEnvironment.getApplication().assets
        val decors = listOf(false, true).flatMap { nuit -> Saison.entries.map { Decor.ambiance(Temps(it), nuit) } + Decor.ambiance(Temps(neige = true), nuit) }
        for (d in decors) for (v in 0 until VuesMaison.NOMBRE) assets.open(VuesMaison.fichier(d, v)).use { assertNotNull(it) }
    }

    @Test @Config(qualifiers = TAB) fun tabMaisonTournee() {
        exemple(); afficher(Role.CENTRAL)
        regle.onNodeWithContentDescription("Vue de la maison").performTouchInput { swipeLeft(durationMillis = 600) }
        photo("tab-maison-tournee")
    }

    @Test fun unPointDuJardinSuitLaMaison() {
        val face = VuesMaison.placer(Lieu(-300f, 0f, 0f), 0)
        val dos = VuesMaison.placer(Lieu(-300f, 0f, 0f), 18)
        assertEquals(239.5f, face.x, .1f); assertEquals(372.9f, face.y, .1f)
        assertEquals(839.5f, dos.x, .1f); assertEquals(372.9f, dos.y, .1f)
        // De côté, il passe devant ou derrière la maison, jamais hors de l'image.
        assertEquals(229.3f, VuesMaison.placer(Lieu(-300f, 0f, 0f), 9).y, .1f)
        assertEquals(516.5f, VuesMaison.placer(Lieu(-300f, 0f, 0f), 27).y, .1f)
    }

    private fun tondeuse(vararg champs: Pair<String, Any?>) = central.ecrire(Service.TYPE, ServiceTondeuse.ID, "nom" to "Tondeuse du jardin", "batterie" to 71, "lu" to 1_798_300_000_000, *champs)
    private fun point() = regle.onNodeWithContentDescription("Tondeuse sur la maison")
    private fun fiche() = regle.onNodeWithText("Voir dans Maison")
    private fun tourner(fois: Int) = repeat(fois) {
        val actions = regle.onNodeWithContentDescription("Vue de la maison").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        regle.runOnUiThread { actions[0].action() }
        regle.waitForIdle()
    }

    @Test @Config(qualifiers = TAB) fun lePointMontreLEtatPuisMeneAMaison() {
        exemple(); tondeuse("etat" to Stiga.TONTE, "total" to 35); afficher(Role.CENTRAL)
        fiche().assertDoesNotExist()
        photo("tab-maison-point")
        point().performClick(); fiche().assertExists(); photo("tab-maison-point-ouvert")
        point().performClick(); fiche().assertDoesNotExist()
        point().performClick()
        regle.onNodeWithContentDescription("Vue de la maison").performTouchInput { click(bottomRight - Offset(20f, 20f)) }
        fiche().assertDoesNotExist()
        point().performClick(); fiche().performClick()
        regle.onNodeWithContentDescription("Installer STIGA.GO").assertExists()
    }

    @Test @Config(qualifiers = TAB) fun lePointSuitLeDoigt() {
        exemple(); tondeuse("etat" to Stiga.BLOQUEE, "panne" to "elle est soulevée"); afficher(Role.CENTRAL, nuit = true)
        val avant = point().fetchSemanticsNode().boundsInRoot
        point().performClick()
        for (i in 1..3) { tourner(1); photo("tab-maison-point-tour$i") }
        assertNotEquals(avant, point().fetchSemanticsNode().boundsInRoot)
        regle.onNodeWithContentDescription("Vue de la maison").performTouchInput { swipeLeft(durationMillis = 600) }
        fiche().assertExists()
    }

    @Test @Config(qualifiers = TAB) fun sansLiaisonLePointLeDit() {
        exemple(); afficher(Role.CENTRAL)
        point().performClick()
        regle.onNodeWithText("À relier dans les réglages").assertExists(); photo("tab-maison-point-non-relie")
    }

    @Test fun lesIconesNeSeRecouvrentJamais() {
        fun r(id: String, l: Lieu, trait: Boolean) = Repere(id, id, 0, l, trait, false, false) {}
        for (robots in 0..3) {
            val tous = List(robots) { r("robot$it", Lieu.toit(it, robots), false) } + r("tondeuse", Lieu.TONDEUSE, true) + r("borne", Lieu.BORNE, true)
            for (v in 0 until VuesMaison.NOMBRE) {
                val p = disposer(tous, v).values.toList()
                for (i in p.indices) { assertTrue("vue $v ${p[i]}", p[i].x in 40f..1040f && p[i].y in 60f..700f); for (j in 0 until i) assertTrue("vue $v, $robots robots : ${p[i]} et ${p[j]}", (p[i] - p[j]).getDistance() > 60f) }
            }
        }
    }

    @Test @Config(qualifiers = TAB) fun lesAppareilsSontAleurPlace() {
        exemple(); tondeuse("etat" to Stiga.BASE)
        listOf("Salon" to Irobot.TRAVAIL, "Étage" to Irobot.BASE).forEach { (nom, etat) -> central.ecrire(Service.TYPE, "robot-$nom", "nom" to nom, "modele" to "Roomba", "etat" to etat, "batterie" to 64, "lu" to 1_798_300_000_000) }
        central.ecrire(Service.TYPE, ServiceOhme.ID, "etat" to Ohme.CHARGE, "watts" to 7200, "batterie" to 64, "lu" to 1_798_300_000_000)
        afficher(Role.CENTRAL); photo("vue3d-0")
        regle.onNodeWithContentDescription("Salon sur la maison").performClick(); regle.onNodeWithText("Au travail").assertExists(); photo("vue3d-robot")
        regle.onNodeWithContentDescription("Borne de recharge sur la maison").performClick(); regle.onNodeWithText("7,2 kW, batterie à 64\u00A0%").assertExists(); photo("vue3d-borne")
        regle.onNodeWithContentDescription("Borne de recharge sur la maison").performClick()
        for (i in 1..3) { tourner(1); photo("vue3d-$i") }
    }

    @Test fun lesNomsDePiecesNeSeRecouvrentPas() {
        // Tailles d'un nom long, sur l'écran central puis sur un téléphone.
        for ((taille, plafond) in listOf(Size(300f, 48f) to 130f, Size(400f, 66f) to 12f)) for (v in 0 until VuesMaison.NOMBRE) {
            val p = disposerNoms(Pieces.TOUTES.filter { Pieces.visible(it, v) }.map { it to taille }, v, plafond).values.toList()
            for (i in p.indices) for (j in 0 until i) assertFalse("vue $v, $taille : ${p[i]} et ${p[j]}", p[i].overlaps(p[j]))
        }
    }

    private fun toutRelie() {
        exemple(); tondeuse("etat" to Stiga.BASE)
        listOf("Salon" to Irobot.TRAVAIL, "Étage" to Irobot.BASE).forEach { (nom, etat) -> central.ecrire(Service.TYPE, "robot-$nom", "nom" to nom, "modele" to "Roomba", "etat" to etat, "batterie" to 64, "lu" to 1_798_300_000_000) }
        central.ecrire(Service.TYPE, ServiceOhme.ID, "etat" to Ohme.CHARGE, "watts" to 7200, "batterie" to 64, "lu" to 1_798_300_000_000)
    }

    @Test fun unTelephoneOuvreLaMaisonEn3D() {
        toutRelie(); afficher(Role.TELEPHONE); photo("tel-accueil-3d")
        regle.onNodeWithText("Voir la maison en 3D").performClick(); photo("tel-3d")
        regle.onNodeWithContentDescription("Salon sur la maison").performClick(); regle.onNodeWithText("Au travail").assertExists(); photo("tel-3d-fiche")
        regle.onNodeWithText("Pièces").performClick(); photo("tel-3d-pieces")
        regle.onNodeWithContentDescription("Pièces : Pièce à vivre, Salle de bain, Chambre 3, Chambre d’amis, Bureau").assertExists()
        regle.onNodeWithContentDescription("Retour").performClick(); regle.onNodeWithText("Voir la maison en 3D").assertExists()
    }

    @Test @Config(qualifiers = TAB) fun lesPiecesSurLEcranCentral() {
        toutRelie(); Pieces.TOUTES[4].let { central.ecrire(Pieces.TYPE, it.id, "nom" to "Chambre des enfants") }; central.ecrire(Pieces.TYPE, "4", "nom" to "")
        afficher(Role.CENTRAL); regle.onNodeWithText("Voir la maison en 3D").assertDoesNotExist()
        regle.onNodeWithText("Pièces").performClick(); photo("tab-pieces-0")
        regle.onNodeWithContentDescription("Pièces : Pièce à vivre, Chambre des enfants, Chambre d’amis, Bureau").assertExists()
        tourner(2); photo("tab-pieces-18"); regle.onNodeWithContentDescription("Pièces : Chambre 1, Chambre 2").assertExists()
    }

    @Test fun lesPiecesSeNommentDansLesReglages() {
        exemple()
        regle.setContent { Theme(false, false, heure) { androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) { val d by central.docs.collectAsState(); NomsPieces(Contexte(central, d, Role.TELEPHONE, "1", samedi)) } } }
        regle.onNodeWithContentDescription("Nom de la pièce").performTextReplacement("Chambre du haut ")
        regle.onNodeWithText("Chambre 2").assertDoesNotExist(); photo("tel-noms-pieces")
        regle.onNodeWithContentDescription("Choisir une pièce").performClick(); photo("tel-noms-pieces-liste"); regle.onNodeWithText("Bureau").performScrollTo().performClick()
        regle.onNodeWithContentDescription("Nom de la pièce").performTextReplacement("Atelier")
        regle.onNodeWithText("Enregistrer les 2 noms").performScrollTo().performClick(); regle.waitForIdle()
        assertEquals("Chambre du haut", Pieces.nom(central.docs.value, Pieces.TOUTES[0])); assertEquals("Atelier", Pieces.nom(central.docs.value, Pieces.TOUTES[6])); assertEquals("Chambre 2", Pieces.nom(central.docs.value, Pieces.TOUTES[1]))
    }

    @Test fun leZoomGardeLePointSousLesDoigts() {
        val cadre = Size(1080f, 760f); val centre = Offset(400f, 300f)
        val z = Zoom().pincer(2f, centre, Offset.Zero, cadre)
        assertEquals(2f, z.echelle, 0f); assertEquals(centre, Cadrage(1080f, 0f, z).ecran(centre))
        // Jamais plus petit que le cadre, ni au-delà des bords, ni flou.
        assertEquals(Zoom(), z.pincer(.1f, centre, Offset(50f, 50f), cadre)); assertEquals(Zoom.MAX, z.pincer(9f, centre, Offset.Zero, cadre).echelle, 0f)
        assertEquals(Offset.Zero, z.pincer(1f, centre, Offset(5000f, 5000f), cadre).coin); assertEquals(Offset(-1080f, -760f), z.pincer(1f, centre, Offset(-5000f, -5000f), cadre).coin)
    }

    private fun icone(nom: String) = regle.onNodeWithContentDescription("$nom sur la maison").fetchSemanticsNode().positionInRoot
    private fun pincer(vers: Float, de: Float) = regle.onNodeWithContentDescription("Vue de la maison").performTouchInput {
        pinch(center - Offset(de, 0f), center - Offset(vers, 0f), center + Offset(de, 0f), center + Offset(vers, 0f), 300)
    }

    /** Sur un téléphone, la vue est dans une page qui défile et les doigts peuvent se poser sur une icône. */
    @Test fun deuxDoigtsZoomentEtDezooment() {
        toutRelie(); afficher(Role.TELEPHONE, depart = VUE3D, seul = false); val ecart = { (icone("Salon") - icone("Étage")).getDistance() }
        val avant = ecart(); pincer(400f, 200f); regle.waitForIdle(); photo("tel-3d-zoom")
        assertTrue("$avant puis ${ecart()}", ecart() > avant * 1.7f)
        regle.onNodeWithText("Pièces").performClick(); photo("tel-3d-zoom-pieces"); regle.onNodeWithText("Appareils").performClick()
        pincer(100f, 400f); regle.waitForIdle(); assertEquals(avant, ecart(), 1f)
        regle.onNodeWithContentDescription("Vue de la maison").performTouchInput { swipeLeft(durationMillis = 600) }; regle.waitForIdle(); assertNotEquals(avant, ecart(), 1f)
    }

    @Test @Config(qualifiers = TAB) fun zoomSurLEcranCentral() { toutRelie(); afficher(Role.CENTRAL); pincer(500f, 250f); photo("tab-3d-zoom") }
}
