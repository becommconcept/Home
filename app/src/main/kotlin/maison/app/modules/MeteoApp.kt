package maison.app.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import maison.app.defile
import maison.app.Bouton
import maison.app.Carte
import maison.app.Champ
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.IconeTemps
import maison.app.KeyboardCapitalizationMots
import maison.app.LocalNuit
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Section
import maison.app.Texte
import maison.app.Titre
import maison.app.Trait
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.app.grand
import maison.app.t
import maison.regles.Ciel
import maison.regles.Lieu
import maison.regles.Meteos
import maison.regles.Reglages
import maison.services.Commandes
import maison.services.Internet
import maison.services.Meteo
import maison.services.Service
import maison.services.ServiceMeteo
import maison.socle.Module
import maison.socle.Onglet

fun degres(t: Int) = if (t < 0) "−${-t}°" else "$t°"

object MeteoApp : ModuleApp {
    override val module = Module("meteo", "Météo", Onglet.MAISON, emptySet())
    override val icone = R.drawable.ic_meteo

    private fun etat(x: Contexte) = Meteos.etat(x.docs, x.maintenant)
    private fun heure(ms: Long) = "%d:00".format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).hour)

    override fun accueil(x: Contexte) = etat(x) != null
    /** Une nouvelle journée, ou de la pluie ou de la neige qui s'annonce ; pas chaque degré. */
    override fun nouveautes(x: Contexte) = etat(x)?.let { e -> setOfNotNull("${x.aujourdhui}", "eau ou neige".takeIf { e.ciel.mouille || e.ciel == Ciel.NEIGE || annonce(e) != null }) }.orEmpty()

    /** La prochaine pluie ou neige de la journée, si le ciel est sec pour l'instant. */
    fun annonce(e: Meteos.Etat): String? {
        if (e.ciel.mouille || e.ciel == Ciel.NEIGE) return null
        val h = e.heures.take(14).drop(1).firstOrNull { it.ciel == Ciel.NEIGE || it.ciel.mouille && it.pluie >= 40 } ?: return null
        return "${h.ciel.nom} vers ${heure(h.quand)}"
    }

    override fun resume(x: Contexte): Pair<String, String> {
        val e = etat(x) ?: return if (Reglages.lieu(x.docs) == null) "Choisir la commune" to "Pour la météo de la maison" else "Météo en attente" to "L’écran central doit être relié à Internet"
        val j = e.jours.firstOrNull { it.date == x.aujourdhui }
        return "${degres(e.temperature)}, ${e.ciel.nom.lowercase()}" to listOfNotNull(j?.let { "De ${degres(it.min)} à ${degres(it.max)}" }, annonce(e)).joinToString(", ")
    }

    @Composable
    override fun Ecran(x: Contexte) {
        val lieu = Reglages.lieu(x.docs)
        val e = etat(x)
        Column(Modifier.defile(), Arrangement.spacedBy(d(24, 14))) {
            if (lieu == null) { if (x.configure) ChoixLieu(x) else Vide("Un administrateur doit choisir la commune de la maison."); return@Column }
            if (e == null) { Vide("La météo de ${lieu.nom} arrive dès que l’écran central est relié à Internet."); return@Column }
            Row(horizontalArrangement = Arrangement.spacedBy(d(30, 16)), verticalAlignment = Alignment.CenterVertically) {
                IconeTemps(e.ciel, d(190, 96), LocalNuit.current)
                Column {
                    Note(lieu.nom)
                    Texte(degres(e.temperature), t(120, 58), graisse = 700)
                    Corps(e.ciel.nom, graisse = 700)
                    annonce(e)?.let { Note(it, couleur = c.info) }
                }
            }
            Titre("Prochaines heures")
            Carte(Modifier.fillMaxWidth()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(d(34, 20))) {
                    e.heures.forEach { h ->
                        val nuit = Instant.ofEpochMilli(h.quand).atZone(ZoneId.systemDefault()).hour.let { it < 7 || it >= 21 }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(d(8, 5))) {
                            Note(heure(h.quand)); IconeTemps(h.ciel, d(72, 36), nuit); Corps(degres(h.temperature), graisse = 700)
                            Note(if (h.pluie >= 10) "${h.pluie}\u00A0%" else " ", couleur = c.info)
                        }
                    }
                }
            }
            Titre("Prochains jours")
            Carte(Modifier.fillMaxWidth()) {
                val bas = e.jours.minOf { it.min }; val haut = e.jours.maxOf { it.max }.coerceAtLeast(bas + 1)
                e.jours.forEachIndexed { i, j ->
                    if (i > 0) Trait()
                    Row(Modifier.fillMaxWidth().padding(vertical = d(14, 8)), Arrangement.spacedBy(d(18, 9)), Alignment.CenterVertically) {
                        Corps(if (j.date == x.aujourdhui) if (grand) "Aujourd’hui" else "Auj." else nomJour(j.date.dayOfWeek.value).let { if (grand) it else it.take(3) + "." }, Modifier.width(d(240, 48)), graisse = 700)
                        IconeTemps(j.ciel, d(64, 32))
                        Note(if (j.pluie >= 10) "${j.pluie}\u00A0%" else "", Modifier.width(d(96, 36)), couleur = c.info)
                        Corps(degres(j.min), Modifier.width(d(80, 32)), couleur = c.discret)
                        Row(Modifier.weight(1f).height(d(14, 7)).clip(CircleShape).background(c.doux)) {
                            val total = (haut - bas).toFloat()
                            if (j.min > bas) Spacer(Modifier.weight((j.min - bas) / total))
                            Box(Modifier.weight(((j.max - j.min) / total).coerceAtLeast(.04f)).height(d(14, 7)).clip(CircleShape).background(Brush.horizontalGradient(listOf(Color(0xFF4FA3E8), Color(0xFFF0A03C)))))
                            if (j.max < haut) Spacer(Modifier.weight((haut - j.max) / total))
                        }
                        Corps(degres(j.max), Modifier.width(d(80, 32)))
                    }
                }
            }
            Note("Données Open-Meteo, mises à jour toutes les 20 minutes.")
            Espace(20, 12)
        }
    }
}

