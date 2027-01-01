package maison.regles

import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import maison.socle.Central
import maison.socle.deType
import maison.socle.ecrire

class LoisirsTest {
    private val dossier = Files.createTempDirectory("loisirs").toFile()
    private val n = Central(dossier, 0)
    private val docs get() = n.docs.value
    private val zone = ZoneId.of("Europe/Paris")
    private val samedi = LocalDate.of(2026, 12, 26)
    private fun ms(h: Int, m: Int = 0, date: LocalDate = samedi) = date.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    @AfterTest fun ranger() { n.fermer(); dossier.deleteRecursively() }

    @Test fun `jours occupes sur un an`() {
        val e = Agendas.Evenement("Séjour", ms(0), ms(0, date = samedi.plusDays(3)), true)
        fun jours(vararg l: Agendas.Evenement) = Agendas.occupes(l.toList(), samedi, samedi.plusYears(1), zone).sorted()
        assertEquals(listOf(samedi, samedi.plusDays(1), samedi.plusDays(2)), jours(e))
        assertEquals(listOf(samedi), jours(e.copy(debut = ms(20, date = samedi.minusDays(2)), fin = ms(9), entier = false)))
        assertEquals(listOf(samedi), jours(e.copy(debut = ms(9), fin = ms(9)))); assertEquals(emptyList(), jours(e.copy(debut = ms(9, date = samedi.plusYears(1)), fin = ms(10, date = samedi.plusYears(1)))))
        // Le partage relu suit bien les changements.
        Agendas.partager(n, "1", listOf(e), false); assertEquals("Séjour", Agendas.tous(docs).single().titre); assertEquals("Séjour", Agendas.tous(docs).single().titre)
        Agendas.partager(n, "1", listOf(e.copy(titre = "Voyage")), false); assertEquals("Voyage", Agendas.tous(docs).single().titre)
    }

    @Test fun `agenda partage par un telephone et rendez-vous communs`() {
        val dentiste = Agendas.Evenement("Dentiste", ms(17), ms(18), lieu = "Centre")
        Agendas.partager(n, "1", listOf(dentiste, dentiste.copy(titre = "Vacances", debut = ms(0), fin = ms(0, date = samedi.plusDays(3)), entier = true)), false)
        val rev = docs.values.maxOf { it.rev }
        Agendas.partager(n, "1", listOf(dentiste.copy(titre = "Vacances", debut = ms(0), fin = ms(0, date = samedi.plusDays(3)), entier = true), dentiste), false)
        assertEquals(rev, docs.values.maxOf { it.rev }) // rien de neuf, rien d'envoyé
        Agendas.creer(n, null, " Repas ", ms(20), ms(2, date = samedi.plusDays(1)), false, "", emptyList())
        val du = Agendas.du(Agendas.tous(docs), samedi, zone)
        assertEquals(listOf("Vacances", "Dentiste", "Repas"), du.map { it.titre }); assertEquals(listOf(listOf("1"), listOf("1"), emptyList()), du.map { it.qui })
        assertEquals(listOf("Toute la journée", "17:00 – 18:00", "Dès 20:00"), du.map { Agendas.horaire(it, samedi, zone) })
        assertEquals(listOf("Vacances", "Repas"), Agendas.du(Agendas.tous(docs), samedi.plusDays(1), zone).map { it.titre })
        assertEquals(emptyList(), Agendas.du(Agendas.tous(docs), samedi.plusDays(3), zone))
        // Un rendez-vous qui revient après avoir disparu réapparaît, et le masquage ne laisse rien passer.
        Agendas.partager(n, "1", emptyList(), false); Agendas.partager(n, "1", listOf(dentiste), true)
        assertEquals(listOf("Occupé" to ""), Agendas.tous(docs).filter { "1" in it.qui }.map { it.titre to it.lieu })
        assertTrue(docs.deType(Agendas.PARTAGE).none { "Dentiste" in it.toString() })
    }

