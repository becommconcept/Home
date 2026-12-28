package maison.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import maison.app.modules.AlarmeApp
import maison.regles.Alarme
import maison.regles.ModeAlarme
import maison.regles.OrdreAlarme
import maison.regles.PhaseAlarme
import maison.socle.Doc
import maison.socle.Lien
import maison.socle.Noeud

/** Notifications de l'alarme sur un téléphone. Elles ignorent les heures de silence, et la sirène sonne comme un réveil. */
class AvisAlarme(private val app: Maison, private val horloge: () -> Long = System::currentTimeMillis) {
    private val systeme = app.getSystemService(NotificationManager::class.java)
    private val prefs = app.getSharedPreferences("alarme", Context.MODE_PRIVATE)
    private var noeud: Noeud? = null
    private var lien: StateFlow<Lien>? = null
    private var ecoute: Job? = null

    init {
        fun canal(id: String, nom: String, son: Int, usage: Int, vibration: LongArray) = NotificationChannel(id, nom, NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(RingtoneManager.getActualDefaultRingtoneUri(app, son) ?: RingtoneManager.getDefaultUri(son), AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true); vibrationPattern = vibration; lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        systeme.createNotificationChannels(
            listOf(
                canal(SIRENE, "Alarme : intrusion", RingtoneManager.TYPE_ALARM, AudioAttributes.USAGE_ALARM, longArrayOf(0, 900, 300, 900, 300, 900)),
                canal(INDICE, "Alarme : premier indice", RingtoneManager.TYPE_NOTIFICATION, AudioAttributes.USAGE_ALARM, longArrayOf(0, 500, 200, 500)),
                NotificationChannel(INFO, "Alarme : propositions et état", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    fun suivre(n: Noeud, l: StateFlow<Lien>) {
        ecoute?.cancel()
        noeud = n; lien = l
        ecoute = CoroutineScope(Dispatchers.Main).launch {
            launch { while (isActive) { delay(60_000); examiner() } }
            // Un film effacé de la maison l'est aussi de ce téléphone, sans attendre un redémarrage.
            launch(Dispatchers.IO) { while (isActive) { runCatching { n.fichiers.nettoyer(n.docs.value.values, horloge()) }; delay(3_600_000) } }
            combine(n.docs, l, app.moi, app.modulesCoupes, n.fichiers.presents) { _, _, _, _, _ -> }.collect { examiner() }
        }
    }

    fun arreter() {
        ecoute?.cancel(); noeud = null
        systeme.activeNotifications.filter { it.id in listOf(ID, ID_INFO, ID_LIEN) }.forEach { systeme.cancel(it.tag, it.id) }
    }

    /** À appeler sur le fil principal. */
    fun examiner() {
        val n = noeud ?: return
        if (app.moi.value == null || AlarmeApp.module.id in app.modulesCoupes.value) return
        val docs = n.docs.value; val e = Alarme.etat(docs); val maintenant = horloge()
        val incidents = Alarme.incidents(docs)
        // Copie immédiate sur chaque téléphone : l'écran central peut être emporté.
        incidents.forEach { i -> (listOf(i.texte("image")) + Alarme.films(i)).filter { it.isNotEmpty() }.forEach(n::demander) }

        val vus = prefs.getStringSet("vus", null).orEmpty()
        val cles = incidents.flatMap { i -> listOfNotNull(i.id, "${i.id} image".takeIf { _ -> n.fichiers.lire(i.texte("image")) != null }, "${i.id} sirene".takeIf { _ -> i.oui("sirene") }) }.toSet()
        incidents.filter { maintenant - it.nombre("quand") < 3_600_000L }.forEach { i ->
            val sonne = e.phase == PhaseAlarme.SIRENE && e.incident == i.id
            val neuves = cles.filter { it.startsWith(i.id) && it !in vus }
            val affichee = systeme.activeNotifications.find { it.id == ID && it.tag == i.id }
            val insiste = affichee != null && affichee.notification.flags and Notification.FLAG_INSISTENT != 0
            when {
                neuves.any { it == i.id } || neuves.any { it.endsWith(" sirene") } -> annoncer(n, i, sonne, muet = false)
                // L'image arrive après l'annonce, et la sirène finit par se taire : la notification change sans refaire de bruit.
                affichee != null && !sonne && (neuves.isNotEmpty() || insiste) -> annoncer(n, i, false, muet = true)
            }
        }
        if (cles != vus) prefs.edit().putStringSet("vus", cles).apply()
        if (!e.active) systeme.activeNotifications.filter { it.id == ID }.forEach { systeme.cancel(it.tag, ID) }
        proposer(e.aProposer, e.proposee)
        surveillerLien(e.veille && e.mode == ModeAlarme.ABSENCE, maintenant)
    }

    private fun annoncer(n: Noeud, i: Doc, sonne: Boolean, muet: Boolean) {
        val indices = Alarme.indicesDe(i).joinToString(". ") { it.nom }.ifEmpty { "Sirène déclenchée depuis un téléphone" }
        val image = n.fichiers.lire(i.texte("image"))?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }
        val titre = when { sonne -> "Alarme : la sirène sonne"; i.oui("essai") && !i.oui("sirene") -> "Alarme en mode silencieux : un indice"; else -> "Alarme : un indice dans la maison" }
        val b = NotificationCompat.Builder(app, if (sonne) SIRENE else INDICE)
            .setSmallIcon(R.drawable.ic_alarme).setContentTitle(titre).setContentText(indices)
            .setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_MAX).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(i.nombre("quand")).setShowWhen(true).setOnlyAlertOnce(muet).setSilent(muet).setAutoCancel(!sonne)
            .setContentIntent(ouvrir("${AlarmeApp.module.id}/${i.id}", ID))
            .addAction(geste("C’est moi, couper", COUPER))
        if (sonne) b.addAction(geste("Arrêter la sirène", TAIRE)).setFullScreenIntent(ouvrir("${AlarmeApp.module.id}/${i.id}", ID), true) else b.addAction(geste("Lancer la sirène", SONNER))
        if (image != null) b.setLargeIcon(image).setStyle(NotificationCompat.BigPictureStyle().bigPicture(image).setSummaryText(indices))
        val avis = b.build()
        if (sonne) avis.flags = avis.flags or Notification.FLAG_INSISTENT
        poser(i.id, ID, avis)
    }

    private fun proposer(oui: Boolean, quand: Long) {
        if (!oui) return systeme.cancel(ID_INFO)
        if (prefs.getLong("proposee", 0) == quand) return
        prefs.edit().putLong("proposee", quand).apply()
        poser(null, ID_INFO, NotificationCompat.Builder(app, INFO).setSmallIcon(R.drawable.ic_alarme).setContentTitle("Plus personne à la maison ?").setContentText("Aucun téléphone n’est sur le Wi-Fi depuis cinq minutes.")
            .setContentIntent(ouvrir(AlarmeApp.module.id, ID_INFO)).setAutoCancel(true).addAction(geste("Activer l’alarme", ACTIVER)).build())
    }

    /** Box coupée, courant coupé ou écran central emporté : vu d'ici, la maison ne répond plus. Seulement si ce téléphone a bien Internet. */
    private fun surveillerLien(veille: Boolean, maintenant: Long) {
        if (!veille || lien?.value == Lien.CONNECTE || !enLigne()) {
            if (prefs.contains("perdue")) prefs.edit().remove("perdue").remove("perdueDite").apply()
            return systeme.cancel(ID_LIEN)
        }
        val depuis = prefs.getLong("perdue", 0)
        if (depuis == 0L) prefs.edit().putLong("perdue", maintenant).apply()
        else if (maintenant - depuis >= SANS_REPONSE && !prefs.getBoolean("perdueDite", false)) {
            prefs.edit().putBoolean("perdueDite", true).apply()
            poser(null, ID_LIEN, NotificationCompat.Builder(app, INDICE).setSmallIcon(R.drawable.ic_alarme).setContentTitle("La maison ne répond plus").setContentText("L’alarme est active, mais l’écran central est injoignable : courant, box ou écran coupé.")
                .setStyle(NotificationCompat.BigTextStyle().bigText("L’alarme est active, mais l’écran central est injoignable depuis plusieurs minutes. Le courant, la box ou l’écran peuvent être coupés.")).setContentIntent(ouvrir(AlarmeApp.module.id, ID_LIEN)).setAutoCancel(true).build())
        }
    }

    internal var enLigne: () -> Boolean = { app.getSystemService(ConnectivityManager::class.java).run { getNetworkCapabilities(activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true } }

    private fun poser(etiquette: String?, id: Int, avis: Notification) {
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maison:alarme").acquire(20_000)
        systeme.notify(etiquette, id, avis)
    }

    fun repondre(action: String) {
        val n = noeud ?: return
        val o = when (action) { COUPER -> OrdreAlarme.Couper(); TAIRE -> OrdreAlarme.Taire; SONNER -> OrdreAlarme.Sirene; ACTIVER -> OrdreAlarme.Activer(ModeAlarme.ABSENCE); else -> return }
        Alarme.demander(n, o, horloge())
    }

    private fun ouvrir(page: String, code: Int) = PendingIntent.getActivity(app, code + page.hashCode(), Intent(app, Principale::class.java).putExtra(Avis.PAGE, page), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Un téléphone trouvé ou volé, écran verrouillé, ne commande pas l'alarme : Android demande d'abord à le déverrouiller, à partir d'Android 12. */
    private fun geste(texte: String, action: String) = NotificationCompat.Action.Builder(0, texte, PendingIntent.getBroadcast(app, action.hashCode(), Intent(app, GesteAlarme::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)).setAuthenticationRequired(true).build()

    companion object {
        internal const val ID = 42
        internal const val ID_INFO = 43
        internal const val ID_LIEN = 44
        internal const val SIRENE = "alarme-sirene"
        internal const val INDICE = "alarme-indice"
        private const val INFO = "alarme-info"
        internal const val COUPER = "alarme-couper"
        internal const val TAIRE = "alarme-taire"
        internal const val SONNER = "alarme-sonner"
        internal const val ACTIVER = "alarme-activer"
        private const val SANS_REPONSE = 5 * 60_000L
    }
}

class GesteAlarme : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { c.maison.avisAlarme.repondre(i.action.orEmpty()) }
}
