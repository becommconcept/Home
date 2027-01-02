package maison.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import maison.app.modules.RobotsApp
import maison.app.modules.TondeuseApp
import maison.regles.Alertes
import maison.regles.ArbitreSerrure
import maison.regles.Pauses
import maison.regles.Serrure
import maison.services.Service
import maison.services.ServiceSerrure
import maison.socle.Appareil
import maison.socle.Lien
import maison.socle.Modif
import maison.socle.Role
import maison.socle.ecrire
import maison.socle.enJson
import maison.socle.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

class SerrurePauseTest : Ecrans() {
    private val ms = heure.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val docs get() = central.docs.value
    private fun x(role: Role) = Contexte(central, docs, role, "1", samedi, ms)

    private fun panne() {
        exemple()
        central.ecrire(Service.TYPE, "robot-1", "nom" to "Salon", "modele" to "Roomba Combo", "etat" to "bloque", "batterie" to 82, "lu" to ms, "panne" to "il est coincé, déplacez-le", "vidange" to true)
        central.ecrire(Service.TYPE, "stiga", "nom" to "Tondeuse du jardin", "etat" to "bloquee", "batterie" to 71, "lu" to ms, "panne" to "elle est coincée")
        Alertes.signaler(central, "robot-1-panne", "Salon : il est coincé, déplacez-le.", ms); Alertes.signaler(central, "stiga-panne", "Tondeuse du jardin : elle est coincée.", ms)
    }

    @Test fun telAccueilPuisPause() {
        panne(); assertTrue(RobotsApp.accueil(x(Role.TELEPHONE)) && TondeuseApp.accueil(x(Role.TELEPHONE)))
        afficher(Role.TELEPHONE); photo("tel-alertes")
        regle.onAllNodesWithContentDescription("Alertes de Salon").onFirst().performClick(); photo("tel-pause")
        regle.onNodeWithText("12 h").performClick(); regle.onNodeWithText("12 heures").assertExists(); regle.onNodeWithText("jusqu’à demain à 05:50", substring = true).assertExists()
        regle.onNodeWithText("Tous les robots et la tondeuse").performScrollTo().performClick(); regle.onNodeWithText("Neutraliser").performClick(); regle.waitForIdle()
        val debut = System.currentTimeMillis()
        listOf("robot-1", "stiga").forEach { assertTrue(Pauses.fin(docs, it, debut)!! - debut in 12 * 3_600_000L - 60_000..12 * 3_600_000L) }
    }

    @Test fun enPauseRienNEstAnnonce() {
        panne(); Pauses.poser(central, listOf("robot-1", "stiga"), 3, "1", ms)
        for (role in Role.entries) { val x = x(role); assertFalse(RobotsApp.accueil(x) || TondeuseApp.accueil(x) || RobotsApp.souci(x) || TondeuseApp.souci(x)); assertTrue(AccueilCentral.alertes(x).isEmpty()); assertTrue((RobotsApp.reperes(x) {} + TondeuseApp.reperes(x) {}).none { it.alerte }) }
        afficher(Role.TELEPHONE, depart = "robots"); photo("tel-robot-pause"); regle.onNodeWithText("Alertes en pause jusqu’à 20:50.").assertExists(); regle.onNodeWithText("Il a besoin d’aide", substring = true).assertExists()
        regle.onNodeWithContentDescription("Alertes de Salon, en pause").performClick(); photo("tel-retablir"); regle.onNodeWithText("Rétablir les alertes").performScrollTo().performClick(); regle.waitForIdle()
        assertNull(Pauses.fin(docs, "robot-1", ms)); assertEquals(listOf("robot-1-panne"), AccueilCentral.alertes(x(Role.CENTRAL)).map { it.id })
    }
    @Test @Config(qualifiers = TAB) fun tabPause() { panne(); afficher(Role.CENTRAL, depart = "robots", seul = false); photo("tab-page-pause"); regle.onNodeWithContentDescription("Alertes de Tondeuse du jardin").performClick(); photo("tab-pause") }

