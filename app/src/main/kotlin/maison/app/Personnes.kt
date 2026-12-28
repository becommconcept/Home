package maison.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import maison.regles.CouleursMessages
import maison.regles.Profils
import maison.socle.Doc
import maison.socle.ecrire

/** Photo, prénom et couleur des messages. Chacun règle les siens ; un administrateur règle ceux de tout le monde. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Identite(x: Contexte, p: Doc) {
    var nom by rememberSaveable(p.id) { mutableStateOf(p.texte("nom")) }
    var photo by rememberSaveable(p.id) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(d(24, 14)), verticalAlignment = Alignment.CenterVertically) {
        Visage(x, p.id, d(130, 72))
        Bouton(if (p.a("photo")) "Changer la photo" else "Ajouter une photo", icone = R.drawable.ic_photo) { photo = true }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(d(16, 10)), verticalAlignment = Alignment.CenterVertically) {
        val change = nom.isNotBlank() && nom.trim() != p.texte("nom")
        fun garder() { if (change) x.noeud.ecrire("profil", p.id, "nom" to nom.trim()) }
        Champ(nom, { nom = it }, "Prénom", Modifier.weight(1f), KeyboardCapitalizationMots, valider = ::garder)
        if (change) BoutonRond(R.drawable.ic_coche, "Garder ce prénom", fort = true, clic = ::garder)
    }
    Note("Couleur de ${if (x.moi == p.id) "mes" else "ses"} messages")
    val espace = Arrangement.spacedBy(d(18, 10))
    FlowRow(horizontalArrangement = espace, verticalArrangement = espace) {
        val choisie = CouleursMessages.TOUTES.find { it.first == p.texte("couleur") }?.first
        (listOf(null) + CouleursMessages.TOUTES).forEach { couleur ->
            val la = couleur?.first == choisie
            Box(
                Modifier.size(d(84, 46)).clip(CircleShape).background(couleur?.let { Color(it.third) } ?: c.fort)
                    .semantics { contentDescription = couleur?.second ?: "Couleur d’origine"; selected = la }
                    .clickable(role = Role.RadioButton) { x.noeud.ecrire("profil", p.id, "couleur" to couleur?.first) },
                Alignment.Center,
            ) { if (la) Icone(R.drawable.ic_coche, d(46, 26), couleur = if (couleur == null) c.surFort else Color.White) }
        }
    }
    if (photo) ChoixPhoto(256, true, { photo = false }, if (p.a("photo")) ({ x.noeud.ecrire("profil", p.id, "photo" to null) }) else null) { octets, _ ->
        x.noeud.ecrire("profil", p.id, "photo" to x.noeud.joindre(octets))
    }
}

@Composable
fun MonProfil(x: Contexte, p: Doc, changer: () -> Unit) = Section("Mon profil") {
    Identite(x, p)
    Bouton("Changer de personne", Modifier.fillMaxWidth(), clic = changer)
}

@Composable
fun Personnes(x: Contexte, retirer: (String, String) -> Unit) = Section("Personnes de la maison") {
    var nom by rememberSaveable { mutableStateOf("") }
    var ouvert by rememberSaveable { mutableStateOf<String?>(null) }
    fun ajouter() { if (nom.isNotBlank()) x.noeud.creerProfil(nom); nom = "" }
    if (x.profils.isNotEmpty() && Profils.admins(x.docs).isEmpty()) Note("Aucun administrateur pour l’instant : tout le monde peut changer ces réglages.")
    x.profils.forEach { p ->
        val role = listOfNotNull("Administrateur".takeIf { p.oui("admin") }, "Enfant".takeIf { p.oui("enfant") }).joinToString()
        Carte(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = d(88, 48)).clickable(onClickLabel = "Modifier", role = Role.Button) { ouvert = if (ouvert == p.id) null else p.id },
                Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically,
            ) {
                Visage(x, p.id, d(76, 44))
                Column(Modifier.weight(1f)) { Corps(p.texte("nom"), graisse = 700); if (role.isNotEmpty()) Note(role) }
                Icone(R.drawable.ic_crayon, d(38, 22), couleur = c.discret)
            }
            if (ouvert == p.id) Column(Modifier.padding(top = d(20, 12)), Arrangement.spacedBy(d(16, 10))) {
                Identite(x, p)
                Coche(p.oui("admin"), { x.noeud.ecrire("profil", p.id, "admin" to it) }, Modifier.fillMaxWidth()) { Corps("Administrateur"); Note("Peut changer les réglages de la maison") }
                Coche(p.oui("enfant"), { x.noeud.ecrire("profil", p.id, "enfant" to it) }, Modifier.fillMaxWidth()) { Corps("Enfant"); Note("Suit le calendrier de présence") }
                Bouton("Retirer cette personne", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { retirer(p.id, p.texte("nom")) }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(d(16, 10)), verticalAlignment = Alignment.CenterVertically) {
        Champ(nom, { nom = it }, "Ajouter un prénom", Modifier.weight(1f), KeyboardCapitalizationMots, valider = ::ajouter)
        BoutonRond(R.drawable.ic_plus, "Ajouter", fort = true, clic = ::ajouter)
    }
}

@Composable
fun ReserveAdmins(x: Contexte, retour: () -> Unit, ouvrir: () -> Unit) = Column(Modifier.fillMaxSize().background(c.fond).verticalScroll(rememberScrollState())) {
    Entete("Réglages", "Réservés aux administrateurs", retour) { VersionApp() }
    Column(Modifier.padding(d(48, 20)), Arrangement.spacedBy(d(20, 12))) { ChoixAdmin(x, ouvrir) }
}

/** L'écran central est commun à tous : on y demande quel administrateur est devant. */
@Composable
fun ChoixAdmin(x: Contexte, ouvrir: () -> Unit) {
    Titre("Qui êtes-vous ?")
    Profils.admins(x.docs).forEach { p ->
        Carte(Modifier.fillMaxWidth(), ouvrir) {
            Row(horizontalArrangement = Arrangement.spacedBy(d(20, 14)), verticalAlignment = Alignment.CenterVertically) { Visage(x, p.id, d(76, 44)); Corps(p.texte("nom"), graisse = 700) }
        }
    }
}
