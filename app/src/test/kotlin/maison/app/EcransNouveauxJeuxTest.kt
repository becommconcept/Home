package maison.app

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import kotlin.random.Random
import kotlinx.serialization.json.JsonPrimitive
import maison.app.jeux.commun.SonJeu
import maison.jeux.bombe.ActionBombe
import maison.jeux.bombe.Bombe
import maison.jeux.bombe.Choix
import maison.jeux.bombe.ConfigBombe
import maison.jeux.bombe.Geste
import maison.jeux.bombe.PartieBombe
import maison.jeux.bombe.PhaseBombe
import maison.app.jeux.commun.JeuApp
import maison.app.jeux.bombe.BombeApp
import maison.app.jeux.territoires.TerritoiresApp
import maison.app.modules.NavalApp
import maison.jeux.commun.Etape
import maison.jeux.commun.Jeu
import maison.jeux.commun.Seance
import maison.jeux.territoires.ActionTerritoires
import maison.jeux.territoires.ConfigTerritoires
import maison.jeux.territoires.FinTerritoires
import maison.jeux.territoires.OrdreTroupes
import maison.jeux.territoires.PartieTerritoires
import maison.jeux.territoires.PhaseTerritoires
import maison.jeux.territoires.PlanTerritoires
import maison.jeux.territoires.Territoires
import maison.regles.Naval
import maison.socle.Modif
import maison.socle.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

