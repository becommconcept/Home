package maison.socle

import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

enum class Lien { CHERCHE, CONNECTE, OUBLIE }

@Serializable
data class Adresse(val hote: String, val port: Int = Central.PORT)

@Serializable
private data class Fiche(
    val appareil: String, val cle: String, val foyer: String, val rev: Long = 0, val attente: List<Modif> = emptyList(),
    val envois: List<String> = emptyList(), val profil: String? = null,
)

class CodeRefuse : IOException("Code refusé")

/**
 * Téléphone : garde une copie des données pour rester lisible hors ligne. Les changements faits
 * sans liaison attendent sur le disque et partent à la reconnexion.
 */
class Telephone(private val dossier: File, private val chemins: () -> Iterable<Adresse>) : Noeud {
    private val verrou = Any()
    private val fichier = File(dossier, "fiche.json")
    private val journal = Journal(File(dossier, "copie.jsonl"))
    private var fiche = json.decodeFromString<Fiche>(fichier.readText())
    private var confirmes = journal.lire().associateBy { it.cle }
    private val etat = MutableStateFlow(vue())
    override val docs: StateFlow<Map<Cle, Doc>> = etat.asStateFlow()
    override val fichiers = Fichiers(File(dossier, "fichiers")).also { it.nettoyer(etat.value.values, System.currentTimeMillis()) }
    override val paquets = Paquets(File(dossier, "paquets"))
    private val voulus: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile private var avecFichiers = false
    @Volatile private var avecDirects = false
    @Volatile private var avecPaquets = false
    private var avecPrive = false
    private val _versionCentrale = MutableStateFlow<Int?>(null)
    /** Version annoncée par l'écran central, nulle avant la première liaison. */
    val versionCentrale: StateFlow<Int?> = _versionCentrale.asStateFlow()
    private val _centralAncien = MutableStateFlow(false)
    /** L'écran central ne sait pas encore garder une donnée privée : elle attend sur ce téléphone. */
    val centralAncien: StateFlow<Boolean> = _centralAncien.asStateFlow()
    @Volatile private var ecoute: (String, String) -> Unit = { _, _ -> }
    override val appareil get() = fiche.appareil
    private val _lien = MutableStateFlow(Lien.CHERCHE)
    val lien: StateFlow<Lien> = _lien.asStateFlow()
    private val _voie = MutableStateFlow<Adresse?>(null)
    /** Adresse par laquelle la liaison est établie, nulle hors ligne. */
    val voie: StateFlow<Adresse?> = _voie.asStateFlow()
    val enAttente: Int get() = synchronized(verrou) { fiche.attente.size }

    private val aEnvoyer = LinkedBlockingQueue<Message>()
    @Volatile private var canal: Canal? = null
    @Volatile private var ferme = false
    private val reveil = Object()

    init {
        thread(name = "telephone", isDaemon = true) {
            var pause = 500L
            while (!ferme) {
                val debut = System.nanoTime()
                // Un chemin impossible à préparer ne doit pas arrêter les essais suivants.
                val oublie = runCatching { essayer(chemins()) }.getOrDefault(false)
                if (ferme) break
                if (oublie) { _lien.value = Lien.OUBLIE; break }
                _lien.value = Lien.CHERCHE
                pause = if (System.nanoTime() - debut > 5_000_000_000) 500 else (pause * 2).coerceAtMost(60_000)
                synchronized(reveil) { if (!ferme) reveil.wait(pause) }
            }
        }
    }

    /** Essaie chaque chemin jusqu'à ce que l'un d'eux établisse la liaison. Vrai si l'écran central ne connaît plus ce téléphone. */
    private fun essayer(adresses: Iterable<Adresse>): Boolean {
        var oublie = false
        for (a in adresses) {
            val echec = runCatching { session(a) }.exceptionOrNull()
            val etablie = _voie.value != null
            _voie.value = null
            if (ferme || etablie) return false
            oublie = oublie || echec is Oublie
        }
        return oublie
    }

    /** Le réseau utilisé a disparu : inutile d'attendre que l'ancienne connexion expire. */
    fun couper() { canal?.fermer(); reessayer() }

