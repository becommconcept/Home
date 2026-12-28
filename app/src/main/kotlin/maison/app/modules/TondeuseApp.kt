package maison.app.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import maison.app.defile
import maison.app.AideNative
import maison.app.AppliNative
import maison.app.Bouton
import maison.app.Carte
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.FicheRepere
import maison.app.Lieu
import maison.app.LogoNatif
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Repere
import maison.app.Texte
import maison.app.Vide
import maison.app.d
import maison.app.t
import maison.services.Commandes
import maison.services.Service
import maison.services.ServiceTondeuse
import maison.services.Stiga
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet

/** Tondeuse du jardin. */
object TondeuseApp : ModuleApp {
    override val module = Module("tondeuse", "Tondeuse", Onglet.MAISON, emptySet())
    override val icone = R.drawable.ic_tondeuse

    private val DEHORS = setOf(Stiga.TONTE, Stiga.RETOUR, Stiga.BLOQUEE, Stiga.PREPARE, Stiga.ATTENTE)
    private val EN_MARCHE = setOf(Stiga.TONTE, Stiga.RETOUR, Stiga.PREPARE)
    private fun etat(x: Contexte) = Service.etat(x.docs, ServiceTondeuse.ID)
    /** Sur sa base, elle n'a rien à dire : elle reste dans l'onglet Maison. */
    override fun accueil(x: Contexte) = etat(x)?.let { it.texte("etat") in DEHORS || it.a("panne") } == true

    private fun titre(e: Doc) = when (e.texte("etat")) {
        Stiga.TONTE -> "En train de tondre"
        Stiga.RETOUR -> "Rentre à sa base"
        Stiga.CHARGE -> "En charge"
        Stiga.BASE -> "Sur sa base"
        Stiga.BLOQUEE -> "Bloquée"
        Stiga.PREPARE -> "Se prépare"
        Stiga.HIVER -> "En hivernage"
        Stiga.MUETTE -> "Éteinte ou hors de portée"
        else -> "Arrêtée"
    }

    private fun detail(e: Doc) = listOfNotNull(
        if (e.a("batterie")) "batterie à ${e.nombre("batterie")} %" else null,
        if (e.texte("etat") == Stiga.TONTE && e.a("total")) "jardin tondu à ${e.nombre("total")} %" else null,
    ).joinToString().replaceFirstChar { it.uppercase() }

    override fun resume(x: Contexte): Pair<String, String> = etat(x)?.let { e -> "Tondeuse : ${titre(e).lowercase()}" to (e.texte("panne").ifEmpty { detail(e) }.replaceFirstChar { it.uppercase() }.ifEmpty { e.texte("nom") }) } ?: ("Tondeuse Stiga" to "À relier dans les réglages")

    /** Montrée à sa base : sa position dans le jardin n'est pas encore lue. */
    override fun reperes(x: Contexte, ouvrir: (String) -> Unit): List<Repere> {
        val e = etat(x)
        return listOf(Repere(module.id, module.nom, icone, Lieu.TONDEUSE, true, e?.texte("etat") in EN_MARCHE, e != null && (e.texte("etat") == Stiga.BLOQUEE || e.a("panne"))) {
            FicheRepere(module.nom, e?.let(::titre) ?: "Pas encore d’état", if (e == null) listOf("À relier dans les réglages") else listOf(detail(e), "Lu à ${heureDe(e.nombre("lu"))}"), e?.texte("panne")) { ouvrir(module.id) }
        })
    }

    @Composable
    override fun Ecran(x: Contexte) = Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
        val e = etat(x) ?: return@Column Vide("La tondeuse n’a pas encore donné son état. Reliez votre compte Stiga dans les réglages de l’écran central : la raison y est écrite si la liaison échoue.")
        val attente = Commandes.enCours(x.docs, ServiceTondeuse.ID).isNotEmpty()
        fun demander(action: String) { Commandes.envoyer(x.noeud, ServiceTondeuse.ID, action, null, System.currentTimeMillis()) }
        val actuel = e.texte("etat")
        Carte(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(d(20, 12)), verticalAlignment = Alignment.CenterVertically) {
                LogoNatif(x, AppliNative.STIGA, listOf(ServiceTondeuse.ID))
                Column(Modifier.weight(1f)) {
                    Note(e.texte("nom"))
                    Texte(titre(e), t(52, 26), graisse = 800)
                }
            }
            Espace(10, 6)
            Note(if (attente) "Demande en cours…" else listOf(detail(e), "Lu à ${heureDe(e.nombre("lu"))}").filter { it.isNotEmpty() }.joinToString(". "))
            (e.texte("panne").ifEmpty { null }?.let { "Il faut aller voir : $it." } ?: e.texte("erreur").ifEmpty { null })?.let { Espace(12, 8); Corps(it) }
        }
        AideNative(x, AppliNative.STIGA)
        Bouton("Actualiser", Modifier.fillMaxWidth(), actif = !attente, icone = R.drawable.ic_actualiser) { demander(Service.ACTUALISER) }
        if (actuel == Stiga.HIVER || actuel == Stiga.MUETTE) Note("Allumée, la tondeuse apparaît ici en moins d’une heure, ou tout de suite avec « Actualiser ».")
        Espace(20, 12)
    }
}
