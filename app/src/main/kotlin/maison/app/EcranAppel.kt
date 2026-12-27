package maison.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.core.content.ContextCompat
import java.time.LocalDate
import kotlinx.coroutines.delay
import maison.regles.Appel
import maison.regles.Appels
import maison.regles.Participant
import maison.regles.Phase
import maison.socle.Central
import maison.socle.Role as RoleAppareil
import maison.socle.ecrire

/** Écran d'appel. Il s'affiche même téléphone verrouillé, sans donner accès au reste de l'application. */
class EcranAppel : ComponentActivity() {
    private var suite: () -> Unit = {}
    private val accord = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { suite(); suite = {} }
    /** Personne dont l'appel vient d'être refusé, à qui on peut écrire un mot. */
    private val refuse = mutableStateOf<String?>(null)
    private val attente = mutableStateOf(false)

    override fun onCreate(etat: Bundle?) {
        super.onCreate(etat)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val t = maison.telephonie
        val n = maison.noeud.value ?: return finish()
        setContent {
            val a by t.etat.collectAsState()
            val docs by n.docs.collectAsState()
            val fort by t.sortie.fort.collectAsState()
            val x = Contexte(n, docs, if (n is Central) RoleAppareil.CENTRAL else RoleAppareil.TELEPHONE, maison.moi.collectAsState().value, LocalDate.now())
            val e = a
            val qui = refuse.value
            LaunchedEffect(e == null, qui, attente.value) { if (e == null && !attente.value) { delay(if (qui == null) 800 else 12_000); finish() } }
            Theme(central = n is Central, forcerNuit = true) {
                when {
                    qui != null -> MotRapide(x, qui) { mot -> if (mot != null) x.noeud.ecrire("message", champs = arrayOf("texte" to "${x.nom(qui)} : $mot", "auteur" to x.moi, "quand" to System.currentTimeMillis())); refuse.value = null; finish() }
                    e == null -> Fond {}
                    e.phase == Phase.SONNE -> Sonne(x, e, { t.refuser(); refuse.value = e.de }) { video -> autoriser(video) { t.repondre(video && permis(Manifest.permission.CAMERA)); taire() } }
                    else -> Conversation(
                        x, e, fort, t.camera,
                        micro = { autoriser(false) { t.regler(micro = !e.micro && permis(Manifest.permission.RECORD_AUDIO)) } },
                        camera = { autoriser(true) { t.regler(camera = !e.camera && permis(Manifest.permission.CAMERA)) } },
                        tourner = { t.webrtc?.changerCamera() }, son = { t.sortie.diriger(!fort) }, inviter = t::inviter, raccrocher = t::raccrocher,
                    ) { appareil, m -> t.webrtc?.let { ImageAppel(it, appareil, m) } }
                }
            }
        }
        if (etat == null) suivre(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); suivre(i) }

    private fun suivre(i: Intent) {
        val t = maison.telephonie
        val invites = i.getStringArrayExtra(INVITES)
        when {
            invites != null -> {
                refuse.value = null
                if (t.etat.value?.actif != true && !t.joignable) { Toast.makeText(this, "Écran central injoignable : l’appel ne peut pas partir.", Toast.LENGTH_LONG).show(); return finish() }
                val video = i.getBooleanExtra(VIDEO, false)
                autoriser(video) { t.appeler(invites.toList(), video, permis(Manifest.permission.CAMERA)); taire() }
            }
            i.getBooleanExtra(REPONDRE, false) -> t.etat.value?.takeIf { it.phase == Phase.SONNE }?.let { e -> autoriser(e.video) { t.repondre(e.video && permis(Manifest.permission.CAMERA)); taire() } }
        }
    }

    /** Sans micro autorisé, on entend les autres et ils voient que le micro est coupé. */
    private fun taire() { if (!permis(Manifest.permission.RECORD_AUDIO)) maison.telephonie.regler(micro = false) }

    private fun permis(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun autoriser(video: Boolean, faire: () -> Unit) {
        val manque = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { video && maison.telephonie.camera }).filterNot(::permis)
        if (manque.isEmpty()) return faire()
        attente.value = true
        suite = { attente.value = false; faire() }
        accord.launch(manque.toTypedArray())
    }

    companion object { const val INVITES = "invites"; const val VIDEO = "video"; const val REPONDRE = "repondre" }
}

private val ROUGE = Color(0xFFC2410C)
private val BLEU = Color(0xFF1D5FA8)
private val SOMBRE = Color(0xFF223049)

@Composable
private fun Fond(contenu: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().background(c.fond)) {
    Image(painterResource(Decor.paysage(LocalTemps.current, true, false)), null, Modifier.fillMaxWidth().height(d(1200, 460)).align(Alignment.BottomCenter), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.45f to c.fond, .8f to c.fond.copy(alpha = .3f), 1f to c.fond)))
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(d(56, 20)), horizontalAlignment = Alignment.CenterHorizontally, content = contenu)
}

