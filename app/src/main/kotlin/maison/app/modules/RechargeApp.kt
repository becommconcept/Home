package maison.app.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import maison.app.defile
import maison.app.Bouton
import maison.app.Carte
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Horloge
import maison.app.FicheRepere
import maison.app.Lieu
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Repere
import maison.app.Texte
import maison.app.Titre
import maison.app.Vide
import maison.app.d
import maison.app.t
import maison.regles.Arrivees
import maison.services.Commandes
import maison.services.Ohme
import maison.services.Service
import maison.services.ServiceOhme
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet

internal fun heureDe(ms: Long): String = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** Borne de recharge. */
@OptIn(ExperimentalLayoutApi::class)
object RechargeApp : ModuleApp {
    override val module = Module("recharge", "Recharge", Onglet.MAISON, setOf(Service.TYPE, Commandes.TYPE))
    override val icone = R.drawable.ic_recharge

    private fun etat(x: Contexte) = Service.etat(x.docs, ServiceOhme.ID)
    override fun accueil(x: Contexte) = etat(x)?.let { it.oui("horsligne") || it.texte("etat") != Ohme.DEBRANCHEE } == true
    override fun nouveautes(x: Contexte) = etat(x)?.let { setOf(if (it.oui("horsligne")) "hors ligne" else it.texte("etat")) }.orEmpty()

    private fun puissance(e: Doc) = String.format(Locale.FRENCH, "%.1f kW", e.nombre("watts") / 1000f)

    private fun titre(e: Doc) = if (e.oui("horsligne")) "Borne hors ligne" else when (e.texte("etat")) {
        Ohme.DEBRANCHEE -> "Voiture débranchée"
        Ohme.A_APPROUVER -> "Recharge à autoriser"
        Ohme.PAUSE -> "Recharge en pause"
        Ohme.FINIE -> "Recharge terminée"
        Ohme.MAX -> if (e.nombre("watts") > 0) "Charge maximale" else "Charge maximale demandée"
        Ohme.CHARGE -> "En charge"
        else -> "Branchée, en attente"
    }

    private fun detail(e: Doc): String {
        val charge = e.nombre("watts") > 0
        val suivant = e.liste("creneaux").firstOrNull()?.split('-')?.mapNotNull(String::toLongOrNull)?.takeIf { it.size == 2 }
        return listOfNotNull(
            if (charge) puissance(e) else null,
            if (e.a("batterie")) "batterie à ${e.nombre("batterie")} %" else null,
            if (!charge && suivant != null && e.texte("etat") == Ohme.ATTENTE) "départ à ${heureDe(suivant[0])}" else null,
        ).joinToString().replaceFirstChar { it.uppercase() }.ifEmpty { if (e.a("objectif")) "Objectif : ${e.nombre("objectif")} %" else "Borne Ohme" }
    }

    override fun resume(x: Contexte): Pair<String, String> = etat(x)?.let { titre(it) to detail(it) } ?: ("Borne Ohme" to "À relier dans les réglages")

    override fun reperes(x: Contexte, ouvrir: (String) -> Unit): List<Repere> {
        val e = etat(x)
        val (titre, note) = resume(x)
        return listOf(Repere(module.id, "Borne de recharge", icone, Lieu.BORNE, true, e != null && e.nombre("watts") > 0, e?.oui("horsligne") == true) {
            FicheRepere("Borne de recharge", if (e == null) "Pas encore d’état" else titre, listOf(note)) { ouvrir(module.id) }
        })
    }

    @Composable
    override fun Ecran(x: Contexte) {
        val e = etat(x)
        var horloge by rememberSaveable { mutableStateOf(false) }
        Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
            if (e == null) return@Column Vide("Reliez votre compte Ohme dans les réglages de l’écran central.")
            val attente = Commandes.enCours(x.docs, ServiceOhme.ID).isNotEmpty()
            fun demander(action: String, valeur: Int? = null) { Commandes.envoyer(x.noeud, ServiceOhme.ID, action, valeur, System.currentTimeMillis()) }
            Carte(Modifier.fillMaxWidth()) {
                Texte(titre(e), t(52, 26), graisse = 800)
                Note(if (attente) "Demande en cours…" else "${detail(e)}. Lu à ${heureDe(e.nombre("lu"))}")
                if (e.a("erreur")) { Espace(12, 8); Corps(e.texte("erreur")) }
            }
            val espace = Arrangement.spacedBy(d(12, 8))
            val libre = !attente && !e.oui("horsligne")
            when (e.texte("etat")) {
                Ohme.A_APPROUVER -> Bouton("Autoriser la recharge", Modifier.fillMaxWidth(), fort = true, actif = libre) { demander("approuver") }
                Ohme.PAUSE -> Bouton("Reprendre la recharge", Modifier.fillMaxWidth(), fort = true, actif = libre, icone = R.drawable.ic_lire) { demander("reprendre") }
                Ohme.MAX -> Column(verticalArrangement = espace) {
                    Bouton("Mettre en pause", Modifier.fillMaxWidth(), actif = libre) { demander("pause") }
                    Bouton("Revenir au programme", Modifier.fillMaxWidth(), fort = true, actif = libre) { demander("max", 0) }
                }
                Ohme.CHARGE, Ohme.ATTENTE -> Column(verticalArrangement = espace) {
                    Bouton("Mettre en pause", Modifier.fillMaxWidth(), actif = libre) { demander("pause") }
                    Bouton("Charger maintenant", Modifier.fillMaxWidth(), fort = true, actif = libre) { demander("max", 1) }
                }
            }
            if (e.a("objectif")) {
                Espace(12, 6)
                Titre("Objectif de charge")
                FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
                    listOf(60, 70, 80, 90, 100).forEach { n -> Bouton("$n %", fort = e.nombre("objectif").toInt() == n, actif = libre) { demander("objectif", n) } }
                }
                if (e.a("heure")) Bouton("Prête pour ${Arrivees.texte(e.nombre("heure").toInt())}", Modifier.fillMaxWidth(), actif = libre, icone = R.drawable.ic_heure) { horloge = true }
            }
            val creneaux = e.liste("creneaux").mapNotNull { c -> c.split('-').mapNotNull(String::toLongOrNull).takeIf { it.size == 2 } }
            if (creneaux.isNotEmpty() && e.texte("etat") in setOf(Ohme.CHARGE, Ohme.ATTENTE)) {
                Espace(12, 6)
                Titre("Recharge prévue")
                creneaux.take(6).forEach { (a, b) -> Corps("De ${heureDe(a)} à ${heureDe(b)}") }
            }
            Bouton("Actualiser", Modifier.fillMaxWidth(), actif = !attente, icone = R.drawable.ic_actualiser) { demander(Service.ACTUALISER) }
            Espace(20, 12)
            if (horloge) Horloge(e.nombre("heure").toInt(), { horloge = false }) { demander("heure", it); horloge = false }
        }
    }
}
