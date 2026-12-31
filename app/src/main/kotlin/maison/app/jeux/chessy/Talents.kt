package maison.app.jeux.chessy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role as Fonction
import androidx.compose.ui.unit.dp
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Note
import maison.app.Texte
import maison.app.jeux.commun.BarreJeu
import maison.app.jeux.commun.Mer
import maison.app.t
import maison.jeux.chessy.Action
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.Heros
import maison.jeux.chessy.OrdreChessy
import maison.jeux.chessy.RoleChessy
import maison.jeux.chessy.Talent
import maison.jeux.chessy.competence

/** Arbre de talents : une branche par rôle, du plus simple en haut au plus puissant en bas. */
@Composable
internal fun ColumnScope.ArbreTalents(x: Contexte, h: Heros, jour: Long) {
    var role by rememberSaveable { mutableStateOf(h.role) }; var touche by remember(h.version) { mutableStateOf<Talent?>(null) }
    BarreJeu("Arbre de talents", if (h.pointsLibres > 0) "${pluriel(h.pointsLibres, "point")} à placer" else "Aucun point à placer")
    Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { RoleChessy.entries.forEach { r -> Portrait(r, h.avatar, r.nom, r == role, Modifier.weight(1f)) { role = r } } }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AvisChessy(x)
        val places = h.places(role); val base = competence(role, Action.SIGNATURE)!!
        Note("${pluriel(places, "point")} dans cette branche")
        Espace(8, 8)
        Case(base.nom, base.effet, "acquise", true, false, Modifier.fillMaxWidth())
        Talent.branche(role).groupBy { it.besoin }.forEach { (besoin, rang) ->
            val ouvert = places >= besoin
            Box(Modifier.width(3.dp).height(14.dp).background(if (ouvert) Mer.CYAN else Mer.COULEURS.trait))
            if (!ouvert) Note("À partir de $besoin points dans la branche")
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) { rang.forEach { t ->
                val n = h.talents[t] ?: 0
                val etat = if (t.action != null) if (n > 0) "apprise" else "compétence" else if (t.sansFin) "rang $n, sans limite" else "rang $n sur ${t.rangs}"
                Case(t.nom, t.effet(maxOf(1, n)), etat, n > 0, h.peutApprendre(t), Modifier.weight(1f).fillMaxHeight(), ouvert) { touche = t }
            } }
        }
        Espace(12, 12)
        Note("Un talent n’agit que dans son rôle. Vous gagnez à peu près un point par niveau, en montant vos PV et votre arme. Un point placé ne se reprend pas.")
        Espace(16, 14)
    }
    touche?.takeIf(h::peutApprendre)?.let { t ->
        val n = h.talents[t] ?: 0
        Fenetre(t.nom, if (n == 0) "Apprendre" else "Renforcer", { touche = null }, { touche = null; Chessy.demander(x.noeud, OrdreChessy.Apprendre(h.version, jour, t)) }) {
            if (n > 0 && t.action == null) Note("Aujourd’hui : ${t.effet(n)}")
            Corps(if (t.action == null) "Avec ce point : ${t.effet(n + 1)}" else t.effet(1)); Note("Il vous restera ${pluriel(h.pointsLibres - 1, "point")}. Ce choix ne se reprend pas.")
        }
    }
}

@Composable
private fun Case(nom: String, effet: String, etat: String, acquis: Boolean, possible: Boolean, modifier: Modifier, ouvert: Boolean = true, clic: () -> Unit = {}) = Column(
    modifier.clip(RoundedCornerShape(14.dp)).background(if (acquis) Mer.COULEURS.trait else Mer.COULEURS.carteBas).border(if (possible) 2.dp else 1.dp, if (possible) Mer.OR else if (acquis) Mer.CYAN else Mer.COULEURS.trait, RoundedCornerShape(14.dp))
        .clickable(possible, role = Fonction.Button, onClick = clic).padding(12.dp, 10.dp), Arrangement.spacedBy(3.dp),
) {
    Corps(nom, graisse = 800, couleur = if (ouvert) Mer.COULEURS.encre else Mer.COULEURS.discret); Note(effet)
    Texte(etat, t(26, 13), graisse = 800, couleur = if (possible) Mer.OR else if (acquis) Mer.CYAN else Mer.COULEURS.discret, lignes = 1)
}
