package maison.app

import android.content.SharedPreferences
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import maison.socle.json

/**
 * Pavés de l'accueil écartés sur cet appareil, avec ce qu'ils montraient alors. Un pavé reste caché tant qu'il ne montre rien d'autre :
 * un article retiré de la liste n'est pas une nouveauté, un article ajouté en est une.
 */
class Ecartes(private val prefs: SharedPreferences? = null) {
    private var vus by mutableStateOf(lire())

    private fun lire(): Map<String, Set<String>> = runCatching {
        (json.parseToJsonElement(prefs?.getString(CLE, null) ?: return emptyMap()) as JsonObject).mapValues { (_, l) -> l.jsonArray.map { it.jsonPrimitive.content }.toSet() }
    }.getOrDefault(emptyMap())

    private fun garder(suite: Map<String, Set<String>>) {
        if (suite == vus) return
        vus = suite
        prefs?.edit()?.putString(CLE, JsonObject(suite.mapValues { (_, l) -> JsonArray(l.map(::JsonPrimitive)) }).toString())?.apply()
    }

    fun cache(id: String, nouveautes: Set<String>) = vus[id]?.containsAll(nouveautes) == true

    /** Rend de quoi annuler. */
    fun ecarter(paves: Map<String, Set<String>>): () -> Unit {
        val avant = vus
        garder(vus + paves)
        return { garder(paves.keys.fold(vus) { m, id -> avant[id]?.let { m + (id to it) } ?: (m - id) }) }
    }

    /**
     * Oublie ce qui n'est plus montré, pour qu'il compte comme nouveau s'il revient. Nul : le module n'a plus rien à montrer ; il reste caché,
     * sans même son icône. Un pavé revenu avec du nouveau n'est plus écarté.
     */
    fun ranger(montres: Map<String, Set<String>?>) = garder(montres.entries.fold(vus) { m, (id, l) ->
        val v = m[id]
        if (v == null) m else if (!v.containsAll(l.orEmpty())) m - id else m + (id to v.intersect(l.orEmpty()))
    })

    fun oublier() = garder(emptyMap())

    private companion object { const val CLE = "ecartes" }
}

val LocalEcartes = compositionLocalOf { Ecartes() }

/** Se glisse vers la droite pour l'écarter. Lâché trop tôt, le pavé revient à sa place. */
@Composable
fun Modifier.ecartable(ecarter: () -> Unit): Modifier {
    val faire by rememberUpdatedState(ecarter)
    var x by remember { mutableFloatStateOf(0f) }
    var largeur by remember { mutableIntStateOf(1) }
    val vif = with(LocalDensity.current) { 600.dp.toPx() }
    return onSizeChanged { largeur = it.width.coerceAtLeast(1) }
        .graphicsLayer { translationX = x; alpha = 1f - (x / largeur).coerceIn(0f, 1f) }
        .draggable(
            rememberDraggableState { d -> x = (x + d).coerceAtLeast(0f) }, Orientation.Horizontal,
            onDragStopped = { vitesse ->
                // Un nouveau toucher peut couper l'animation : le pavé lâché assez loin est écarté quand même, il ne reste pas décalé.
                if (x > largeur * .3f || vitesse > vif && x > largeur * .08f) try { animate(x, largeur * 1f, animationSpec = tween(140)) { v, _ -> x = v } } finally { faire() }
                else animate(x, 0f, animationSpec = tween(180)) { v, _ -> x = v }
            },
        )
        .semantics { customActions = listOf(CustomAccessibilityAction("Écarter jusqu’à la prochaine nouveauté") { faire(); true }) }
}
