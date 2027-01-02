package maison.socle

import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Code à saisir sur un nouveau téléphone. Il sert une seule fois. */
data class Invitation(val code: String, val expire: Long) {
    val affiche get() = code.chunked(4).joinToString("-")
}

/** Fin du nom des types confiés à un arbitre. Un téléphone les garde tant que l'écran central est trop ancien pour les traiter en secret. */
const val ORDRE_ARBITRE = "_ordre"

/**
 * Version de l'écran central qui sait arbitrer ce type de demande. Un écran central plus ancien la diffuserait à tous,
 * secrets compris : un nouveau jeu prend donc le numéro de la version qui l'apporte.
 */
fun versionArbitre(type: String) = when (type) { "naval$ORDRE_ARBITRE" -> 5; "alarme$ORDRE_ARBITRE" -> 7; "chessy$ORDRE_ARBITRE", "chessy_partie$ORDRE_ARBITRE" -> 12; "maj$ORDRE_ARBITRE" -> 11; "serrure$ORDRE_ARBITRE" -> 13; else -> 6 }

/**
 * Règles que seul l'écran central applique, pour un jeu dont les appareils ne doivent pas tout savoir.
 * Une demande (`ordres`) n'est ni gardée ni diffusée : elle est confiée à `trancher`, une à la fois.
 */
interface Arbitre {
    val ordres: Set<String>
    /** Types que seul l'écran central écrit : un téléphone ne peut pas les changer lui-même. */
    val proteges: Set<String>
    /** `profil` : personne qui utilise le téléphone d'origine, d'après la liaison. */
    fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif)
    /** `appareil` : téléphone d'origine, prouvé par sa clé. Le profil, lui, se choisit librement sur un téléphone. */
    fun trancher(n: Noeud, central: Boolean, profil: String?, appareil: String, modif: Modif) = trancher(n, central, profil, modif)
    /** Appelé après chaque changement d'une donnée, quelle qu'en soit l'origine. */
    fun constater(n: Noeud, doc: Doc) = Unit
}

/** Téléphone relié par le réseau de la maison. `vu` : dernier message reçu de lui. */
data class Voisin(val appareil: String, val nom: String, val profil: String?, val adresse: String?, val vu: Long)