    @Test fun `une activite tardive suggere un retour`() {
        n.ecrire("profil", "1", "nom" to "A"); Arrivees.regler(n, "1", 6, 18 * 60 + 30)
        fun s(h: Int = 9) = Retours.suggestion(docs, "1", ms(h), zone)
        assertNull(s())
        n.ecrire(Activites.TYPE, "a", "nom" to "Piano", "qui" to "1", "jour" to 6, "debut" to 18 * 60, "fin" to 19 * 60 + 2)
        n.ecrire(Activites.TYPE, "b", "nom" to "Théâtre", "qui" to "1", "jour" to 6, "debut" to 21 * 60, "fin" to 23 * 60)
        assertEquals(Retours.Suggestion("Piano", 19 * 60 + 2, 19 * 60 + 35), s()); assertNull(s(20))
        Activites.annuler(n, Activites.du(docs, samedi).first { it.activite.id == "a" }, true, samedi); assertNull(s())
        Activites.annuler(n, Activites.du(docs, samedi).first { it.activite.id == "a" }, false, samedi)
        Retours.repondre(n, "1", "A", s()!!, false, ms(9), zone); assertNull(s()); assertEquals(18 * 60 + 30, Arrivees.du(docs, "1", samedi).heure)
        // Un rendez-vous encore plus tardif est une nouvelle question.
        Agendas.partager(n, "1", listOf(Agendas.Evenement("Réunion", ms(18), ms(20))), false)
        Retours.repondre(n, "1", "A", assertNotNull(s()), true, ms(9), zone)
        assertEquals(20 * 60 + 30, Arrivees.du(docs, "1", samedi).heure); assertNull(s())
        assertEquals("A arrivera à 20:30 au lieu de 18:30", docs.deType("message").single().texte("texte"))
        assertEquals(samedi.plusDays(7), Activites.prochaines(Activites.toutes(docs).first(), samedi.plusDays(1)).first().date)
    }

    private fun noter(rythme: Rythme, depuis: LocalDate, id: String = "a") = Activites.noter(n, id, "Piscine", "Bassin", emptyList(), rythme, depuis.dayOfWeek.value, depuis, 600, 660)
    private fun activite() = Activites.toutes(docs).single()
    private fun dates(debut: LocalDate, nombre: Int) = Activites.prochaines(activite(), debut).take(nombre).map { "${it.date}" }

    @Test fun `rythmes d une activite`() {
        noter(Rythme.SEMAINE, samedi); assertEquals(listOf("2026-12-26", "2027-01-02"), dates(samedi, 2))
        noter(Rythme.QUINZAINE, samedi); assertEquals(listOf("2027-01-09", "2027-01-23"), dates(samedi.plusDays(1), 2)); assertEquals(listOf("2026-12-26"), dates(samedi.minusDays(20), 1))
        // Le 26 décembre est le quatrième samedi, le 30 janvier le cinquième : il compte comme le dernier.
        noter(Rythme.MOIS, samedi); assertEquals(listOf("2026-12-26", "2027-01-23", "2027-02-27", "2027-03-27"), dates(samedi, 4))
        noter(Rythme.MOIS, LocalDate.of(2027, 1, 30)); assertEquals(listOf("2027-01-30", "2027-02-27", "2027-03-27", "2027-04-24", "2027-05-29"), dates(samedi, 5))
        assertEquals("Le dernier samedi du mois", Activites.decrire(activite()))
        noter(Rythme.MOIS_DATE, LocalDate.of(2027, 1, 31)); assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30"), dates(samedi, 4))
        noter(Rythme.UNE_FOIS, samedi); assertEquals(listOf("2026-12-26"), dates(samedi, 9)); assertEquals(emptyList(), dates(samedi.plusDays(1), 9))
        // Une activité notée avant que le rythme se choisisse revient chaque semaine, pour sa personne.
        n.ecrire(Activites.TYPE, "b", "nom" to "Piano", "qui" to "1", "jour" to 6, "debut" to 600, "fin" to 660)
        assertEquals(listOf("1"), Activites.du(docs, samedi.plusDays(7)).single().qui); assertTrue(Activites.du(docs, samedi).any { it.qui.isEmpty() })
    }

