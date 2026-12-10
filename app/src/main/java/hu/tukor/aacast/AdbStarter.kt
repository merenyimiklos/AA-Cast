package hu.tukor.aacast

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.sun.security.x509.AlgorithmId
import android.sun.security.x509.CertificateAlgorithmId
import android.sun.security.x509.CertificateIssuerName
import android.sun.security.x509.CertificateSerialNumber
import android.sun.security.x509.CertificateSubjectName
import android.sun.security.x509.CertificateValidity
import android.sun.security.x509.CertificateVersion
import android.sun.security.x509.CertificateX509Key
import android.sun.security.x509.X500Name
import android.sun.security.x509.X509CertImpl
import android.sun.security.x509.X509CertInfo
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.android.AdbMdns
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A jogosult szerver ([ShellServer]) indítása a telefon saját vezeték nélküli hibakeresésén át,
 * egy beépített ADB-klienssel.
 *
 * Egyszer párosítani kell ([pair]); ekkor az app engedélyt kap a hibakeresés ki-be kapcsolására is.
 * Utána [startServer] magától bekapcsolja a hibakeresést, elindítja a szervert, és visszakapcsolja
 * a hibakeresést, ha az előtte ki volt kapcsolva. Ehhez Wi-Fi kell (az autós adapteré is jó).
 */
object AdbStarter {

    private const val ADB_WIFI = "adb_wifi_enabled"
    private const val DISCOVERY_MS = 15_000L
    private const val PAIRING_DISCOVERY_MS = 10_000L
    private const val ADB_WIFI_BOUNCE_MS = 800L
    private const val BUFFER_SIZE = 4096

    fun isPaired(context: Context) = Prefs.adbPaired(context)

    /** Párosítás a „Párosítás kóddal” ablakban látható kóddal. Utána a szerver is elindul. */
    fun pair(context: Context, code: String) {
        val (host, port) = discover(context, AdbMdns.SERVICE_TYPE_TLS_PAIRING, PAIRING_DISCOVERY_MS)
            ?: throw IllegalStateException("Nem találom a párosítást: hagyd nyitva a „Párosítás kóddal” ablakot")
        val manager = Manager(context)
        check(manager.pair(host, port, code)) { "A párosítás sikertelen (rossz kód?)" }
        EventLog.log("ADB párosítás sikeres")
        Prefs.setAdbPaired(context, true)
        // Engedély a hibakeresés ki-be kapcsolására, hogy később magától is el tudjon indulni.
        connect(context, manager)
        try {
            shell(manager, "pm grant ${context.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}; " + grantLocation(context))
        } finally {
            manager.close()
        }
    }

