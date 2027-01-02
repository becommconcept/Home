package maison.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role as RoleVocal
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import maison.services.Service
import maison.services.ServiceSerrure

/** Une ligne de la liste des comptes. */
class LigneCompte(val nom: String, val icone: Int, val etat: String, val alerte: Boolean = false, val contenu: @Composable () -> Unit)

internal fun etatDe(relie: Boolean, attente: Boolean, probleme: Boolean, erreur: Boolean) = when {
    attente -> "Connexion en cours"
    relie && probleme -> "Relié, mais la lecture échoue"
    relie -> "Relié"
    erreur -> "La connexion a échoué"
    else -> "Non relié"
}

private fun ligne(nom: String, icone: Int, e: EtatConnexion, contenu: @Composable () -> Unit) =
    LigneCompte(nom, icone, etatDe(e.relie, e.attente, e.probleme != null, e.erreur != null), !e.attente && (e.probleme != null || e.erreur != null), contenu)

/** Tous les comptes de la maison au même endroit. L'adresse saisie pour l'un est proposée aux autres. */
@Composable
fun ReglagesComptes(c: Connexions, internet: Internet, x: Contexte) {
    val email = saisie()
    val robots by c.etatRobots.collectAsState()
    val stiga by c.raccordStiga.etat.collectAsState()
    val ohme by c.raccordOhme.etat.collectAsState()
    val serrure by c.raccordSerrure.etat.collectAsState()
    val bmw by c.etatBmw.collectAsState()
    val distance by internet.etat.collectAsState()
    ListeComptes(listOfNotNull(
        LigneCompte("Robots iRobot", R.drawable.ic_robot, etatDe(robots.noms.isNotEmpty(), robots.attente, robots.problemes.isNotEmpty(), robots.erreur != null), !robots.attente && (robots.problemes.isNotEmpty() || robots.erreur != null)) {
            ConnexionRobots(robots, { e, m -> c.relierRobots(e, m) }, { c.chercherRobots() }, { c.relierRobot(it) }, { c.relireRobots() }, email, { c.mailRobots(it) }, { c.essayerRobots() }) { c.oublierRobots() }
        },
        if (!c.stigaPossible) null else ligne("Tondeuse Stiga", R.drawable.ic_tondeuse, stiga) { ConnexionStiga(stiga, { e, m -> c.raccordStiga.relier(e, m) }, { c.raccordStiga.relire() }, email, { c.raccordStiga.demanderMail(it) }, { c.raccordStiga.essayer() }) { c.raccordStiga.oublier() } },
        ligne("Serrure WELOCK", R.drawable.ic_serrure, serrure) { ConnexionSerrure(serrure, Service.etat(x.docs, ServiceSerrure.ID), { a, m -> c.raccordSerrure.relier(a, m) }, { c.raccordSerrure.relire() }) { c.raccordSerrure.oublier() } },
        ligne("Borne Ohme", R.drawable.ic_recharge, ohme) { ConnexionOhme(ohme, { e, m -> c.raccordOhme.relier(e, m) }, { c.raccordOhme.relire() }, email, { c.raccordOhme.demanderMail(it) }) { c.raccordOhme.oublier() } },
        ligne("Voiture BMW", R.drawable.ic_voiture, bmw) { ConnexionBmw(bmw, c::relierBmw, c::oublierBmw) { c.relireBmw() } },
        LigneCompte("Accès à distance, Tailscale", R.drawable.ic_maison, if (distance.erreur) "Le démarrage a échoué" else if (distance.connexion != null) "Connexion à terminer" else if (!distance.actif) "Désactivé" else if (distance.identifie) "Relié" else "Connexion en cours", distance.erreur || distance.connexion != null) { AccesDistance(internet, x, titre = false) },
    ))
}

@Composable
fun ListeComptes(lignes: List<LigneCompte>) = Section("Comptes et appareils") {
    var ouverte by rememberSaveable { mutableStateOf<String?>(null) }
    Column {
        lignes.forEach { l ->
            val deplie = ouverte == l.nom
            Trait()
            Row(
                Modifier.fillMaxWidth().heightIn(min = d(108, 62)).clickable(role = RoleVocal.Button) { ouverte = l.nom.takeIf { !deplie } }
                    .semantics { stateDescription = if (deplie) "Ouvert" else "Fermé" }.padding(vertical = d(12, 8)),
                Arrangement.spacedBy(d(24, 14)), Alignment.CenterVertically,
            ) {
                Icone(l.icone, d(48, 26))
                Column(Modifier.weight(1f)) { Corps(l.nom); Note(l.etat, couleur = if (l.alerte) c.fort else c.discret) }
                Box(Modifier.rotate(if (deplie) 90f else 270f)) { Icone(R.drawable.ic_retour, d(36, 20)) }
            }
            if (deplie) Column(Modifier.padding(bottom = d(28, 18))) { l.contenu() }
        }
    }
}
