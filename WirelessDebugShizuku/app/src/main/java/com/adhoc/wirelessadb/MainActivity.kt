package com.adhoc.wirelessadb

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    private val io = Executors.newSingleThreadExecutor()

    private var rootCache: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        rootLayout.addView(TextView(this).apply {
            text = "Wireless ADB + Shizuku"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(Color.parseColor("#111111"))
            setTypeface(typeface, Typeface.BOLD)
        })

        statusView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(10), 0, dp(10))
            setTextColor(Color.parseColor("#333333"))
        }
        rootLayout.addView(statusView)

        rootLayout.addView(makeButton("Wireless Debugging ON") { enableWireless() })
        rootLayout.addView(makeButton("Wireless Debugging OFF") { disableWireless() })
        rootLayout.addView(makeButton("Shizuku kholo") { openShizuku() })
        rootLayout.addView(makeButton("Refresh status") { refresh() })

        logView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(14), 0, 0)
            setTextIsSelectable(true)
            setTextColor(Color.parseColor("#555555"))
            text = "Log:"
        }
        rootLayout.addView(logView)

        setContentView(ScrollView(this).apply { addView(rootLayout) })
        refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow()
    }

    // ---------- UI helpers ----------

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun makeButton(label: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.gravity = Gravity.CENTER
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(10)
        b.layoutParams = lp
        b.setOnClickListener { onClick() }
        return b
    }

    private fun log(msg: String) {
        runOnUiThread { logView.append("\n" + msg) }
    }

    private fun toastMsg(msg: String) {
        runOnUiThread {
            statusView.text = msg
        }
    }

    // ---------- root ----------

    private fun isRooted(): Boolean {
        rootCache?.let { return it }
        val ok = try {
            val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out.contains("uid=0")
        } catch (e: Exception) {
            false
        }
        rootCache = ok
        return ok
    }

    private fun runRoot(cmd: String): String {
        return try {
            val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out.trim()
        } catch (e: Exception) {
            "error: " + e.message
        }
    }

    private fun runShell(cmd: String): String {
        return try {
            val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out.trim()
        } catch (e: Exception) {
            "error: " + e.message
        }
    }

    // ---------- network ----------

    private fun wifiIp(): String? {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                if (!name.startsWith("wlan") && !name.startsWith("eth")) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    // ---------- status ----------

    private fun refresh() {
        io.execute {
            val rooted = isRooted()
            val port = runShell("getprop service.adb.tcp.port").ifBlank { "0" }
            val adbd = runShell("getprop init.svc.adbd").ifBlank { "?" }
            val ip = wifiIp() ?: "no-wifi"
            val shizukuInstalled = isShizukuInstalled()
            val shizukuRunning = runShell("ps | grep shizuku_server").isNotBlank()

            val sb = StringBuilder()
            sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            sb.append("Root: ").append(if (rooted) "haan" else "nahi").append("\n")
            sb.append("Wi-Fi IP: ").append(ip).append("\n")
            sb.append("ADB TCP port: ").append(port)
                .append("  (adbd: ").append(adbd).append(")\n")
            sb.append("Shizuku app: ")
                .append(if (shizukuInstalled) "installed" else "nahi hai").append("\n")
            sb.append("Shizuku server: ")
                .append(if (shizukuRunning) "chal raha hai" else "band hai")

            runOnUiThread { statusView.text = sb.toString() }

            if (port == "5555" && adbd.contains("running")) {
                log("Wireless ADB ON hai: adb connect $ip:5555")
            }
        }
    }

    // ---------- wireless debugging ----------

    private fun enableWireless() {
        io.execute {
            val sdk = Build.VERSION.SDK_INT
            val rooted = isRooted()
            val ip = wifiIp()

            if (rooted) {
                val out = runRoot(
                    "setprop service.adb.tcp.port 5555; stop adbd; start adbd; sleep 1; getprop service.adb.tcp.port"
                )
                log("root: port set -> $out")
                if (out.trim() == "5555") {
                    log("Wireless ADB ON: adb connect ${ip ?: "<phone-ip>"}:5555")
                    toastMsg("Wireless ADB ON (port 5555). PC/Shizuku se connect karo: ${ip ?: "phone-ip"}:5555")
                } else {
                    log("root command fail: $out")
                    toastMsg("Port set nahi hua. Log dekho.")
                }
                return@execute
            }

            if (sdk >= 30) {
                log("Android 11+: system ka Wireless Debugging screen khol raha hoon")
                val opened = openWirelessDebuggingSettings()
                toastMsg(
                    if (opened) "Wireless Debugging screen khula — wahan pair karo, phir Shizuku me Start dabao."
                    else "Settings nahi khula. Settings > Developer options > Wireless debugging kholo."
                )
                return@execute
            }

            log("Root nahi hai aur Android 10 ya neeche hai — wireless debugging possible nahi.")
            toastMsg(
                "Root nahi hai. Android ${Build.VERSION.RELEASE} me wireless debugging feature nahi hai — " +
                    "pehle Note 4 ko root karo, phir ye button port 5555 pe ADB on kar dega."
            )
        }
    }

    private fun disableWireless() {
        io.execute {
            if (!isRooted()) {
                log("Root nahi hai — band karne ke liye kuch nahi.")
                toastMsg("Root nahi hai. Wireless debugging band karne ke liye Developer options me switch off karo.")
                return@execute
            }
            val out = runRoot(
                "setprop service.adb.tcp.port -1; stop adbd; start adbd; sleep 1; getprop service.adb.tcp.port"
            )
            log("root: port off -> $out")
            toastMsg("Wireless ADB OFF. (port=$out)")
        }
    }

    private fun openWirelessDebuggingSettings(): Boolean {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val i = Intent().setClassName(
                    "com.android.settings",
                    "com.android.settings.SubSettings"
                )
                i.putExtra(":settings:show_fragment",
                    "com.android.settings.development.WirelessDebuggingFragment")
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
                return true
            } catch (e: Exception) {
                log("wireless screen intent fail: ${e.message}")
            }
        }
        return try {
            val i = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
            true
        } catch (e: Exception) {
            log("developer options intent fail: ${e.message}")
            false
        }
    }

    // ---------- Shizuku ----------

    private fun isShizukuInstalled(): Boolean {
        return try {
            packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun openShizuku() {
        val pkg = "moe.shizuku.privileged.api"
        if (!isShizukuInstalled()) {
            log("Shizuku installed nahi hai. Play Store khol raha hoon.")
            try {
                val i = Intent(Intent.ACTION_VIEW,
                    android.net.Uri.parse("market://details?id=$pkg"))
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
            } catch (e: Exception) {
                log("Play Store nahi khula: ${e.message}")
            }
            return
        }
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) {
            log("Shizuku ka launch intent nahi mila.")
            return
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launch)
        log("Shizuku khula. Root hai to Shizuku me 'Start (root)' dabao; Android 11+ pe Wireless debugging pair karo.")
    }
}
