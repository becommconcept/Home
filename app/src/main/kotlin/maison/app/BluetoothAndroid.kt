package maison.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.MILLISECONDS
import maison.services.Bluetooth
import maison.services.Echange
import maison.services.Panne

/** Cherche la serrure, s'y relie le temps d'un échange, puis libère la liaison. À appeler hors du fil principal. */
@SuppressLint("MissingPermission") // Vérifiée au début de chaque échange.
class BluetoothAndroid(private val contexte: Context) : Bluetooth {
    override fun <T> joindre(adresse: String?, nom: String, faire: (Echange) -> T): T {
        if (!bluetoothPermis(contexte)) throw Panne("Le Bluetooth n’est pas autorisé pour Maison. Touchez « Tester la liaison » sur l’écran central")
        val puce = contexte.getSystemService(BluetoothManager::class.java)?.adapter ?: throw Panne("Cet appareil n’a pas de Bluetooth")
        if (!puce.isEnabled) throw Panne("Le Bluetooth de l’écran central est éteint. Allumez-le dans les réglages d’Android")
        try {
            val vue = chercher(puce, adresse, nom)
            val liaison = relier(vue)
            return try { faire(liaison) } finally { liaison.fermer() }
        } catch (e: SecurityException) { throw Panne("Android refuse l’accès au Bluetooth", e) }
    }

    private fun chercher(puce: BluetoothAdapter, adresse: String?, nom: String): ScanResult {
        val radio = puce.bluetoothLeScanner ?: throw Panne("Le Bluetooth de l’écran central n’est pas prêt")
        val vus = LinkedBlockingQueue<Result<ScanResult>>()
        val suivi = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) { vus.offer(Result.success(r)) }
            override fun onScanFailed(code: Int) { vus.offer(Result.failure(Panne("La recherche Bluetooth a échoué (code $code)"))) }
        }
        val cibles = listOfNotNull(adresse?.takeIf(BluetoothAdapter::checkBluetoothAddress)?.let { ScanFilter.Builder().setDeviceAddress(it).build() }, ScanFilter.Builder().setDeviceName(nom).build())
        radio.startScan(cibles, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), suivi)
        // La serrure ne se signale que toutes les trois secondes environ.
        val vue = try { vus.poll(12_000, MILLISECONDS) } finally { runCatching { radio.stopScan(suivi) } }
        return vue?.getOrThrow() ?: throw Panne("Serrure introuvable en Bluetooth. Fermez l’application WELOCK et rapprochez l’écran central de la porte")
    }

    /** Une première liaison échoue souvent sur Android : elle est refaite une fois. Rien n'a encore été envoyé à la serrure. */
    private fun relier(vue: ScanResult): Liaison = Liaison(vue.rssi).let { l ->
        try { l.ouvrir(vue.device) } catch (e: Panne) { l.fermer(); Liaison(vue.rssi).also { try { it.ouvrir(vue.device) } catch (x: Panne) { it.fermer(); throw x } } }
    }

    private inner class Liaison(override val signal: Int) : BluetoothGattCallback(), Echange {
        private val faits = LinkedBlockingQueue<String>()
        private val recus = LinkedBlockingQueue<ByteArray>()
        private var gatt: BluetoothGatt? = null
        private lateinit var envoi: BluetoothGattCharacteristic

        fun ouvrir(d: BluetoothDevice): Liaison {
            gatt = d.connectGatt(contexte, false, this, BluetoothDevice.TRANSPORT_LE)
            val g = gatt ?: throw Panne("La liaison Bluetooth avec la serrure n’a pas pu s’ouvrir")
            attendreFait(RELIEE, 8_000)
            if (!g.discoverServices()) throw coupure()
            attendreFait(SERVICES, 6_000)
            val s = g.getService(SERVICE)
            val reponse = s?.getCharacteristic(RECEPTION)
            envoi = s?.getCharacteristic(ENVOI) ?: throw Panne("Cet appareil ne répond pas comme une serrure WELOCK")
            val abonnement = reponse?.getDescriptor(ABONNEMENT) ?: throw Panne("Cet appareil ne répond pas comme une serrure WELOCK")
            g.setCharacteristicNotification(reponse, true)
            val parti = if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(abonnement, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == 0
            else @Suppress("DEPRECATION") { abonnement.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE; g.writeDescriptor(abonnement) }
            if (!parti) throw coupure()
            attendreFait(ABONNEE, 5_000)
            return this
        }

        override fun ecrire(octets: ByteArray) {
            val g = gatt ?: throw coupure()
            val mode = if (envoi.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            val parti = if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(envoi, octets, mode) == 0
            else @Suppress("DEPRECATION") { envoi.writeType = mode; envoi.value = octets; g.writeCharacteristic(envoi) }
            if (!parti) throw coupure()
            attendreFait(ECRITE, 5_000)
        }

        override fun attendre(ms: Long): ByteArray? = recus.poll(ms.coerceAtLeast(0), MILLISECONDS)

        private fun attendreFait(quoi: String, ms: Long) { if (faits.poll(ms, MILLISECONDS) != quoi) throw coupure() }
        private fun coupure() = Panne("La liaison Bluetooth avec la serrure s’est coupée. Réessayez, ou rapprochez l’écran central")
        private fun noter(quoi: String, etat: Int) { faits.offer(if (etat == BluetoothGatt.GATT_SUCCESS) quoi else COUPEE) }
        fun fermer() { gatt?.run { runCatching { disconnect() }; runCatching { close() } }; gatt = null }

        override fun onConnectionStateChange(g: BluetoothGatt, etat: Int, neuf: Int) { if (neuf == BluetoothProfile.STATE_CONNECTED) noter(RELIEE, etat) else if (neuf == BluetoothProfile.STATE_DISCONNECTED) faits.offer(COUPEE) }
        override fun onServicesDiscovered(g: BluetoothGatt, etat: Int) = noter(SERVICES, etat)
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, etat: Int) = noter(ABONNEE, etat)
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, etat: Int) = noter(ECRITE, etat)
        /** Android 13 et plus appelle cette forme ; les versions d'avant, la suivante. */
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, octets: ByteArray) { recus.offer(octets) }
        @Deprecated("Avant Android 13") @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) { c.value?.let { recus.offer(it.copyOf()) } }
    }

    private companion object {
        const val RELIEE = "reliee"; const val SERVICES = "services"; const val ABONNEE = "abonnee"; const val ECRITE = "ecrite"; const val COUPEE = "coupee"
        val SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val ENVOI: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val RECEPTION: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        val ABONNEMENT: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