@Composable
private fun RowScope.Rond(@DrawableRes icone: Int, nom: String, fond: Color, encre: Color = Color.White, taille: Int = 0, clic: () -> Unit) = Column(
    Modifier.weight(1f).clip(RoundedCornerShape(d(40, 22))).clickable(role = Role.Button, onClick = clic).padding(vertical = d(10, 6)),
    Arrangement.spacedBy(d(14, 7)), Alignment.CenterHorizontally,
) {
    val cote = if (taille == 0) d(124, 56) else d(176, 76)
    Box(Modifier.size(cote).clip(CircleShape).background(fond), Alignment.Center) { Icone(icone, cote * .46f, couleur = encre) }
    Texte(nom, t(28, 13), graisse = 700, couleur = Color(0xFFF1F5FA), lignes = 1)
}

@Composable
fun Sonne(x: Contexte, a: Appel, refuser: () -> Unit, repondre: (video: Boolean) -> Unit) = Fond {
    Row(Modifier.padding(top = d(90, 40)), Arrangement.spacedBy(d(16, 8)), Alignment.CenterVertically) {
        Icone(if (a.video) R.drawable.ic_visio else R.drawable.ic_appel, d(44, 22)); Corps(if (a.video) "Appel visio" else "Appel audio")
    }
    Box(Modifier.padding(top = d(80, 40))) { Portrait(x, a.de, d(330, 148)) }
    Texte(x.nom(a.de), t(84, 34), Modifier.padding(top = d(50, 24)), 800)
    Corps("vous appelle", couleur = c.discret)
    Box(Modifier.weight(1f))
    Row(Modifier.fillMaxWidth().padding(bottom = d(60, 24)), Arrangement.spacedBy(d(20, 8))) {
        Rond(R.drawable.ic_raccrocher, "Refuser", ROUGE, taille = 1, clic = refuser)
        if (a.video) Rond(R.drawable.ic_appel, "Sans caméra", SOMBRE, taille = 1) { repondre(false) }
        Rond(if (a.video) R.drawable.ic_visio else R.drawable.ic_appel, "Répondre", BLEU, taille = 1) { repondre(a.video) }
    }
}

@Composable
private fun Portrait(x: Contexte, qui: String, taille: androidx.compose.ui.unit.Dp) =
    if (qui == Appels.MAISON) Box(Modifier.size(taille).clip(CircleShape).background(BLEU), Alignment.Center) { Icone(R.drawable.ic_maison, taille * .5f, couleur = Color.White) } else Visage(x, qui, taille)

@Composable
fun MotRapide(x: Contexte, qui: String, choisir: (String?) -> Unit) = Fond {
    Box(Modifier.weight(1f))
    Texte("Répondre par un message ?", t(48, 22), graisse = 800)
    Note("Il s’écrit dans la conversation de la famille, à l’attention de ${x.nom(qui)}.", Modifier.padding(top = d(10, 6), bottom = d(30, 16)))
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12))) {
        listOf("Je te rappelle", "Écris-moi", "J’arrive").forEach { mot -> Bouton(mot, Modifier.fillMaxWidth()) { choisir(mot) } }
        Bouton("Sans message", Modifier.fillMaxWidth(), fort = true) { choisir(null) }
    }
}

