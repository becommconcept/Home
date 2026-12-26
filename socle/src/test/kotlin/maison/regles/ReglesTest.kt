package maison.regles

import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import maison.socle.Central
import maison.socle.deType
import maison.socle.ecrire

class ReglesTest {
    private val samedi = LocalDate.of(2026, 12, 26)

    @Test fun `decaler plusieurs fois laisse un seul message`() {
        val dossier = Files.createTempDirectory("regles").toFile()
        val n = Central(dossier, 0)
        try {
            Arrivees.regler(n, "p", 6, 18 * 60 + 30)
            assertEquals(Arrivee(1110, 1110), Arrivees.du(n.docs.value, "p", samedi))
            Arrivees.decaler(n, "p", "Léa", samedi, 1140, 1)
            Arrivees.decaler(n, "p", "Léa", samedi, 1155, 2)
            assertTrue(Arrivees.du(n.docs.value, "p", samedi).decalee)
            assertEquals("Léa arrivera à 19:15 au lieu de 18:30", n.docs.value.deType("message").single().texte("texte"))
            Arrivees.decaler(n, "p", "Léa", samedi, null, 3)
            assertFalse(Arrivees.du(n.docs.value, "p", samedi).decalee)
            assertEquals("Léa arrivera à 18:30, comme prévu", n.docs.value.deType("message").single().texte("texte"))
            assertEquals(null, Arrivees.du(n.docs.value, "p", samedi.plusDays(1)).heure)
        } finally { n.fermer(); dossier.deleteRecursively() }
    }

    @Test fun `une tache faite revient la semaine suivante`() {
        val dossier = Files.createTempDirectory("regles").toFile()
        val n = Central(dossier, 0)
        try {
            n.ecrire("tache", "1", "nom" to "Poubelles", "jour" to 6, "fait" to samedi)
            val t = Taches.du(n.docs.value, samedi).single()
            assertTrue(Taches.faite(t, samedi))
            assertFalse(Taches.faite(t, samedi.plusWeeks(1)))
            assertTrue(Taches.du(n.docs.value, samedi.plusDays(1)).isEmpty())
        } finally { n.fermer(); dossier.deleteRecursively() }
    }

    @Test fun `lever et coucher a Paris`() {
        // Le 26 décembre 2026 à Paris : lever vers 08:43, coucher vers 16:58 (UTC+1).
        fun nuit(h: String) = Soleil.estCouche(Instant.parse("2026-12-26T${h}:00Z"), 48.85, 2.35)
        assertTrue(nuit("07:36")); assertFalse(nuit("07:50"))
        assertFalse(nuit("15:51")); assertTrue(nuit("16:05"))
        assertFalse(Soleil.estCouche(Instant.parse("2026-06-21T19:30:00Z"), 48.85, 2.35))
    }

    @Test fun `le chemin depend du reseau`() {
        val l = maison.socle.Adresse("192.168.1.20"); val d = maison.socle.Adresse("100.101.2.3")
        val i = maison.socle.Adresse("127.0.0.1", 5)
        var ouvert = 0
        fun essai(locale: maison.socle.Adresse?, wifi: Boolean, vpn: Boolean, integre: Boolean) =
            Distance.chemins(locale, d, wifi, vpn) { ouvert++; i.takeIf { integre } }
        assertEquals(listOf(l), essai(l, wifi = true, vpn = false, integre = false).toList())
        assertEquals(listOf(l, i), essai(l, wifi = true, vpn = false, integre = true).toList())
        assertEquals(listOf(i, d), essai(l, wifi = false, vpn = true, integre = true).toList())
        assertEquals(listOf(d), essai(d, wifi = false, vpn = true, integre = false).toList())
        assertEquals(emptyList(), essai(l, wifi = false, vpn = false, integre = false).toList())
        // Relié par le Wi-Fi, l'accès à distance n'est pas ouvert.
        ouvert = 0
        assertEquals(l, essai(l, wifi = true, vpn = true, integre = true).first())
        assertEquals(0, ouvert)
        assertTrue(Distance.privee("100.64.0.1") && Distance.privee("100.127.255.1"))
        assertFalse(Distance.privee("100.128.0.1") || Distance.privee("192.168.1.20") || Distance.privee(""))
    }

    @Test fun `les rappels suivent la frequence et le silence de nuit`() {
        val zone = java.time.ZoneId.of("Europe/Paris")
        fun a(h: Int, m: Int = 0) = samedi.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        val r = ReglageAvis()
        assertFalse(r.rappelDu(a(10), a(10, 59), zone))
        assertTrue(r.rappelDu(a(10), a(11), zone))
        assertFalse(r.rappelDu(a(10), a(22), zone))
        assertFalse(r.rappelDu(a(1), a(6, 59), zone))
        assertTrue(r.rappelDu(a(1), a(7), zone))
        assertTrue(r.copy(silence = false).rappelDu(a(10), a(23), zone))
        assertFalse(r.copy(rappel = 0).rappelDu(0, a(12), zone))
        assertTrue(r.copy(silenceDe = 780, silenceA = 840).enSilence(a(13, 30), zone))
    }

    @Test fun `un message est signale une fois puis reste non lu`() {
        val dossier = Files.createTempDirectory("regles").toFile()
        val n = Central(dossier, 0)
        try {
            fun recus() = SuiviMessages.recus(n.docs.value, "p")
            n.ecrire("message", "ancien", "texte" to "a", "auteur" to "q", "quand" to 5)
            var s = SuiviMessages().toutLu(recus())
            n.ecrire("message", "mien", "texte" to "b", "auteur" to "p", "quand" to 6)
            n.ecrire("message", "arrivee-p-2026-12-26", "texte" to "moi", "auto" to true, "quand" to 7)
            assertEquals(emptyList(), s.nouveaux(recus()))
            // Écrit hors ligne avant l'ancien, reçu après.
            n.ecrire("message", "tardif", "texte" to "c", "auteur" to "q", "quand" to 2)
            assertEquals(listOf("tardif"), s.nouveaux(recus()).map { it.id })
            s = s.signaler(recus())
            assertEquals(emptyList(), s.nouveaux(recus()))
            assertEquals(listOf("tardif"), s.nonLus(recus()).map { it.id })
            s = s.toutLu(recus())
            assertEquals(emptyList(), s.nonLus(recus()))
            // Une arrivée changée de nouveau remplace le message : il est à signaler encore.
            n.ecrire("message", "arrivee-q-2026-12-26", "texte" to "x", "auto" to true, "quand" to 8)
            s = s.signaler(recus())
            n.ecrire("message", "arrivee-q-2026-12-26", "texte" to "y", "quand" to 9)
            assertEquals(1, s.nouveaux(recus()).size)
        } finally { n.fermer(); dossier.deleteRecursively() }
    }
}
