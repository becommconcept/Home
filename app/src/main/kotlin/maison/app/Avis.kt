package maison.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import maison.app.jeux.chessy.ChessyApp
import maison.app.jeux.chessy.attend
import maison.app.jeux.commun.JEUX
import maison.app.jeux.commun.JeuApp
import maison.app.modules.ArriveesApp
import maison.app.modules.EchecsApp
import maison.app.modules.MessagesApp
import maison.app.modules.TachesApp
import maison.app.modules.minutes
import maison.jeux.chessy.Chessy
import maison.jeux.chessy.EtatEchange
import maison.jeux.chessy.Parties
import maison.jeux.commun.Etape
import maison.jeux.commun.Seance
import maison.jeux.commun.Votes
import maison.regles.Alertes
import maison.regles.Pauses
import maison.regles.Arrivees
import maison.regles.Conversation
import maison.regles.Echecs
import maison.regles.ReglageAvis
import maison.regles.Retours
import maison.regles.SuiviMessages
import maison.regles.Taches
import maison.socle.Cle
import maison.socle.Lien
import maison.socle.Noeud
import maison.socle.Role
import maison.socle.Telephone
import maison.socle.json

/** Notifications d'un téléphone : chaque message et chaque problème une seule fois, dès son arrivée ; les tâches du jour à leur heure, puis par un rappel régulier. */
class Avis(private val app: Maison, private val horloge: () -> Long = System::currentTimeMillis) {
    private val prefs = app.getSharedPreferences("avis", Context.MODE_PRIVATE)
    private val systeme = app.getSystemService(NotificationManager::class.java)

    private val _reglage = MutableStateFlow(lire("reglage") ?: ReglageAvis())
    val reglage: StateFlow<ReglageAvis> = _reglage.asStateFlow()
    private var suivi = lire<SuiviMessages>("suivi") ?: SuiviMessages()
    private var suiviAlertes = lire<SuiviMessages>("alertes") ?: SuiviMessages()
    private var dernierRappel = prefs.getLong("rappel", 0)

    private val _aOuvrir = MutableStateFlow<String?>(null)
    val aOuvrir: StateFlow<String?> = _aOuvrir.asStateFlow()
    private val _nonLus = MutableStateFlow(emptyMap<String, Int>())
    /** Nombre de messages non lus par conversation. */
    val nonLus: StateFlow<Map<String, Int>> = _nonLus.asStateFlow()
    private var page: String? = null
    private var devant = false

    private var telephone: Noeud? = null
    private var lien: StateFlow<Lien>? = null
    private var ecoute: Job? = null

    init {
        fun canal(id: String, nom: String, importance: Int) = systeme.createNotificationChannel(NotificationChannel(id, nom, importance))
        canal(MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH)
        canal(ALERTES, "Problèmes sur un appareil", NotificationManager.IMPORTANCE_HIGH)
        canal(RAPPELS, "Rappels", NotificationManager.IMPORTANCE_DEFAULT)
        canal(DISCRET, "Pendant les heures de silence", NotificationManager.IMPORTANCE_LOW)
    }

    fun suivre(t: Telephone) = suivre(t, t.lien)

    internal fun suivre(n: Noeud, l: StateFlow<Lien>) {
        // Les notifications déjà affichées restent : Android peut relancer l'application à tout moment.
        ecoute?.cancel()
        telephone = n
        lien = l
        ecoute = CoroutineScope(Dispatchers.Main).launch {
            combine(n.docs, l, app.moi, app.modulesCoupes, _reglage) { _, _, _, _, _ -> }.collect { examiner() }
        }
    }

    fun arreter() {
        ecoute?.cancel()
        telephone = null
        systeme.cancelAll()
        alarmes().cancel(reveil())
    }

    /** Un autre profil repart de zéro : l'historique ne doit pas être annoncé comme nouveau. */
    fun oublier() { retenir(SuiviMessages()) }

    fun regler(r: ReglageAvis) { prefs.edit().putString("reglage", json.encodeToString(r)).apply(); _reglage.value = r }

    fun voir(id: String) { page = id; _aOuvrir.value = null; examiner() }

    fun affichee(oui: Boolean) { devant = oui; examiner() }

    fun ouvrir(id: String) { _aOuvrir.value = id }

