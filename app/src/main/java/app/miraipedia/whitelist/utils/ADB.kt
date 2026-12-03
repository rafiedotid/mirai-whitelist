package app.miraipedia.whitelist.utils

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.preference.PreferenceManager
import app.miraipedia.whitelist.BuildConfig
import app.miraipedia.whitelist.R
import java.io.BufferedReader
import java.io.File
import java.io.PrintStream
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

class ADB(private val context: Context) {
    companion object {
        const val MAX_OUTPUT_BUFFER_SIZE = 1024 * 16
        const val OUTPUT_BUFFER_DELAY_MS = 100L

        /** SharedPreferences key for the last working manual-connect address. */
        const val MANUAL_ADDRESS_KEY = "manual_address"

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: ADB? = null
        fun getInstance(context: Context): ADB = instance ?: synchronized(this) {
            instance ?: ADB(context).also { instance = it }
        }
    }

    private val sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context)

    private val adbPath = "${context.applicationInfo.nativeLibraryDir}/libadb.so"
    private val scriptPath = "${context.getExternalFilesDir(null)}/script.sh"

    /**
     * Is the shell ready to handle commands?
     */
    private val _running = MutableLiveData(false)
    val running: LiveData<Boolean> = _running

    private var tryingToPair = false

    /**
     * Is the shell closed for any reason?
     */
    private val _closed = MutableLiveData(false)
    val closed: LiveData<Boolean> = _closed

    /**
     * True only when the current shell is a real ADB shell (commands run as
     * the ADB shell user, so dumpsys works). False for the local fallback
     * shell, where whitelist commands always fail with Permission Denial.
     */
    private val _adbConnected = MutableLiveData(false)
    val adbConnected: LiveData<Boolean> = _adbConnected

    /** Last address that connected successfully via manual connect (host:port). */
    private var manualAddress: String? = null

    /** True while a manual connect is in progress (death-watch must not reset). */
    @Volatile
    private var manualConnecting = false

    /**
     * Where shell output is stored
     */
    val outputBufferFile: File = File.createTempFile("buffer", ".txt").also {
        it.deleteOnExit()
    }

    /**
     * Single shell instance where we can pipe commands to
     */
    private var shellProcess: Process? = null

    /**
     * Returns the user buffer size if valid, else the default
     */
    fun getOutputBufferSize(): Int {
        val userValue = sharedPrefs.getString(context.getString(R.string.buffer_size_key), "16384")!!
        return try {
            Integer.parseInt(userValue)
        } catch (_: NumberFormatException) {
            MAX_OUTPUT_BUFFER_SIZE
        }
    }

    /**
     * Get a list of connected devices.
     */
    fun getDevices(): List<String> {
        val devicesProcess = adb(false, listOf("devices"))
        devicesProcess.waitFor()

        /* Get result of the command. */
        val linesRaw = BufferedReader(devicesProcess.inputStream.reader()).readLines()

        /* Remove "List of devices attached" line if it exists (it should). */
        val deviceLines = linesRaw.filterNot { it ->
            it.contains("List of devices attached")
        }

        /* Just get first part with device name/IP and port. */
        var deviceNames = deviceLines.map { it ->
            it.split("\t").first()
        }

        /* Remove any empty lines. */
        deviceNames = deviceNames.filterNot { it ->
            it.isEmpty()
        }

        for (name in deviceNames) {
            Log.d("LINES", "<<<$name>>>")
        }

        return deviceNames
    }

    /**
     * Start the ADB server
     */
    fun initServer(): Boolean {
        if (_running.value == true || tryingToPair)
            return true

        tryingToPair = true

        val autoShell = sharedPrefs.getBoolean(context.getString(R.string.auto_shell_key), true)

        val secureSettingsGranted =
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        if (autoShell) {
            /* Only do wireless debugging steps on compatible versions */
            if (secureSettingsGranted) {
                disableMobileDataAlwaysOn()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cycleWirelessDebugging()
                } else if (!isUSBDebuggingEnabled()) {
                    debug("Turning on USB debugging...")
                    Settings.Global.putInt(
                        context.contentResolver,
                        Settings.Global.ADB_ENABLED,
                        1
                    )

                    Thread.sleep(5_000)
                }
            }

            /* Check again... */
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (!isWirelessDebuggingEnabled()) {
                    debug("Wireless debugging is not enabled!")
                    debug("Settings -> Developer options -> Wireless debugging")
                    debug("Waiting for wireless debugging...")

                    while (!isWirelessDebuggingEnabled()) {
                        Thread.sleep(1_000)
                    }
                }
            } else {
                if (!isUSBDebuggingEnabled()) {
                    debug("USB debugging is not enabled!")
                    debug("Settings -> Developer options -> USB debugging")
                    debug("Waiting for USB debugging...")

                    while (!isUSBDebuggingEnabled()) {
                        Thread.sleep(1_000)
                    }
                }
            }

            val nowTime = System.currentTimeMillis()
            val maxTimeoutTime = nowTime + 10.seconds.inWholeMilliseconds
            val minDnsScanTime = (DnsDiscover.aliveTime ?: nowTime) + 3.seconds.inWholeMilliseconds
            while (true) {
                val nowTime = System.currentTimeMillis()
                val pendingResolves = DnsDiscover.pendingResolves.get()

                // Wait for pending DNS resolves to finish and the minimum scan time to elapse...
                if (nowTime >= minDnsScanTime && !pendingResolves) {
                    debug("DNS resolver done...")
                    break
                }

                // Or if 10 seconds pass...
                if (nowTime >= maxTimeoutTime) {
                    debug("DNS resolver took too long! Skipping...")
                    break
                }

                debug("Awaiting DNS resolver...")

                Thread.sleep(1_000)
            }

            val adbPort = DnsDiscover.adbPort
            if (adbPort != null)
                debug("Best ADB port discovered: $adbPort")
            else
                debug("No ADB port discovered, fallback...")

            debug("Starting ADB server...")
            adb(false, listOf("start-server")).waitFor(1, TimeUnit.MINUTES)

            val waitProcess = if (adbPort != null)
                adb(false, listOf("connect", "localhost:$adbPort")).waitFor(1, TimeUnit.MINUTES)
            else
                adb(false, listOf("wait-for-device")).waitFor(1, TimeUnit.MINUTES)

            if (!waitProcess) {
                debug("Your device didn't connect to Mirai Whitelist")
                debug("If a reboot doesn't work, please contact support")

                if (isMobileDataAlwaysOnEnabled()) {
                    debug("Please disable 'Mobile data always on' in Developer Settings!")
                    Thread.sleep(5_000)
                }

                tryingToPair = false
                return false
            }
        }

        val deviceList = getDevices()
        Log.d("DEVICES", "Devices: $deviceList")

        shellProcess = if (autoShell) {
            var argList = listOf("shell")

            /* Uh oh, multiple possible devices... */
            if (deviceList.size > 1) {
                Log.w("DEVICES", "Multiple devices detected...")
                val localDevices = deviceList.filter { it ->
                    it.contains("localhost")
                }

                /* Choose the first local device (hopefully the only). */
                if (localDevices.isNotEmpty()) {
                    val serialId = localDevices.first()
                    Log.w("DEVICES", "Choosing first local device: $serialId")
                    argList = listOf("-s", serialId, "shell")
                } else {
                    /*
                     * If no local devices to use, try to filter out
                     * any emulator devices and choose the first remaining result.
                     */

                    val nonEmulators = deviceList.filterNot { it ->
                        it.contains("emulator")
                    }

                    /* Choose the first non emulator device (hopefully the only). */
                    if (nonEmulators.isNotEmpty()) {
                        val serialId = nonEmulators.first()
                        Log.w("DEVICES", "Choosing first non-emulator device: $serialId")
                        argList = listOf("-s", serialId, "shell")
                    } else {
                        /* Otherwise, we're screwed, just choose the first device. */
                        val serialId = deviceList.first()
                        Log.w("DEVICES", "Choosing first unrecognized device: $serialId")
                        argList = listOf("-s", serialId, "shell")
                    }
                }
            }

            adb(true, argList)
        } else {
            shell(true, listOf("sh", "-l"))
        }

        sendToShellProcess("alias adb=\"$adbPath\"")

        if (!secureSettingsGranted) {
            sendToShellProcess("pm grant ${BuildConfig.APPLICATION_ID} android.permission.WRITE_SECURE_SETTINGS &> /dev/null")
        }

        if (autoShell)
            sendToShellProcess("echo 'ADB terhubung — siap whitelist'")
        else {
            sendToShellProcess("echo 'PERINGATAN: shell lokal saja, bukan ADB.'")
            sendToShellProcess("echo 'Perintah whitelist TIDAK akan bekerja. Hubungkan ADB dulu (Koneksi manual).'")
        }

        val startupCommand =
            sharedPrefs.getString(context.getString(R.string.startup_command_key), "")!!
        if (startupCommand.isNotEmpty())
            sendToShellProcess(startupCommand)

        _adbConnected.postValue(autoShell)
        _running.postValue(true)
        tryingToPair = false

        return true
    }

    /**
     * Normalize a user-typed address: "192.168.1.7:37991" stays as-is,
     * a bare port number ("37991") means localhost:port. Returns null
     * when the input does not look like either.
     */
    private fun normalizeAddress(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.matches(Regex("^\\d{2,5}$"))) return "localhost:$trimmed"
        if (trimmed.matches(Regex("^[A-Za-z0-9._-]+:\\d{2,5}$"))) return trimmed
        return null
    }

    /**
     * Connect directly to an ADB daemon at [address] ("host:port" or just
     * "port"), bypassing mDNS auto-discovery. Must be called from a
     * background thread. Returns true if a real ADB shell was started.
     * If a local fallback shell is running, it is replaced by the ADB shell.
     * The address is the CONNECTION address from the main Wireless
     * debugging screen (e.g. 192.168.1.7:37991), NOT the pairing port.
     */
    fun connectManual(address: String): Boolean {
        val normalized = normalizeAddress(address)
        if (normalized == null) {
            debug("Alamat tidak valid: \"$address\" (contoh: 192.168.1.7:37991)")
            return false
        }

        if (_adbConnected.value == true && _running.value == true) {
            debug("ADB sudah terhubung.")
            return true
        }

        manualConnecting = true
        tryingToPair = true
        try {
            debug("Menghubungkan manual ke $normalized ...")
            debug("(Alamat IP & Port dari layar utama Debugging nirkabel, bukan port pairing.)")

            // Stop the local fallback shell first, if one is running.
            try {
                shellProcess?.destroyForcibly()
            } catch (_: Exception) {
            }
            shellProcess = null
            _running.postValue(false)
            _adbConnected.postValue(false)

            adb(false, listOf("start-server")).waitFor(1, TimeUnit.MINUTES)

            val connectProcess = adb(false, listOf("connect", normalized))
            if (!connectProcess.waitFor(30, TimeUnit.SECONDS)) {
                connectProcess.destroyForcibly()
                debug("Timeout saat connect ke $normalized.")
                return false
            }
            val connectOutput =
                BufferedReader(connectProcess.inputStream.reader()).readText().trim()
            if (connectOutput.isNotEmpty())
                debug(connectOutput)

            if (!connectOutput.contains("connected", ignoreCase = true)) {
                debug("Gagal terhubung ke $normalized.")
                debug("Pastikan Debugging nirkabel aktif dan alamatnya masih sama (port bisa berubah).")
                return false
            }

            val deviceList = getDevices()
            Log.d("DEVICES", "Devices after manual connect: $deviceList")
            val serial = deviceList.firstOrNull { it == normalized }
                ?: deviceList.firstOrNull { it.contains("localhost") }
                ?: deviceList.firstOrNull()
            if (serial == null) {
                debug("Perangkat tidak ditemukan setelah connect.")
                return false
            }

            shellProcess = adb(true, listOf("-s", serial, "shell"))
            sendToShellProcess("alias adb=\"$adbPath\"")
            sendToShellProcess("echo 'ADB terhubung — siap whitelist'")
            manualAddress = normalized
            sharedPrefs.edit().putString(MANUAL_ADDRESS_KEY, normalized).apply()
            _adbConnected.postValue(true)
            _running.postValue(true)
            debug("ADB terhubung ke $normalized")
            return true
        } finally {
            manualConnecting = false
            tryingToPair = false
        }
    }

    private fun isWirelessDebuggingEnabled() =
        Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1

    private fun isUSBDebuggingEnabled() =
        Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1

    private fun isMobileDataAlwaysOnEnabled() =
        Settings.Global.getInt(context.contentResolver, "mobile_data_always_on", 0) == 1

    /**
     * Settings.Global.MOBILE_DATA_ALWAYS_ON creates a bug
     * with the DNS resolver.
     */
    fun disableMobileDataAlwaysOn() {
        val secureSettingsGranted =
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        if (secureSettingsGranted) {
            // Only turn it off if it's already on.
            if (isMobileDataAlwaysOnEnabled()) {
                debug("Disabling 'Mobile data always on'...")
                Settings.Global.putInt(
                    context.contentResolver,
                    "mobile_data_always_on",
                    0
                )
                Thread.sleep(3_000)
            }
        }
    }

    /**
     * Cycles wireless debugging to get a new port to scan.
     *
     * For whatever reason, Wireless Debugging needs to be
     * cycled twice to broadcast a valid port.
     */
    fun cycleWirelessDebugging() {
        val secureSettingsGranted =
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        if (secureSettingsGranted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                debug("Cycling wireless debugging, please wait...")
                // Only turn it off if it's already on.
                if (isWirelessDebuggingEnabled()) {
                    debug("Turning off wireless debugging...")
                    Settings.Global.putInt(
                        context.contentResolver,
                        "adb_wifi_enabled",
                        0
                    )
                    Thread.sleep(3_000)
                }

                debug("Turning on wireless debugging...")
                Settings.Global.putInt(
                    context.contentResolver,
                    "adb_wifi_enabled",
                    1
                )
                Thread.sleep(3_000)

                debug("Turning off wireless debugging...")
                Settings.Global.putInt(
                    context.contentResolver,
                    "adb_wifi_enabled",
                    0
                )
                Thread.sleep(3_000)

                debug("Turning on wireless debugging...")
                Settings.Global.putInt(
                    context.contentResolver,
                    "adb_wifi_enabled",
                    1
                )
                Thread.sleep(3_000)
            }
        }
    }

    /**
     * Wait restart the shell once it dies
     */
    fun waitForDeathAndReset() {
        while (true) {
            /* Do not falsely claim the shell is dead if we haven't even initialized it yet */
            if (tryingToPair || manualConnecting) {
                Thread.sleep(500)
                continue
            }

            val proc = shellProcess ?: run {
                Thread.sleep(1_000)
                continue
            }

            proc.waitFor()

            // Shell was replaced (e.g. by a manual connect) — just watch the new one.
            if (shellProcess !== proc) continue
            // A manual connect is in progress — let it finish.
            if (manualConnecting) continue

            _running.postValue(false)
            _adbConnected.postValue(false)
            debug("Shell is dead, resetting...")
            adb(false, listOf("kill-server")).waitFor()

            Thread.sleep(3_000)
            if (manualAddress != null) {
                if (!connectManual(manualAddress!!)) {
                    Thread.sleep(3_000)
                    initServer()
                }
            } else {
                initServer()
            }
        }
    }

    /**
     * Ask the device to pair on Android 11+ devices
     */
    fun pair(port: String, pairingCode: String): Boolean {
        val pairShell = adb(false, listOf("pair", "localhost:$port"))

        /* Sleep to allow shell to catch up */
        Thread.sleep(5000)

        /* Pipe pairing code */
        PrintStream(pairShell.outputStream).apply {
            println(pairingCode)
            flush()
        }

        /* Continue once finished pairing (or 10s elapses) */
        pairShell.waitFor(10, TimeUnit.SECONDS)
        pairShell.destroyForcibly().waitFor()

        val killShell = adb(false, listOf("kill-server"))
        killShell.waitFor(3, TimeUnit.SECONDS)
        killShell.destroyForcibly()

        return pairShell.exitValue() == 0
    }

    /**
     * Send a raw ADB command
     */
    private fun adb(redirect: Boolean, command: List<String>): Process {
        val commandList = command.toMutableList().also {
            it.add(0, adbPath)
        }
        return shell(redirect, commandList)
    }

    /**
     * Send a raw shell command
     */
    private fun shell(redirect: Boolean, command: List<String>): Process {
        val processBuilder = ProcessBuilder(command)
            .directory(context.filesDir)
            .apply {
                if (redirect) {
                    redirectErrorStream(true)
                    redirectOutput(outputBufferFile)
                }

                environment().apply {
                    put("HOME", context.filesDir.path)
                    put("TMPDIR", context.cacheDir.path)
                }
            }

        return processBuilder.start()!!
    }

    /**
     * Send commands directly to the shell process
     */
    fun sendToShellProcess(msg: String) {
        if (shellProcess == null || shellProcess?.outputStream == null)
            return
        PrintStream(shellProcess!!.outputStream!!).apply {
            println(msg)
            flush()
        }
    }

    /**
     * Write a debug message to the user
     */
    fun debug(msg: String) {
        synchronized(outputBufferFile) {
            Log.d("DEBUG", msg)
            if (outputBufferFile.exists())
                outputBufferFile.appendText("* $msg" + System.lineSeparator())
        }
    }
}