fun duree(ms: Long): String = (ms / 1000).coerceAtLeast(0).let { if (it >= 3600) "%d:%02d:%02d".format(it / 3600, it / 60 % 60, it % 60) else "%02d:%02d".format(it / 60, it % 60) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Conversation(
    x: Contexte, a: Appel, fort: Boolean, aCamera: Boolean, micro: () -> Unit, camera: () -> Unit, tourner: () -> Unit, son: () -> Unit,
    inviter: (String) -> Unit, raccrocher: () -> Unit, maintenant: Long? = null, image: @Composable (String, Modifier) -> Unit,
) = Fond {
    var t by remember { mutableLongStateOf(maintenant ?: System.currentTimeMillis()) }
    if (maintenant == null) LaunchedEffect(Unit) { while (true) { delay(500); t = System.currentTimeMillis() } }
    var choix by remember { mutableStateOf(false) }
    var devant by remember { mutableStateOf<String?>(null) }
    val moi = Participant(MoteurWebRtc.MOI, x.moi ?: Appels.MAISON, a.micro, a.camera)
    val noms = (a.participants.map { it.profil } + a.invites).distinct()
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Texte(if (noms.size == 1) x.nom(noms[0]) else if (noms.isEmpty()) "Appel" else "Famille", t(60, 24), Modifier.weight(1f), 800, lignes = 1)
        Corps(
            when (a.phase) { Phase.FINI -> ""; Phase.APPELLE -> "Ça sonne…"; else -> if (a.participants.isEmpty()) "Connexion…" else duree(t - a.depuis) },
        )
    }
    if (a.invites.isNotEmpty() && a.participants.isNotEmpty()) Note("Ça sonne chez ${a.invites.joinToString { x.nom(it) }}", Modifier.fillMaxWidth())
    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = d(28, 12))) {
        when {
            a.phase == Phase.FINI -> Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(d(16, 8)), Alignment.CenterHorizontally) { Texte(a.motif.orEmpty(), t(60, 26), graisse = 800) }
            // Dès qu'une caméra est allumée : une personne en grand, les autres dessous. Toucher une vignette la passe en grand.
            a.camera || a.participants.any { it.camera } -> {
                val tous = a.participants + moi
                val grande = tous.find { it.appareil == devant } ?: a.participants.firstOrNull { it.camera } ?: a.participants.firstOrNull() ?: moi
                Column(Modifier.fillMaxSize(), Arrangement.spacedBy(d(24, 10))) {
                    Vignette(x, grande, Modifier.weight(1f).fillMaxWidth(), true, tourner, image)
                    val autres = tous - grande
                    if (autres.isNotEmpty()) Row(Modifier.fillMaxWidth().height(d(330, 150)), Arrangement.spacedBy(d(24, 10))) {
                        autres.forEach { p -> Vignette(x, p, Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Voir en grand") { devant = p.appareil }, false, tourner, image) }
                    }
                }
            }
            else -> FlowRow(Modifier.align(Alignment.Center), Arrangement.spacedBy(d(50, 24), Alignment.CenterHorizontally), Arrangement.spacedBy(d(50, 24)), maxItemsInEachRow = 2) {
                noms.forEach { qui ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Portrait(x, qui, if (noms.size == 1) d(330, 148) else d(220, 104))
                        Row(Modifier.padding(top = d(20, 10)), Arrangement.spacedBy(d(10, 5)), Alignment.CenterVertically) {
                            if (a.participants.find { it.profil == qui }?.micro == false) Icone(R.drawable.ic_micro_non, d(36, 18), "Micro coupé")
                            Corps(x.nom(qui), graisse = 700)
                        }
                        if (qui in a.invites) Note("Ça sonne…")
                    }
                }
            }
        }
    }
    if (a.phase == Phase.FINI) return@Fond
    if (choix) {
        val libres = (listOf(Appels.MAISON) + x.profils.map { it.id }).filter { it != (x.moi ?: Appels.MAISON) && it !in noms }
        Carte(Modifier.fillMaxWidth().padding(bottom = d(24, 12))) {
            Titre("Ajouter à l’appel")
            Espace(16, 10)
            if (libres.isEmpty()) Note("Tout le monde est déjà là.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(d(12, 8)), verticalArrangement = Arrangement.spacedBy(d(12, 8))) { libres.forEach { Bouton(x.nom(it)) { inviter(it); choix = false } } }
        }
    }
    val clair = Color(0xFFF1F5FA); val nuit = Color(0xFF122033)
    Row(Modifier.fillMaxWidth()) {
        Rond(if (a.micro) R.drawable.ic_micro else R.drawable.ic_micro_non, if (a.micro) "Micro" else "Coupé", if (a.micro) SOMBRE else clair, if (a.micro) clair else nuit, clic = micro)
        if (aCamera) Rond(if (a.camera) R.drawable.ic_visio else R.drawable.ic_visio_non, "Caméra", if (a.camera) SOMBRE else clair, if (a.camera) clair else nuit, clic = camera)
        // L'écran central n'a que son haut-parleur.
        if (!grand) Rond(R.drawable.ic_son, if (fort) "Fort" else "Oreille", if (fort) clair else SOMBRE, if (fort) nuit else clair, clic = son)
        Rond(R.drawable.ic_plus, "Ajouter", SOMBRE) { choix = !choix }
        Rond(R.drawable.ic_raccrocher, "Quitter", ROUGE, clic = raccrocher)
    }
}

@Composable
private fun Vignette(x: Contexte, p: Participant, modifier: Modifier, grande: Boolean, tourner: () -> Unit, image: @Composable (String, Modifier) -> Unit) = Box(modifier.clip(RoundedCornerShape(if (grande) d(56, 28) else d(40, 20))).background(Color(0xFF18243A))) {
    if (p.camera) image(p.appareil, Modifier.fillMaxSize()) else Box(Modifier.align(Alignment.Center)) { Portrait(x, p.profil, if (grande) d(260, 120) else d(130, 60)) }
    Row(
        Modifier.align(Alignment.BottomStart).padding(d(20, 8)).clip(CircleShape).background(Color(0xB80B1322)).padding(horizontal = d(20, 10), vertical = d(6, 3)),
        Arrangement.spacedBy(d(8, 4)), Alignment.CenterVertically,
    ) {
        if (!p.micro) Icone(R.drawable.ic_micro_non, if (grande) d(34, 17) else d(28, 14), "Micro coupé", Color.White)
        Texte(if (p.appareil == MoteurWebRtc.MOI) (if (x.moi == null) "Maison" else "Moi") else x.nom(p.profil), if (grande) t(34, 16) else t(27, 13), graisse = 700, couleur = Color.White, lignes = 1)
    }
    if (p.camera && p.appareil == MoteurWebRtc.MOI) BoutonRond(R.drawable.ic_tourner, "Changer de caméra", Modifier.align(Alignment.TopEnd).padding(d(14, 6)), fond = Color(0xB80B1322), clic = tourner)
}
