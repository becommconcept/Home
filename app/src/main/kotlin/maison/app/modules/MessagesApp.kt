package maison.app.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import maison.app.BoutonRond
import maison.app.Carte
import maison.app.Champ
import maison.app.Contexte
import maison.app.Corps
import maison.app.ModuleApp
import maison.app.Note
import maison.app.Pastille
import maison.app.R
import maison.app.Vide
import maison.app.c
import maison.app.d
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.deType
import maison.socle.ecrire

object MessagesApp : ModuleApp {
    override val module = Module("messages", "Messages", Onglet.FAMILLE, setOf("message"))
    override val icone = R.drawable.ic_message

    private fun liste(x: Contexte) = x.docs.deType("message").sortedWith(compareBy({ it.nombre("quand") }, { it.id }))

    private fun auteur(x: Contexte, m: Doc) = if (m.oui("auto")) "Message automatique" else x.nom(m.texte("auteur"))

    /** Une ligne de notification. */
    fun ligne(x: Contexte, m: Doc) = if (m.oui("auto")) m.texte("texte") else "${x.nom(m.texte("auteur"))} : ${m.texte("texte")}"

    private fun quand(m: Doc, aujourdhui: LocalDate): String {
        val t = Instant.ofEpochMilli(m.nombre("quand")).atZone(ZoneId.systemDefault())
        return DateTimeFormatter.ofPattern(if (t.toLocalDate() == aujourdhui) "HH:mm" else "dd/MM 'à' HH:mm").format(t)
    }

    override fun resume(x: Contexte): Pair<String, String> {
        val m = liste(x).lastOrNull() ?: return "Aucun message" to "Écrivez à la famille"
        return m.texte("texte") to "${auteur(x, m)}, ${quand(m, x.aujourdhui)}"
    }

    @Composable
    override fun Ecran(x: Contexte) {
        var saisie by rememberSaveable { mutableStateOf("") }
        val messages = liste(x)
        val position = rememberLazyListState()
        LaunchedEffect(messages.lastOrNull()?.id) { if (messages.isNotEmpty()) position.scrollToItem(0) }
        fun envoyer() {
            if (saisie.isNotBlank()) x.noeud.ecrire(
                "message", champs = arrayOf("texte" to saisie.trim(), "auteur" to x.moi, "quand" to System.currentTimeMillis()),
            )
            saisie = ""
        }
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(d(20, 12))) {
            // Liste à l'envers : le dernier message reste visible quand le clavier s'ouvre.
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), position, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(d(26, 14), Alignment.Bottom)) {
                if (messages.isEmpty()) item { Vide("Aucun message pour l’instant.") }
                items(messages.asReversed(), key = { it.id }) { m -> Bulle(x, m) }
            }
            Row(Modifier.padding(bottom = d(8, 4)), Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically) {
                Champ(saisie, { saisie = it }, "Écrire un message", Modifier.weight(1f), action = ImeAction.Send, valider = ::envoyer)
                BoutonRond(R.drawable.ic_envoyer, "Envoyer", fort = true, clic = ::envoyer)
            }
        }
    }

    @Composable
    private fun Bulle(x: Contexte, m: Doc) {
        val heure = quand(m, x.aujourdhui)
        if (m.oui("auto")) {
            val forme = RoundedCornerShape(d(36, 20))
            Column(Modifier.fillMaxWidth().clip(forme).background(c.doux).padding(d(28, 15))) {
                Corps(m.texte("texte"), graisse = 700)
                Note("Message automatique, $heure")
            }
            return
        }
        // Sur l'écran central commun, les messages « Maison » sont les siens.
        val aMoi = m.texte("auteur") == x.moi.orEmpty()
        val nom = x.nom(m.texte("auteur"))
        Box(Modifier.fillMaxWidth(), if (aMoi) Alignment.CenterEnd else Alignment.CenterStart) {
            Row(horizontalArrangement = Arrangement.spacedBy(d(18, 10)), verticalAlignment = Alignment.Bottom) {
                if (!aMoi) Pastille(nom, d(76, 40))
                Column(Modifier.widthIn(max = d(720, 260)), horizontalAlignment = if (aMoi) Alignment.End else Alignment.Start) {
                    Note(if (aMoi) "${if (x.moi == null) "Maison" else "Moi"}, $heure" else "$nom, $heure", Modifier.padding(bottom = d(8, 4)))
                    if (aMoi) Column(Modifier.clip(RoundedCornerShape(d(36, 20))).background(c.fort).padding(d(30, 15), d(20, 11))) {
                        Corps(m.texte("texte"), graisse = 500, couleur = c.surFort)
                    } else Carte { Corps(m.texte("texte"), graisse = 500) }
                }
            }
        }
    }
}
