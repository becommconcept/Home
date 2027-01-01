package maison.app.jeux.chessy

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as Fonction
import androidx.compose.ui.unit.dp
import maison.app.Bouton
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.LocalInterieure
import maison.app.Note
import maison.app.R
import maison.app.Texte
import maison.app.Titre
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.Choix
import maison.app.jeux.commun.Mer
import maison.app.t
import maison.jeux.chessy.Action
import maison.jeux.chessy.Affrontement
import maison.jeux.chessy.Allie
import maison.jeux.chessy.Avatar
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Defense
import maison.jeux.chessy.Duel
import maison.jeux.chessy.Effets
import maison.jeux.chessy.GenrePartie
import maison.jeux.chessy.Rarete
import maison.jeux.chessy.Expedition
import maison.jeux.chessy.Foyer
import maison.jeux.chessy.Heros
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.RoleChessy
import maison.jeux.chessy.StatChessy
import maison.jeux.chessy.competence

private val PRESENTATION = mapOf(
    RoleChessy.TANK to "Attire les coups et encaisse. Le plus simple pour débuter.", RoleChessy.EPEISTE to "Fait saigner et touche deux ennemis.",
    RoleChessy.TIREUR to "Rapide et précis, mais fragile.", RoleChessy.SOIGNEUR to "Se soigne, protège l’équipe et tient longtemps.",
)

/** Garçon ou fille : demandé une seule fois, avant tout le reste. */
@Composable
internal fun ColumnScope.ChoixAvatar(choisir: (Avatar) -> Unit) {
    var choisi by rememberSaveable { mutableStateOf<Avatar?>(null) }; var confirme by rememberSaveable { mutableStateOf(false) }
    BarreJeu("Chessy Zombies", "Qui voulez-vous incarner ?")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Avatar.entries.forEach { a ->
            val pris = a == choisi
            Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (pris) Mer.CYAN else Mer.COULEURS.carte).selectable(pris, role = Fonction.RadioButton) { choisi = a }.padding(6.dp, 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(image(RoleChessy.EPEISTE, a)), null, Modifier.fillMaxWidth().aspectRatio(1f)); Texte(a.nom, t(40, 20), graisse = 800, couleur = if (pris) Mer.FOND else Mer.COULEURS.encre, lignes = 1)
            }
        } }
        Corps("Vous garderez ce personnage pour toujours : ce choix ne se change pas.")
        Note("Il ne change rien à la force du héros. Le garçon et la fille peuvent tous les deux prendre les quatre rôles.")
    }
    Bouton("Choisir", Modifier.fillMaxWidth().padding(14.dp, 10.dp), fort = true, actif = choisi != null) { confirme = true }
    choisi?.let { a -> if (confirme) Confirmer("Incarner ${if (a == Avatar.FILLE) "la fille" else "le garçon"} ?", "Ce choix est définitif.", "Oui", { confirme = false }) { choisir(a) } }
}

/** Premier héros, ou changement d'arme : les stats et l'équipement restent. */
@Composable
internal fun ColumnScope.ChoixRole(x: Contexte, h: Heros?, jour: Long, avatar: Avatar) {
    var choisi by rememberSaveable { mutableStateOf(h?.role ?: RoleChessy.EPEISTE) }; val page = LocalInterieure.current
    BarreJeu("Chessy Zombies", if (h == null) "Choisissez votre premier rôle" else "Changer de rôle")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        AvisChessy(x)
        Image(painterResource(image(choisi, avatar)), choisi.nom, Modifier.size(260.dp))
        Titre(choisi.nom); Corps(PRESENTATION.getValue(choisi))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { RoleChessy.entries.forEach { r -> Portrait(r, avatar, r.nom, r == choisi, Modifier.weight(1f)) { choisi = r } } }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            listOf(Action.SIGNATURE, Action.AVANCEE, Action.ULTIME).mapNotNull { competence(choisi, it) }.forEachIndexed { i, c -> Note("${c.nom}${if (i > 0) " (à apprendre)" else ""} : ${c.effet}") }
            Note("Vous pourrez changer de rôle quand vous voulez, même au milieu d’un combat, et développer les quatre dans l’arbre de talents.")
        }
    }
    Bouton(if (h == null) "Commencer" else if (h.role == choisi) "C’est déjà votre rôle" else "Prendre ce rôle", Modifier.fillMaxWidth().padding(14.dp, 10.dp), fort = true, actif = h?.role != choisi) {
        Chessy.demander(x.noeud, OrdreChessy.Choisir(h?.version ?: 0, jour, choisi, avatar)); if (h != null) page.retour()
    }
}