private const val PETIT = "w360dp-h740dp-xhdpi"
private const val PAYSAGE = "w1280dp-h800dp-land-xhdpi"

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class EcransNouveauxJeuxTest : Ecrans() {
    private fun b() = Bombe.parties(central.docs.value).first()
    private fun w() = Territoires.parties(central.docs.value).first()
    private fun <P : Seance> lancer(jeu: Jeu<P>, n: Int, creer: () -> String): String {
        exemple(); (5..n).forEach { central.modifier(Modif("p$it", "profil", "$it", mapOf("nom" to JsonPrimitive("Prénom $it")))) }
        listOf("bleu", "orange", "vert").forEachIndexed { i, c -> central.modifier(Modif("c$i", "profil", "${i + 1}", mapOf("couleur" to JsonPrimitive(c)))) }
        val id = creer(); fun p() = jeu.partie(central.docs.value, id)!!
        (2..n).forEach { jeu.rejoindre(poste("$it"), p()) }; jeu.lancer(poste("1"), p()); assertEquals(Etape.EN_COURS, p().etape); return id
    }
    private fun bombe(n: Int, c: ConfigBombe = ConfigBombe()) = lancer(Bombe, n) { Bombe.creer(poste("1"), c) }
    private fun guerre(n: Int, c: ConfigTerritoires = ConfigTerritoires()) = lancer(Territoires, n) { Territoires.creer(poste("1"), c) }
    private fun agir(j: String, g: Geste, z: Int? = null) { Bombe.agir(poste(j), b(), ActionBombe.Agir(Choix(g, z))); regle.waitForIdle() }
    private fun manche(vararg c: Triple<String, Geste, Int?>) { c.forEach { (j, g, z) -> agir(j, g, z) }; if (b().phase == PhaseBombe.ACTIONS) Bombe.passer(central, b()); assertEquals(PhaseBombe.RESOLUTION, b().phase) }
    private fun suite() { if (b().phase != PhaseBombe.ACTIONS) Bombe.passer(central, b()); regle.waitForIdle() }
    /** Attaque au hasard de chacun, sauf ceux cités. */
    private fun tour(sauf: Set<String> = emptySet(), h: Random = Random(7)) {
        val p = w(); p.enVie.filter { it !in sauf }.forEach { j ->
            val s = p.siens(j).maxBy { p.secteurs[it].troupes }; val v = p.secteurs[s].voisins.filter { p.secteurs[it].maitre != j }.ifEmpty { p.secteurs[s].voisins }.random(h)
            Territoires.agir(poste(j), w(), ActionTerritoires.Valider(PlanTerritoires(mapOf(s to p.renforts(j)), listOf(OrdreTroupes(s, v, p.secteurs[s].troupes + p.renforts(j) - 1)))))
        }
        if (sauf.isEmpty()) assertTrue(w().phase != PhaseTerritoires.ORDRES)
    }
    private fun tours(n: Int) = repeat(n) { if (w().phase == PhaseTerritoires.RESOLUTION) Territoires.passer(central, w()); if (w().phase == PhaseTerritoires.ORDRES) tour(h = Random(it)) }
    private fun toucher(s: Int) {
        val c = w().secteurs[s]
        regle.onNode(hasContentDescription("Carte de", substring = true)).performTouchInput { val o = Offset(width * c.x / 1000f, height * c.y / 1000f); down(o); up() }; regle.waitForIdle()
    }

    @Test fun telListeCommune() {
        val id = bombe(3); Territoires.creer(poste("2"), ConfigTerritoires()); Naval.creer(poste("3")); afficher(Role.TELEPHONE, depart = "bombe", seul = false); photo("jeux-tel-liste")
        regle.onNodeWithText("Naval").assertDoesNotExist()
        // De la page de la bombe, on crée et on ouvre une partie d'un autre jeu.
        regle.onNodeWithText("Territoires").performClick(); regle.onNodeWithText("Nouvelle partie").performClick(); regle.waitForIdle(); assertEquals("1", w().createur); regle.onNodeWithText("En attente d’un autre joueur").assertExists(); photo("territoires-tel-salon")
        Territoires.supprimer(poste("1"), w()); regle.waitForIdle(); regle.onNodeWithText("Cette partie a été supprimée.").assertExists()
        val code = Bombe.partie(central.docs.value, id)!!.code; regle.onNodeWithContentDescription("Actions de la partie $code").performScrollTo().performClick(); photo("bombe-tel-actions")
        regle.onNodeWithText("Recommencer").performClick(); regle.onNodeWithText("Recommencer").performClick(); regle.waitForIdle(); assertEquals(3, b().version)
        regle.onNodeWithContentDescription("Actions de la partie $code").performClick(); regle.onNodeWithText("Supprimer la partie").performClick(); regle.onNodeWithText("Supprimer").performClick(); regle.waitForIdle(); assertNull(Bombe.partie(central.docs.value, id))
    }
    /** Le bouton du téléphone suffit, que la partie vienne d'un téléphone ou de l'écran central. */
    private fun <P : Seance> lanceDuTelephone(j: JeuApp<P>, parCentral: Boolean) {
        exemple(); val id = j.jeu.creer(if (parCentral) central else poste("1")); fun p() = j.jeu.partie(central.docs.value, id)!!
        afficher(Role.TELEPHONE, depart = "${j.module.id}/$id")
        if (parCentral) { regle.onNodeWithText("Rejoindre").performClick(); regle.waitForIdle() }
        regle.onNodeWithText("En attente d’un autre joueur").assertExists(); j.jeu.rejoindre(poste("2"), p()); regle.waitForIdle()
        // Tout inscrit peut lancer, une personne qui n'a pas rejoint la partie non.
        assertTrue(p().peutLancer("2")); assertFalse(p().peutLancer("3"))
        regle.onNodeWithText("Lancer la partie").performClick(); regle.waitForIdle(); assertEquals(Etape.EN_COURS, p().etape)
    }
    /** Une partie proposée par un autre se lance aussi de ce téléphone. */
    @Test fun lancerSansEtreCreateur() {
        exemple(); val id = Bombe.creer(poste("2")); afficher(Role.TELEPHONE, depart = "bombe/$id"); regle.onNodeWithText("Rejoindre").performClick(); regle.waitForIdle()
        regle.onNodeWithText("Lancer la partie").performClick(); regle.waitForIdle(); assertEquals(Etape.EN_COURS, b().etape)
    }
    @Test fun lancerNaval() = lanceDuTelephone(NavalApp, false)
    @Test fun lancerNavalCentral() = lanceDuTelephone(NavalApp, true)
    @Test fun lancerTerritoires() = lanceDuTelephone(TerritoiresApp, false)
    @Test fun lancerTerritoiresCentral() = lanceDuTelephone(TerritoiresApp, true)
    @Test fun lancerBombe() = lanceDuTelephone(BombeApp, false)
    @Test fun lancerBombeCentral() = lanceDuTelephone(BombeApp, true)
    @Test @Config(qualifiers = TAB) fun tabListeCommune() { bombe(6); guerre(4); afficher(Role.CENTRAL, depart = "territoires", seul = false); photo("jeux-tab-liste") }
    @Test @Config(qualifiers = PETIT) fun petitOnglet() { exemple(); afficher(Role.TELEPHONE, depart = PAGE_JEUX, seul = false); photo("jeux-petit-onglet") }

    @Test fun telBombe() {
        val id = bombe(4); afficher(Role.TELEPHONE, depart = "bombe/$id"); regle.onNodeWithText("Choisissez une action").assertExists(); photo("bombe-tel-action")
        regle.onNodeWithText("Bombe").performClick(); regle.onNodeWithText("Touchez une zone").assertExists(); regle.onNodeWithContentDescription("${b().zones[4].nom}, calme").performClick(); regle.waitForIdle(); photo("bombe-tel-choisie")
        regle.onNodeWithText("Poser la bombe : ${b().zones[4].nom}").performClick(); regle.waitForIdle(); assertEquals(setOf("1"), b().prets); photo("bombe-tel-pret")
        regle.onNodeWithText("Changer d’action").performClick(); regle.waitForIdle(); assertTrue(b().prets.isEmpty())
        manche(Triple("1", Geste.BOMBE, 4), Triple("2", Geste.LEURRE, 0), Triple("3", Geste.SCANNER, 4)); regle.waitForIdle(); photo("bombe-tel-indices"); suite()
        agir("1", Geste.SCANNER, 0); manche(); suite(); photo("bombe-tel-carnet"); regle.onNodeWithText("Votre bombe", substring = true).assertDoesNotExist(); regle.onNodeWithText("votre bombe explose", substring = true).assertExists()
        regle.onNodeWithText("Cacher mon jeu").performScrollTo().performClick(); regle.waitForIdle(); regle.onNodeWithText("votre bombe explose", substring = true).assertDoesNotExist()
    }

    @Test fun telVote() {
        val id = bombe(4); manche(Triple("2", Geste.BOMBE, 4)); suite(); repeat(3) { manche(); suite() }; assertEquals(PhaseBombe.VOTE, b().phase)
        afficher(Role.TELEPHONE, depart = "bombe/$id"); regle.onNodeWithText("Prénom 2").performClick(); photo("bombe-tel-vote"); regle.onNodeWithText("Accuser Prénom 2").performClick(); regle.waitForIdle()
        Bombe.agir(poste("3"), b(), ActionBombe.Voter("2")); Bombe.agir(poste("4"), b(), ActionBombe.Voter("1")); Bombe.agir(poste("2"), b(), ActionBombe.Voter("4")); regle.waitForIdle()
        assertTrue(b().verdict!!.demasque); regle.onNodeWithText("C’était Prénom 2 !").assertExists(); photo("bombe-tel-verdict")
    }
    @Test @Config(qualifiers = PETIT) fun petitBombe() { val id = bombe(6); manche(Triple("1", Geste.BOMBE, 5), Triple("2", Geste.LEURRE, 5), Triple("3", Geste.LEURRE, 9)); suite(); afficher(Role.TELEPHONE, depart = "bombe/$id"); photo("bombe-petit") }

    private fun belle(n: Int): String { val id = bombe(n); manche(Triple("1", Geste.BOMBE, 4), Triple("2", Geste.LEURRE, 4), Triple("3", Geste.SCANNER, 1)); suite(); manche(Triple("1", Geste.LEURRE, 7), Triple("4", Geste.BOMBE, 2)); suite(); manche(Triple("3", Geste.BOMBE, 4)); suite(); return id }
    @Test @Config(qualifiers = TAB) fun tabBombe() {
        val id = belle(4); afficher(Role.CENTRAL, depart = "bombe/$id"); photo("bombe-tab-actions"); manche(Triple("2", Geste.DESAMORCER, 7)); regle.waitForIdle(); regle.onNodeWithText("Explosion !").assertExists(); photo("bombe-tab-explosion")
        // Rien de ce que montre l'écran central avant le vote ne nomme l'auteur.
        listOf("bombe de", "votre", "A posé").forEach { regle.onNode(hasText(it, substring = true)).assertDoesNotExist() }
        suite(); photo("bombe-tab-vote"); listOf("2", "3").forEach { Bombe.agir(poste(it), b(), ActionBombe.Voter("1")) }; Bombe.passer(central, b()); regle.waitForIdle(); photo("bombe-tab-verdict")
        while (b().phase != PhaseBombe.FINIE) Bombe.passer(central, b()); regle.waitForIdle(); photo("bombe-tab-fin"); regle.onNodeWithText("Rejouer").performClick(); regle.waitForIdle(); assertEquals(1, b().manche)
    }
    @Test @Config(qualifiers = TAB) fun tabBombeSix() { val id = belle(6); afficher(Role.CENTRAL, depart = "bombe/$id"); photo("bombe-tab-six") }
    @Test @Config(qualifiers = PAYSAGE) fun paysageBombe() { val id = belle(5); afficher(Role.CENTRAL, depart = "bombe/$id"); photo("bombe-paysage") }

    @Test fun telOrdres() {
        val id = guerre(4); afficher(Role.TELEPHONE, depart = "territoires/$id"); photo("territoires-tel-renforts")
        val (a, c) = w().siens("1").sortedByDescending { s -> w().secteurs[s].voisins.count { w().secteurs[it].maitre != "1" } }
        regle.onNodeWithText("Encore 3 renforts à placer").assertExists(); toucher(a); toucher(a); toucher(c)
        // Les renforts placés, l'écran passe aux ordres.
        regle.onNodeWithText("Valider sans déplacer de troupe").assertExists(); val v = w().secteurs[a].voisins.first { w().secteurs[it].maitre != "1" }
        toucher(a); photo("territoires-tel-cibles"); toucher(v); regle.onNodeWithText("attaquent ${w().secteurs[v].nom}").assertExists(); regle.onNodeWithContentDescription("Une troupe de moins").performClick(); regle.waitForIdle(); photo("territoires-tel-ordres")
        regle.onNodeWithText("Valider mes ordres").performClick(); regle.waitForIdle(); assertEquals(setOf("1"), w().prets)
        assertEquals(PlanTerritoires(mapOf(a to 2, c to 1), listOf(OrdreTroupes(a, v, 4))), Territoires.vue(central.docs.value, w(), "1")!!.plan); photo("territoires-tel-donnes")
        tour(sauf = setOf("1")); regle.waitForIdle(); assertEquals(PhaseTerritoires.RESOLUTION, w().phase); photo("territoires-tel-combats"); regle.onNodeWithText("Tour suivant").performClick(); regle.waitForIdle(); assertEquals(2, w().tour)
    }
    @Test fun telOrdreAnnule() {
        val id = guerre(2); afficher(Role.TELEPHONE, depart = "territoires/$id"); val a = w().siens("1")[0]; repeat(3) { toucher(a) }; toucher(a); toucher(w().secteurs[a].voisins[0])
        regle.onNode(hasText("Renforts")).performClick(); regle.waitForIdle(); regle.onNodeWithText("${w().secteurs[a].nom} +3").performScrollTo().performClick(); regle.waitForIdle()
        // Retirer un renfort promis à une attaque annule cette attaque.
        regle.onNodeWithText("0 sur 4").assertExists(); regle.onNodeWithText("Encore 1 renfort à placer").assertIsNotEnabled()
        regle.onNodeWithContentDescription("${w().secteurs[a].nom}, Prénom 1, 6 troupes").performSemanticsAction(SemanticsActions.OnClick); regle.waitForIdle(); regle.onNodeWithText("Valider sans déplacer de troupe").assertExists()
    }
    @Test @Config(qualifiers = PETIT) fun petitGuerre() { val id = guerre(6); tours(3); Territoires.passer(central, w()); afficher(Role.TELEPHONE, depart = "territoires/$id"); photo("territoires-petit") }
    @Test fun telSoutien() {
        val id = guerre(3, ConfigTerritoires(FinTerritoires.ELIMINATION)); var g = 0
        // Les deux autres marchent chacun leur plus grosse troupe droit vers le joueur 1, qui ne fait rien.
        fun vers(p: PartieTerritoires, depart: Int): Int { val venu = mutableMapOf(depart to depart); val file = ArrayDeque(listOf(depart))
            while (file.isNotEmpty()) { val s = file.removeFirst(); if (p.secteurs[s].maitre == "1") { var e = s; while (venu.getValue(e) != depart) e = venu.getValue(e); return e }; p.secteurs[s].voisins.filter { it !in venu }.forEach { venu[it] = s; file += it } }
            error("aucun chemin") }
        while (w().phase != PhaseTerritoires.FINIE && !w().elimine("1") && g++ < 60) { if (w().phase == PhaseTerritoires.RESOLUTION) Territoires.passer(central, w()); val p = w(); p.enVie.filter { it != "1" }.forEach { j ->
            val s = p.siens(j).maxBy { p.secteurs[it].troupes }
            Territoires.agir(poste(j), w(), ActionTerritoires.Valider(PlanTerritoires(mapOf(s to p.renforts(j)), listOf(OrdreTroupes(s, vers(p, s), p.secteurs[s].troupes + p.renforts(j) - 1))))) }
            Territoires.agir(poste("1"), w(), ActionTerritoires.Valider(PlanTerritoires())); }
        assertTrue(w().elimine("1")); assertEquals(PhaseTerritoires.RESOLUTION, w().phase); Territoires.passer(central, w())
        afficher(Role.TELEPHONE, depart = "territoires/$id"); val s = w().siens(w().enVie[0])[0]; toucher(s); photo("territoires-tel-soutien"); regle.onNodeWithText("Soutenir ${w().secteurs[s].nom}").performClick(); regle.waitForIdle(); assertTrue("1" in w().prets); assertEquals(PhaseTerritoires.ORDRES, w().phase)
    }

    @Test @Config(qualifiers = TAB) fun tabGuerre() {
        val id = guerre(4); afficher(Role.CENTRAL, depart = "territoires/$id"); tour(sauf = setOf("3", "4")); regle.waitForIdle(); photo("territoires-tab-ordres")
        // Les ordres déjà donnés n'apparaissent pas : la carte est celle du début du tour.
        assertNull(w().rapport); assertFalse("\"plans\"" in central.docs.value.values.first { it.type == "territoires" }.champs.toString())
        tour(sauf = setOf("1", "2")); regle.waitForIdle(); photo("territoires-tab-combats"); tours(4); regle.waitForIdle(); photo("territoires-tab-milieu")
    }
    @Test @Config(qualifiers = TAB) fun tabGuerreSix() { val id = guerre(6); tours(5); afficher(Role.CENTRAL, depart = "territoires/$id"); photo("territoires-tab-six"); Territoires.passer(central, w()); regle.waitForIdle(); photo("territoires-tab-six-ordres") }
    @Test @Config(qualifiers = PAYSAGE) fun paysageGuerre() { val id = guerre(5); tours(4); afficher(Role.CENTRAL, depart = "territoires/$id"); photo("territoires-paysage") }
    @Test @Config(qualifiers = TAB) fun tabFin() { val id = guerre(2, ConfigTerritoires(tours = 3)); tours(3); assertEquals(PhaseTerritoires.FINIE, w().phase); afficher(Role.CENTRAL, depart = "territoires/$id"); photo("territoires-tab-fin"); regle.onNodeWithText("Rejouer").performClick(); regle.waitForIdle(); assertEquals(1, w().tour) }

    /** Troupes en marche, puis résultat, et explosion animée, comme sur la tablette. */
    @Test @Config(qualifiers = TAB) fun tabAnime() {
        val id = guerre(4); Decor.anime = true
        try {
            regle.mainClock.autoAdvance = false; afficher(Role.CENTRAL, depart = "territoires/$id"); regle.mainClock.advanceTimeBy(500); tour(); regle.mainClock.advanceTimeBy(1_500); photo("territoires-tab-marche"); regle.mainClock.advanceTimeBy(1_600); photo("territoires-tab-choc"); regle.mainClock.advanceTimeBy(3_000)
        } finally { Decor.anime = false }
    }
    @Test fun sons() = SonJeu.entries.forEach { s -> assertTrue("$s", s.echantillons.maxOf { kotlin.math.abs(it.toInt()) } in 4_000..Short.MAX_VALUE.toInt()); assertTrue(kotlin.math.abs(s.echantillons.last().toInt()) < 400) }
}