/** Commune de la maison. Seules ses coordonnées partent vers le service météo. */
@Composable
fun ChoixLieu(x: Contexte, recherche: (String) -> List<Lieu> = { Meteo(Internet).chercher(it) }) = Section("Commune de la maison") {
    val actuel = Reglages.lieu(x.docs)
    var nom by rememberSaveable { mutableStateOf("") }
    var trouves by remember { mutableStateOf<List<Lieu>?>(null) }
    var attente by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    val portee = rememberCoroutineScope()
    fun chercher() {
        if (nom.trim().length < 2 || attente) return
        attente = true; erreur = null; trouves = null
        portee.launch {
            runCatching { withContext(Dispatchers.IO) { recherche(nom) } }.onSuccess { trouves = it }.onFailure { erreur = "Recherche impossible. Vérifiez l’accès à Internet." }
            attente = false
        }
    }
    if (actuel != null) Corps(actuel.nom)
    Note("Elle sert à la météo, au paysage et aux heures du lever et du coucher du soleil.")
    Champ(nom, { nom = it }, if (actuel == null) "Nom de la commune" else "Changer de commune", Modifier.fillMaxWidth(), KeyboardCapitalizationMots, valider = ::chercher)
    if (nom.isNotBlank()) Bouton(if (attente) "Recherche…" else "Chercher", Modifier.fillMaxWidth(), fort = true, actif = !attente, clic = ::chercher)
    erreur?.let { Corps(it) }
    if (trouves?.isEmpty() == true) Vide("Aucune commune trouvée.")
    trouves?.forEach { l ->
        Carte(Modifier.fillMaxWidth(), {
            Reglages.situer(x.noeud, l)
            Commandes.envoyer(x.noeud, ServiceMeteo.ID, Service.ACTUALISER, null, System.currentTimeMillis())
            nom = ""; trouves = null
        }) { Corps(l.nom, graisse = 700); Note(l.detail) }
    }
}