    /** À appeler quand le réseau revient ou quand l'application repasse au premier plan. */
    fun reessayer() = synchronized(reveil) { reveil.notifyAll() }

    /** Personne qui utilise ce téléphone. Les données privées de la précédente quittent l'appareil, celles de la nouvelle arrivent. */
    fun utiliser(profil: String?) {
        synchronized(verrou) {
            if (fiche.profil == profil) return
            confirmes = confirmes.filterValues { it.visiblePar(profil) }
            journal.remplacer(confirmes.values)
            sauver(fiche.copy(profil = profil, foyer = "", rev = 0))
            etat.value = vue()
        }
        couper()
    }

    /** Un écran central plus ancien montrerait à tous une donnée privée. */
    private fun peutPartir(modif: Modif) = if (modif.type.endsWith(ORDRE_ARBITRE)) (_versionCentrale.value ?: 0) >= versionArbitre(modif.type) else avecPrive || ENTRE !in modif.champs && etat.value[modif.cle]?.a(ENTRE) != true

    override fun modifier(modif: Modif) {
        synchronized(verrou) {
            sauver(fiche.copy(attente = fiche.attente + modif))
            etat.value = vue()
            if (peutPartir(modif)) aEnvoyer.add(Message.Envoi(modif))
        }
    }

    override fun joindre(octets: ByteArray): String {
        val id = fichiers.ajouter(octets)
        synchronized(verrou) {
            sauver(fiche.copy(envois = fiche.envois - id + id))
            if (avecFichiers) aEnvoyer.addAll(fichiers.pieces(id))
        }
        return id
    }

    override fun demander(id: String) {
        if (fichiers.lire(id) == null && voulus.add(id) && avecFichiers) aEnvoyer.add(Message.Demande(id))
    }

    override fun reclamer(id: String, taille: Long, de: String) {
        paquets.vouloir(id, taille)?.let { if (avecPaquets) aEnvoyer.add(it) }
    }

    override fun ecouter(recu: (String, String) -> Unit) { ecoute = recu }

    /** Un appel n'attend pas : sans liaison, rien ne part plus tard. */
    override fun direct(vers: String?, contenu: String) = (avecDirects && _lien.value == Lien.CONNECTE)
        .also { if (it) aEnvoyer.add(Message.Direct(fiche.appareil, vers, contenu)) }

    override fun fermer() {
        ferme = true
        canal?.fermer()
        reessayer()
        synchronized(verrou) { journal.fermer() }
    }

    private fun session(a: Adresse) {
        ouvrir(a, fiche.appareil, invitation = false) { Secret.lire(fiche.cle) }.use { (prise, c) ->
            canal = c
            val accueil = c.lire() as? Message.Accueil ?: throw IOException("Réponse inattendue")
            val (attente, depuis) = synchronized(verrou) {
                aEnvoyer.clear()
                avecFichiers = accueil.version >= 2
                avecPaquets = accueil.version >= 11
                if (avecPaquets) paquets.demande()?.let(aEnvoyer::add)
                avecPrive = accueil.version >= 4
                _versionCentrale.value = accueil.version
                _centralAncien.value = !avecPrive
                if (avecFichiers) {
                    voulus.forEach { aEnvoyer.add(Message.Demande(it)) }
                    fiche.envois.forEach { aEnvoyer.addAll(fichiers.pieces(it)) }
                }
                fiche.attente.filter(::peutPartir) to Message.Depuis(fiche.foyer.takeIf { it == accueil.foyer }, fiche.rev, Central.VERSION, fiche.profil)
            }
            c.envoyer(depuis)
            avecDirects = accueil.version >= 3
            // Ce qui a été ajouté après la copie de `attente` est déjà dans la file ; un doublon est sans effet.
            attente.forEach { c.envoyer(Message.Envoi(it)) }
            val envoi = thread(name = "envoi", isDaemon = true) {
                runCatching { while (true) c.envoyer(aEnvoyer.take()) }
                c.fermer()
            }
            val reception = Reception(fichiers)
            try {
                while (true) when (val m = c.lire()) {
                    is Message.Lot -> { if (!recevoir(m, accueil.foyer, depuis.profil)) break; _voie.value = a; _lien.value = Lien.CONNECTE }
                    is Message.Recu -> synchronized(verrou) {
                        sauver(fiche.copy(attente = fiche.attente.filter { it.op != m.op }))
                        etat.value = vue()
                    }
                    is Message.Piece -> reception.recevoir(m)?.let(voulus::remove)
                    is Message.DemandePaquet -> aEnvoyer.add(paquets.piece(m))
                    is Message.Paquet -> paquets.recevoir(m)?.let(aEnvoyer::add)
                    is Message.FichierRecu -> synchronized(verrou) { sauver(fiche.copy(envois = fiche.envois - m.id)) }
                    is Message.Direct -> runCatching { ecoute(m.de, m.contenu) }
                    Message.Signe -> aEnvoyer.add(Message.Signe)
                    else -> Unit
                }
            } finally {
                avecFichiers = false
                avecDirects = false
                avecPaquets = false
                prise.close()
                envoi.interrupt()
                envoi.join(2_000)
            }
        }
    }

