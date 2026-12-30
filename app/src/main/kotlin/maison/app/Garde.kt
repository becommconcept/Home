package maison.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import maison.regles.Alarme
import maison.regles.EtatAlarme
import maison.regles.Indice
import maison.regles.ModeAlarme
import maison.regles.OrdreAlarme
import maison.regles.PhaseAlarme
import maison.regles.ReglageAlarme
import maison.services.BruitVerre
import maison.services.DetecteurDeplacement
import maison.services.DetecteurMouvement
import maison.services.Film
import maison.services.Tampon
import maison.socle.Central

/** Surveillance de la maison par l'écran central. Caméra et micro ne s'ouvrent que pendant que l'alarme est active, et la caméra jamais quand la famille est là, sauf pour une personne habilitée qui demande à voir. */
class Garde(private val app: Maison, private val central: Central, private val horloge: () -> Long = System::currentTimeMillis) {
    private val portee = CoroutineScope(Dispatchers.Main)
    private var yeux: Yeux? = null
    private var oreilles: Oreilles? = null
    private var aplomb: Aplomb? = null
    private val sirene by lazy { Sirene(app) }
    private val images = Tampon<Vue>(AVANT)
    private val sons = Tampon<ByteArray>(AVANT)
    internal val pannes = MutableStateFlow(emptySet<String>())
    private val branche = MutableStateFlow(true)
    /** Augmente quand il faut réessayer d'ouvrir les capteurs. */
    private val essai = MutableStateFlow(0)
    @Volatile private var reglage = ReglageAlarme()
    private var tournage: Job? = null
    private var filme: String? = null
    private var enEssai: Job? = null

    private val etat get() = Alarme.etat(central.docs.value)
    private fun dire(o: OrdreAlarme) = Alarme.demander(central, o, horloge())

    /** Téléphones qui attendent une image en direct, et heure de la dernière demande de chacun. */
    private val attendent = ConcurrentHashMap.newKeySet<String>()
    private val demandes = ConcurrentHashMap<String, Long>()
    @Volatile private var regards = emptySet<String>()
    @Volatile private var enAppel = false
    @Volatile private var enMiroir = false
    @Volatile private var filmer = false

    /** Demande d'image d'un téléphone. Il n'en réclame une autre qu'après avoir reçu la précédente : une liaison lente en reçoit moins, sans retard. */
    fun montrer(appareil: String) {
        if (appareil !in regards) return
        demandes[appareil] = horloge()
        val souci = if (enAppel) Direct.APPEL else if (enMiroir) Direct.MIROIR else if (CAMERA in pannes.value) Direct.PANNE else null
        if (souci != null) central.direct(appareil, souci) else attendent += appareil
    }

    internal fun diffuser(jpeg: ByteArray) {
        if (attendent.isEmpty()) return
        val image = Direct.IMAGE + Base64.getEncoder().encodeToString(jpeg)
        attendent.toList().forEach { if (attendent.remove(it) && it in regards) central.direct(it, image) }
    }

    /** Le son part vers toutes les personnes qui regardent en direct, sans attendre leur demande : l'image se réclame, le son coule. */
    private fun diffuserSon(son: ByteArray) {
        if (regards.isEmpty()) return
        val m = Direct.SON + Base64.getEncoder().encodeToString(son)
        regards.toList().forEach { central.direct(it, m) }
    }

    private suspend fun suivreRegards(ids: Set<String>) {
        ids.forEach { demandes[it] = horloge() }
        while (ids.isNotEmpty()) {
            delay(2_000)
            val maintenant = horloge()
            val ouverts = Alarme.regards(central.docs.value, maintenant).map { it.id }
            // Un téléphone parti sans prévenir ne laisse pas la caméra ouverte.
            ids.filter { it !in ouverts || maintenant - (demandes[it] ?: 0) > ABANDON }.forEach { dire(OrdreAlarme.NePlusRegarder(it)) }
        }
    }