    private fun serrure(acces: Map<String, String>, phase: String? = null) {
        exemple(); val a = ArbitreSerrure { ms }
        central.ecrire(Service.TYPE, ServiceSerrure.ID, "nom" to "Porte d’entrée", "batterie" to 64, "signal" to -67, "lu" to ms)
        a.trancher(central, true, null, "central", Modif("h", Serrure.ORDRE, "h", mapOf("faire" to "habiliter".enJson(), "contenu" to json.parseToJsonElement(acces.entries.joinToString(",", "{", "}") { "\"${it.key}\":\"${it.value}\"" }))))
        if (phase != null) central.ecrire(Serrure.TYPE, "maison", "phase" to phase, "quand" to ms - 5_000, "qui" to "1", "motif" to "La serrure n’a pas répondu.")
    }
    @Test fun telSerrure() {
        serrure(mapOf("1" to "central"), "OUVERTE"); afficher(Role.TELEPHONE, depart = "serrure"); photo("tel-serrure")
        // Téléphone sans code : rien ne part.
        regle.onNodeWithText("Déverrouiller la porte").performClick(); regle.onNodeWithText("Protégez d’abord ce téléphone", substring = true).assertExists(); assertEquals("OUVERTE", Serrure.etat(docs).phase.name)
        regle.onNodeWithText("Voir le journal").performClick(); regle.onNodeWithText("Téléphones habilités changés").assertExists()
    }
    @Test fun telSerrureHorsLigne() { serrure(mapOf("1" to "central"), "ECHEC"); afficher(Role.TELEPHONE, depart = "serrure", lien = Lien.CHERCHE); regle.onNodeWithText("Déverrouiller la porte").assertIsNotEnabled(); regle.onNodeWithText("La serrure n’a pas répondu.").assertExists() }
    @Test fun telSerrureNonHabilite() { serrure(mapOf("1" to "autre")); afficher(Role.TELEPHONE, depart = "serrure"); regle.onNodeWithText("Déverrouiller la porte").assertDoesNotExist(); regle.onNodeWithText("n’est pas habilité", substring = true).assertExists() }
    @Test @Config(qualifiers = TAB) fun tabSerrure() { serrure(emptyMap()); afficher(Role.CENTRAL, depart = "serrure"); regle.onNodeWithText("Déverrouiller la porte").assertDoesNotExist(); regle.onNodeWithText("depuis un téléphone habilité", substring = true).assertExists() }

    @Test @Config(qualifiers = TAB) fun tabSerrureSurLaMaison() {
        serrure(emptyMap()); afficher(Role.CENTRAL); photo("tab-serrure-0"); regle.onNodeWithContentDescription("Serrure sur la maison").performClick(); photo("tab-serrure-fiche"); regle.onNodeWithText("Porte d’entrée").assertExists()
    }
    /** Le point, sur les vues où la véranda se voit. */
    @Test fun lePointEstSurLaVeranda() {
        val f = java.io.File("src/main/assets/maison"); assertTrue(f.exists())
        listOf(9, 18).forEach { v -> val p = VuesMaison.placer(Lieu.VERANDA, v); assertTrue("$v $p", p.x in (if (v == 9) 760f..870f else 350f..480f) && p.y in (if (v == 9) 385f..450f else 440f..510f)) }
    }

    @Test @Config(qualifiers = TAB) fun tabReglagesSerrure() {
        serrure(emptyMap()); var acces = emptyMap<String, String>()
        regle.setContent { Theme(true, false, heure) { val d by central.docs.collectAsState(); Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState()).padding(d(48, 20)), Arrangement.spacedBy(20.dp)) {
            ConnexionSerrure(EtatConnexion(), null, { _, _ -> }) {}; ConnexionSerrure(EtatConnexion(relie = true), Service.etat(d, ServiceSerrure.ID), { _, _ -> }) {}
            ChoixOuvreurs(Contexte(central, d, Role.CENTRAL, null, samedi), listOf(Appareil("t1", "Galaxy", "k"), Appareil("t2", "Pixel", "k")), mapOf("t2" to "2")) { acces = it }
        } } }
        regle.onNodeWithText("Relier").assertIsNotEnabled(); regle.onAllNodesWithText("Prénom 2").onFirst().performScrollTo().performClick(); assertEquals(mapOf("2" to "t2"), acces); regle.onNodeWithText("Signal bon. Piles à 64", substring = true).assertExists(); photo("tab-reglages-serrure")
    }

    @Test fun telSerrureIncertaine() { serrure(mapOf("1" to "central"), "INCERTAINE"); afficher(Role.TELEPHONE, depart = "serrure"); regle.onNodeWithText("Porte peut-être déverrouillée").assertExists(); photo("tel-serrure-incertaine") }
    /** Sans autorisation, l'échec se dit au lieu de faire tomber l'écran central. */
    @Test fun sansAutorisationLaSerrureLeDit() {
        val e = org.junit.Assert.assertThrows(maison.services.Panne::class.java) { BluetoothAndroid(org.robolectric.RuntimeEnvironment.getApplication()).joindre(null, "x") {} }; assertTrue("autorisé" in e.message!!)
    }
}