@Composable
internal fun Portrait(r: RoleChessy, avatar: Avatar?, nom: String, choisi: Boolean, modifier: Modifier, clic: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(14.dp)).background(if (choisi) Mer.CYAN else Mer.COULEURS.carte).selectable(choisi, role = Fonction.RadioButton, onClick = clic).padding(4.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
) { Image(painterResource(image(r, avatar)), null, Modifier.size(62.dp)); Texte(nom, t(24, 13), graisse = 700, couleur = if (choisi) Mer.FOND else Mer.COULEURS.encre, lignes = 1) }

@Composable
internal fun Fenetre(titre: String, action: String, fermer: () -> Unit, faire: () -> Unit, contenu: @Composable ColumnScope.() -> Unit) = AlertDialog(
    fermer, confirmButton = { Bouton(action, fort = true, clic = faire) }, dismissButton = { Bouton("Annuler", clic = fermer) }, title = { Titre(titre) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), content = contenu) },
)

@Composable
internal fun PreparerDefense(x: Contexte, h: Heros, foyer: Foyer, moi: String, fermer: () -> Unit, lancer: (Affrontement) -> Unit) {
    var equipe by rememberSaveable { mutableIntStateOf(1) }; val amis = allies(x, h, moi, equipe - 1); var invites by rememberSaveable { mutableStateOf(emptyList<String>()) }; val seul = invites.isEmpty(); var renforts by rememberSaveable { mutableStateOf(true) }
    Fenetre("Défendre la maison", if (seul) "Au portail" else "Inviter", fermer, { if (seul) System.currentTimeMillis().let { lancer(Chessy.defense(h, foyer, x.nom(moi), amis, it, Effets.de(x.docs, moi, it))) } else { inviter(x, GenrePartie.DEFENSE, invites, renforts); fermer() } }) {
        Corps("Zombies de niveau ${foyer.niveau}, ${Defense.parHeros(foyer.niveau)} par héros. Chaque vague est plus forte que la précédente.")
        Inviter(x, moi, invites) { invites = it }
        if (seul) Choix("Ou jouer sans eux, avec l’application", listOf("Seul" to 1, "À deux" to 2, "À quatre" to 4), equipe) { equipe = it }
        else if (invites.size < 3) Choix("Places libres", listOf("Jouées par l’application" to true, "Laissées vides" to false), renforts) { renforts = it }
        if (seul && amis.isNotEmpty()) Note("Avec ${amis.joinToString { it.nom }}. L’application joue pour eux.")
        Note(if (h.defenses > 0) "Vous gardez vos gains, même si vous tombez." else "Vos défenses du jour sont faites : celle-ci ne rapporte rien, sauf un record.")
    }
}

@Composable
internal fun PreparerDuel(x: Contexte, h: Heros, foyer: Foyer, moi: String, fermer: () -> Unit, lancer: (Affrontement) -> Unit) {
    // Les héros du foyer d'abord. Sans eux, des mannequins d'entraînement de chaque autre rôle.
    val adversaires = allies(x, h, moi, 3).map { it.copy(nom = it.nom.removeSuffix(" en renfort")) }
    var rang by rememberSaveable { mutableIntStateOf(0) }; var stat by rememberSaveable { mutableStateOf(StatChessy.PV) }
    var invites by rememberSaveable { mutableStateOf(emptyList<String>()) }; val seul = invites.isEmpty(); var contre by rememberSaveable { mutableStateOf(true) }
    val autre: Allie = adversaires.getOrElse(rang) { adversaires[0] }
    Fenetre("Arène du boulodrome", if (seul) "Commencer" else "Inviter", fermer, { if (seul) System.currentTimeMillis().let { lancer(Chessy.duel(h, foyer, x.nom(moi), autre, stat, it, Effets.de(x.docs, moi, it))) } else { inviter(x, GenrePartie.ARENE, invites, contre = contre, stat = stat); fermer() } }) {
        Inviter(x, moi, invites) { invites = it }
        if (!seul) Choix("Comment ?", listOf("Les uns contre les autres" to true, "Ensemble contre l’application" to false), contre) { contre = it }
        else Corps("Ou un duel équitable contre l’application : la puissance est égalisée, et l’autre héros connaît autant de compétences que vous.")
        if (seul) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { adversaires.forEachIndexed { i, a -> Portrait(a.role, a.avatar, a.nom, i == rang, Modifier.weight(1f)) { rang = i } } }
        ChoixStat(h, stat) { stat = it }
        val k = Chessy.rattrapage(h, foyer)
        Note(if (h.duels > 0) "Victoire : +${entier(Duel.xp(h.niveau, true) * k)} d’expérience. Défaite : +${entier(Duel.xp(h.niveau, false) * k)}." else "Vos duels du jour sont faits : celui-ci ne rapporte rien.")
    }
}