    /** À appeler sur le fil principal. Sans effet s'il n'y a rien de nouveau. */
    fun examiner() {
        val n = telephone ?: return
        val moi = app.moi.value ?: return
        val maintenant = horloge()
        val zone = ZoneId.systemDefault()
        val r = _reglage.value
        val x = Contexte(n, n.docs.value, Role.TELEPHONE, moi, Instant.ofEpochMilli(maintenant).atZone(zone).toLocalDate(), maintenant)
        val modules = modulesPour(Role.TELEPHONE, app.modulesCoupes.value)

        val recus = if (MessagesApp in modules) SuiviMessages.recus(x.docs, moi) else emptyList()
        if (suivi.vierge) {
            // Tant que la première copie n'est pas arrivée, l'historique est inconnu.
            if (lien?.value != Lien.CONNECTE) return
            retenir(suivi.toutLu(recus))
            rappele(maintenant)
        }
        val nouveaux = suivi.nouveaux(recus)
        val ouverte = page?.takeIf { devant && it.startsWith("${MessagesApp.module.id}/") }?.substringAfter('/')
        retenir(suivi.lire(recus, recus.filter { Conversation.de(it, moi) == ouverte }))
        val nonLus = suivi.nonLus(recus)
        val parConversation = nonLus.groupingBy { Conversation.de(it, moi) }.eachCount()
        _nonLus.value = parConversation
        if (nonLus.isEmpty()) systeme.cancel(ID_MESSAGES)
        else if (nouveaux.isNotEmpty() && r.messages) {
            val lignes = nonLus.map { MessagesApp.ligne(x, it) }
            notifier(
                ID_MESSAGES, if (r.enSilence(maintenant, zone)) DISCRET else MESSAGES, parConversation.keys.singleOrNull()?.let { "${MessagesApp.module.id}/$it" } ?: MessagesApp.module.id,
                if (lignes.size == 1) "Nouveau message" else "${lignes.size} messages non lus", lignes,
            )
        }
        alerter(x, r, maintenant, zone)
        suggerer(x, r, maintenant, zone)
        if (EchecsApp in modules) inviterAJouer(x, r, maintenant, zone)
        JEUX.forEachIndexed { i, j -> if (j in modules) appelerAuJeu(x, j, ID_NAVAL + i, r, maintenant, zone) }

        demanderVote(x, modules, r, maintenant, zone)
        if (ChessyApp in modules) annoncerEchanges(x, r, maintenant, zone)
        val coffre = if (ChessyApp in modules) annoncerCoffre(x, r, maintenant, zone) else null

        if (ChessyApp in modules) annoncerInvitation(x, r, maintenant, zone)
        if (TachesApp in modules) annoncerValidation(x, r, maintenant, zone)

        val rappels = TachesApp in modules && r.rappel > 0
        val attente = if (rappels) Taches.aFaire(x.docs, x.aujourdhui, x.minutes, moi) else emptyList()
        rappeler(x, attente, r, maintenant, zone)
        val annonce = (if (rappels) Taches.plusTard(x.docs, x.aujourdhui, x.minutes, moi).minOrNull() else null)?.let { x.aujourdhui.atTime(it / 60, it % 60).atZone(zone).toInstant().toEpochMilli() }
        programmer(attente.isNotEmpty(), listOfNotNull(annonce, coffre, Pauses.prochaine(x.docs, maintenant)).minOrNull(), r, maintenant)
    }

    private fun alerter(x: Contexte, r: ReglageAvis, maintenant: Long, zone: ZoneId) {
        // En pause, une alerte est comme oubliée : toujours présente à la fin, elle prévient de nouveau.
        val actives = Alertes.visibles(x.docs, maintenant)
        val nouvelles = suiviAlertes.nouveaux(actives)
        suiviAlertes = suiviAlertes.signaler(actives)
        prefs.edit().putString("alertes", json.encodeToString(suiviAlertes)).apply()
        systeme.activeNotifications.filter { it.id == ID_ALERTE && actives.none { a -> a.id == it.tag } }.forEach { systeme.cancel(it.tag, ID_ALERTE) }
        if (r.alertes) nouvelles.forEach { a ->
            val canal = if (r.enSilence(maintenant, zone) && !a.oui("grave")) DISCRET else ALERTES
            notifier(ID_ALERTE, canal, ACCUEIL, "Problème sur un appareil", listOf(a.texte("texte")), etiquette = a.id)
        }
    }

