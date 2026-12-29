package maison.app

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import java.util.Base64
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.withTimeoutOrNull
import maison.regles.Alarme
import maison.regles.ModeAlarme
import maison.regles.OrdreAlarme
import maison.socle.Central
import maison.socle.Cle
import maison.socle.Noeud

/**
 * Caméra de l'écran central vue en direct. Les images passent une à une par la liaison chiffrée de la maison, comme les appels ;
 * rien n'est gardé, ni sur l'écran central ni sur le téléphone. Sans le son.
 */
class Direct(private val garde: () -> Garde?) {
    /** Dernier message reçu : une image, ou la raison de son absence. */
    val recus = MutableSharedFlow<Pair<ByteArray?, String?>>(extraBufferCapacity = 2)

    /** Vrai si ce passage concernait la caméra. Appelé hors du fil principal. */
    fun recevoir(de: String, contenu: String): Boolean {
        when {
            contenu == DEMANDE -> garde()?.montrer(de)
            de != Central.ID -> return false
            contenu.startsWith(IMAGE) -> runCatching { Base64.getDecoder().decode(contenu.substring(IMAGE.length)) }.getOrNull()?.let { recus.tryEmit(it to null) }
            contenu == PANNE -> recus.tryEmit(null to "La caméra ne s’ouvre pas. Ouvrez l’application sur l’écran central et vérifiez l’autorisation dans la page Alarme.")
            contenu == APPEL -> recus.tryEmit(null to "L’écran central est en appel : la caméra est occupée.")
            else -> return false
        }
        return true
    }

    companion object {
        const val DEMANDE = "camera?"
        const val IMAGE = "camera:"
        const val PANNE = "camera!panne"
        const val APPEL = "camera!appel"
    }
}

@Composable
fun EnDirect(x: Contexte) {
    if (!Alarme.peutRegarder(x.docs, x.moi)) return Vide("La caméra est réservée aux administrateurs.")
    val direct = (LocalContext.current.applicationContext as? Maison)?.direct
    val relie = LocalInterieure.current.relie
    var devant by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var souci by remember { mutableStateOf<String?>(null) }
    var recue by remember { mutableLongStateOf(0L) }
    var fini by remember { mutableStateOf(false) }
    // Page quittée ou téléphone verrouillé : la caméra se ferme aussitôt.
    LifecycleStartEffect(x.noeud) { devant = true; onStopOrDispose { devant = false; Alarme.demander(x.noeud, OrdreAlarme.NePlusRegarder(x.noeud.appareil), System.currentTimeMillis()) } }
    LaunchedEffect(devant, relie, fini, direct) {
        if (!devant || !relie || fini || direct == null) return@LaunchedEffect
        val debut = System.currentTimeMillis()
        Alarme.demander(x.noeud, OrdreAlarme.Regarder(x.noeud.appareil), debut)
        delay(300)
        while (System.currentTimeMillis() - debut < Alarme.DUREE_REGARD) {
            // La demande part une fois l'écoute en place : une réponse très rapide n'est pas manquée.
            val r = withTimeoutOrNull(ATTENTE) { direct.recus.onSubscription { x.noeud.direct(Central.ID, Direct.DEMANDE) }.first() }
            if (r == null) { if (System.currentTimeMillis() - maxOf(recue, debut) > 12_000) souci = "Pas d’image. L’écran central doit être allumé et avoir la dernière version de l’application."; continue }
            souci = r.second
            r.first?.let { o -> BitmapFactory.decodeByteArray(o, 0, o.size)?.let { image = it.asImageBitmap(); recue = System.currentTimeMillis() } }
            if (r.second != null) delay(ATTENTE)
        }
        fini = true
        Alarme.demander(x.noeud, OrdreAlarme.NePlusRegarder(x.noeud.appareil), System.currentTimeMillis())
    }
    Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
        val i = image
        Box(Modifier.fillMaxWidth().aspectRatio(if (i == null) .75f else i.width / i.height.toFloat()).clip(RoundedCornerShape(d(30, 16))).background(Color.Black), Alignment.Center) {
            if (i != null) Image(i, "Caméra de l’écran central", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alpha = if (fini || souci != null || !relie) .35f else 1f)
            val texte = if (!relie) "Écran central injoignable." else souci ?: if (fini) "Fermée après cinq minutes." else if (i == null) "Ouverture de la caméra…" else null
            if (texte != null) Corps(texte, Modifier.padding(d(40, 24)), couleur = Color.White)
        }
        if (fini) Bouton("Reprendre", Modifier.fillMaxWidth(), fort = true) { fini = false }
        Note("Sans le son, et rien n’est enregistré. L’écran central affiche votre prénom pendant que vous regardez, sauf si l’alarme surveille une maison vide.")
        Espace(20, 12)
    }
}

/** Sur l'écran central : qui regarde la caméra en ce moment. Pas pendant une absence surveillée, où il renseignerait un intrus. */
@Composable
fun SignalDirect(n: Noeud, modifier: Modifier) {
    val docs by n.docs.collectAsState()
    val maintenant by produceState(System.currentTimeMillis(), docs) { while (true) { value = System.currentTimeMillis(); delay(1_000) } }
    val e = Alarme.etat(docs)
    val regards = Alarme.regards(docs, maintenant)
    if (regards.isEmpty() || e.veille && e.mode == ModeAlarme.ABSENCE) return
    val noms = regards.map { r -> docs[Cle("profil", r.texte("qui"))]?.texte("nom").orEmpty().ifEmpty { "Quelqu’un" } }.distinct()
    Row(modifier.statusBarsPadding().padding(d(16, 8)).clip(CircleShape).background(Color(0xFFB3261E)).padding(horizontal = d(30, 16), vertical = d(14, 8)), Arrangement.spacedBy(d(14, 8)), Alignment.CenterVertically) {
        Icone(R.drawable.ic_oeil, d(36, 20), couleur = Color.White)
        Texte("${noms.joinToString(" et ")} ${if (noms.size > 1) "regardent" else "regarde"} la caméra", t(30, 15), graisse = 700, couleur = Color.White, lignes = 1)
    }
}

private const val ATTENTE = 3_000L
