package maison.app.jeux.chessy

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import maison.app.Bouton
import maison.app.Carte
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Interieure
import maison.app.LocalInterieure
import maison.app.Note
import maison.app.Titre
import maison.app.Vide
import maison.app.jeux.commun.Bandeau
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.Mer
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.EtatEchange
import maison.jeux.chessy.Heros
import maison.jeux.chessy.Objet
import maison.jeux.chessy.OrdreChessy
import maison.socle.Telephone
import maison.socle.nouvelId
import maison.socle.versionArbitre

/** Échange : les joueurs se donnent ou s'échangent les objets de leur sac, trouvés ou achetés. L'écran central fait l'échange. */
@Composable
internal fun ColumnScope.PageEchange(x: Contexte, h: Heros, moi: String, jour: Long) {
    var nouveau by rememberSaveable { mutableStateOf(false) }
    val echanges = remember(x.docs) { Chessy.echanges(x.docs) }; val relie = LocalInterieure.current.relie; val ancien = (x.noeud as? Telephone)?.versionCentrale?.value?.let { it < versionArbitre(Chessy.ORDRE) } == true
    // Une seule demande à la fois : la suivante s'appuie sur le sac que l'écran central vient de confirmer.
    val pret = relie && !ancien && !Chessy.enRoute(x.docs)
    val recus = echanges.filterValues { it.attend(moi) && x.profil(it.de) != null }; val miens = echanges.filterValues { it.de == moi }
    val autres = Chessy.heros(x.docs).filterKeys { it != moi && x.profil(it) != null }
    if (nouveau) return Proposition(x, h, moi, autres, pret, { nouveau = false }) { pour, o, d -> nouveau = false; Chessy.demander(x.noeud, OrdreChessy.Proposer(h.version, jour, nouvelId(), pour, o, d)) }
    BarreJeu("Échange", "Donnez ou échangez vos équipements") { Pieces(h.pieces) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp)) {
        if (ancien) AvisChessy(x) else if (!relie) Bandeau("Les échanges demandent d’être relié à l’écran central.", Mer.OR)
        recus.forEach { (id, e) -> Carte(Modifier.fillMaxWidth(), marge = 12.dp) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Corps("${x.nom(e.de)} vous ${if (e.demande == null) "offre" else "propose"}", graisse = 800); LigneObjet(h, e.objet, true)
            e.demande?.let { d -> Note("contre votre"); LigneObjet(h, d, false) }
            val possible = Chessy.acceptable(h, e, moi)
            if (!possible) Note(if (e.demande != null) "Cet objet n’est plus dans votre sac. S’il est porté, portez-en un autre pour l’y remettre." else "Votre sac est plein.", couleur = Mer.OR)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Bouton("Refuser", Modifier.weight(1f), actif = pret) { Chessy.demander(x.noeud, OrdreChessy.Repondre(h.version, jour, id, false)) }
                Bouton("Accepter", Modifier.weight(1f), fort = true, actif = pret && possible) { Chessy.demander(x.noeud, OrdreChessy.Repondre(h.version, jour, id, true)) }
            }
        } } }
        if (miens.isNotEmpty()) Titre("Vos propositions")
        miens.forEach { (id, e) -> Carte(Modifier.fillMaxWidth(), marge = 12.dp) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val qui = x.nom(e.pour)
            Corps(when (e.etat) { EtatEchange.PROPOSE -> "En attente de la réponse de $qui"; EtatEchange.ACCEPTE -> if (e.demande == null) "$qui a pris votre cadeau" else "$qui a accepté"; EtatEchange.REFUSE -> "$qui a refusé" }, graisse = 800)
            if (e.etat != EtatEchange.ACCEPTE) { LigneObjet(h, e.objet, false); e.demande?.let { Note("contre"); LigneObjet(h, it, true) } } else e.demande?.let { LigneObjet(h, it, true) }
            Bouton(when { e.etat == EtatEchange.PROPOSE -> "Annuler et reprendre l’objet"; e.retour == null -> "C’est noté"; e.etat == EtatEchange.REFUSE -> "Reprendre l’objet"; else -> "Prendre l’objet reçu" }, Modifier.fillMaxWidth(), fort = e.etat == EtatEchange.ACCEPTE, actif = pret) { Chessy.demander(x.noeud, OrdreChessy.Clore(h.version, jour, id)) }
        } } }
        if (recus.isEmpty() && miens.isEmpty()) Vide("Aucun échange en cours.")
        Note(when { autres.isEmpty() -> "Il faut un autre héros dans la maison pour échanger."; h.sac.isEmpty() -> "Votre sac est vide. Trouvez un objet en défense, ou achetez-en un à la boutique."; miens.size >= Chessy.ECHANGES -> "Vous avez déjà ${Chessy.ECHANGES} propositions en cours."; else -> "On échange les objets du sac. Pour donner un objet porté, portez-en d’abord un autre." })
        Espace(16, 12)
    }
    Bouton("Proposer un échange", Modifier.fillMaxWidth().padding(14.dp, 10.dp), fort = true, actif = pret && autres.isNotEmpty() && h.sac.isNotEmpty() && miens.size < Chessy.ECHANGES) { nouveau = true }
}

/** À qui, quel objet, et contre quoi. */
@Composable
private fun ColumnScope.Proposition(x: Contexte, h: Heros, moi: String, autres: Map<String, Heros>, pret: Boolean, fermer: () -> Unit, proposer: (String, Objet, Objet?) -> Unit) {
    var pour by rememberSaveable { mutableStateOf(autres.keys.firstOrNull().orEmpty()) }; var donne by remember { mutableStateOf<Objet?>(null) }; var veut by remember(pour) { mutableStateOf<Objet?>(null) }; var cadeau by remember(pour) { mutableStateOf(false) }
    BackHandler(onBack = fermer)
    CompositionLocalProvider(LocalInterieure provides Interieure(retour = fermer)) { BarreJeu("Proposer un échange", "Votre objet est mis de côté") }
    val lui = autres[pour]
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp)) {
        Titre("Avec qui ?")
        autres.entries.chunked(4).forEach { rang -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { rang.forEach { (qui, a) -> Portrait(a.role, a.avatar, x.nom(qui), qui == pour, Modifier.weight(1f)) { pour = qui } } } }
        Titre("Vous donnez")
        // Une fois choisi, l'objet reste seul : le toucher rouvre la liste.
        donne?.let { o -> LigneObjet(h, o, false) { donne = null }; Note("Touchez l’objet pour en choisir un autre.") } ?: h.sac.distinct().reversed().forEach { o -> LigneObjet(h, o, false) { donne = o } }
        if (donne != null && lui != null) {
            Titre("Vous voulez en retour")
            if (veut != null) { LigneObjet(h, veut!!, true) { veut = null }; Note("Touchez l’objet pour en choisir un autre.") }
            else {
                Bouton(if (cadeau) "Rien, c’est un cadeau ✓" else "Rien, c’est un cadeau", Modifier.fillMaxWidth(), fort = cadeau) { cadeau = !cadeau }
                if (lui.sac.isEmpty()) Note("Le sac de ${x.nom(pour)} est vide.") else if (!cadeau) lui.sac.distinct().reversed().forEach { o -> LigneObjet(h, o, true) { veut = o } }
            }
        }
        Espace(16, 12)
    }
    Bouton("Envoyer la proposition", Modifier.fillMaxWidth().padding(14.dp, 10.dp), fort = true, actif = pret && lui != null && donne != null && donne in h.sac && (cadeau || veut != null)) { proposer(pour, donne!!, veut) }
}