    /** Retour plus tardif suggéré : une seule notification, avec la réponse à portée de doigt. */
    private fun suggerer(x: Contexte, r: ReglageAvis, maintenant: Long, zone: ZoneId) {
        val moi = x.moi ?: return
        val s = Retours.suggestion(x.docs, moi, maintenant, zone)
        if (s == null) { systeme.cancel(ID_RETOUR); return }
        val cle = "${x.aujourdhui} ${s.heure}"
        if (prefs.getString("retour", null) == cle) return
        prefs.edit().putString("retour", cle).apply()
        if (devant && page == ArriveesApp.module.id) return
        notifier(
            ID_RETOUR, if (r.enSilence(maintenant, zone)) DISCRET else RAPPELS, ArriveesApp.module.id, "Rentrer plutôt à ${Arrivees.texte(s.heure)} ?",
            listOf("« ${s.motif} » finit à ${Arrivees.texte(s.fin)}."), actions = listOf("Non merci" to REFUSER, "Accepter" to ACCEPTER),
        )
    }

    /** À la personne de jouer : une seule notification par coup reçu. */
    private fun inviterAJouer(x: Contexte, r: ReglageAvis, maintenant: Long, zone: ZoneId) {
        val attendues = Echecs.aJouer(x.docs, x.moi ?: return)
        val cles = attendues.map { "${it.doc.id} ${it.coups.size}" }.toSet()
        val connues = prefs.getStringSet("echecs", emptySet()).orEmpty()
        if (cles == connues) return
        prefs.edit().putStringSet("echecs", cles).apply()
        val neuves = attendues.filter { "${it.doc.id} ${it.coups.size}" !in connues && maintenant - it.doc.nombre("quand") < 86_400_000L }
        if (cles.isEmpty()) systeme.cancel(ID_ECHECS)
        if (neuves.isEmpty() || !r.messages || devant && page == EchecsApp.module.id) return
        val p = neuves.first(); val autre = x.nom(if (p.blancs == x.moi) p.noirs else p.blancs)
        notifier(
            ID_ECHECS, if (r.enSilence(maintenant, zone)) DISCRET else RAPPELS, EchecsApp.module.id, "Échecs : à vous de jouer",
            listOf(if (p.coups.isEmpty()) "$autre vous propose une partie." else "$autre a joué ${p.notation().last()}."),
        )
    }

    /** Jeux à plusieurs : une notification par partie à rejoindre, puis une par tour où cette personne doit jouer. */
    private fun <P : Seance> appelerAuJeu(x: Contexte, j: JeuApp<P>, avis: Int, r: ReglageAvis, maintenant: Long, zone: ZoneId) {
        val moi = x.moi ?: return
        val attendues = j.jeu.parties(x.docs).mapNotNull { p ->
            if (p.etape == Etape.SALON && moi !in p.inscrits && maintenant - p.quand < 3_600_000L) Triple("${p.id} salon", p, p.createur?.let { "${x.nom(it)} vous propose une partie." } ?: "Une partie s’ouvre sur l’écran central.")
            else if (p.joue(moi)) j.appel(x, p, moi)?.let { (cle, texte) -> Triple("${p.id} $cle", p, texte) } else null
        }
        val cles = attendues.map { it.first }.toSet()
        val connues = prefs.getStringSet(j.module.id, emptySet()).orEmpty()
        if (cles == connues) return
        prefs.edit().putStringSet(j.module.id, cles).apply()
        if (cles.isEmpty()) systeme.cancel(avis)
        val (_, p, texte) = attendues.firstOrNull { it.first !in connues } ?: return
        // La liste des parties est commune : un jeu peut être ouvert depuis la page d'un autre.
        if (!r.messages || devant && JEUX.any { it.module.id == page?.substringBefore('/') }) return
        notifier(avis, if (r.enSilence(maintenant, zone)) DISCRET else RAPPELS, "${j.module.id}/${p.id}", "${j.module.nom} ${p.code}", listOf(texte))
    }

