package maison.app.modules

import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import maison.app.Bouton
import maison.app.Carte
import maison.app.Contexte
import maison.app.Corps
import maison.app.Espace
import maison.app.FicheRepere
import maison.app.Lieu
import maison.app.LocalInterieure
import maison.app.ModuleApp
import maison.app.Note
import maison.app.R
import maison.app.Repere
import maison.app.Texte
import maison.app.Trait
import maison.app.Vide
import maison.app.d
import maison.app.defile
import maison.app.t
import maison.regles.EtatSerrure
import maison.regles.PhaseSerrure
import maison.regles.Serrure
import maison.services.Service
import maison.services.ServiceSerrure
import maison.socle.Doc
import maison.socle.Module
import maison.socle.Onglet
import maison.socle.Role
import maison.socle.Telephone
import maison.socle.versionArbitre

/** Serrure de la porte, dans la véranda. Elle s'ouvre seulement depuis les téléphones habilités sur l'écran central. */
object SerrureApp : ModuleApp {
    override val module = Module("serrure", "Serrure", Onglet.MAISON, emptySet())
    override val icone = R.drawable.ic_serrure

    private fun service(x: Contexte) = Service.etat(x.docs, ServiceSerrure.ID)
    /** Elle n'annonce rien : ses piles faibles ont une alerte, le reste est dans sa page. */
    override fun accueil(x: Contexte) = false
    override fun resume(x: Contexte) = if (service(x) == null) "Serrure" to "À relier dans les réglages" else titre(x) to piles(service(x))

    private fun recente(x: Contexte, e: EtatSerrure) = x.maintenant - e.quand < 60_000
    private fun titre(x: Contexte) = Serrure.etat(x.docs).let { e ->
        when {
            Serrure.enCours(e, x.maintenant) -> "Déverrouillage en cours…"
            e.phase == PhaseSerrure.OUVERTE && recente(x, e) -> "Déverrouillage accepté"
            e.phase == PhaseSerrure.INCERTAINE && recente(x, e) -> "Porte peut-être déverrouillée"
            e.phase == PhaseSerrure.ECHEC && recente(x, e) -> "Déverrouillage sans succès"
            else -> "Serrure reliée"
        }
    }
    private fun piles(s: Doc?) = if (s?.a("batterie") == true) "Piles à ${s.nombre("batterie")} %" else ""

    override fun reperes(x: Contexte, ouvrir: (String) -> Unit): List<Repere> {
        val s = service(x)
        return listOf(Repere(module.id, module.nom, icone, Lieu.VERANDA, true, Serrure.enCours(Serrure.etat(x.docs), x.maintenant), false) {
            FicheRepere(s?.texte("nom") ?: module.nom, if (s == null) "Pas encore reliée" else titre(x), listOf(if (s == null) "À relier dans les réglages" else piles(s))) { ouvrir(module.id) }
        })
    }

    @Composable
    override fun Ecran(x: Contexte) = Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
        val s = service(x) ?: return@Column Vide("La serrure n’est pas encore reliée. Cela se fait une fois, dans les réglages de l’écran central, placé à portée de Bluetooth de la porte.")
        val e = Serrure.etat(x.docs)
        var journal by rememberSaveable { mutableStateOf(false) }
        Carte(Modifier.fillMaxWidth()) {
            Note(s.texte("nom"))
            Texte(titre(x), t(42, 21), graisse = 800)
            Note(listOf(piles(s).replace(" %", "\u00A0%"), "Lu à ${heureDe(s.nombre("lu"))}").filter { it.isNotEmpty() }.joinToString(". "))
            if (recente(x, e)) when (e.phase) {
                PhaseSerrure.OUVERTE -> { Espace(12, 8); Corps("Tournez le bouton de la serrure dans les secondes qui viennent, elle se reverrouille seule.") }
                PhaseSerrure.INCERTAINE -> { Espace(12, 8); Corps("L’ordre est parti, mais la serrure n’a pas répondu. Essayez le bouton de la porte, et vérifiez qu’elle est bien fermée avant de la laisser.") }
                PhaseSerrure.ECHEC -> { Espace(12, 8); Corps(e.motif.ifEmpty { "Réessayez." }) }
                else -> Unit
            }
            Espace(20, 12)
            Ouverture(x, e)
        }
        val lignes = Serrure.journal(x.docs)
        if (lignes.isNotEmpty()) Bouton(if (journal) "Masquer le journal" else "Voir le journal", Modifier.fillMaxWidth()) { journal = !journal }
        if (journal) {
            Note("Demandes faites depuis Maison, gardées trois mois. Les ouvertures au doigt, au code ou à la clé sont dans l’application WELOCK.")
            lignes.take(100).forEach { l -> Column { Corps(l.texte("texte")); Note(AlarmeApp.date(l.nombre("quand")).replaceFirstChar { it.uppercase() } + l.texte("qui").let { if (it.isEmpty()) "" else ", par ${x.nom(it)}" }) }; Trait() }
        }
        Espace(20, 12)
    }

    /** Le téléphone redemande son empreinte ou son code : prêté ou volé déverrouillé, il n'ouvre pas la porte. */
    @Composable
    private fun Ouverture(x: Contexte, e: EtatSerrure) {
        if (x.role == Role.CENTRAL) return Note("La porte se déverrouille depuis un téléphone habilité. Les téléphones se choisissent dans les réglages de cet écran.")
        if (!Serrure.peutOuvrir(x.docs, x.moi, x.noeud.appareil)) return Note("Ce téléphone n’est pas habilité à ouvrir la porte. L’accès se donne dans les réglages de l’écran central.")
        val contexte = LocalContext.current
        val relie = LocalInterieure.current.relie
        val ancien = (x.noeud as? Telephone)?.versionCentrale?.value?.let { it < versionArbitre(Serrure.ORDRE) } == true
        var sansCode by rememberSaveable { mutableStateOf(false) }
        val verification = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) Serrure.ouvrir(x.noeud, System.currentTimeMillis()) }
        Bouton("Déverrouiller la porte", Modifier.fillMaxWidth(), fort = true, actif = relie && !ancien && !Serrure.enCours(e, x.maintenant), icone = icone) {
            @Suppress("DEPRECATION") // Seule forme commune à toutes les versions d'Android prises en charge.
            val demande = contexte.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Déverrouiller la porte", "Confirmez que c’est bien vous.")
            sansCode = demande == null
            if (demande != null) verification.launch(demande)
        }
        when {
            ancien -> Note("Mettez d’abord l’écran central à jour.")
            !relie -> Note("Écran central injoignable : la porte ne peut pas être ouverte d’ici.")
            sansCode -> Corps("Protégez d’abord ce téléphone par un code ou une empreinte, dans les réglages d’Android.")
        }
    }
}