    fun demarrer() {
        portee.launch { central.docs.map { d -> Alarme.regards(d, horloge()).map { it.id }.toSet() }.distinctUntilChanged().collectLatest { regards = it; attendent.retainAll(it); essai.value++; suivreRegards(it) } }
        portee.launch {
            combine(central.docs.map { Alarme.etat(it) to Alarme.reglage(it) }.distinctUntilChanged(), app.telephonie.etat.map { it?.actif == true }.distinctUntilChanged(), app.miroir.map { it != null }.distinctUntilChanged(), essai) { (e, r), appel, miroir, _ -> { appliquer(e, r, appel, miroir) } }
                .collect { it() }
        }
        portee.launch {
            central.docs.map { Alarme.etat(it).echeance }.distinctUntilChanged().collectLatest { fin ->
                while (fin != null) { delay((fin - horloge()).coerceAtLeast(0) + 50); dire(OrdreAlarme.Tic); delay(1_000) }
            }
        }
        // Un manque passager, comme une caméra qui met une seconde à s'ouvrir, n'alarme personne.
        portee.launch {
            combine(pannes, branche, central.docs.map { Alarme.etat(it).active }.distinctUntilChanged()) { p, b, active -> if (active) p.sorted() + listOfNotNull("prise de courant".takeIf { !b }) else emptyList() }
                .distinctUntilChanged().collectLatest { delay(3_000); if (it != etat.manque) dire(OrdreAlarme.Manque(it)) }
        }
        portee.launch {
            combine(central.surPlace, central.connectes) { ici, tous -> if (ici.isNotEmpty()) false else if (tous.isNotEmpty()) true else null }
                .distinctUntilChanged().collectLatest { dehors -> if (dehors != null) { if (dehors) delay(DEHORS); dire(OrdreAlarme.Dehors(dehors)) } }
        }
    }

    private fun permis(p: String) = ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED

    /** L'application est à l'écran : seul moment où Android laisse préparer la caméra et le micro. */
    fun affichee() {
        if (permis(Manifest.permission.CAMERA) || permis(Manifest.permission.RECORD_AUDIO)) ServiceGarde.demarrer(app)
        portee.launch { delay(500); essai.value++ }
    }

    fun secteur(oui: Boolean, batterie: Boolean) {
        val avant = branche.value
        // Un écran sans batterie est forcément branché.
        branche.value = oui || !batterie
        if (avant && !branche.value) dire(OrdreAlarme.Relever(Indice.DEBRANCHE))
    }

    private fun appliquer(e: EtatAlarme, r: ReglageAlarme, appel: Boolean, miroir: Boolean) {
        reglage = r; enAppel = appel; enMiroir = miroir
        filmer = e.active && e.mode == ModeAlarme.ABSENCE && r.camera
        if (!filmer) images.prendre()
        regards = Alarme.regards(central.docs.value, horloge()).map { it.id }.toSet()
        // Une seule image à la fois sort de la caméra : la personne devant le miroir passe avant celle qui regarde de loin.
        voir((filmer || regards.isNotEmpty()) && !appel && !miroir)
        // Le micro s'ouvre aussi pour une personne habilitée qui regarde en direct : elle entend, comme elle voit.
        entendre(!appel && (e.active && r.micro || regards.isNotEmpty() && !miroir))
        if (e.veille && aplomb == null) {
            val d = DetecteurDeplacement()
            aplomb = Aplomb(app) { x, y, z -> if (d.voir(x, y, z, horloge())) dire(OrdreAlarme.Relever(Indice.DEPLACE)) }.also { it.ouvrir() }
        } else if (!e.veille) { aplomb?.fermer(); aplomb = null }
        if (e.phase == PhaseAlarme.SIRENE) { enEssai?.cancel(); enEssai = null; sirene.sonner() } else if (enEssai == null) sirene.taire()
        if (e.incident != filme) {
            filme = e.incident
            tournage?.cancel()
            tournage = e.incident?.let { portee.launch { tourner(it) } }
        }
    }

    private fun manque(quoi: String, oui: Boolean) = pannes.update { if (oui) it + quoi else it - quoi }

    private fun reprendre() { portee.launch { delay(15_000); essai.value++ } }

    private fun voir(oui: Boolean) {
        if (!oui) { yeux?.fermer(); yeux = null; images.prendre(); manque(CAMERA, false); manque(NOIR, false); return }
        if (yeux != null) return
        if (!permis(Manifest.permission.CAMERA)) return manque(CAMERA, true)
        val d = DetecteurMouvement(reglage.sensibilite)
        var sombre = 0L
        var y: Yeux? = null
        y = Yeux(app, { v ->
            manque(CAMERA, false)
            diffuser(v.jpeg)
            // Une image regardée en direct n'est pas gardée.
            if (filmer) images.ajouter(v.quand, v)
            val bouge = d.voir(v.cases)
            sombre = if (!d.noir) 0 else if (sombre == 0L) v.quand else sombre
            manque(NOIR, sombre > 0 && v.quand - sombre > 60_000)
            if (bouge && filmer) dire(OrdreAlarme.Relever(Indice.MOUVEMENT))
        }) { portee.launch { if (yeux === y) { yeux = null; manque(CAMERA, true); reprendre() } } }
        yeux = y; y.ouvrir()
    }