    /** Une partie en cours a été recommencée : une seule notification par vote, qui part une fois le vote clos ou la réponse donnée. */
    private fun demanderVote(x: Contexte, modules: List<ModuleApp>, r: ReglageAvis, maintenant: Long, zone: ZoneId) {
        val attendus = Votes.ouverts(x.docs, maintenant).filter { v -> v.attend(x.moi) && modules.any { it.module.id == v.jeu } }
        val cles = attendus.map { it.id }.toSet(); val connus = prefs.getStringSet("votes", emptySet()).orEmpty()
        if (cles == connus) return
        prefs.edit().putStringSet("votes", cles).apply()
        if (cles.isEmpty()) systeme.cancel(ID_VOTE)
        val v = attendus.firstOrNull { it.id !in connus } ?: return
        if (!r.messages || devant && (page == PAGE_JEUX || JEUX.any { it.module.id == page?.substringBefore('/') })) return
        notifier(ID_VOTE, if (r.enSilence(maintenant, zone)) DISCRET else RAPPELS, v.jeu, "Une défaite pour ${x.nom(v.auteur)} ?", listOf("${x.nom(v.auteur)} a recommencé la partie ${v.code}. À vous de voter."))
    }

    /** Échanges de Chessy Zombies : une notification par échange proposé à cette personne, puis une quand le sien a sa réponse. */
    private fun annoncerEchanges(x: Contexte, r: ReglageAvis, maintenant: Long, zone: ZoneId) {
        val attendus = Chessy.echanges(x.docs).filterValues { it.attend(x.moi) || it.de == x.moi && it.etat != EtatEchange.PROPOSE }
        val cles = attendus.map { "${it.key} ${it.value.etat}" }.toSet(); val connus = prefs.getStringSet("echanges", emptySet()).orEmpty()
        if (cles == connus) return
        prefs.edit().putStringSet("echanges", cles).apply()
        if (cles.isEmpty()) systeme.cancel(ID_ECHANGE)
        val e = attendus.entries.firstOrNull { "${it.key} ${it.value.etat}" !in connus }?.value ?: return
        if (!r.messages || devant && page?.substringBefore('/') == ChessyApp.module.id) return
        val texte = when (e.etat) { EtatEchange.PROPOSE -> "${x.nom(e.de)} vous ${if (e.demande == null) "offre un objet" else "propose un échange"}."; EtatEchange.ACCEPTE -> "${x.nom(e.pour)} a accepté votre ${if (e.demande == null) "cadeau" else "échange"}."; EtatEchange.REFUSE -> "${x.nom(e.pour)} a refusé votre ${if (e.demande == null) "cadeau" else "échange"}." }
        notifier(ID_ECHANGE, if (r.enSilence(maintenant, zone)) DISCRET else RAPPELS, "${ChessyApp.module.id}/${ChessyApp.ECHANGE}", "Échange dans Chessy Zombies", listOf(texte))
    }

    /** Retour d'expédition : une seule notification. Rend l'heure du retour tant que le héros est dehors. */
    private fun annoncerCoffre(x: Contexte, r: ReglageAvis, maintenant: Long, zone: ZoneId): Long? {
        val fin = Chessy.heros(x.docs)[x.moi]?.expedition?.fin
        if (fin == null) { systeme.cancel(ID_COFFRE); return null }
        if (maintenant < fin) return fin
        if (prefs.getLong("coffre", 0) == fin) return null
        prefs.edit().putLong("coffre", fin).apply()
        if (r.messages && !(devant && page?.substringBefore('/') == ChessyApp.module.id)) notifier(ID_COFFRE, if (r.enSilence(maintenant, zone)) DISCRET else RAPPELS, ChessyApp.module.id, "Votre héros est de retour", listOf("Il rapporte un coffre à ouvrir."))
        return null
    }

    /** Combat de Chessy Zombies à plusieurs : une notification par invitation. */
    private fun annoncerInvitation(x: Contexte, r: ReglageAvis, maintenant: Long, zone: ZoneId) {
        val recues = Parties.invitations(x.docs, x.moi, maintenant); val connues = prefs.getStringSet("invitations", emptySet()).orEmpty()
        if (recues.isEmpty()) systeme.cancel(ID_INVITATION)
        if (recues.keys == connues) return
        prefs.edit().putStringSet("invitations", recues.keys.toSet()).apply()
        val p = recues.entries.firstOrNull { it.key !in connues }?.value ?: return
        if (!r.messages || devant && page?.substringBefore('/') == ChessyApp.module.id) return
        notifier(ID_INVITATION, if (r.enSilence(maintenant, zone)) DISCRET else RAPPELS, ChessyApp.module.id, "${x.nom(p.hote)} vous invite à jouer", listOf("Chessy Zombies : ${p.genre.nom}."))
    }

