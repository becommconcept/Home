package maison.app

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import maison.app.modules.heureDe
import maison.regles.Alarme
import maison.regles.MotDePasse
import maison.regles.OrdreAlarme
import maison.regles.Profils
import maison.services.Coffre
import maison.socle.Appareil
import maison.socle.Central
import maison.socle.Doc

/** Rangement propre à cet appareil. Il ne contient que des empreintes. */
class RangementLocal(c: Context) : Coffre {
    private val prefs = c.getSharedPreferences("preferences", Context.MODE_PRIVATE)
    override fun lire(nom: String): String? = prefs.getString(nom, null)
    override fun garder(nom: String, valeur: String?) { prefs.edit().run { if (valeur == null) remove(nom) else putString(nom, valeur) }.commit() }
}

/** Demande le mot de passe des préférences, ou fait choisir le premier. À redemander à chaque ouverture. */
@Composable
fun PorteMotDePasse(x: Contexte, mot: MotDePasse, ouvrir: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(d(20, 12))) {
    val portee = rememberCoroutineScope()
    var defini by remember { mutableStateOf(mot.defini) }
    var admin by remember { mutableStateOf(defini || Profils.admins(x.docs).isEmpty()) }
    var oublie by remember { mutableStateOf(false) }
    var saisie by remember { mutableStateOf("") }
    var refus by remember { mutableStateOf<String?>(null) }
    var attente by remember { mutableStateOf(false) }
    if (!admin) return@Column ChoixAdmin(x) { admin = true }
    if (!defini) {
        Titre("Choisissez un mot de passe")
        Note("Il protégera les préférences de l’écran central.")
        return@Column NouveauMotDePasse(mot, ouvrir)
    }
    fun essayer() {
        if (saisie.isBlank() || attente) return
        attente = true
        portee.launch {
            val bon = withContext(Dispatchers.Default) { if (oublie) mot.secourir(saisie) else mot.ouvrir(saisie) }
            attente = false; saisie = ""
            if (!bon) refus = if (mot.bloque > 0) "Trop d’erreurs. Réessayez à ${heureDe(mot.bloque + 60_000)}." else if (oublie) "Ce code de secours n’est pas le bon." else "Ce mot de passe n’est pas le bon."
            else if (oublie) defini = false else ouvrir()
        }
    }
    Titre(if (oublie) "Code de secours" else "Mot de passe")
    Note(if (oublie) "Celui qui a été affiché quand le mot de passe a été choisi. Vous pourrez ensuite en choisir un nouveau." else "Les préférences de l’écran central sont protégées.")
    Champ(saisie, { saisie = it; refus = null }, if (oublie) "Code de secours" else "Mot de passe", Modifier.fillMaxWidth(), KeyboardCapitalization.None, secret = !oublie, valider = ::essayer)
    refus?.let { Corps(it) }
    Bouton("Ouvrir", Modifier.fillMaxWidth(), fort = true, actif = saisie.isNotBlank() && !attente, clic = ::essayer)
    Bouton(if (oublie) "Saisir le mot de passe" else "Mot de passe oublié", Modifier.fillMaxWidth()) { oublie = !oublie; saisie = ""; refus = null }
}

/** Choix en deux saisies, puis code de secours à noter. */
@Composable
fun NouveauMotDePasse(mot: MotDePasse, fini: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(d(20, 12))) {
    val portee = rememberCoroutineScope()
    var un by remember { mutableStateOf("") }
    var deux by remember { mutableStateOf("") }
    var secours by remember { mutableStateOf<String?>(null) }
    var attente by remember { mutableStateOf(false) }
    secours?.let {
        Corps("Notez ce code de secours sur papier. Il est affiché une seule fois et servira si le mot de passe est oublié.")
        Texte(it, t(80, 36), graisse = 800)
        return@Column Bouton("C’est noté", Modifier.fillMaxWidth(), fort = true, clic = fini)
    }
    Champ(un, { un = it }, "Mot de passe, ${MotDePasse.MIN} caractères au moins", Modifier.fillMaxWidth(), KeyboardCapitalization.None, secret = true)
    Champ(deux, { deux = it }, "Le même une seconde fois", Modifier.fillMaxWidth(), KeyboardCapitalization.None, secret = true)
    if (deux.isNotEmpty() && !un.startsWith(deux)) Note("Les deux saisies sont différentes.")
    Bouton("Enregistrer", Modifier.fillMaxWidth(), fort = true, actif = MotDePasse.valable(un) && un == deux && !attente) {
        attente = true
        portee.launch { secours = withContext(Dispatchers.Default) { mot.choisir(un) } }
    }
}

/** Dans les préférences de l'écran central : changer le mot de passe. */
@Composable
fun ReglageMotDePasse(mot: MotDePasse) = Section("Mot de passe des préférences") {
    var change by remember { mutableStateOf(false) }
    if (change) NouveauMotDePasse(mot) { change = false } else Bouton("Changer le mot de passe", Modifier.fillMaxWidth()) { change = true }
}

/** Administrateurs habilités à voir la caméra, chacun sur un téléphone précis. Réglable seulement ici. */
@Composable
fun AccesCamera(x: Contexte, central: Central) {
    val appareils by central.appareils.collectAsState()
    val profils by central.profils.collectAsState()
    ChoixVoyants(x, appareils, profils) { Alarme.demander(central, OrdreAlarme.Habiliter(it), System.currentTimeMillis()) }
}

@Composable
fun ChoixVoyants(x: Contexte, appareils: List<Appareil>, profils: Map<String, String>, change: (Map<String, String>) -> Unit) = ChoixTelephones(
    x, "Caméra en direct", "Administrateurs habilités à voir la caméra, chacun depuis un seul téléphone.", Profils.admins(x.docs),
    "Désignez d’abord un administrateur dans les profils.", Alarme.voyants(x.docs), appareils, profils, change,
)

/** Personnes habilitées, chacune sur un téléphone. `choisis` : téléphone de chaque personne. */
@Composable
fun ChoixTelephones(x: Contexte, titre: String, note: String, personnes: List<Doc>, personne: String, choisis: Map<String, String>, appareils: List<Appareil>, profils: Map<String, String>, change: (Map<String, String>) -> Unit) = Section(titre) {
    Note(note)
    if (personnes.isEmpty()) return@Section Vide(personne)
    if (appareils.isEmpty()) return@Section Vide("Reliez d’abord un téléphone.")
    personnes.forEach { p ->
        val choisi = choisis[p.id]
        Coche(choisi != null, { oui -> change(if (oui) choisis + (p.id to (appareils.find { profils[it.id] == p.id } ?: appareils.first()).id) else choisis - p.id) }, Modifier.fillMaxWidth()) { Corps(p.texte("nom")) }
        if (choisi != null) {
            fun precision(a: Appareil?) = a?.let { profils[it.id] }?.let { "Utilisé en ce moment par ${x.nom(it)}" } ?: if (a == null) "À choisir de nouveau" else "Non connecté"
            Deroulant("Téléphone de ${p.texte("nom")}", appareils, appareils.find { it.id == choisi }, { it?.nom ?: "Téléphone retiré" }, ::precision) { a -> a?.let { change(choisis + (p.id to it.id)) } }
        }
    }
}
