package com.g20.gamingboost

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.Display
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Toda a lógica que realmente age no aparelho. */
object Booster {
    const val ROBLOX = "com.roblox.client"
    const val DISCORD = "com.discord"
    private const val NIL = "\u0000"
    private const val PEAK = "peak_refresh_rate"
    private const val MIN = "min_refresh_rate"
    private const val AMC = "activity_manager_constants"
    private val ANIM = arrayOf(
        Settings.Global.WINDOW_ANIMATION_SCALE,
        Settings.Global.TRANSITION_ANIMATION_SCALE,
        Settings.Global.ANIMATOR_DURATION_SCALE
    )
    private val NEVER = arrayOf(
        "com.google.android.gms", "com.google.android.gsf", "com.android.vending",
        "com.google.android.webview", "com.google.android.trichromelibrary",
        "com.google.android.inputmethod"
    )

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("boost", Context.MODE_PRIVATE)

    fun canWriteSystem(c: Context) = Settings.System.canWrite(c)
    fun hasSecure(c: Context) =
        c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    fun isKillable(a: ApplicationInfo): Boolean {
        if (NEVER.any { a.packageName.startsWith(it) }) return false
        val system = (a.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val updated = (a.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        return !system || updated
    }

    fun protectedSet(c: Context): Set<String> {
        val s = HashSet<String>()
        s.add(ROBLOX); s.add(DISCORD); s.add(c.packageName)
        s.addAll(prefs(c).getStringSet("protected", emptySet()) ?: emptySet())
        try {
            c.packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
            )?.activityInfo?.packageName?.let { s.add(it) }
            Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')?.let { s.add(it) }
            Telephony.Sms.getDefaultSmsPackage(c)?.let { s.add(it) }
            (c.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).defaultDialerPackage?.let { s.add(it) }
        } catch (_: Exception) {}
        return s
    }

    fun clean(c: Context): Int {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val keep = protectedSet(c)
        var n = 0
        for (a in c.packageManager.getInstalledApplications(0)) {
            if (a.packageName in keep || !isKillable(a)) continue
            if ((a.flags and ApplicationInfo.FLAG_STOPPED) != 0) continue
            try { am.killBackgroundProcesses(a.packageName); n++ } catch (_: Exception) {}
        }
        return n
    }

    fun cleanReport(c: Context) {
        try {
            val before = memInfo(c).availMem
            val n = clean(c)
            Thread.sleep(2000)
            val gain = ((memInfo(c).availMem - before) shr 20).coerceAtLeast(0)
            val t = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            prefs(c).edit().putString("last_clean", "$t — $n apps fechados, +$gain MB de RAM livre").apply()
        } catch (_: Exception) {}
    }

    private fun s(v: String?) = v ?: NIL
    private fun orig(p: SharedPreferences, k: String): String? = p.getString(k, NIL).takeIf { it != NIL }

    fun applyTweaks(c: Context) {
        val p = prefs(c); val cr = c.contentResolver; val log = ArrayList<String>()

        if (canWriteSystem(c)) {
            try {
                if (!p.getBoolean("tw_sys", false)) {
                    p.edit()
                        .putString("o_peak", s(Settings.System.getString(cr, PEAK) ?: currentHz(c).toString()))
                        .putString("o_min", s(Settings.System.getString(cr, MIN)))
                        .putString("o_bm", s(Settings.System.getString(cr, Settings.System.SCREEN_BRIGHTNESS_MODE)))
                        .putString("o_br", s(Settings.System.getString(cr, Settings.System.SCREEN_BRIGHTNESS)))
                        .putBoolean("tw_sys", true).commit()
                }
                Settings.System.putFloat(cr, PEAK, 60f)
                Settings.System.putFloat(cr, MIN, 60f)
                val ok = Settings.System.getFloat(cr, PEAK, -1f) == 60f
                log.add(if (ok) "Tela fixada em 60 Hz: gravado" else "Tela 60 Hz: o sistema recusou")
                if (p.getBoolean("dim", false)) {
                    val br = orig(p, "o_br")?.toIntOrNull() ?: 255
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, minOf(br, 100))
                    log.add("Brilho limitado (menos calor): gravado")
                }
            } catch (e: Exception) { log.add("Falha ao ajustar tela: ${e.javaClass.simpleName}") }
        } else log.add("Tela 60 Hz/brilho: falta a permissão 'Alterar configurações do sistema'")

        if (hasSecure(c)) {
            try {
                if (!p.getBoolean("tw_sec", false)) {
                    val e = p.edit()
                    ANIM.forEachIndexed { i, k -> e.putString("o_a$i", s(Settings.Global.getString(cr, k))) }
                    e.putString("o_amc", s(Settings.Global.getString(cr, AMC))).putBoolean("tw_sec", true).commit()
                }
                for (k in ANIM) Settings.Global.putFloat(cr, k, 0.5f)
                val old = (orig(p, "o_amc") ?: "").split(',')
                    .filter { it.isNotBlank() && !it.trim().startsWith("max_cached_processes") }
                Settings.Global.putString(cr, AMC, (old + "max_cached_processes=6").joinToString(","))
                log.add("Animações 0,5x + limite de 6 apps em cache: gravado (experimental)")
            } catch (e: Exception) { log.add("Falha no modo avançado: ${e.javaClass.simpleName}") }
        }
        p.edit().putString("tw_log", log.joinToString("\n")).apply()
    }

    fun restoreTweaks(c: Context) {
        val p = prefs(c); val cr = c.contentResolver
        if (p.getBoolean("tw_sys", false) && canWriteSystem(c)) {
            try {
                Settings.System.putString(cr, PEAK, orig(p, "o_peak") ?: "90.0")
                Settings.System.putString(cr, MIN, orig(p, "o_min") ?: "0.0")
                orig(p, "o_bm")?.let { Settings.System.putString(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, it) }
                orig(p, "o_br")?.let { Settings.System.putString(cr, Settings.System.SCREEN_BRIGHTNESS, it) }
                p.edit().putBoolean("tw_sys", false).apply()
            } catch (_: Exception) {}
        }
        if (p.getBoolean("tw_sec", false) && hasSecure(c)) {
            try {
                ANIM.forEachIndexed { i, k -> Settings.Global.putFloat(cr, k, orig(p, "o_a$i")?.toFloatOrNull() ?: 1f) }
                Settings.Global.putString(cr, AMC, orig(p, "o_amc"))
                p.edit().putBoolean("tw_sec", false).apply()
            } catch (_: Exception) {}
        }
    }

    fun memInfo(c: Context): ActivityManager.MemoryInfo {
        val m = ActivityManager.MemoryInfo()
        (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(m)
        return m
    }

    fun batteryTemp(c: Context): Float {
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        return if (t >= 0) t / 10f else -1f
    }

    fun charging(c: Context): Boolean =
        (c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    fun hot(c: Context): Boolean {
        val thermal = if (Build.VERSION.SDK_INT >= 29)
            (c.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus else 0
        return thermal >= 2 || batteryTemp(c) >= 42f
    }

    fun currentHz(c: Context): Float {
        val d = (c.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        return d?.refreshRate ?: 60f
    }
}