    /** Une tâche faite attend un administrateur : une notification par tâche, sur son téléphone. */
    private fun annoncerValidation(x: Contexte, r: ReglageAvis, maintenant: Long, zone: ZoneId) {
        val attente = if (x.configure) Taches.aValider(x.docs).filter { it.texte("qui") != x.moi } else emptyList()
        val cles = attente.map { "${it.id} ${it.texte("aValider")} ${it.texte("faitLe")}" }.toSet(); val connues = prefs.getStringSet("validations", emptySet()).orEmpty()
        if (cles.isEmpty()) systeme.cancel(ID_VALIDATION)
        if (cles == connues) return
        prefs.edit().putStringSet("validations", cles).apply()
        if (cles.none { it !in connues } || !r.messages || devant && page?.substringBefore('/') == TachesApp.module.id) return
        notifier(ID_VALIDATION, if (r.enSilence(maintenant, zone)) DISCRET else RAPPELS, TachesApp.module.id, if (attente.size == 1) "Tâche à valider" else "${attente.size} tâches à valider", attente.map { t -> "${t.texte("nom")}${t.texte("qui").takeIf { it.isNotEmpty() }?.let { " (${x.nom(it)})" }.orEmpty()}" })
    }

    fun repondre(action: String) {
        val n = telephone ?: return
        val moi = app.moi.value ?: return
        if (action.startsWith(FAIT) || action.startsWith(PLUS_TARD)) return repondreTache(n, action)
        val s = Retours.suggestion(n.docs.value, moi, horloge(), ZoneId.systemDefault())
        if (s != null) Retours.repondre(n, moi, n.docs.value[Cle("profil", moi)]?.texte("nom").orEmpty(), s, action == ACCEPTER, horloge(), ZoneId.systemDefault())
        systeme.cancel(ID_RETOUR)
    }

    private fun repondreTache(n: Noeud, action: String) {
        val id = action.substringAfter('/')
        val t = Instant.ofEpochMilli(horloge()).atZone(ZoneId.systemDefault())
        val date = t.toLocalDate()
        val minutes = t.hour * 60 + t.minute
        // Déjà faite sur un autre appareil : la notification ne coche pas la fois suivante.
        n.docs.value[Cle(Taches.TYPE, id)]?.takeIf { !it.supprime }?.let { Taches.ouverte(n.docs.value, it, date, minutes) }?.let { fois ->
            if (action.startsWith(FAIT)) Taches.faire(n, fois.tache, date, minutes, true)
            else Taches.dansUneHeure(fois.tache, fois.date, date, minutes)?.let { Taches.reporter(n, fois.tache, fois.date, date, it) }
        }
        systeme.cancel(id, ID_RAPPEL)
    }

    /** Une notification par tâche : à son heure d'affichage si elle en a une, puis à chaque rappel jusqu'à ce qu'elle soit faite. */
    private fun rappeler(x: Contexte, attente: List<Taches.Fois>, r: ReglageAvis, maintenant: Long, zone: ZoneId) {
        systeme.activeNotifications.filter { it.id == ID_RAPPEL && attente.none { f -> f.tache.id == it.tag } }.forEach { systeme.cancel(it.tag, ID_RAPPEL) }
        if (r.enSilence(maintenant, zone)) return
        fun cle(f: Taches.Fois) = "${f.tache.id} ${f.date} ${f.heure}"
        val aHeure = attente.filter { it.heure > 0 }
        val connues = prefs.getStringSet("taches", emptySet()).orEmpty()
        val cles = aHeure.map(::cle).toSet()
        if (cles != connues) prefs.edit().putStringSet("taches", cles).apply()
        if (devant || attente.isEmpty()) return
        val rappel = r.rappelDu(dernierRappel, maintenant, zone)
        (if (rappel) attente else aHeure.filter { cle(it) !in connues }).forEachIndexed { i, f ->
            val t = f.tache
            val actions = listOfNotNull("C’est fait" to "$FAIT${t.id}", if (Taches.reglee(t) && !x.configure) null else Taches.dansUneHeure(t, f.date, x.aujourdhui, x.minutes)?.let { "Dans 1 heure" to "$PLUS_TARD${t.id}" })
            // Une seule sonnerie, même pour plusieurs tâches.
            notifier(ID_RAPPEL, if (i == 0) RAPPELS else DISCRET, TachesApp.module.id, "Tâche à faire", listOf(t.texte("nom")), etiquette = t.id, actions = actions)
        }
        if (rappel) rappele(maintenant)
    }

