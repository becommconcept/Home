package maison.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import maison.app.modules.SonNaval
import maison.regles.ConfigNavale
import maison.regles.MoteurNaval
import maison.regles.Naval
import maison.regles.OrdreNaval
import maison.regles.PhaseNavale
import maison.socle.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import kotlin.random.Random

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransNavalTest : Ecrans() {
    private fun p() = Naval.parties(central.docs.value).first()
    private fun de(qui: String?, o: OrdreNaval) { Naval.demander(if (qui == null) central else poste(qui), o); regle.waitForIdle() }
    private fun hasard(graine: Int) = MoteurNaval.flotteAuHasard(p().taille, p().recifs, p().config.flotte, Random(graine))

    /** Partie lancée à `n` joueurs, créée par le premier. */
    private fun partie(n: Int, config: ConfigNavale = ConfigNavale()): String {
        exemple(); (5..n).forEach { central.modifier(maison.socle.Modif("p$it", "profil", "$it", mapOf("nom" to kotlinx.serialization.json.JsonPrimitive("Prénom $it")))) }
        val id = Naval.creer(poste("1"), config); (2..n).forEach { de("$it", OrdreNaval.Rejoindre(id)) }; de("1", OrdreNaval.Lancer(id, 1)); return id
    }
    private fun placerTous(sauf: String? = null) = p().joueurs.filter { it.id != sauf }.forEach { j ->
        var g = 0; while (p().phase == PhaseNavale.PLACEMENT && !p().joueur(j.id)!!.pret) de(j.id, OrdreNaval.Placer(p().id, p().version, hasard(j.id.toInt() * 100 + g++)))
    }
    private fun tirer(case: Int) = de(p().actif!!, OrdreNaval.Tirer(p().id, p().version, p().coup, case))
    /** Quelques tirs, dont des touches, un double impact et un navire coulé. */
    private fun engager() {
        val complet = { Naval.complete(central.docs.value, p().id)!! }
        val double = complet().let { q -> (0 until q.taille * q.taille).firstOrNull { q.occupants(it).size > 1 } }
        (listOfNotNull(double, 3, 40, 77) + complet().navires.last { it.cases.size == 2 }.cases).distinct().forEach { if (p().phase == PhaseNavale.COMBAT && p().ciblable(it)) tirer(it) }
    }
    private fun toucher(case: Int) = regle.onNode(hasContentDescription("Grille de", substring = true)).performTouchInput {
        val marge = width * .052f; val k = (width - marge) / p().taille; val o = Offset(marge + (case % p().taille + .5f) * k, marge + (case / p().taille + .5f) * k); down(o); up()
    }.also { regle.waitForIdle() }

    @Test fun telOnglet() {
        exemple(); afficher(Role.TELEPHONE, depart = "echecs", seul = false); photo("naval-tel-onglet")
        regle.onNodeWithText("Bataille navale").performClick(); regle.onNodeWithText("Nouvelle partie").performClick(); regle.waitForIdle()
        assertEquals("1", p().createur); regle.onNodeWithText("En attente d’un autre joueur").assertExists()
        de("2", OrdreNaval.Rejoindre(p().id)); photo("naval-tel-salon")
        regle.onNodeWithText("Grande").performScrollTo().performClick(); regle.waitForIdle(); assertEquals(5, p().config.flotte.size)
        regle.onNodeWithText("Lancer la partie").performClick(); regle.waitForIdle(); assertEquals(PhaseNavale.PLACEMENT, p().phase)
    }

    @Test @Config(qualifiers = TAB) fun tabOnglet() { exemple(); afficher(Role.CENTRAL, depart = "echecs", seul = false); photo("naval-tab-onglet") }
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun petitOnglet() { exemple(); afficher(Role.TELEPHONE, depart = "echecs", seul = false); photo("naval-petit-onglet") }

    @Test fun telPlacement() {
        val id = partie(2, ConfigNavale(flotte = listOf(3, 2))); afficher(Role.TELEPHONE, depart = "naval/$id"); photo("naval-tel-placement-vide")
        toucher(0); toucher(24); regle.onNodeWithText("Valider ma flotte").assertExists()
        // Le second navire, déjà choisi, tourne quand on le touche ; puis il est posé sur le premier : refusé avant l'envoi.
        toucher(24); toucher(1); regle.waitForIdle(); photo("naval-tel-placement")
        regle.onNodeWithText("Valider ma flotte").performClick(); regle.waitForIdle()
        val pose = Naval.flotte(central.docs.value, p(), "1")!!.navires; assertEquals(listOf(3, 2), pose.map { it.cases.size }); assertTrue(p().joueur("1")!!.pret)
        assertEquals("le navire touché a tourné", listOf(24, 36), pose[1].cases)
        photo("naval-tel-pret")
    }

    @Test fun telRefus() {
        val id = partie(3, ConfigNavale(flotte = listOf(2, 2), couches = 1)); val f = listOf(listOf(0, 1), listOf(24, 25)); de("2", OrdreNaval.Placer(id, 2, f))
        afficher(Role.TELEPHONE, depart = "naval/$id"); toucher(0); toucher(48); regle.onNodeWithText("Valider ma flotte").performClick(); regle.waitForIdle()
        regle.onNodeWithText("Zone saturée : déplacez le navire en rouge.").assertExists(); photo("naval-tel-refus"); assertFalse(p().joueur("1")!!.pret)
    }

    @Test fun telCombat() {
        val id = partie(4); placerTous(); engager()
        while (p().actif != "1") de("1", OrdreNaval.Passer(id, p().version, p().coup))
        afficher(Role.TELEPHONE, depart = "naval/$id"); regle.onNodeWithText("Visez une case").assertExists()
        val libre = (100..224).first { p().ciblable(it) && Naval.flotte(central.docs.value, p(), "1")!!.navires.none { n -> it in n.cases } }
        toucher(libre); photo("naval-tel-combat"); regle.onNodeWithText("Tirer en ${p().nom(libre)}").performClick(); regle.waitForIdle(); assertEquals(libre, p().tirs.last().case)
        // Son propre navire : confirmation d'abord.
        while (p().actif != "1") de("1", OrdreNaval.Passer(id, p().version, p().coup))
        val sien = Naval.flotte(central.docs.value, p(), "1")!!.navires.flatMap { it.cases }.first(p()::ciblable); val avant = p().tirs.size
        toucher(sien); regle.onNodeWithText("Tirer en ${p().nom(sien)}").performClick(); regle.waitForIdle(); assertEquals(avant, p().tirs.size); photo("naval-tel-sabotage")
        regle.onNodeWithText("Tirer").performClick(); regle.waitForIdle(); assertEquals(sien, p().tirs.last().case)
    }

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun petitCombat() { val id = partie(6); placerTous(); engager(); afficher(Role.TELEPHONE, depart = "naval/$id"); photo("naval-petit-combat") }

    @Test fun telElimine() {
        val id = partie(3, ConfigNavale(flotte = listOf(2, 2))); placerTous()
        Naval.complete(central.docs.value, id)!!.navires.filter { it.joueur == "1" }.flatMap { it.cases }.forEach { while (p().actif == "1") de("1", OrdreNaval.Passer(id, 2, p().coup)); if (p().ciblable(it)) tirer(it) }
        assertTrue(p().elimine("1")); afficher(Role.TELEPHONE, depart = "naval/$id"); toucher(50); photo("naval-tel-elimine")
        regle.onNodeWithText("Écho sonar en ${p().nom(50)}").performClick(); regle.waitForIdle(); assertEquals(50, p().signaux.single().case); regle.onNodeWithText("Prochain signal à la manche suivante").assertExists()
    }

    @Test fun telListeEtSuppression() {
        val id = partie(3); placerTous(); engager(); val autre = Naval.creer(poste("2"), ConfigNavale()); afficher(Role.TELEPHONE, depart = "naval"); photo("naval-tel-liste")
        regle.onNodeWithText("Rejoindre").performClick(); regle.waitForIdle(); assertTrue(Naval.partie(central.docs.value, autre)!!.joueur("1") != null)
        de("2", OrdreNaval.Supprimer(autre)); regle.onNodeWithText("Cette partie a été supprimée.").assertExists(); assertNull(Naval.partie(central.docs.value, autre))
        val code = Naval.partie(central.docs.value, id)!!.code
        regle.onNodeWithContentDescription("Actions de la partie $code").performClick(); photo("naval-tel-actions"); regle.onNodeWithText("Recommencer").performClick(); regle.onNodeWithText("Recommencer").performClick(); regle.waitForIdle()
        assertEquals(PhaseNavale.PLACEMENT, Naval.partie(central.docs.value, id)!!.phase)
        regle.onNodeWithContentDescription("Actions de la partie $code").performClick(); regle.onNodeWithText("Supprimer la partie").performClick(); regle.onNodeWithText("Supprimer").performClick(); regle.waitForIdle(); assertNull(Naval.partie(central.docs.value, id))
    }

    @Test @Config(qualifiers = TAB) fun tabSalon() {
        exemple(); afficher(Role.CENTRAL, depart = "naval"); photo("naval-tab-liste-vide"); regle.onNodeWithText("Nouvelle partie").performClick(); regle.waitForIdle(); assertNull(p().createur)
        (1..3).forEach { de("$it", OrdreNaval.Rejoindre(p().id)) }; photo("naval-tab-salon"); regle.onNodeWithText("Lancer la partie").performClick(); regle.waitForIdle(); placerTous(sauf = "3"); photo("naval-tab-placement")
    }

    @Test @Config(qualifiers = TAB) fun tabCombat() { val id = partie(6); placerTous(); engager(); afficher(Role.CENTRAL, depart = "naval/$id"); photo("naval-tab-combat") }

    /** L'annonce apparaît quand le tir arrive sous nos yeux. */
    private fun doubleImpact(nom: String) {
        val id = partie(4); val f = hasard(1); p().joueurs.forEach { j -> de(j.id, OrdreNaval.Placer(id, 2, if (j.id < "3") f else hasard(j.id.toInt() + 40).takeIf { g -> g.flatten().none(f.flatten()::contains) } ?: (60..200).map(::hasard).first { g -> g.flatten().none(f.flatten()::contains) })) }
        assertEquals(PhaseNavale.COMBAT, p().phase); afficher(Role.CENTRAL, depart = "naval/$id"); regle.mainClock.autoAdvance = false; Naval.demander(poste(p().actif!!), OrdreNaval.Tirer(id, 2, 0, f[0][0])); regle.mainClock.advanceTimeBy(500)
        regle.onNodeWithText("DOUBLE IMPACT !").assertExists(); photo(nom); regle.mainClock.advanceTimeBy(3_000); regle.onNodeWithText("DOUBLE IMPACT !").assertDoesNotExist()
    }
    @Test @Config(qualifiers = TAB) fun tabDouble() = doubleImpact("naval-tab-double")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") fun paysage() = doubleImpact("naval-paysage")

    /** Radar, anneaux et explosions en mouvement, comme sur la tablette. */
    @Test @Config(qualifiers = TAB) fun tabAnime() {
        val id = partie(4); placerTous(); engager(); Decor.anime = true
        try {
            regle.mainClock.autoAdvance = false; afficher(Role.CENTRAL, depart = "naval/$id"); regle.mainClock.advanceTimeBy(1_500)
            val avant = p().tirs.size; Naval.demander(poste(p().actif!!), OrdreNaval.Tirer(id, 2, p().coup, (150..224).first(p()::ciblable))); assertEquals(avant + 1, p().tirs.size)
            regle.mainClock.advanceTimeBy(600); photo("naval-tab-anime"); regle.mainClock.advanceTimeBy(5_000)
        } finally { Decor.anime = false }
    }

    @Test @Config(qualifiers = TAB) fun tabFin() {
        val id = partie(2, ConfigNavale(flotte = listOf(3, 2))); placerTous(); val q = Naval.complete(central.docs.value, id)!!
        q.navires.filter { it.joueur == "2" }.flatMap { it.cases }.forEach { while (p().phase == PhaseNavale.COMBAT && p().actif != "1") de(null, OrdreNaval.Passer(id, 2, p().coup)); if (p().ciblable(it)) tirer(it) }
        assertEquals(listOf("1"), p().gagnants); afficher(Role.CENTRAL, depart = "naval/$id"); photo("naval-tab-fin"); regle.onNodeWithText("Victoire de Prénom 1").assertExists()
        regle.onNodeWithText("Rejouer").performClick(); regle.waitForIdle(); assertEquals(3, p().version)
    }

    @Test fun sons() = SonNaval.entries.forEach { s -> assertTrue("$s", s.echantillons.maxOf { kotlin.math.abs(it.toInt()) } in 4_000..Short.MAX_VALUE.toInt()); assertTrue(kotlin.math.abs(s.echantillons.last().toInt()) < 400) }
}
