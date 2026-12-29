package maison.app.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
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
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Vide
import maison.app.WidgetBmw
import maison.app.d
import maison.app.t
import maison.services.Commandes
import maison.services.Service
import maison.services.ServiceBmw
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet

/** Voiture : état lu chez BMW, commandes par le widget My BMW posé dans l'écran. */
object VoitureApp : ModuleApp {
    override val module = Module("voiture", "Voiture", Onglet.MAISON, emptySet())
    override val icone = R.drawable.ic_voiture
    override val aDroite get() = RechargeApp

    private fun etat(x: Contexte) = Service.etat(x.docs, ServiceBmw.ID)
    override fun accueil(x: Contexte) = etat(x) != null
    override fun nouveautes(x: Contexte) = etat(x)?.let { e -> setOfNotNull("voiture", "charge".takeIf { e.oui("charge") }, "branchée".takeIf { e.oui("branchee") }, "ouverte".takeIf { e.a("verrouillee") && !e.oui("verrouillee") }) }.orEmpty()

    private fun titre(e: Doc) = if (e.a("batterie")) "Batterie à ${e.nombre("batterie")} %" else "Voiture BMW"

    private fun detail(e: Doc) = listOfNotNull(
        if (e.a("autonomie")) "${e.nombre("autonomie")} km" else null,
        if (e.oui("charge")) "en charge" else if (e.oui("branchee")) "branchée" else null,
        if (e.a("verrouillee")) if (e.oui("verrouillee")) "verrouillée" else "déverrouillée" else null,
    ).joinToString().replaceFirstChar { it.uppercase() }

    override fun resume(x: Contexte): Pair<String, String> = etat(x)?.let { titre(it) to detail(it) } ?: ("Voiture BMW" to "À relier dans les réglages")

    private fun date(ms: Long, x: Contexte): String {
        val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        return DateTimeFormatter.ofPattern(if (t.toLocalDate() == x.aujourdhui) "'à' HH:mm" else "'le' d MMMM 'à' HH:mm", Locale.FRENCH).format(t)
    }

    @Composable
    override fun Ecran(x: Contexte) = Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
        val e = etat(x)
        WidgetBmw()
        Espace(12, 6)
        if (e == null) Vide("Reliez votre compte BMW dans les réglages de l’écran central.")
        else {
            val attente = Commandes.enCours(x.docs, ServiceBmw.ID).isNotEmpty()
            Carte(Modifier.fillMaxWidth()) {
                Texte(titre(e), t(52, 26), graisse = 800)
                Note(detail(e))
                if (e.oui("charge") && e.nombre("minutes") > 0) Corps("Pleine dans ${e.nombre("minutes").let { if (it >= 60) "${it / 60} h ${"%02d".format(it % 60)}" else "$it min" }}")
                if (e.a("kilometres")) Corps(String.format(Locale.FRENCH, "%,d km au compteur", e.nombre("kilometres")))
                if (e.a("quand")) Note("Transmis par la voiture ${date(e.nombre("quand"), x)}")
            }
            Bouton(if (attente) "Lecture en cours…" else "Actualiser", Modifier.fillMaxWidth(), actif = !attente, icone = R.drawable.ic_actualiser) {
                Commandes.envoyer(x.noeud, ServiceBmw.ID, Service.ACTUALISER, null, System.currentTimeMillis())
            }
        }
        Espace(20, 12)
    }
}
