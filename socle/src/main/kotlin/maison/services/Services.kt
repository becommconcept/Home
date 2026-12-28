package maison.services

import java.io.IOException
import kotlin.math.abs
import maison.regles.Alertes
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.enJson
import maison.socle.supprimer

/** Demande faite depuis n'importe quel appareil, exécutée par l'écran central puis retirée. */
object Commandes {
    const val TYPE = "commande"
    const val VALABLE = 5 * 60_000L

    fun envoyer(n: Noeud, service: String, action: String, valeur: Int?, maintenant: Long) =
        n.ecrire(TYPE, champs = arrayOf("service" to service, "action" to action, "valeur" to valeur, "quand" to maintenant))

    fun enCours(docs: Map<Cle, Doc>, service: String) = docs.deType(TYPE).filter { it.texte("service") == service }.sortedBy { it.nombre("quand") }
}

/** La commande du Wi-Fi invité a existé jusqu'à la version 0.9 : son accès et son état sont effacés. */
fun retirerAncienWifi(n: Noeud, coffre: Coffre) {
    if (coffre.lire("tplink") != null) coffre.garder("tplink", null)
    if (Service.etat(n.docs.value, "wifi") != null) n.ecrire(Service.TYPE, "wifi", "retire" to true)
    Alertes.resoudre(n, "wifi")
    Commandes.enCours(n.docs.value, "wifi").forEach { n.supprimer(Commandes.TYPE, it.id) }
}

/** Un service relié à l'écran central : il le lit à intervalles réguliers et publie son état pour toute la maison. */
abstract class Service(val id: String, val nom: String, protected val noeud: Noeud, private val horloge: () -> Long) {
    protected abstract val relie: Boolean
    /** Lit le service et rend ce qui est partagé. */
    protected abstract fun lire(): Map<String, Any?>
    protected abstract fun executer(action: String, valeur: Int?)
    /** Temps avant la lecture suivante. */
    protected abstract fun rythme(etat: Doc?): Long

    /** Un service sans gravité ne crée pas d'alerte quand il ne répond plus. */
    protected open val discret get() = false

    /** L'heure de lecture est tenue à jour à chaque lecture, pour un appareil suivi de près. */
    protected open val suivi get() = false

    @Volatile private var libre = 0L
    /** Laisse l'appareil à son application d'origine : certains n'acceptent qu'une liaison à la fois. */
    fun laisser(duree: Long) { libre = if (duree > 0) horloge() + duree else 0 }

    protected fun etat() = noeud.docs.value[Cle(TYPE, id)]
    private var panneDepuis = 0L
    private var echecs = 0
    /** Raison du dernier échec de lecture, à montrer dans les réglages. */
    @Volatile var probleme: String? = null
        private set
    private var prochain = 0L

    /** À appeler souvent, hors du fil principal. Ne fait un appel que s'il est dû. */
    fun tour() {
        val maintenant = horloge()
        val demandes = Commandes.enCours(noeud.docs.value, id)
        if (!relie) { demandes.forEach { noeud.supprimer(Commandes.TYPE, it.id) }; return }
        demandes.forEach { d ->
            // Une demande restée bloquée hors ligne ne part pas des heures plus tard.
            val erreur = if (abs(maintenant - d.nombre("quand")) > Commandes.VALABLE) "La demande est arrivée trop tard. Refaites-la si besoin."
            else runCatching { if (d.texte("action") != ACTUALISER) executer(d.texte("action"), d.nombre("valeur").toInt().takeIf { d.a("valeur") }) }
                .exceptionOrNull()?.let { "$nom : la demande n’a pas abouti. ${expliquer(it).trimEnd('.').replaceFirstChar { c -> c.uppercase() }}." }
            noeud.supprimer(Commandes.TYPE, d.id)
            if (erreur != etat()?.texte("erreur")?.ifEmpty { null }) noeud.ecrire(TYPE, id, "erreur" to erreur)
        }
        if (demandes.isNotEmpty() || maintenant >= maxOf(prochain, libre)) relire()
    }