    private fun notifier(id: Int, canal: String, page: String, titre: String, lignes: List<String>, etiquette: String? = null, actions: List<Pair<String, String>> = emptyList()) {
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        val ouvrir = PendingIntent.getActivity(
            app, id, Intent(app, Principale::class.java).putExtra(PAGE, page), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val style = NotificationCompat.InboxStyle().also { s -> lignes.takeLast(6).forEach(s::addLine) }
        // Sans ce court maintien, le téléphone peut se rendormir avant l'affichage.
        app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maison:avis").acquire(3_000)
        systeme.notify(
            etiquette, id,
            NotificationCompat.Builder(app, canal)
                .setSmallIcon(R.drawable.ic_maison)
                .setContentTitle(titre)
                .setContentText(if (canal == RAPPELS) lignes.joinToString() else lignes.last())
                .setStyle(if (lignes.size == 1) NotificationCompat.BigTextStyle().bigText(lignes[0]) else style)
                .setCategory(if (canal == RAPPELS) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_MESSAGE)
                .setContentIntent(ouvrir)
                .setAutoCancel(true)
                .apply {
                    actions.forEach { (nom, action) ->
                        addAction(0, nom, PendingIntent.getBroadcast(app, action.hashCode(), Intent(app, ReponseRetour::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE))
                    }
                }
                .build(),
        )
    }

    /** Réveil au plus tard dans un quart d'heure : il vérifie la liaison et déclenche le rappel s'il est dû. */
    private fun programmer(attente: Boolean, annonce: Long?, r: ReglageAvis, maintenant: Long) {
        val liaison = maintenant + 15 * 60_000L
        val rappel = dernierRappel + r.rappel * 60_000L
        val quand = listOfNotNull(liaison, rappel.takeIf { attente && it > maintenant }, annonce?.takeIf { it > maintenant }).min()
        alarmes().setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quand, reveil())
    }

    private fun alarmes() = app.getSystemService(AlarmManager::class.java)
    private fun reveil() = PendingIntent.getBroadcast(app, 0, Intent(app, Reveil::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun rappele(quand: Long) { dernierRappel = quand; prefs.edit().putLong("rappel", quand).apply() }

    private fun retenir(s: SuiviMessages) {
        if (s == suivi) return
        suivi = s
        prefs.edit().putString("suivi", json.encodeToString(s)).apply()
    }

    private inline fun <reified T> lire(nom: String): T? =
        prefs.getString(nom, null)?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() }

    companion object {
        const val PAGE = "page"
        internal const val ID_MESSAGES = 10
        internal const val ID_RAPPEL = 11
        internal const val ID_ALERTE = 12
        internal const val ID_RETOUR = 13
        internal const val ID_ECHECS = 14
        /** Premier d'une suite : un numéro par jeu, dans l'ordre de `JEUX`. */
        internal const val ID_NAVAL = 15
        /** Laisse de la place à d'autres jeux après `ID_NAVAL`. */
        internal const val ID_VOTE = 30
        internal const val ID_ECHANGE = 31
        internal const val ID_COFFRE = 32
        internal const val ID_INVITATION = 33
        internal const val ID_VALIDATION = 34
        internal const val ACCEPTER = "accepter"
        internal const val REFUSER = "refuser"
        internal const val FAIT = "fait/"
        internal const val PLUS_TARD = "plus-tard/"
        internal const val ALERTES = "alertes"
        internal const val MESSAGES = "messages"
        internal const val RAPPELS = "rappels"
        internal const val DISCRET = "discret"
    }
}

class ReponseRetour : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { c.maison.avis.repondre(i.action.orEmpty()) }
}