/** Mme Picazombie vient une fois par jour. Toute la maison se bat : une équipe de quatre. */
@Composable
internal fun PreparerBoss(x: Contexte, h: Heros, foyer: Foyer, moi: String, fermer: () -> Unit, lancer: (Affrontement) -> Unit) {
    val amis = allies(x, h, moi, 3); var invites by rememberSaveable { mutableStateOf(emptyList<String>()) }; val seul = invites.isEmpty()
    Fenetre("Mme Picazombie", if (seul) "L’affronter" else "Inviter", fermer, { if (seul) System.currentTimeMillis().let { lancer(Chessy.boss(h, foyer, x.nom(moi), amis, it, Effets.de(x.docs, moi, it))) } else { inviter(x, GenrePartie.BOSS, invites); fermer() } }) {
        Image(painterResource(R.drawable.chessy_picazombie), null, Modifier.align(Alignment.CenterHorizontally).size(170.dp))
        Corps("Elle veut repeindre toute la maison. Vous n’avez qu’un essai par jour.")
        Note("Rouge vif fait saigner, période bleue vole une énergie. Avant sa grande fresque, qui touche toute l’équipe, elle prévient : esquivez ou gardez-vous.")
        Inviter(x, moi, invites) { invites = it }
        Note(if (seul) "Avec ${amis.joinToString { it.nom }}. L’application joue pour eux." else "L’application joue les places libres, pour une équipe de quatre.")
        Note("Victoire : ${3 * (10 + foyer.niveau)} pièces et un objet rare ou mieux.")
    }
}

/** Une à douze heures dehors, sans pouvoir jouer. Le départ se fait relié à la maison : c'est l'écran central qui compte le temps. */
@Composable
internal fun PreparerExpedition(x: Contexte, h: Heros, jour: Long, fermer: () -> Unit) {
    val relie = LocalInterieure.current.relie; var heures by rememberSaveable { mutableIntStateOf(Expedition.LONGUE) }; val retour = heure(x.maintenant + heures * Expedition.HEURE)
    AlertDialog(fermer, confirmButton = { Bouton("Partir", fort = true, actif = relie) { Chessy.demander(x.noeud, OrdreChessy.Partir(h.version, jour, x.maintenant, heures)); fermer() } }, dismissButton = { Bouton("Annuler", clic = fermer) }, title = { Titre("Partir en expédition ?") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.chessy_coffre), null, Modifier.align(Alignment.CenterHorizontally).size(110.dp))
            Choix("Durée", (1..Expedition.LONGUE).map { "$it h" to it }, heures) { heures = it }
            Corps("Votre héros quitte la maison jusqu’à $retour. D’ici là, il ne peut rien faire.")
            Note("Il revient avec un coffre : un objet au hasard, ${Chessy.meilleur(heures).let { if (it == Rarete.COMMUN) "commun" else "jusqu’à ${it.nom.lowercase()}" }}, et des pièces. Plus il reste dehors, plus le coffre est riche." + if (x.aujourdhui.monthValue == 1) " En janvier, il y a parfois une galette des rois." else "")
            if (h.bossLe(jour)) Note("Vous n’avez pas encore affronté Mme Picazombie aujourd’hui.", couleur = Mer.OR)
            if (!relie) Note("Il faut être relié à l’écran central pour partir.", couleur = Mer.OR)
        }
    })
}