    fun relire() {
        val maintenant = horloge()
        try {
            val neuf = lire()
            val avant = etat()
            // L'heure de lecture seule ne vaut pas une mise à jour de tous les téléphones.
            if (avant == null || neuf.any { (k, v) -> avant.champs[k] != v?.enJson() } || maintenant - avant.nombre("lu") > if (suivi) 50_000 else 10 * 60_000)
                noeud.ecrire(TYPE, id, *neuf.map { it.toPair() }.toTypedArray(), "lu" to maintenant)
            panneDepuis = 0; echecs = 0; probleme = null
            Alertes.resoudre(noeud, id)
            prochain = maintenant + rythme(etat())
        } catch (e: Reconnexion) {
            probleme = e.message
            Alertes.signaler(noeud, id, "$nom : reliez de nouveau le compte dans les réglages de l’écran central.", maintenant)
            prochain = maintenant + 30 * 60_000
        } catch (e: IOException) {
            if (panneDepuis == 0L) panneDepuis = maintenant
            probleme = if (e is Refus || e is QuotaAtteint || e is Panne) e.message else "$nom est injoignable pour le moment"
            // Une coupure passagère ne dérange personne.
            if (e !is QuotaAtteint && !discret && maintenant - panneDepuis >= 3 * 3_600_000L) Alertes.signaler(noeud, id, "$nom ne répond plus depuis plusieurs heures.", maintenant)
            // Un accès tout juste ouvert peut mettre quelques minutes à fonctionner : on réessaie vite, puis de moins en moins.
            prochain = maintenant + if (e is QuotaAtteint) 60 * 60_000L else maxOf(5 * 60_000L, minOf(rythme(etat()), (5 * 60_000L) shl minOf(echecs++, 4)))
        }
    }

    fun retirer() {
        if (etat()?.supprime == false) noeud.ecrire(TYPE, id, "retire" to true)
        Alertes.resoudre(noeud, id)
        prochain = 0; panneDepuis = 0; echecs = 0; probleme = null
    }

    companion object {
        const val TYPE = "service"
        const val ACTUALISER = "actualiser"
        fun etat(docs: Map<Cle, Doc>, id: String): Doc? = docs[Cle(TYPE, id)]?.takeIf { !it.supprime && !it.oui("retire") }
    }
}

class ServiceOhme(n: Noeud, val ohme: Ohme, horloge: () -> Long = System::currentTimeMillis) : Service(ID, "Ohme", n, horloge) {
    override val relie get() = ohme.relie
    override fun executer(action: String, valeur: Int?) = ohme.commander(action, valeur)
    override fun rythme(etat: Doc?) = if (etat == null || etat.texte("etat") == Ohme.DEBRANCHEE) 3 * 60_000L else 60_000L
    override fun lire(): Map<String, Any?> = ohme.lire().let { e ->
        mapOf(
            "retire" to null, "etat" to e.etat, "horsligne" to !e.enLigne, "watts" to (e.watts + 50) / 100 * 100, "batterie" to e.batterie, "objectif" to e.objectif, "heure" to e.heure,
            "creneaux" to e.creneaux.map { "${it.first}-${it.last}" }.ifEmpty { null },
        )
    }

    companion object { const val ID = "ohme" }
}

class ServiceBmw(n: Noeud, val bmw: Bmw, horloge: () -> Long = System::currentTimeMillis) : Service(ID, "BMW", n, horloge) {
    override val relie get() = bmw.relie
    override fun executer(action: String, valeur: Int?) = throw IOException("BMW ne permet pas de commande")
    /** 32 lectures par jour, sur les 50 permises : il en reste pour les demandes. */
    override fun rythme(etat: Doc?) = 45 * 60_000L
    override fun lire(): Map<String, Any?> = bmw.lire().let { e ->
        mapOf(
            "retire" to null, "batterie" to e.batterie, "cible" to e.cible, "autonomie" to e.autonomie, "charge" to e.enCharge, "minutes" to e.minutes, "branchee" to e.branchee,
            "verrouillee" to e.verrouillee, "kilometres" to e.kilometres, "quand" to e.quand,
        )
    }

    companion object { const val ID = "bmw" }
}