/** Écran central : garde les données du foyer, les ordonne et les diffuse aux téléphones. */
class Central(
    dossier: File,
    port: Int = PORT,
    private val horloge: () -> Long = System::currentTimeMillis,
    /** Version annoncée aux téléphones, plus ancienne seulement pour les essais. */
    private val version: Int = VERSION,
    private val arbitres: List<Arbitre> = emptyList(),
) : Noeud {
    private val verrou = Any()
    private val journal = Journal(File(dossier.apply { mkdirs() }, "donnees.jsonl"))
    private val fichierAppareils = File(dossier, "appareils.json")
    private val fichierFoyer = File(dossier, "foyer.txt")

    val foyer: String = if (fichierFoyer.exists()) fichierFoyer.readText() else nouvelId().also(fichierFoyer::ecrireSansRisque)

    private val etat = MutableStateFlow(journal.lire().associateBy { it.cle })
    override val docs: StateFlow<Map<Cle, Doc>> = etat.asStateFlow()
    private var rev = etat.value.values.maxOfOrNull { it.rev } ?: 0L

    override val fichiers = Fichiers(File(dossier, "fichiers")).also { it.nettoyer(etat.value.values, horloge()) }

    override val paquets = Paquets(File(dossier, "paquets"))
    /** Appareil à qui le fichier d'installation est réclamé. */
    @Volatile private var source: String? = null

    private val _appareils = MutableStateFlow(
        if (fichierAppareils.exists()) json.decodeFromString<List<Appareil>>(fichierAppareils.readText()) else emptyList(),
    )
    val appareils: StateFlow<List<Appareil>> = _appareils.asStateFlow()
    private val _connectes = MutableStateFlow(emptySet<String>())
    val connectes: StateFlow<Set<String>> = _connectes.asStateFlow()
    private val _surPlace = MutableStateFlow(emptySet<String>())
    /** Téléphones reliés par le réseau de la maison. Ceux de l'accès à distance arrivent par le réseau privé ou par un relais interne. */
    val surPlace: StateFlow<Set<String>> = _surPlace.asStateFlow()
    fun voisins(): List<Voisin> = _appareils.value.associate { it.id to it.nom }.let { noms -> clients.filter { it.local }.map { Voisin(it.appareil, noms[it.appareil].orEmpty(), it.profil, it.adresse, it.vu) } }
    private val _profils = MutableStateFlow(emptyMap<String, String>())
    /** Profil choisi sur chaque téléphone connecté. */
    val profils: StateFlow<Map<String, String>> = _profils.asStateFlow()
    private val _invitation = MutableStateFlow<Invitation?>(null)
    val invitation: StateFlow<Invitation?> = _invitation.asStateFlow()
    private var essais = 0
    override val appareil get() = ID
    @Volatile private var ecoute: (String, String) -> Unit = { _, _ -> }

    private val clients = CopyOnWriteArrayList<Client>()
    private val serveur = ServerSocket(port)
    val port: Int get() = serveur.localPort

    init {
        thread(name = "central", isDaemon = true) {
            while (!serveur.isClosed) {
                val prise = runCatching { serveur.accept() }.getOrNull() ?: break
                thread(name = "client", isDaemon = true) { recevoir(prise) }
            }
        }
    }

    fun inviter(): Invitation = synchronized(verrou) {
        essais = 0
        Invitation(Secret.code(), horloge() + DUREE_CODE).also { _invitation.value = it }
    }

    fun annulerInvitation() = synchronized(verrou) { _invitation.value = null }

    fun oublier(appareil: String) = synchronized(verrou) {
        enregistrer(_appareils.value.filter { it.id != appareil })
        clients.filter { it.appareil == appareil }.forEach { it.canal.fermer() }
    }

    override fun modifier(modif: Modif) { if (!arbitrer(modif, central = true, null, ID)) appliquer(modif) }

    /** Vrai si la demande relève d'un arbitre. Une demande illisible est abandonnée. */
    private fun arbitrer(modif: Modif, central: Boolean, profil: String?, appareil: String): Boolean = synchronized(verrou) {
        arbitres.find { modif.type in it.ordres }?.let { runCatching { it.trancher(this, central, profil, appareil, modif) }; return true }
        !central && arbitres.any { modif.type in it.proteges }
    }

    private fun appliquer(modif: Modif): Unit = synchronized(verrou) {
        val ancien = etat.value[modif.cle]
        // Les destinataires sont fixés à la création : une donnée privée ne s'ouvre pas ensuite à d'autres.
        val nouveau = (if (ancien == null) modif else modif.copy(champs = modif.champs - ENTRE)).appliquerA(ancien)
        // Une demande renvoyée après une coupure ne change rien : elle ne crée pas de nouvelle révision.
        if (nouveau == ancien) return@synchronized
        val doc = nouveau.copy(rev = ++rev)
        journal.ajouter(listOf(doc))
        etat.value = etat.value + (doc.cle to doc)
        clients.filter { doc.visiblePar(it.profil) }.forEach { it.file.add(Message.Lot(listOf(doc), rev)) }
        arbitres.forEach { runCatching { it.constater(this, doc) } }
    }

    override fun joindre(octets: ByteArray) = fichiers.ajouter(octets).also(::distribuer)

    /** L'écran central reçoit tous les fichiers sans les réclamer. */
    override fun demander(id: String) = Unit

    override fun reclamer(id: String, taille: Long, de: String): Unit = synchronized(verrou) {
        source = de
        paquets.vouloir(id, taille)?.let { d -> clients.find { it.appareil == de && it.version >= 11 }?.file?.add(d) }
    }

    override fun ecouter(recu: (String, String) -> Unit) { ecoute = recu }

    override fun direct(vers: String?, contenu: String) = relayer(Message.Direct(ID, vers, contenu))

    private fun relayer(m: Message.Direct): Boolean = synchronized(verrou) {
        val cibles = clients.filter { it.version >= 3 && it.appareil != m.de && (m.vers == null || it.appareil == m.vers) }
        cibles.forEach { it.file.add(m) }
        if (m.de != ID && (m.vers == null || m.vers == ID)) runCatching { ecoute(m.de, m.contenu) }
        cibles.isNotEmpty()
    }

    /** Un téléphone peut réclamer une photo avant que son auteur ait fini de l'envoyer : elle part dès son arrivée. */
    private fun distribuer(id: String) = clients.forEach { if (it.attendus.remove(id)) it.file.addAll(fichiers.pieces(id)) }

    override fun fermer() {
        serveur.close()
        clients.forEach { it.canal.fermer() }
        synchronized(verrou) { journal.fermer() }
    }

    private class Client(val appareil: String, val canal: Canal, val version: Int, val profil: String?, val local: Boolean, val adresse: String?, @Volatile var vu: Long) {
        val file = LinkedBlockingQueue<Message>()
        val attendus: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }

    private fun recevoir(prise: Socket) {
        var client: Client? = null
        try {
            prise.tcpNoDelay = true
            prise.soTimeout = SILENCE
            val bonjour = json.decodeFromString<Bonjour>(prise.lireClair())
            val alea = Secret.octets(16)
            val code = if (bonjour.invitation) codeValable() else null
            val cle = if (bonjour.invitation) code?.let { Secret.depuisCode(it, alea) }
            else _appareils.value.find { it.id == bonjour.appareil }?.let { Secret.lire(it.cle) }
            if (cle == null) {
                prise.ecrireClair(json.encodeToString(Reponse(refus = if (bonjour.invitation) "code" else "inconnu")))
                return
            }
            prise.ecrireClair(json.encodeToString(Reponse(Secret.texte(alea))))
            val canal = Canal(prise, cle, Secret.lire(bonjour.alea), alea, central = true)
            if (bonjour.invitation) {
                val m = try { canal.lire() } catch (e: CleRefusee) { mauvaisCode(); return } as? Message.Inscription ?: return
                synchronized(verrou) {
                    if (_invitation.value?.code != code) return
                    _invitation.value = null
                    enregistrer(_appareils.value.filter { it.id != bonjour.appareil } + Appareil(bonjour.appareil, m.nom, m.cle))
                }
            }
            canal.envoyer(Message.Accueil(foyer, version))
            val depuis = canal.lire() as? Message.Depuis ?: return
            client = Client(bonjour.appareil, canal, depuis.version, depuis.profil, prise.inetAddress.run { isSiteLocalAddress || isLinkLocalAddress }, prise.inetAddress.hostAddress, horloge())
            synchronized(verrou) {
                // Un appareil oublié pendant l'échange ne doit pas s'abonner.
                if (_appareils.value.none { it.id == client.appareil }) return
                val complet = depuis.foyer != foyer || depuis.rev > rev
                val lot = etat.value.values.filter { (complet || it.rev > depuis.rev) && it.visiblePar(depuis.profil) }.sortedBy { it.rev }
                client.file.add(Message.Lot(lot, rev, complet))
                clients.add(client)
                if (client.appareil == source && client.version >= 11) paquets.demande()?.let(client.file::add)
                presents()
            }
            thread(name = "envoi", isDaemon = true) {
                // L'écran central, sur secteur, donne le rythme : un téléphone endormi n'est réveillé que par ce qu'il reçoit.
                runCatching { while (true) canal.envoyer(client.file.poll(RYTHME, TimeUnit.SECONDS) ?: Message.Signe) }
                canal.fermer()
            }
            val reception = Reception(fichiers)
            while (true) when (val m = canal.lire().also { client.vu = horloge() }) {
                is Message.Envoi -> { if (!arbitrer(m.modif, central = false, client.profil, client.appareil) && etat.value[m.modif.cle]?.visiblePar(client.profil) != false) appliquer(m.modif); client.file.add(Message.Recu(m.modif.op)) }
                is Message.Piece -> reception.recevoir(m)?.let { client.file.add(Message.FichierRecu(it)); distribuer(it) }
                // L'écran central inscrit lui-même l'origine : un appareil ne peut pas se faire passer pour un autre.
                is Message.Direct -> relayer(m.copy(de = client.appareil))
                is Message.DemandePaquet -> client.file.add(paquets.piece(m))
                is Message.Paquet -> if (client.appareil == source) paquets.recevoir(m)?.let(client.file::add)
                is Message.Demande -> if (Fichiers.valide(m.id)) { client.attendus.add(m.id); if (fichiers.lire(m.id) != null) distribuer(m.id) }
                else -> Unit
            }
        } catch (_: Exception) {
            // Téléphone parti ou message illisible : la connexion se ferme, les données restent intactes.
        } finally {
            client?.let { clients.remove(it); presents() }
            runCatching { prise.close() }
        }
    }

    private fun presents() {
        _connectes.value = clients.map { it.appareil }.toSet()
        _profils.value = clients.mapNotNull { k -> k.profil?.let { k.appareil to it } }.toMap()
        _surPlace.value = clients.filter { it.local }.map { it.appareil }.toSet()
    }

    private fun codeValable() = synchronized(verrou) {
        _invitation.value?.takeIf { it.expire > horloge() }?.code.also { if (it == null) _invitation.value = null }
    }

    private fun mauvaisCode() = synchronized(verrou) { if (++essais >= 5) _invitation.value = null }

    private fun enregistrer(liste: List<Appareil>) {
        fichierAppareils.ecrireSansRisque(json.encodeToString(liste))
        _appareils.value = liste
    }

    companion object {
        const val PORT = 47810
        const val ID = "central"
        /** 2 : photos et sons. 3 : passages directs, pour les appels. 4 : données privées. 5 : bataille navale arbitrée. 6 : territoires et bombe. 7 : alarme. 8 : Chessy Zombies. 9 : ses talents. 10 : ses expéditions et Mme Picazombie. 11 : mises à jour de l'application. 12 : combats à plusieurs et bourse commune de Chessy Zombies. 13 : serrure. */
        internal const val VERSION = 13
        const val DUREE_CODE = 10 * 60_000L
        internal const val SILENCE = 130_000
        private const val RYTHME = 50L
    }
}