    /** Faux si la personne a changé pendant l'échange : ce lot n'est pas pour elle. */
    private fun recevoir(lot: Message.Lot, foyer: String, profil: String?): Boolean = synchronized(verrou) {
        if (profil != fiche.profil) return false
        if (ferme) return true
        if (lot.complet) {
            confirmes = lot.docs.associateBy { it.cle }
            journal.remplacer(lot.docs)
        } else {
            confirmes = confirmes + lot.docs.associateBy { it.cle }
            journal.ajouter(lot.docs)
        }
        // Les données d'abord, le numéro ensuite : après une coupure on relit un lot, on n'en saute jamais.
        sauver(fiche.copy(foyer = foyer, rev = lot.rev))
        etat.value = vue()
        true
    }

    private fun vue(): Map<Cle, Doc> =
        fiche.attente.fold(confirmes) { m, modif -> m + (modif.cle to modif.appliquerA(m[modif.cle])) }

    private fun sauver(f: Fiche) { fichier.ecrireSansRisque(json.encodeToString(f)); fiche = f }

    private class Oublie : IOException()

    private data class Ouvert(val prise: Socket, val canal: Canal) : AutoCloseable {
        override fun close() { prise.close() }
    }

    companion object {
        fun estInscrit(dossier: File) = File(dossier, "fiche.json").exists()

        /** Première liaison avec le code affiché sur l'écran central. À appeler hors du fil principal. */
        fun inscrire(dossier: File, adresse: Adresse, nom: String, code: String) {
            val appareil = nouvelId()
            val cle = Secret.texte(Secret.octets(32))
            ouvrir(adresse, appareil, invitation = true) { Secret.depuisCode(code, it) }.use { (_, c) ->
                c.envoyer(Message.Inscription(nom, cle))
                val accueil = try { c.lire() as Message.Accueil } catch (e: IOException) { throw CodeRefuse() }
                File(dossier, "copie.jsonl").delete()
                File(dossier, "fiche.json").ecrireSansRisque(json.encodeToString(Fiche(appareil, cle, accueil.foyer)))
            }
        }

        private fun ouvrir(a: Adresse, appareil: String, invitation: Boolean, cle: (ByteArray) -> ByteArray): Ouvert {
            val prise = Socket()
            try {
                prise.tcpNoDelay = true
                prise.connect(InetSocketAddress(a.hote, a.port), 4_000)
                prise.soTimeout = Central.SILENCE
                val alea = Secret.octets(16)
                prise.ecrireClair(json.encodeToString(Bonjour(appareil, Secret.texte(alea), invitation)))
                val r = json.decodeFromString<Reponse>(prise.lireClair())
                when (r.refus) {
                    null -> Unit
                    "inconnu" -> throw Oublie()
                    else -> throw CodeRefuse()
                }
                val aleaCentral = Secret.lire(r.alea)
                return Ouvert(prise, Canal(prise, cle(aleaCentral), alea, aleaCentral, central = false))
            } catch (e: Exception) {
                prise.close()
                throw e
            }
        }
    }
}
