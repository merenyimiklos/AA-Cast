package hu.tukor.aacast.connection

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
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.Prefs
import hu.tukor.aacast.shell.ShellServer
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.android.AdbMdns
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object AdbStarter {

    private const val ADB_WIFI = "adb_wifi_enabled"
    private const val DISCOVERY_MS = 15_000L
    private const val PAIRING_DISCOVERY_MS = 10_000L
    private const val ADB_WIFI_BOUNCE_MS = 800L
    private const val BUFFER_SIZE = 4096

    fun isPaired(context: Context) = Prefs.adbPaired(context)

    fun pair(context: Context, code: String) {
        val (host, port) = discover(context, AdbMdns.SERVICE_TYPE_TLS_PAIRING, PAIRING_DISCOVERY_MS)
            ?: throw IllegalStateException("Nem találom a párosítást: hagyd nyitva a „Párosítás kóddal” ablakot")
        val manager = Manager(context)
        check(manager.pair(host, port, code)) { "A párosítás sikertelen (rossz kód?)" }
        EventLog.log("ADB párosítás sikeres")
        Prefs.setAdbPaired(context, true)
        connect(context, manager)
        try {
            shell(manager, "pm grant ${context.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}; " + grantLocation(context))
        } finally {
            manager.close()
        }
    }

    fun releaseAdbWifi(context: Context): Boolean {
        if (!Prefs.adbWifiByApp(context)) return false
        Prefs.setAdbWifiByApp(context, false)
        if (!canSwitchAdbWifi(context) || !isAdbWifiOn(context)) return false
        return runCatching { setAdbWifi(context, false) }.getOrDefault(false)
    }

    fun startServer(context: Context) {
        val canSwitch = canSwitchAdbWifi(context)
        check(canSwitch || isAdbWifiOn(context)) { "Kapcsold be a vezeték nélküli hibakeresést, vagy párosíts újra" }
        if (canSwitch) restartAdbWifi(context)
        val manager = Manager(context)
        try {
            connect(context, manager)
            shell(manager, grantLocation(context) + launchServerCommand(context))
            EventLog.log("Szerver elindítva")
        } finally {
            runCatching { manager.close() }
            if (canSwitch && !isAdbWifiOn(context)) setAdbWifi(context, true)
        }
    }

    // Samsungon a bekapcsolt hibakeresés gyakran nem hirdeti magát, ezért ki-be kapcsoljuk.
    private fun restartAdbWifi(context: Context) {
        if (isAdbWifiOn(context)) {
            setAdbWifi(context, false)
            Thread.sleep(ADB_WIFI_BOUNCE_MS)
        }
        setAdbWifi(context, true)
        Prefs.setAdbWifiByApp(context, true)
        Thread.sleep(ADB_WIFI_BOUNCE_MS)
    }

    private fun launchServerCommand(context: Context): String {
        val apk = context.applicationInfo.sourceDir
        val name = ShellServer.PROCESS_NAME
        return "kill \$(pidof $name) 2>/dev/null; " +
            "CLASSPATH='$apk' setsid app_process /system/bin --nice-name=$name " +
            "${ShellServer::class.java.name} </dev/null >/data/local/tmp/aacast_server.log 2>&1 & " +
            // Az adb a parancs végén leállítja a folyamatcsoportját, addigra a szervernek le kell válnia.
            "sleep 2"
    }

    private fun grantLocation(context: Context) = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_BACKGROUND_LOCATION,
    ).joinToString("") { "pm grant ${context.packageName} $it 2>/dev/null; " }

    private fun canSwitchAdbWifi(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun isAdbWifiOn(context: Context) = Settings.Global.getInt(context.contentResolver, ADB_WIFI, 0) == 1

    private fun setAdbWifi(context: Context, on: Boolean) =
        Settings.Global.putInt(context.contentResolver, ADB_WIFI, if (on) 1 else 0)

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
                if (!stream.isClosed) throw e
            }
        }
    }

    private fun discover(context: Context, type: String, timeoutMs: Long): Pair<String, Int>? {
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
                certificate = selfSignedCertificate(pair.public, privateKey)
                keyFile.writeBytes(privateKey.encoded)
                certFile.writeBytes(certificate.encoded)
            }
        }

        override fun getPrivateKey() = privateKey

        override fun getCertificate() = certificate

        override fun getDeviceName() = "AA Cast"

        private fun selfSignedCertificate(publicKey: PublicKey, privateKey: PrivateKey): Certificate {
            val name = X500Name("CN=AA Cast")
            val now = Date()
            val info = X509CertInfo().apply {
                set("version", CertificateVersion(2))
                set("serialNumber", CertificateSerialNumber(Random().nextInt() and Int.MAX_VALUE))
                set("algorithmID", CertificateAlgorithmId(AlgorithmId.get(SIGNATURE)))
                set("subject", CertificateSubjectName(name))
                set("key", CertificateX509Key(publicKey))
                set("validity", CertificateValidity(now, Date(now.time + VALIDITY_MS)))
                set("issuer", CertificateIssuerName(name))
            }
            return X509CertImpl(info).apply { sign(privateKey, SIGNATURE) }
        }

        private companion object {
            const val SIGNATURE = "SHA512withRSA"
            const val VALIDITY_MS = 30L * 365 * 24 * 60 * 60 * 1000
        }
    }
}
