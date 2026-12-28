package maison.app

import android.Manifest
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import java.time.ZoneId
import maison.regles.Agendas
import maison.regles.Anniversaires
import maison.socle.Role
import maison.socle.deType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@Config(sdk = [34], qualifiers = TEL, application = android.app.Application::class)
class RubriquesTest : Ecrans() {
    private fun onglet(nom: String) = regle.onNode(isSelectable() and hasText(nom))

    @Test fun chaqueModuleADansUneRubrique() {
        assertEquals(MODULES.map { it.module.id }.sorted(), RUBRIQUES.flatMap { r -> r.modules.map { it.module.id } }.sorted())
        RUBRIQUES.forEach { r -> r.modules.forEach { assertEquals(it.module.id, r.onglet, it.module.onglet) } }
    }

    @Test fun telSousMenu() {
        exemple(); afficher(Role.TELEPHONE)
        onglet("Famille").performClick(); onglet("Échanges").assertIsSelected(); photo("rub-tel-echanges")
        onglet("Repas").performClick(); regle.onNodeWithText("Lait").assertExists(); photo("rub-tel-repas")
        onglet("Présences").performClick(); photo("rub-tel-presences")
        onglet("Loisirs").performClick(); photo("rub-tel-activites"); onglet("Jeux").performClick(); photo("rub-tel-jeux")
        regle.onNodeWithText("Bataille navale").performClick(); regle.onNodeWithText("Mer commune, de 2 à 6 joueurs").assertExists()
        regle.onNodeWithContentDescription("Retour").performClick(); onglet("Jeux").assertIsSelected()
        onglet("Musique, films").performClick(); photo("rub-tel-films"); onglet("Images").performClick(); photo("rub-tel-images")
        onglet("Maison").performClick(); photo("rub-tel-appareils"); onglet("Voiture").performClick(); photo("rub-tel-voiture"); onglet("Météo").performClick(); regle.onNodeWithText("Wi-Fi invité").assertDoesNotExist(); photo("rub-tel-meteo"); onglet("Alarme, Wi-Fi").performClick(); onglet("Alarme, Wi-Fi").assertIsSelected(); photo("rub-tel-wifi")
        onglet("Tâches").performClick(); regle.onNodeWithText("Images").assertDoesNotExist(); photo("rub-tel-taches")
    }

