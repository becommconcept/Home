package maison.regles

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Modif
import maison.socle.Noeud

class AppelsTest {
    private var temps = 0L
    private var compteur = 0
    private val appareils = LinkedHashMap<String, Appareil>()
    private val courrier = ArrayDeque<Triple<String, String?, String>>()

    private inner class Appareil(val nom: String, val profil: String?) : Noeud, Moteur {
        override val docs = MutableStateFlow(emptyMap<Cle, Doc>())
        override val fichiers get() = error("sans objet")
        override fun modifier(modif: Modif) = Unit
        override fun joindre(octets: ByteArray) = ""
        override val paquets get() = error("inutile")
        override fun reclamer(id: String, taille: Long, de: String) = Unit
        override fun demander(id: String) = Unit
        override val appareil get() = nom
        override fun direct(vers: String?, contenu: String): Boolean { if (enLigne) courrier.add(Triple(nom, vers, contenu)); return enLigne }
        override fun ecouter(recu: (String, String) -> Unit) = Unit
        override fun fermer() { pairs.clear() }
        var enLigne = true
        val pairs = LinkedHashMap<String, Boolean>()
        val manques = mutableListOf<String>()
        override fun ouvrir(appel: String) { assertTrue(pairs.isEmpty()) }
        override fun ajouter(appareil: String, offrir: Boolean) { assertNull(pairs.put(appareil, offrir)) }
        override fun recevoir(appareil: String, s: Signal) = Unit
        override fun retirer(appareil: String) { pairs.remove(appareil) }
        override fun regler(micro: Boolean, camera: Boolean) = Unit
        val appels = Appels(this, { profil }, this, { temps }, { "n${compteur++}" }) { de, _ -> manques += de }
        val phase get() = appels.etat.value?.phase
    }

    private fun appareil(nom: String, profil: String?) = Appareil(nom, profil).also { appareils[nom] = it }

    private fun livrer() {
        while (courrier.isNotEmpty()) {
            val (de, vers, contenu) = courrier.removeFirst()
            appareils.values.filter { it.nom != de && it.enLigne && (vers == null || vers == it.nom) }.forEach { it.appels.recevoir(de, contenu) }
        }
    }

    private fun attendre(secondes: Int) = repeat(secondes) { temps += 1000; appareils.values.forEach { it.appels.battre() }; livrer() }

    /** Chaque paire est reliée des deux côtés et un seul des deux propose. */
    private fun relies(vararg a: Appareil) {
        a.forEach { x -> assertEquals(a.filter { it != x }.map { it.nom }.toSet(), x.pairs.keys.toSet()); a.filter { it != x }.forEach { y -> assertTrue(x.pairs[y.nom] != y.pairs[x.nom]) } }
    }

    @Test fun `un appel sonne sur les bons appareils puis relie les deux`() {
        val maison = appareil("central", null); val a = appareil("a", "1"); val b = appareil("b", "2"); val b2 = appareil("b2", "2"); val d = appareil("d", "3")
        a.appels.appeler(listOf("2"), true); livrer()
        assertEquals(listOf(null, Phase.APPELLE, Phase.SONNE, Phase.SONNE, null), listOf(maison, a, b, b2, d).map { it.phase })
        attendre(5)
        b.appels.repondre(false); livrer()
        relies(a, b)
        assertNull(b2.phase); assertEquals(Phase.EN_COURS, a.phase)
        assertEquals(listOf(true), b.appels.etat.value!!.participants.map { it.camera }); assertEquals(listOf(false), a.appels.etat.value!!.participants.map { it.camera })
        // La sonnerie finie ne recommence nulle part.
        attendre(20); assertNull(b2.phase); assertEquals(emptyList(), b2.manques)
        b.appels.raccrocher(); livrer()
        assertNull(b.phase); assertEquals(Phase.FINI, a.phase); attendre(5); assertNull(a.phase); assertTrue(a.pairs.isEmpty() && b.pairs.isEmpty())
    }

    @Test fun `toute la famille, réponses simultanées et ajout`() {
        val maison = appareil("central", null); val a = appareil("a", "1"); val b = appareil("b", "2"); val d = appareil("d", "3"); val e = appareil("e", "4")
        maison.appels.appeler(listOf("1", "2", "3"), true); livrer()
        a.appels.repondre(true); b.appels.repondre(true); d.appels.repondre(false); livrer()
        relies(maison, a, b, d); assertNull(e.phase)
        a.appels.inviter(listOf("4")); livrer(); assertEquals(Phase.SONNE, e.phase); e.appels.repondre(true); livrer()
        relies(maison, a, b, d, e)
        maison.appels.raccrocher(); livrer(); relies(a, b, d, e); attendre(30); assertEquals(Phase.EN_COURS, a.phase)
    }

    @Test fun `sans réponse, refus et appel abandonné`() {
        val a = appareil("a", "1"); val b = appareil("b", "2"); val d = appareil("d", "3")
        a.appels.appeler(listOf("2"), false); livrer(); attendre(46)
        assertEquals("Pas de réponse", a.appels.etat.value!!.motif); assertNull(b.phase); assertEquals(listOf("1"), b.manques)
        attendre(5)
        a.appels.appeler(listOf("2", "3"), false); livrer(); b.appels.refuser(); livrer(); assertEquals(Phase.APPELLE, a.phase); assertNull(b.phase)
        d.appels.refuser(); livrer(); assertEquals(Phase.FINI, a.phase); attendre(5)
        a.appels.appeler(listOf("2"), false); livrer(); a.appels.raccrocher(); livrer(); assertNull(b.phase); assertEquals(listOf("1", "1"), b.manques)
    }

    @Test fun `un téléphone réveillé en retard sonne, un téléphone coupé cesse de sonner`() {
        val a = appareil("a", "1"); val b = appareil("b", "2")
        b.enLigne = false; a.appels.appeler(listOf("2"), false); livrer(); attendre(10); assertNull(b.phase)
        b.enLigne = true; attendre(4); assertEquals(Phase.SONNE, b.phase)
        b.enLigne = false; attendre(14); assertNull(b.phase); assertEquals(listOf("1"), b.manques)
    }

    @Test fun `une personne déjà en appel n'est pas dérangée mais le sait`() {
        val a = appareil("a", "1"); val b = appareil("b", "2"); val d = appareil("d", "3")
        a.appels.appeler(listOf("2"), false); livrer(); b.appels.repondre(false); livrer()
        d.appels.appeler(listOf("2"), false); livrer()
        assertEquals(Appels.REFUSE, d.appels.etat.value!!.motif); relies(a, b); assertEquals(listOf("3"), b.manques)
    }

    @Test fun `répondre au moment où l'autre raccroche se termine seul`() {
        val a = appareil("a", "1"); val b = appareil("b", "2")
        a.appels.appeler(listOf("2"), false); livrer(); a.appels.raccrocher(); b.appels.repondre(false); livrer()
        attendre(14); assertEquals(Phase.FINI, b.phase); attendre(4); assertNull(b.phase)
    }

    @Test fun `un participant perdu met fin à l'appel à deux`() {
        val a = appareil("a", "1"); val b = appareil("b", "2")
        a.appels.appeler(listOf("2"), false); livrer(); b.appels.repondre(false); livrer(); b.enLigne = false
        a.appels.perdu("b"); assertEquals(Phase.FINI, a.phase); assertTrue(a.pairs.isEmpty())
    }
}