    @Test fun `une seule date change`() {
        val (s2, s3, s4) = (1L..3L).map { samedi.plusDays(7 * it) }
        fun le(d: LocalDate) = Activites.du(docs, d).singleOrNull()
        noter(Rythme.SEMAINE, samedi)
        // Le samedi 2 janvier passe au dimanche 3, plus tard ; les autres ne bougent pas.
        Activites.modifier(n, le(s2)!!, s2.plusDays(1), 900, 960, " Lac ", listOf("2"), samedi)
        assertNull(le(s2)); le(s2.plusDays(1))!!.let { assertEquals(listOf(900, 960, "Lac", listOf("2"), true, s2), listOf(it.debut, it.fin, it.lieu, it.qui, it.modifiee, it.origine)) }
        assertEquals(600, le(samedi)!!.debut); assertEquals("Bassin", le(s3)!!.lieu)
        assertEquals(s2.plusDays(1), Activites.trouver(docs, "a", s2)!!.date)
        assertEquals(listOf("Piscine" to "$s2"), Agendas.journee(docs, emptyList(), s2.plusDays(1), zone).map { it.titre to it.origine })
        // Une date lointaine annulée n'efface pas les précédentes.
        Activites.annuler(n, le(s3)!!, true, samedi); Activites.annuler(n, le(samedi.plusDays(70))!!, true, samedi)
        assertTrue(le(s3)!!.annulee); assertTrue(Agendas.journee(docs, emptyList(), s3, zone).isEmpty())
        // Le rythme change, puis la répétition disparaît : la date modifiée reste.
        noter(Rythme.MOIS, samedi); assertEquals(900, le(s2.plusDays(1))!!.debut); assertNull(le(s4))
        Activites.arreter(n, activite()); assertEquals(listOf("${s2.plusDays(1)}"), dates(samedi, 9))
        // La répétition remise ne double pas une date modifiée au même moment.
        Activites.noter(n, "a", "Piscine", "", emptyList(), Rythme.SEMAINE, 7, samedi, 910, 970)
        assertEquals(900, le(s2.plusDays(1))!!.debut); assertEquals(910, le(s3.plusDays(1))!!.debut)
        noter(Rythme.SEMAINE, samedi); Activites.retablir(n, le(s2.plusDays(1))!!, samedi); assertEquals(600, le(s2)!!.debut); assertNull(le(s2.plusDays(1)))
        // Une date déplacée au-delà d'un mois reste annulée tant qu'elle n'est pas passée.
        Activites.modifier(n, le(s2)!!, s2.plusDays(40), 600, 660, "", emptyList(), samedi); Activites.annuler(n, le(s2.plusDays(40))!!, true, samedi)
        Activites.annuler(n, le(s2.plusDays(28))!!, true, s2.plusDays(21)); assertTrue(le(s2.plusDays(40))!!.annulee); assertNull(le(s2))
    }

    @Test fun `films du plus demande au moins demande`() {
        Films.proposer(n, "Un film", false, "1", 1); Films.proposer(n, "Une série", true, "2", 2)
        val serie = Films.aVoir(docs).last(); assertTrue(serie.serie)
        Films.envie(n, serie.doc.id, "1", true); assertEquals("Une série", Films.aVoir(docs).first().doc.texte("titre"))
        Films.vu(n, Films.aVoir(docs).first(), samedi); assertEquals(1 to 2, Films.aVoir(docs).first().let { it.saison to it.episode })
        Films.saisonSuivante(n, Films.aVoir(docs).first()); assertEquals(2 to 1, Films.aVoir(docs).first().let { it.saison to it.episode })
        Films.vu(n, Films.aVoir(docs).last(), samedi); assertEquals(listOf("Un film"), Films.vus(docs).map { it.texte("titre") }); assertEquals(1, Films.aVoir(docs).size)
        Films.remettre(n, Films.vus(docs).single().id); assertEquals(2, Films.aVoir(docs).size)
    }

    @Test fun `chacun efface la conversation pour lui`() {
        n.ecrire("profil", "1", "nom" to "A"); n.ecrire("profil", "2", "nom" to "B")
        n.ecrire("message", "m", "texte" to "Un", "quand" to 10); n.ecrire("message", "arrivee-1-x", "auto" to true, "quand" to 11)
        Conversation.effacer(n, "1", 20); n.ecrire("message", "m2", "texte" to "Deux", "quand" to 30, "auteur" to "2")
        assertEquals(listOf("m2"), Conversation.messages(docs, "1").map { it.id }); assertEquals(3, Conversation.messages(docs, "2").size); assertEquals(3, Conversation.messages(docs, null).size)
        assertEquals(listOf("m2"), SuiviMessages.recus(docs, "1").map { it.id })
        Conversation.effacer(n, "2", 20); Conversation.purger(n, 20); assertEquals(3, docs.deType("message").size)
        Conversation.effacer(n, null, 20); Conversation.purger(n, 20); assertEquals(setOf("m2", "arrivee-1-x"), docs.deType("message").map { it.id }.toSet())
        Conversation.purger(n, 3 * 86_400_000L); assertEquals(listOf("m2"), docs.deType("message").map { it.id })
    }

    private fun message(id: String, quand: Long, auteur: String, pour: List<String>? = null) = n.ecrire("message", id, "texte" to id, "quand" to quand, "auteur" to auteur, "entre" to pour)
    private fun vus(moi: String?, avec: String = Conversation.FAMILLE) = Conversation.messages(docs, moi, avec).map { it.id }