    @Test @Config(qualifiers = TAB) fun tabSousMenu() {
        exemple(); afficher(Role.CENTRAL)
        for (s in listOf("Maison", "Famille", "Agenda", "Loisirs")) {
            onglet(s).performClick()
            RUBRIQUES.filter { it.onglet.name == s.uppercase() }.forEach { onglet(it.nom).performClick(); onglet(it.nom).assertIsSelected(); photo("rub-tab-${it.modules[0].module.id}") }
        }
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun petitTelephone() { exemple(); afficher(Role.TELEPHONE, depart = "films", seul = false); photo("rub-petit"); onglet("Images").assertIsDisplayed() }

    /** Depuis l'accueil, la page s'ouvre sur le module touché. */
    @Test fun depuisAccueil() {
        exemple(); afficher(Role.TELEPHONE)
        regle.onNodeWithText("Minuteurs").performScrollTo().performClick(); regle.waitForIdle()
        photo("rub-tel-ancre"); onglet("Repas").assertIsSelected(); regle.onNodeWithText("Lancer un minuteur").assertIsDisplayed()
    }

    /** Une note ouverte cache le reste de la page ; la rubrique touchée de nouveau revient au début. */
    @Test fun noteSeule() {
        exemple(); afficher(Role.TELEPHONE, depart = "notes", seul = false)
        regle.onNodeWithText("Nouvelle note").performScrollTo().performClick(); regle.waitForIdle(); photo("rub-tel-note")
        regle.onNodeWithText("Appels et visio").assertDoesNotExist(); regle.onNodeWithContentDescription("Titre").performTextInput("Essai")
        onglet("Échanges").performClick(); regle.waitForIdle(); regle.onNodeWithText("Appels et visio").assertExists(); regle.onNodeWithText("Essai").assertExists()
    }

    @Test fun telAnniversaires() {
        exemple(); afficher(Role.TELEPHONE, depart = "anniversaires", seul = false)
        regle.onNodeWithText("Ajouter un anniversaire").performClick()
        regle.onNodeWithContentDescription("Prénom ou nom").performTextInput("Mamie"); regle.onNodeWithContentDescription("Jour, de 1 à 31").performTextInput("2")
        regle.onNodeWithText("Janvier").performScrollTo().performClick(); regle.onNodeWithContentDescription("Année de naissance, facultative").performScrollTo().performTextInput("1956"); photo("rub-tel-anniversaire-saisie")
        regle.onNodeWithText("Garder").performScrollTo().performClick()
        regle.onNodeWithText("Mamie, 71 ans").assertExists(); regle.onNodeWithText("Samedi 2 janvier, dans 7 jours").assertExists()
        Anniversaires.noter(central, null, "Prénom 3", 26, 12, 2012); regle.waitForIdle(); photo("rub-tel-anniversaires")
        onglet("Accueil").performClick(); regle.onNodeWithText("Prénom 3, 14 ans").assertExists(); regle.onNodeWithText("Aujourd’hui. Puis Mamie, le 2 janvier").assertExists(); photo("rub-tel-accueil")
    }

    @Test @Config(qualifiers = TAB) fun tabAccueilAnniversaire() { exemple(); Anniversaires.noter(central, null, "Mamie", 2, 1, 1956); afficher(Role.CENTRAL); photo("rub-tab-accueil"); regle.onNodeWithText("Mamie, 71 ans").assertExists() }

    @Test fun version() {
        regle.setContent { Theme(false, false, heure) { Entete("Réglages", "Ce téléphone", {}) { VersionApp() } } }
        photo("rub-reglages"); regle.onNodeWithContentDescription("Version de l’application").performClick()
        regle.onNodeWithText("Version ${BuildConfig.VERSION_NAME}").assertExists(); photo("rub-version")
    }

    // Report dans l'agenda Google.

    private fun ms(h: Int) = samedi.plusDays(1).atTime(h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun telephone(profil: String): Pair<AgendaTelephone, FauxAgenda> {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        val faux = FauxAgenda(); ShadowContentResolver.registerProviderInternal("com.android.calendar", faux)
        app.getSharedPreferences("agenda", 0).edit().clear().putStringSet("choisis", setOf("7")).commit()
        return AgendaTelephone(app, { central }, { profil }) to faux
    }
    private fun AgendaTelephone.passer() = partager(ZoneId.systemDefault(), ms(0))

    @Test fun reportGoogle() {
        exemple(); val (a, g) = telephone("2")
        Agendas.creer(central, null, "Pour 2", ms(9), ms(10), false, "Centre", listOf("2")); Agendas.creer(central, null, "Pour 1", ms(9), ms(10), false, "", listOf("1"))
        Agendas.creer(central, null, "Pour tous", ms(12), ms(13), false, "", emptyList()); Agendas.creer(central, null, "Passé", ms(0) - 7_200_000, ms(0) - 3_600_000, false, "", listOf("2"))
        a.passer(); a.passer()
        assertEquals(listOf("Pour 2", "Pour tous"), g.titres()); assertTrue(Agendas.relie(central.docs.value, "2"))
        // Ce qui vient de Maison n'y revient pas en double.
        assertEquals(4, Agendas.tous(central.docs.value).size)
        // Changement, puis personne retirée, puis suppression.
        val deux = central.docs.value.deType(Agendas.COMMUN).single { it.texte("titre") == "Pour 2" }.id
        val tous = central.docs.value.deType(Agendas.COMMUN).single { it.texte("titre") == "Pour tous" }.id
        Agendas.creer(central, deux, "Pour 2, décalé", ms(11), ms(12), false, "Centre", listOf("2")); a.passer()
        assertEquals(ms(11), g.lignes.values.single { it.getAsString("title") == "Pour 2, décalé" }.getAsLong("dtstart"))
        Agendas.creer(central, deux, "Pour 2, décalé", ms(11), ms(12), false, "Centre", listOf("1")); a.passer(); assertEquals(listOf("Pour tous"), g.titres())
        Agendas.retirer(central, tous); a.passer(); assertEquals(emptyList<String>(), g.titres())
    }

    /** Un rendez-vous que la personne avait noté elle-même n'est ni doublé, ni effacé. */
    @Test fun dejaDansGoogle() {
        exemple(); val (a, g) = telephone("2")
        g.lignes[50] = ContentValues().apply { put("calendar_id", 7L); put("title", "Dentiste"); put("dtstart", ms(9)); put("dtend", ms(10)); put("allDay", 0) }
        val id = maison.socle.nouvelId(); Agendas.creer(central, id, "Dentiste", ms(9), ms(10), false, "", listOf("2")); a.passer()
        assertEquals(listOf("Dentiste"), g.titres()); assertEquals(1, Agendas.tous(central.docs.value).size)
        Agendas.retirer(central, id); a.passer(); assertEquals(listOf("Dentiste"), g.titres())
    }

    /** Données pas encore reçues : rien n'est effacé dans Google. */
    @Test fun absenceNEffacePas() {
        exemple(); val (a, g) = telephone("2"); Agendas.creer(central, null, "Pour 2", ms(9), ms(10), false, "", listOf("2")); a.passer()
        val vide = java.nio.file.Files.createTempDirectory("vide").toFile(); val neuf = maison.socle.Central(vide, 0)
        try {
            AgendaTelephone(ApplicationProvider.getApplicationContext(), { neuf }, { "2" }).passer(); assertEquals(listOf("Pour 2"), g.titres())
        } finally { neuf.fermer(); vide.deleteRecursively() }
    }
}

/** Agenda d'Android réduit à un agenda Google, numéro 7. */
class FauxAgenda : ContentProvider() {
    val lignes = sortedMapOf<Long, ContentValues>()
    private var suite = 100L
    fun titres() = lignes.values.map { it.getAsString("title") }
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, v: ContentValues?): Uri { val id = suite++; lignes[id] = ContentValues(v); return ContentUris.withAppendedId(uri, id) }
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = if (lignes.remove(ContentUris.parseId(uri)) != null) 1 else 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = lignes[ContentUris.parseId(uri)]?.let { it.putAll(v); 1 } ?: 0
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = MatrixCursor(p).also { c ->
        when (uri.pathSegments[0]) {
            "calendars" -> c.addRow(arrayOf(7L, "Principal", "moi@exemple.fr", "com.google", 700, "moi@exemple.fr"))
            "events" -> lignes.filter { "${it.value.getAsLong("calendar_id")}" == a!![0] && "${it.value.getAsLong("dtstart")}" == a[1] }.forEach { (id, v) -> c.addRow(arrayOf(id, v.getAsString("title"))) }
            "instances" -> lignes.forEach { (id, v) -> c.addRow(arrayOf(v.getAsLong("calendar_id"), v.getAsString("title"), v.getAsLong("dtstart"), v.getAsLong("dtend"), v.getAsInteger("allDay"), v.getAsString("eventLocation"), null, 0, id)) }
        }
    }
}
