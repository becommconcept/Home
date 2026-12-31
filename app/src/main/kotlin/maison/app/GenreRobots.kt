package maison.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role as RoleVocal
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import maison.services.ServiceRobot

/** « Il » ou « elle » pour chaque robot, commun à tous les appareils. Absent tant qu'aucun robot n'est relié. */
@Composable
fun GenreRobots(x: Contexte) {
    val robots = ServiceRobot.tous(x.docs)
    if (robots.isEmpty()) return
    val parRang = if (grand) 2 else 1
    Section("Il ou elle ?") {
        Column(verticalArrangement = Arrangement.spacedBy(d(12, 6))) {
            robots.chunked(parRang).forEach { rang ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(40, 12)), Alignment.CenterVertically) {
                    rang.forEach { r ->
                        val nom = r.texte("nom"); val elle = ServiceRobot.elle(x.docs, r.id)
                        Row(Modifier.weight(1f), Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically) {
                            Texte(nom, t(27, 14), Modifier.weight(1f), graisse = 600, lignes = 1)
                            Row(Modifier.height(d(68, 40)).clip(CircleShape).background(c.doux).selectableGroup()) {
                                listOf("Il" to false, "Elle" to true).forEach { (mot, feminin) ->
                                    val choisi = elle == feminin
                                    Box(
                                        Modifier.fillMaxHeight().widthIn(min = d(96, 56)).clip(CircleShape).background(if (choisi) c.fort else c.doux)
                                            .selectable(choisi, role = RoleVocal.RadioButton) { ServiceRobot.appeler(x.noeud, r.id, feminin, System.currentTimeMillis()) }
                                            .semantics { contentDescription = "$mot, pour $nom" }.padding(horizontal = d(24, 14)),
                                        Alignment.Center,
                                    ) { Texte(mot, t(27, 14), graisse = 700, couleur = if (choisi) c.surFort else c.encre, lignes = 1) }
                                }
                            }
                        }
                    }
                    if (rang.size < parRang) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