    @Test fun `le groupe et chaque conversation privee restent separes`() {
        (1..3).forEach { n.ecrire("profil", "$it", "nom" to "P$it") }
        message("g", 10, "1"); message("s", 11, "1", listOf("1", "2")); message("t", 12, "3", listOf("1", "3"))
        assertEquals(listOf("g"), vus(null)); assertEquals(listOf("g"), vus("2")); assertEquals(listOf("s"), vus("2", "1")); assertEquals(listOf("s"), vus("1", "2")); assertEquals(emptyList(), vus("2", "3"))
        assertEquals(listOf("g", "s", "t"), Conversation.toutes(docs, "1").map { it.id }); assertEquals(listOf("g", "t"), Conversation.toutes(docs, "3").map { it.id })
        Conversation.effacer(n, "1", 20, "2"); assertEquals(emptyList(), vus("1", "2")); assertEquals(listOf("s"), vus("2", "1")); assertEquals(listOf("g"), vus("1"))
        assertEquals(listOf("1"), docs.deType("effacement").single().liste("entre"))
        Conversation.effacer(n, "2", 20, "1"); Conversation.purger(n, 30); assertEquals(setOf("g", "t"), docs.deType("message").map { it.id }.toSet())
    }

    @Test fun `apres une semaine il ne reste que le message epingle`() {
        n.ecrire("profil", "1", "nom" to "A", "admin" to true); n.ecrire("profil", "2", "nom" to "B")
        val j = 86_400_000L
        message("a", j, "1"); message("b", j, "2"); message("c", 5 * j, "1"); message("s", j, "1", listOf("1", "2"))
        listOf("a", "b", "s").forEach { Conversation.reagir(n, docs.deType("message").single { m -> m.id == it }, "2", "👍") }
        assertEquals(listOf("👍" to listOf("2")), Conversation.reactions(docs)["a"]); assertEquals(listOf("1", "2"), docs.deType("reaction").single { it.id == "s-2" }.liste("entre"))
        Conversation.epingler(n, "1", Conversation.FAMILLE, "a"); Conversation.epingler(n, "2", Conversation.FAMILLE, "b"); assertEquals("b", Conversation.epingle(docs, "1")?.id)
        assertNull(Conversation.epingle(docs, "1", "2"))
        Conversation.effacer(n, "1", 6 * j); assertEquals(listOf("b"), vus("1"))
        Conversation.purger(n, 7 * j); assertEquals(4, docs.deType("message").size)
        Conversation.purger(n, 8 * j); assertEquals(setOf("b", "c"), docs.deType("message").map { it.id }.toSet()); assertEquals(listOf("b-2"), docs.deType("reaction").map { it.id })
        Conversation.epingler(n, "1", Conversation.FAMILLE, null); Conversation.purger(n, 8 * j); assertEquals(listOf("c"), docs.deType("message").map { it.id })
    }

    @Test fun `chacun supprime les siens et un administrateur ceux de tous`() {
        n.ecrire("profil", "1", "nom" to "A", "admin" to true); n.ecrire("profil", "2", "nom" to "B")
        message("a", 10, "1"); message("b", 11, "2"); n.ecrire("message", "arrivee-2-x", "auto" to true, "texte" to "x", "quand" to 12)
        fun m(id: String) = docs.deType("message").single { it.id == id }
        assertTrue(Conversation.peutSupprimer(docs, m("b"), "1")); assertTrue(Conversation.peutSupprimer(docs, m("b"), "2")); assertFalse(Conversation.peutSupprimer(docs, m("a"), "2")); assertFalse(Conversation.peutSupprimer(docs, m("a"), null))
        assertTrue(Conversation.peutModifier(m("b"), "2")); assertFalse(Conversation.peutModifier(m("b"), "1"))
        Conversation.modifier(n, m("b"), " Corrigé "); assertEquals("Corrigé", m("b").texte("texte")); assertTrue(m("b").oui("modifie"))
        Conversation.masquer(n, "2", m("a")); assertEquals(listOf("b", "arrivee-2-x"), vus("2")); assertEquals(3, vus("1").size)
        Conversation.supprimer(n, m("arrivee-2-x")); assertEquals(listOf("a", "b"), vus("1"))
        n.ecrire("message", "arrivee-2-x", "quand" to 20); assertEquals(3, vus("1").size)
        val b = m("b"); Conversation.reagir(n, b, "1", "😂"); Conversation.reagir(n, b, "1", "😂"); assertTrue(Conversation.reactions(docs).isEmpty())
    }
}
