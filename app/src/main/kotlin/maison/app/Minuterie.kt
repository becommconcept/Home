package maison.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import maison.app.modules.MinuteursApp
import maison.regles.Minuteurs
import maison.socle.Cle
import maison.socle.Noeud

/** Fait sonner les minuteurs, même écran éteint. Arrêter la sonnerie sur un appareil l'arrête sur les autres. */
class Minuterie(private val app: Maison, private val horloge: () -> Long = System::currentTimeMillis) {
    private val systeme = app.getSystemService(NotificationManager::class.java)
    private val alarmes = app.getSystemService(AlarmManager::class.java)
    private val prefs = app.getSharedPreferences("minuteurs", Context.MODE_PRIVATE)
    private var noeud: Noeud? = null
    private var ecoute: Job? = null

    init {
        val son = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        systeme.createNotificationChannel(
            NotificationChannel(CANAL, "Minuteurs", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), son)
                enableVibration(true)
            },
        )
    }

    fun suivre(n: Noeud) {
        ecoute?.cancel()
        noeud = n
        ecoute = CoroutineScope(Dispatchers.Main).launch { combine(n.docs, app.moi, app.modulesCoupes) { _, _, _ -> }.collect { examiner() } }
    }

    fun arreter() {
        ecoute?.cancel()
        noeud = null
        systeme.activeNotifications.filter { it.id == ID }.forEach { systeme.cancel(it.tag, ID) }
        alarmes.cancel(sonnerie(SONNER))
    }

    /** À appeler sur le fil principal. */
    fun examiner() {
        val n = noeud ?: return
        val maintenant = horloge()
        val miens = if (MinuteursApp.module.id in app.modulesCoupes.value) emptyList() else Minuteurs.tous(n.docs.value).filter { Minuteurs.concerne(it, app.moi.value) }
        val finis = miens.filter { Minuteurs.sonne(it, maintenant) }
        systeme.activeNotifications.filter { a -> a.id == ID && finis.none { it.id == a.tag } }.forEach { systeme.cancel(it.tag, ID) }
        // Un minuteur prolongé sonne de nouveau ; un minuteur fini depuis longtemps, après un redémarrage, non.
        val avant = prefs.getStringSet("sonnes", null).orEmpty()
        val cles = finis.associateBy { "${it.id}@${it.nombre("fin")}" }
        cles.filterKeys { it !in avant }.values.filter { maintenant - it.nombre("fin") < DUREE }.forEach { sonner(it.id, it.texte("nom")) }
        prefs.edit().putStringSet("sonnes", cles.keys.toSet()).apply()
        val suivant = miens.filter { !it.a("reste") && !Minuteurs.sonne(it, maintenant) }.minOfOrNull { it.nombre("fin") }
        if (suivant == null) alarmes.cancel(sonnerie(SONNER))
        else runCatching { alarmes.setAlarmClock(AlarmManager.AlarmClockInfo(suivant, ouvrir()), sonnerie(SONNER)) }
            .onFailure { alarmes.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, suivant, sonnerie(SONNER)) }
    }

    fun repondre(action: String, id: String) {
        val n = noeud ?: return
        val m = n.docs.value[Cle(Minuteurs.TYPE, id)]?.takeIf { !it.supprime } ?: return
        if (action == PROLONGER) Minuteurs.prolonger(n, m, horloge()) else Minuteurs.arreter(n, id)
    }

    private fun sonner(id: String, nom: String) {
        val avis = NotificationCompat.Builder(app, CANAL)
            .setSmallIcon(R.drawable.ic_minuteur)
            .setContentTitle("$nom : c’est prêt")
            .setContentText("Le minuteur est terminé.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(ouvrir())
            .setDeleteIntent(sonnerie(ARRETER, id))
            .setTimeoutAfter(DUREE)
            .addAction(0, "Arrêter", sonnerie(ARRETER, id))
            .addAction(0, "+1 min", sonnerie(PROLONGER, id))
            .build()
        avis.flags = avis.flags or Notification.FLAG_INSISTENT
        systeme.notify(id, ID, avis)
    }

    private fun ouvrir() = PendingIntent.getActivity(
        app, ID, Intent(app, Principale::class.java).putExtra(Avis.PAGE, MinuteursApp.module.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun sonnerie(action: String, id: String = "") = PendingIntent.getBroadcast(
        app, "$action$id".hashCode(), Intent(app, Sonnerie::class.java).setAction(action).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        internal const val ID = 20
        internal const val CANAL = "minuteurs"
        internal const val SONNER = "sonner"
        internal const val ARRETER = "arreter"
        internal const val PROLONGER = "prolonger"
        private const val DUREE = 10 * 60_000L
    }
}

class Sonnerie : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val m = c.maison.minuterie
        if (i.action == Minuterie.SONNER) m.examiner() else m.repondre(i.action.orEmpty(), i.getStringExtra("id").orEmpty())
    }
}
