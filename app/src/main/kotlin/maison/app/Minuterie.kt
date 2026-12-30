package maison.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import maison.app.modules.MinuteursApp
import maison.regles.Alarme
import maison.regles.Minuteurs
import maison.socle.Central
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud

/**
 * Fait sonner les minuteurs sans limite de durée, même écran éteint ou appareil en silencieux, jusqu'à ce qu'une personne les arrête.
 * Arrêter la sonnerie sur un appareil l'arrête sur les autres.
 */
class Minuterie(private val app: Maison, private val horloge: () -> Long = System::currentTimeMillis, private val son: Son = SonMinuteur(app)) {
    /** Bruit joué par l'application elle-même : celui d'une notification s'arrête dès qu'on ouvre le volet, et suit le silencieux de certains appareils. */
    interface Son { fun jouer(); fun taire() }

    private val systeme = app.getSystemService(NotificationManager::class.java)
    private val alarmes = app.getSystemService(AlarmManager::class.java)
    private val prefs = app.getSharedPreferences("minuteurs", Context.MODE_PRIVATE)
    private var noeud: Noeud? = null
    private var ecoute: Job? = null

    private val _sonnants = MutableStateFlow(emptyList<Doc>())
    /** Minuteurs qui sonnent en ce moment sur cet appareil. */
    val sonnants: StateFlow<List<Doc>> = _sonnants.asStateFlow()

    init {
        // L'ancien canal portait le son et la vibration, qu'Android ne laisse plus changer après coup.
        systeme.deleteNotificationChannel("minuteurs")
        systeme.createNotificationChannel(NotificationChannel(CANAL, "Minuteurs", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) })
    }

    fun suivre(n: Noeud) {
        ecoute?.cancel()
        noeud = n
        ecoute = CoroutineScope(Dispatchers.Main).launch { combine(n.docs, app.moi, app.modulesCoupes) { _, _, _ -> }.collect { examiner() } }
    }

    fun arreter() {
        ecoute?.cancel()
        noeud = null
        son.taire(); _sonnants.value = emptyList()
        systeme.activeNotifications.filter { it.id == ID }.forEach { systeme.cancel(it.tag, ID) }
        alarmes.cancel(sonnerie(SONNER))
    }

    /** À appeler sur le fil principal. */
    fun examiner() {
        val n = noeud ?: return
        val maintenant = horloge()
        val miens = if (MinuteursApp.module.id in app.modulesCoupes.value) emptyList() else Minuteurs.tous(n.docs.value).filter { Minuteurs.concerne(it, app.moi.value) }
        val finis = miens.filter { Minuteurs.sonne(it, maintenant) }
        // Un minuteur prolongé sonne de nouveau, et une sonnerie interrompue par un redémarrage reprend.
        // Un minuteur découvert longtemps après sa fin, lui, reste muet.
        val avant = prefs.getStringSet(EN_COURS, null).orEmpty()
        val cles = finis.associateBy { "${it.id}@${it.nombre("fin")}" }.filter { (cle, m) -> cle in avant || maintenant - m.nombre("fin") < RETARD }
        val sonnent = cles.values.toList()
        if (cles.keys != avant) prefs.edit().putStringSet(EN_COURS, cles.keys.toSet()).apply()
        _sonnants.value = sonnent
        if (sonnent.isEmpty()) son.taire() else son.jouer()
        val affiches = systeme.activeNotifications.filter { it.id == ID }.map { it.tag }
        affiches.filter { tag -> sonnent.none { it.id == tag } }.forEach { systeme.cancel(it, ID) }
        sonnent.filter { it.id !in affiches }.forEach { annoncer(it.id, it.texte("nom")) }
        // Maison vide : l'écran central ne montre rien de la famille par-dessus l'alarme.
        if (cles.keys.any { it !in avant } && app.devant && !(n is Central && Alarme.etat(n.docs.value).veille)) app.startActivity(ecran())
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

    private fun annoncer(id: String, nom: String) {
        val avis = NotificationCompat.Builder(app, CANAL)
            .setSmallIcon(R.drawable.ic_minuteur)
            .setContentTitle("$nom : c’est prêt")
            .setContentText("Le minuteur est terminé.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(ouvrir())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(PendingIntent.getActivity(app, ID + 1, ecran(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT), true)
            // Balayer la notification n'arrête pas le minuteur : elle revient, avec son bouton Arrêter.
            .setOngoing(true)
            .setDeleteIntent(sonnerie(SONNER, id))
            .addAction(0, "Arrêter", sonnerie(ARRETER, id))
            .addAction(0, "+1 min", sonnerie(PROLONGER, id))
            .build()
        systeme.notify(id, ID, avis)
    }

    private fun ecran() = Intent(app, EcranMinuteur::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun ouvrir() = PendingIntent.getActivity(
        app, ID, Intent(app, Principale::class.java).putExtra(Avis.PAGE, MinuteursApp.module.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun sonnerie(action: String, id: String = "") = PendingIntent.getBroadcast(
        app, "$action$id".hashCode(), Intent(app, Sonnerie::class.java).setAction(action).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        internal const val ID = 20
        internal const val CANAL = "minuteurs-sonnerie"
        internal const val SONNER = "sonner"
        internal const val ARRETER = "arreter"
        internal const val PROLONGER = "prolonger"
        private const val EN_COURS = "en-cours"
        private const val RETARD = 10 * 60_000L
    }
}

class Sonnerie : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val m = c.maison.minuterie
        // La liaison au premier plan empêche Android de couper l'application pendant qu'elle sonne.
        if (i.action == Minuterie.SONNER) { if (c.maison.noeud.value != null) ServiceLiaison.demarrer(c); m.examiner() } else m.repondre(i.action.orEmpty(), i.getStringExtra("id").orEmpty())
    }
}
