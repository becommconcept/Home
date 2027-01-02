package maison.app.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import maison.app.defile
import maison.app.AideNative
import maison.app.AppliNative
import maison.app.Bouton
import maison.app.Contexte
import maison.app.Espace
import maison.app.FicheRepere
import maison.app.Lieu
import maison.app.ModuleApp
import maison.app.GrilleAppareils
import maison.app.R
import maison.app.Repere
import maison.app.TuileAppareil
import maison.app.Vide
import maison.app.d
import maison.regles.Pauses
import maison.services.Commandes
import maison.services.Irobot
import maison.services.Service
import maison.services.ServiceRobot
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

/** Robots de ménage. */
object RobotsApp : ModuleApp {
    override val module = Module("robots", "Robots", Onglet.MAISON, emptySet())
    override val nomCourt = "Aspirateur"
    override val icone = R.drawable.ic_robot

    /** Sur leur base et sans souci, les robots n'ont rien à dire. */
    override fun accueil(x: Contexte) = annonces(x).any { it.a("panne") || it.texte("etat").let { e -> e.isNotEmpty() && e != Irobot.BASE } }
    override fun nouveautes(x: Contexte) = annonces(x).mapNotNull { e -> if (souci(e)) "${e.id} souci ${e.texte("panne")}" else if (x.role != Role.CENTRAL && e.texte("etat").let { it.isNotEmpty() && it != Irobot.BASE }) "${e.id} sortie ${x.aujourdhui}" else null }.toSet()

    private fun souci(e: Doc) = e.a("panne") || e.texte("etat") == Irobot.BLOQUE
    /** Un robot a besoin d'aide : la seule chose que l'écran central annonce d'eux. */
    fun souci(x: Contexte) = ServiceRobot.tous(x.docs).any { souci(it) && !enPause(x, it) }
    private fun enPause(x: Contexte, e: Doc) = Pauses.fin(x.docs, e.id, x.maintenant) != null
    /** Alertes en pause, un robot n'est plus annoncé que s'il travaille. */
    private fun annonces(x: Contexte) = ServiceRobot.tous(x.docs).filter { !enPause(x, it) || it.texte("etat") in EN_MARCHE && !it.a("panne") }

    private val EN_MARCHE = setOf(Irobot.TRAVAIL, Irobot.RETOUR, Irobot.VIDANGE)
    private val DEHORS = setOf(Irobot.TRAVAIL, Irobot.RETOUR, Irobot.PAUSE, Irobot.ARRET, Irobot.BLOQUE)

    private fun accorde(x: Contexte, e: Doc, mot: String) = if (ServiceRobot.elle(x.docs, e.id)) "${mot}e" else mot

    private fun etat(x: Contexte, e: Doc) = when (e.texte("etat")) {
        Irobot.BASE -> "Sur sa base"
        Irobot.RECHARGE -> "Se recharge avant de finir"
        Irobot.TRAVAIL -> "Au travail"
        Irobot.RETOUR -> "Rentre à sa base"
        Irobot.VIDANGE -> "Vide son bac"
        Irobot.BLOQUE -> accorde(x, e, "Bloqué")
        Irobot.PAUSE -> "En pause"
        else -> accorde(x, e, "Arrêté")
    }

    private fun detail(e: Doc) = listOfNotNull(
        if (e.a("batterie")) "batterie à ${e.nombre("batterie")} %" else null,
        "bac plein".takeIf { e.oui("plein") },
        if (e.a("reservoir")) "réservoir à ${e.nombre("reservoir")} %" else null,
    ).joinToString().replaceFirstChar { it.uppercase() }

    override fun resume(x: Contexte): Pair<String, String> {
        val tous = ServiceRobot.tous(x.docs)
        // Le robot qui a besoin d'aide passe avant celui qui travaille.
        val actifs = annonces(x)
        val e = actifs.find { it.a("panne") } ?: actifs.find(::souci) ?: actifs.find { it.texte("etat") in DEHORS } ?: tous.find(::souci) ?: tous.find { it.texte("etat") in DEHORS } ?: return if (tous.isEmpty()) "Robots iRobot" to "À relier dans les réglages" else (if (tous.size == 1) "Robot sur sa base" else "Robots sur leur base") to tous.joinToString { it.texte("nom") }
        return "${e.texte("nom")} : ${etat(x, e).lowercase()}" to if (e.a("panne")) e.texte("panne").replaceFirstChar { it.uppercase() } else detail(e)
    }

    /** Sur le toit, visibles de tous les côtés. */
    override fun reperes(x: Contexte, ouvrir: (String) -> Unit): List<Repere> = ServiceRobot.tous(x.docs).let { tous ->
        tous.mapIndexed { i, e ->
            Repere(e.id, e.texte("nom"), icone, Lieu.toit(i, tous.size), false, e.texte("etat") in EN_MARCHE, souci(e) && !enPause(x, e)) {
                FicheRepere(e.texte("nom"), etat(x, e), listOf(detail(e), "Lu à ${heureDe(e.nombre("lu"))}"), e.texte("panne")) { ouvrir(module.id) }
            }
        }
    }

    @Composable
    override fun Ecran(x: Contexte) = Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
        val tous = ServiceRobot.tous(x.docs)
        if (tous.isEmpty()) Vide("Aucun robot n’a encore donné son état. Reliez-les dans les réglages de l’écran central : la raison y est écrite si la liaison échoue.")
        GrilleAppareils(tous) { e, place ->
            val attente = Commandes.enCours(x.docs, e.id).isNotEmpty()
            fun demander(action: String) = Commandes.envoyer(x.noeud, e.id, action, null, System.currentTimeMillis())
            val vidange = e.oui("vidange") && e.texte("etat") in setOf(Irobot.BASE, Irobot.RECHARGE)
            TuileAppareil(
                x, AppliNative.IROBOT, tous.map { it.id }, e.texte("nom"), etat(x, e),
                if (attente) listOf("Demande en cours…") else listOf(e.texte("modele"), detail(e), "Lu à ${heureDe(e.nombre("lu"))}"),
                e.texte("panne").ifEmpty { null }?.let { "${if (ServiceRobot.elle(x.docs, e.id)) "Elle" else "Il"} a besoin d’aide : $it." } ?: e.texte("erreur").ifEmpty { null },
                place, { if (!attente) demander(Service.ACTUALISER) },
                if (vidange) ({ Bouton("Vider le bac", petit = true, actif = !attente, icone = R.drawable.ic_base) { demander(Irobot.VIDER) } }) else null, e.id,
            )
        }
        if (tous.isNotEmpty()) AideNative(x, AppliNative.IROBOT)
        Espace(20, 12)
    }
}
