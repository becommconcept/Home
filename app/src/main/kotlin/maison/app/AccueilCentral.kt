package maison.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import java.time.temporal.ChronoUnit
import maison.app.modules.AlarmeApp
import maison.app.modules.AnniversairesApp
import maison.app.modules.ArriveesApp
import maison.app.modules.MenuApp
import maison.app.modules.MinuteursApp
import maison.app.modules.RobotsApp
import maison.app.modules.TachesApp
import maison.app.modules.TondeuseApp
import maison.app.modules.minutes
import maison.regles.Alertes
import maison.regles.Taches
import maison.services.ServiceRobot
import maison.services.ServiceTondeuse
import maison.socle.Doc

/**
 * Ce que l'accueil de l'écran central annonce, dans l'ordre : rien d'autre n'y a de tuile, un nouveau module non plus tant qu'il n'est pas inscrit ici.
 * S'y ajoutent les tâches du jour. Tout reste accessible par les icônes, et les téléphones gardent leurs propres tuiles.
 */
object AccueilCentral {
    private val TUILES: List<Pair<ModuleApp, (Contexte) -> Boolean>> = listOf(
        AlarmeApp to AlarmeApp::prioritaire, // Seulement déclenchée.
        RobotsApp to { RobotsApp.souci(it) },
        TondeuseApp to { TondeuseApp.souci(it) },
        MinuteursApp to MinuteursApp::accueil,
        AnniversairesApp to AnniversairesApp::duJour,
        MenuApp to MenuApp::accueil,
        ArriveesApp to ArriveesApp::accueil,
    )

    fun annonce(m: ModuleApp, x: Contexte) = TUILES.find { it.first == m }?.second?.invoke(x) == true
    fun ordonner(modules: List<ModuleApp>) = modules.sortedBy { m -> TUILES.indexOfFirst { it.first == m } }

    /** Problèmes des robots et de la tondeuse. Ceux des autres appareils ne préviennent que les téléphones. */
    fun alertes(x: Contexte): List<Doc> = (ServiceRobot.tous(x.docs).map { it.id } + ServiceTondeuse.ID).let { ids -> Alertes.visibles(x.docs, x.maintenant).filter { a -> ids.any { a.id == it || a.id == "$it$PANNE" } } }

    /** Celles qui n'ont pas déjà leur tuile. */
    fun bandeaux(x: Contexte) = alertes(x).filter { !it.id.endsWith(PANNE) }

    private const val PANNE = "-panne"
}

/** Tâches du jour sur l'écran central, rangées par personne. Cochée, une tâche s'en va ; elle se décoche dans la page des tâches. Un appui long permet de la reporter. */
@Composable
fun TachesDuJour(x: Contexte, ouvrir: (String) -> Unit) {
    val parPersonne = TachesApp.annoncees(x).groupBy { it.tache.texte("qui") }
    var options by rememberSaveable { mutableStateOf<String?>(null) }
    val rang = x.profils.map { it.id }
    Column(verticalArrangement = Arrangement.spacedBy(d(24, 12))) {
        parPersonne.entries.sortedBy { (qui, _) -> rang.indexOf(qui).let { if (it < 0) rang.size else it } }.chunked(2).forEach { ligne ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(d(24, 12))) {
                ligne.forEach { (qui, taches) ->
                    Carte(Modifier.weight(1f).fillMaxHeight(), { ouvrir(TachesApp.module.id) }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(d(16, 10)), verticalAlignment = Alignment.CenterVertically) {
                            if (qui.isEmpty()) Icone(TachesApp.icone, d(56, 32), couleur = c.discret) else Visage(x, qui, d(56, 32))
                            Texte(if (qui.isEmpty()) "Tout le monde" else x.nom(qui), t(34, 17), graisse = 800, lignes = 1)
                        }
                        Espace(8, 4)
                        taches.forEach { f ->
                            Coche(false, { Taches.faire(x.noeud, f.tache, x.aujourdhui, x.minutes, true) }, Modifier.fillMaxWidth(), petite = true, appuiLong = { options = f.tache.id }) {
                                Corps(f.tache.texte("nom"), graisse = 600)
                                when (val j = ChronoUnit.DAYS.between(f.date, x.aujourdhui)) { 0L -> Unit; 1L -> Note("À faire depuis hier"); else -> Note("À faire depuis $j jours") }
                            }
                        }
                    }
                }
                if (ligne.size < 2) Spacer(Modifier.weight(1f))
            }
        }
    }
    TachesApp.Options(x, options, { options = null }) { ouvrir("${TachesApp.module.id}/$it") }
}