    /**
     * Helyengedély a Wi-Fi nevének olvasásához ([WifiNetworks]); csak ezzel ismerhető fel, hogy
     * engedélyezett hálózaton vagyunk-e. Shell-joggal kérdés nélkül megadható.
     */
    private fun grantLocation(context: Context) = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_BACKGROUND_LOCATION,
    ).joinToString("") { "pm grant ${context.packageName} $it 2>/dev/null; " }

    /**
     * Kikapcsolja a vezeték nélküli hibakeresést, ha az app kapcsolta be. Bekapcsolva hagyva a
     * következő (pl. otthoni) Wi-Fi-n a rendszer rákérdezne. A már futó szervert ez nem állítja le.
     * Igaz, ha kikapcsolta.
     */
    fun releaseAdbWifi(context: Context): Boolean {
        if (!Prefs.adbWifiByApp(context)) return false
        Prefs.setAdbWifiByApp(context, false)
        val resolver = context.contentResolver
        val canSwitch = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
        if (!canSwitch || Settings.Global.getInt(resolver, ADB_WIFI, 0) != 1) return false
        return runCatching { Settings.Global.putInt(resolver, ADB_WIFI, 0) }.getOrDefault(false)
    }

    /** A szerver indítása (a már futó régi szerver leáll). Blokkol, háttérszálon kell hívni. */
    fun startServer(context: Context) {
        val resolver = context.contentResolver
        val canSwitch = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
        check(canSwitch || Settings.Global.getInt(resolver, ADB_WIFI, 0) == 1) {
            "Kapcsold be a vezeték nélküli hibakeresést, vagy párosíts újra"
        }
        // Bekapcsolva hagyjuk; ha már be volt, egyszer újraindítjuk, hogy az mDNS újra hirdessen
        // (Samsungon gyakran „be van kapcsolva”, de a szolgáltatás mégsem található).
        if (canSwitch) {
            val wasOn = Settings.Global.getInt(resolver, ADB_WIFI, 0) == 1
            if (wasOn) {
                Settings.Global.putInt(resolver, ADB_WIFI, 0)
                Thread.sleep(ADB_WIFI_BOUNCE_MS)
            }
            Settings.Global.putInt(resolver, ADB_WIFI, 1)
            Prefs.setAdbWifiByApp(context, true)
            Thread.sleep(ADB_WIFI_BOUNCE_MS)
        }
        val manager = Manager(context)
        try {
            connect(context, manager)
            val apk = context.applicationInfo.sourceDir
            shell(
                manager,
                grantLocation(context) +
                    "kill \$(pidof ${ShellServer.PROCESS_NAME}) 2>/dev/null; " +
                    "CLASSPATH='$apk' setsid app_process /system/bin --nice-name=${ShellServer.PROCESS_NAME} " +
                    "${ShellServer::class.java.name} </dev/null >/data/local/tmp/aacast_server.log 2>&1 & " +
                    // Az adb a parancs végén leállítja a folyamatcsoportját: addig a szerver leválik róla.
                    "sleep 2",
            )
            EventLog.log("Szerver elindítva")
        } finally {
            runCatching { manager.close() }
            if (canSwitch && Settings.Global.getInt(resolver, ADB_WIFI, 0) != 1) {
                Settings.Global.putInt(resolver, ADB_WIFI, 1)
            }
        }
    }

    private fun connect(context: Context, manager: Manager) {
        val (host, port) = discover(context, AdbMdns.SERVICE_TYPE_TLS_CONNECT, DISCOVERY_MS)
            ?: throw IllegalStateException("A vezeték nélküli hibakeresés nem érhető el (van Wi-Fi?)")
        check(manager.connect(host, port)) { "Nem sikerült kapcsolódni a hibakereséshez" }
    }

    private fun shell(manager: Manager, command: String) {
        manager.openStream("shell:$command").use { stream ->
            val input = stream.openInputStream()
            val buffer = ByteArray(BUFFER_SIZE)
            try {
                while (input.read(buffer) >= 0) Unit
            } catch (e: IOException) {
                // A könyvtár a parancs végén (lezárt adatfolyamnál) kivételt dob a -1 helyett.
                if (!stream.isClosed) throw e
            }
        }
    }

    /** A telefon saját hibakereső szolgáltatásának címe és portja (mDNS). */
    private fun discover(context: Context, type: String, timeoutMs: Long): Pair<String, Int>? {
        // Multicast nélkül a Samsung / újabb Android gyakran nem kapja meg az mDNS válaszokat.
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val multicast = wifi?.createMulticastLock("aacast-adb")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        val found = CountDownLatch(1)
        var result: Pair<String, Int>? = null
        val mdns = AdbMdns(context, type) { address: InetAddress?, port: Int ->
            if (address != null && port > 0) {
                result = address.hostAddress.orEmpty() to port
                found.countDown()
            }
        }
        mdns.start()
        try {
            found.await(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            mdns.stop()
            runCatching { multicast?.release() }
        }
        return result
    }

    /** Az app saját ADB-kulcsa és tanúsítványa (a párosításkor ezt jegyzi meg a telefon). */
    private class Manager(context: Context) : AbsAdbConnectionManager() {

        private val privateKey: PrivateKey
        private val certificate: Certificate

        init {
            api = Build.VERSION.SDK_INT
            val keyFile = File(context.filesDir, "adb.key")
            val certFile = File(context.filesDir, "adb.crt")
            if (keyFile.exists() && certFile.exists()) {
                privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                certificate = certFile.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
            } else {
                val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                privateKey = pair.private
                val name = X500Name("CN=AA Cast")
                val now = Date()
                val info = X509CertInfo().apply {
                    set("version", CertificateVersion(2))
                    set("serialNumber", CertificateSerialNumber(Random().nextInt() and Int.MAX_VALUE))
                    set("algorithmID", CertificateAlgorithmId(AlgorithmId.get(SIGNATURE)))
                    set("subject", CertificateSubjectName(name))
                    set("key", CertificateX509Key(pair.public))
                    set("validity", CertificateValidity(now, Date(now.time + VALIDITY_MS)))
                    set("issuer", CertificateIssuerName(name))
                }
                certificate = X509CertImpl(info).apply { sign(privateKey, SIGNATURE) }
                keyFile.writeBytes(privateKey.encoded)
                certFile.writeBytes(certificate.encoded)
            }
        }

        override fun getPrivateKey() = privateKey

        override fun getCertificate() = certificate

        override fun getDeviceName() = "AA Cast"

        private companion object {
            const val SIGNATURE = "SHA512withRSA"
            const val VALIDITY_MS = 30L * 365 * 24 * 60 * 60 * 1000
        }
    }
}
