package maison.app.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import maison.app.defile
import maison.app.AideNative
import maison.app.AppliNative
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.FicheRepere
import maison.app.Lieu
import maison.app.LogoNatif
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Repere
import maison.app.Texte
import maison.app.Vide
import maison.app.d
import maison.app.t
import maison.services.Commandes
import maison.services.Irobot
import maison.services.Service
import maison.services.ServiceRobot
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet

/** Robots de ménage. */
object RobotsApp : ModuleApp {
    override val module = Module("robots", "Robots", Onglet.MAISON, emptySet())
    override val icone = R.drawable.ic_robot

    /** Sur leur base et sans souci, les robots n'ont rien à dire. */
    override fun accueil(x: Contexte) = ServiceRobot.tous(x.docs).any { it.a("panne") || it.texte("etat").let { e -> e.isNotEmpty() && e != Irobot.BASE } }

    private val EN_MARCHE = setOf(Irobot.TRAVAIL, Irobot.RETOUR, Irobot.VIDANGE)
    private val DEHORS = setOf(Irobot.TRAVAIL, Irobot.RETOUR, Irobot.PAUSE, Irobot.ARRET, Irobot.BLOQUE)

    private fun etat(e: Doc) = when (e.texte("etat")) {
        Irobot.BASE -> "Sur sa base"
        Irobot.RECHARGE -> "Se recharge avant de finir"
        Irobot.TRAVAIL -> "Au travail"
        Irobot.RETOUR -> "Rentre à sa base"
        Irobot.VIDANGE -> "Vide son bac"
        Irobot.BLOQUE -> "Bloqué"
        Irobot.PAUSE -> "En pause"
        else -> "Arrêté"
    }

    private fun detail(e: Doc) = listOfNotNull(
        if (e.a("batterie")) "batterie à ${e.nombre("batterie")} %" else null,
        "bac plein".takeIf { e.oui("plein") },
        if (e.a("reservoir")) "réservoir à ${e.nombre("reservoir")} %" else null,
    ).joinToString().replaceFirstChar { it.uppercase() }

    override fun resume(x: Contexte): Pair<String, String> {
        val tous = ServiceRobot.tous(x.docs)
        // Le robot qui a besoin d'aide passe avant celui qui travaille.
        val e = tous.find { it.a("panne") } ?: tous.find { it.texte("etat") in DEHORS } ?: return if (tous.isEmpty()) "Robots iRobot" to "À relier dans les réglages" else (if (tous.size == 1) "Robot sur sa base" else "Robots sur leur base") to tous.joinToString { it.texte("nom") }
        return "${e.texte("nom")} : ${etat(e).lowercase()}" to if (e.a("panne")) e.texte("panne").replaceFirstChar { it.uppercase() } else detail(e)
    }

    /** Sur le toit, visibles de tous les côtés. */
    override fun reperes(x: Contexte, ouvrir: (String) -> Unit): List<Repere> = ServiceRobot.tous(x.docs).let { tous ->
        tous.mapIndexed { i, e ->
            Repere(e.id, e.texte("nom"), icone, Lieu.toit(i, tous.size), false, e.texte("etat") in EN_MARCHE, e.a("panne") || e.texte("etat") == Irobot.BLOQUE) {
                FicheRepere(e.texte("nom"), etat(e), listOf(detail(e), "Lu à ${heureDe(e.nombre("lu"))}"), e.texte("panne")) { ouvrir(module.id) }
            }
        }
    }

    @Composable
    override fun Ecran(x: Contexte) = Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
        val tous = ServiceRobot.tous(x.docs)
        if (tous.isEmpty()) Vide("Aucun robot n’a encore donné son état. Reliez-les dans les réglages de l’écran central : la raison y est écrite si la liaison échoue.")
        tous.forEach { e ->
            val attente = Commandes.enCours(x.docs, e.id).isNotEmpty()
            fun demander(action: String) = Commandes.envoyer(x.noeud, e.id, action, null, System.currentTimeMillis())
            Carte(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(d(16, 10)), verticalAlignment = Alignment.CenterVertically) {
                    LogoNatif(x, AppliNative.IROBOT, tous.map { it.id })
                    Column(Modifier.weight(1f)) {
                        Note("${e.texte("nom")}, ${e.texte("modele")}")
                        Texte(etat(e), t(46, 23), graisse = 800)
                    }
                    BoutonRond(R.drawable.ic_actualiser, "Actualiser ${e.texte("nom")}") { if (!attente) demander(Service.ACTUALISER) }
                }
                Espace(8, 5)
                Note(if (attente) "Demande en cours…" else listOf(detail(e), "Lu à ${heureDe(e.nombre("lu"))}").filter { it.isNotEmpty() }.joinToString(". "))
                (e.texte("panne").ifEmpty { null }?.let { "Il a besoin d’aide : $it." } ?: e.texte("erreur").ifEmpty { null })?.let { Espace(10, 6); Corps(it) }
                if (e.oui("vidange") && e.texte("etat") in setOf(Irobot.BASE, Irobot.RECHARGE)) {
                    Espace(18, 12)
                    Bouton("Vider le bac", Modifier.fillMaxWidth(), actif = !attente, icone = R.drawable.ic_base) { demander(Irobot.VIDER) }
                }
            }
        }
        if (tous.isNotEmpty()) AideNative(x, AppliNative.IROBOT)
        Espace(20, 12)
    }
}