    private fun entendre(oui: Boolean) {
        if (!oui) { oreilles?.fermer(); oreilles = null; sons.prendre(); manque(MICRO, false); manque(BRUITS, false); return }
        if (oreilles != null) return
        if (!permis(Manifest.permission.RECORD_AUDIO)) return manque(MICRO, true)
        var o: Oreilles? = null
        o = Oreilles(app, { quand, son -> manque(MICRO, false); if (filmer) sons.ajouter(quand, son); diffuserSon(son) }, { if (BruitVerre.reconnu(it, reglage.sensibilite)) dire(OrdreAlarme.Relever(Indice.BRIS)) }) { micro ->
            portee.launch { if (oreilles === o) { if (micro) { oreilles = null; manque(MICRO, true); reprendre() } else manque(BRUITS, true) } }
        }
        oreilles = o; o.ouvrir()
    }

    /** Une image et les dix secondes d'avant tout de suite, puis la suite par morceaux tant qu'il se passe quelque chose. */
    private suspend fun tourner(incident: String) {
        withContext(Dispatchers.IO) { images.derniere()?.let { v -> dire(OrdreAlarme.Joindre(incident, image = central.joindre(v.jpeg))) } }
        var faits = 0
        while (faits < Alarme.MORCEAUX) {
            val e = etat
            // Trente secondes après le dernier indice, on attend qu'il se passe de nouveau quelque chose. La fin de l'incident arrête le tournage.
            if (faits > 0 && e.phase == PhaseAlarme.ALERTE && horloge() > e.fin - Alarme.CALME + APRES) { delay(1_000); continue }
            withContext(Dispatchers.IO) { monter(images.prendre(), sons.prendre())?.let { dire(OrdreAlarme.Joindre(incident, film = central.joindre(it))) } }
            faits++
            delay(MORCEAU)
        }
    }

    /** Trois secondes de sirène, pour juger du volume avant de s'y fier. */
    fun essayerSirene() {
        if (enEssai != null || etat.active) return
        enEssai = portee.launch { sirene.sonner(); delay(3_000); sirene.taire(); enEssai = null }
    }

    private companion object {
        const val AVANT = 10_000L
        const val MORCEAU = 9_000L
        const val APRES = 30_000L
        const val ABANDON = 15_000L
        const val DEHORS = 5 * 60_000L
        const val CAMERA = "caméra"
        const val MICRO = "micro"
        const val NOIR = "caméra dans le noir"
        const val BRUITS = "reconnaissance des bruits"
    }
}

/** Réunit images et sons relevés au même moment. Nul sans image. */
internal fun monter(images: List<Pair<Long, Vue>>, sons: List<Pair<Long, ByteArray>>): ByteArray? {
    if (images.size < 2) return null
    val (debut, premiere) = images.first()
    val micros = ((images.last().first - debut) * 1000 / (images.size - 1)).toInt().coerceIn(50_000, 2_000_000)
    val son = sons.filter { it.first >= debut }.map { it.second }
    val bande = ByteArray(son.sumOf { it.size }).also { b -> var i = 0; son.forEach { it.copyInto(b, i); i += it.size } }
    // Une image très détaillée pèse plus lourd : on en retire une sur deux plutôt que de perdre le morceau.
    var gardees = images.map { it.second.jpeg }; var pas = micros
    while (gardees.sumOf { it.size } + bande.size > maison.socle.Fichiers.MAX - 100_000 && gardees.size > 2) { gardees = gardees.filterIndexed { i, _ -> i % 2 == 0 }; pas *= 2 }
    return Film(premiere.largeur, premiere.hauteur, pas, gardees, bande).enAvi()
}

/** Donne à l'écran central le droit d'utiliser la caméra et le micro même quand une autre application est devant. */
class ServiceGarde : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val canal = NotificationChannel("garde", "Alarme de la maison", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        val avis = Notification.Builder(this, canal.id).setSmallIcon(R.drawable.ic_alarme).setContentTitle("Alarme prête")
            .setContentText("La caméra et le micro servent quand l’alarme est active ou qu’une personne habilitée regarde.")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, Principale::class.java), PendingIntent.FLAG_IMMUTABLE)).setOngoing(true).build()
        var types = 0
        if (Build.VERSION.SDK_INT >= 30) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        runCatching { ServiceCompat.startForeground(this, ID, avis, types) }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        private const val ID = 41
        fun demarrer(c: Context) { runCatching { c.startForegroundService(Intent(c, ServiceGarde::class.java)) } }
    }
}
