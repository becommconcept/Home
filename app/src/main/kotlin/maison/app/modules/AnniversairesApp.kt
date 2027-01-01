package maison.app.modules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import maison.app.Bouton
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Champ
import maison.app.Confirmer
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.Icone
import maison.app.KeyboardCapitalizationMots
import maison.app.Maison
import maison.app.ModuleApp
import maison.app.Note
import maison.app.PageSauvegarde
import maison.app.R
import maison.app.Titre
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.app.defile
import maison.app.resumeSauvegarde
import maison.regles.Anniversaires
import maison.regles.Anniversaires.Fete
import maison.regles.SauvegardeAnniversaires
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role

object AnniversairesApp : ModuleApp {
    override val module = Module("anniversaires", "Anniversaires", Onglet.AGENDA, setOf(Anniversaires.TYPE, SauvegardeAnniversaires.TYPE))
    override val icone = R.drawable.ic_anniversaire
    private const val SAUVEGARDE = "@sauvegarde"
    private val MOIS = listOf("Janvier", "Février", "Mars", "Avril", "Mai", "Juin", "Juillet", "Août", "Septembre", "Octobre", "Novembre", "Décembre")
    private val LONG = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
    private val COURT = DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH)

    private fun prochains(x: Contexte) = Anniversaires.prochains(x.docs, x.aujourdhui)
    private fun qui(f: Fete) = f.nom + when (f.age) { null, 0 -> ""; 1 -> ", 1 an"; else -> ", ${f.age} ans" }
    private fun quand(f: Fete, aujourdhui: LocalDate) = when (val j = f.dans(aujourdhui)) {
        0L -> "Aujourd’hui"
        1L -> "Demain"
        in 2..30 -> "${LONG.format(f.date).replaceFirstChar { it.uppercase() }}, dans $j jours"
        else -> LONG.format(f.date).replaceFirstChar { it.uppercase() }
    }

    override fun accueil(x: Contexte) = prochains(x).isNotEmpty()
    /** Le jour même compte comme une nouveauté, le décompte des jours non. */
    override fun nouveautes(x: Contexte) = prochains(x).let { l -> l.filter { it.date == l.first().date } }.map { "${it.id} ${it.date}${if (it.date == x.aujourdhui) " jour" else ""}" }.toSet()
    fun duJour(x: Contexte) = prochains(x).any { it.date == x.aujourdhui }
    override fun prioritaire(x: Contexte) = duJour(x)

    /** Le prochain anniversaire, ou tous ceux du même jour, puis le suivant. L'écran central n'annonce que ceux du jour. */
    override fun resume(x: Contexte): Pair<String, String> {
        val tous = prochains(x)
        val premier = tous.firstOrNull() ?: return "Aucun noté" to "Ajouter un anniversaire"
        val (memes, autres) = tous.partition { it.date == premier.date }
        return memes.joinToString(" et ") { qui(it) } to quand(premier, x.aujourdhui) + autres.firstOrNull()?.takeIf { x.role != Role.CENTRAL }?.let { ". Puis ${it.nom}, le ${COURT.format(it.date)}" }.orEmpty()
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var page by rememberSaveable { mutableStateOf<String?>(null) }
        var cherche by rememberSaveable { mutableStateOf("") }
        val tous = prochains(x)
        if (page == SAUVEGARDE) return PageSauvegarde(x, (LocalContext.current.applicationContext as? Maison)?.sauvegarde) { page = null }
        page?.let { id -> return Edition(x, tous.find { it.id == id }) { page = null } }
        val trouves = Anniversaires.chercher(tous, cherche)
        Column(Modifier.defile(), Arrangement.spacedBy(d(18, 10))) {
            Bouton("Ajouter un anniversaire", Modifier.fillMaxWidth(), fort = true, icone = R.drawable.ic_plus) { page = "" }
            if (tous.isEmpty()) Vide("Aucun anniversaire noté. Le prochain s’affichera sur l’accueil de tous les appareils.")
            else Row(horizontalArrangement = Arrangement.spacedBy(d(16, 10)), verticalAlignment = Alignment.CenterVertically) {
                Champ(cherche, { cherche = it }, "Rechercher un nom, un mois", Modifier.weight(1f), KeyboardCapitalizationMots, ImeAction.Search)
                if (cherche.isNotEmpty()) BoutonRond(R.drawable.ic_fermer, "Effacer la recherche") { cherche = "" }
            }
            if (tous.isNotEmpty() && trouves.isEmpty()) Vide("Aucun anniversaire ne correspond à « ${cherche.trim()} ».")
            trouves.forEach { f ->
                Carte(Modifier.fillMaxWidth(), { page = f.id }) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Corps(qui(f), graisse = 700)
                            Note(quand(f, x.aujourdhui), couleur = if (f.dans(x.aujourdhui) <= 7) c.info else c.discret)
                        }
                        Icone(R.drawable.ic_crayon, d(36, 20), "Modifier", c.discret)
                    }
                }
            }
            // Sur l'écran central, commun à tous, la page demande d'abord quel administrateur est là.
            if (x.configure || x.role == Role.CENTRAL) Carte(Modifier.fillMaxWidth(), { page = SAUVEGARDE }) {
                Corps("Sauvegarde dans le Drive", graisse = 700)
                Note(resumeSauvegarde(x))
            }
            Espace(20, 12)
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Edition(x: Contexte, f: Fete?, fermer: () -> Unit) {
        BackHandler(onBack = fermer)
        var nom by rememberSaveable { mutableStateOf(f?.nom.orEmpty()) }
        var jour by rememberSaveable { mutableStateOf(f?.jour?.toString().orEmpty()) }
        var mois by rememberSaveable { mutableIntStateOf(f?.mois ?: x.aujourdhui.monthValue) }
        var annee by rememberSaveable { mutableStateOf(f?.annee?.toString().orEmpty()) }
        var retirer by rememberSaveable { mutableStateOf(false) }
        val espace = Arrangement.spacedBy(d(12, 8))
        val an = annee.toIntOrNull()
        val anJuste = annee.isEmpty() || an != null && an in 1900..x.aujourdhui.year
        val dateJuste = anJuste && Anniversaires.valide(jour.toIntOrNull() ?: 0, mois, an)
        Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
            Titre(if (f == null) "Nouvel anniversaire" else "Modifier l’anniversaire")
            Champ(nom, { nom = it }, "Prénom ou nom", Modifier.fillMaxWidth(), KeyboardCapitalizationMots, ImeAction.Next)
            Champ(jour, { t -> jour = t.filter(Char::isDigit).take(2) }, "Jour, de 1 à 31", Modifier.fillMaxWidth(), action = ImeAction.Next, chiffres = true)
            FlowRow(horizontalArrangement = espace, verticalArrangement = espace) { MOIS.forEachIndexed { i, m -> Bouton(m, fort = mois == i + 1) { mois = i + 1 } } }
            Champ(annee, { t -> annee = t.filter(Char::isDigit).take(4) }, "Année de naissance, facultative", Modifier.fillMaxWidth(), chiffres = true)
            if (!anJuste && annee.length == 4 || anJuste && !dateJuste && jour.isNotEmpty()) Note("Cette date n’existe pas.", couleur = c.info)
            Row(horizontalArrangement = espace) {
                Bouton("Annuler", Modifier.weight(1f), clic = fermer)
                Bouton("Garder", Modifier.weight(1f), fort = true, actif = nom.isNotBlank() && dateJuste) { Anniversaires.noter(x.noeud, f?.id, nom, jour.toInt(), mois, an); fermer() }
            }
            f?.let { Bouton("Retirer cet anniversaire", Modifier.fillMaxWidth(), icone = R.drawable.ic_corbeille) { retirer = true } }
            Espace(20, 12)
        }
        if (retirer) Confirmer("Retirer cet anniversaire ?", "Il disparaît de tous les appareils.", "Retirer", { retirer = false }) { f?.let { Anniversaires.retirer(x.noeud, it.id) }; fermer() }
    }
}
