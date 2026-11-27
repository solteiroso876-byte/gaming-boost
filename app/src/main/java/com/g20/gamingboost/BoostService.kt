package com.g20.gamingboost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.Locale
import java.util.concurrent.Executors

/** Modo Jogo: roda em primeiro plano para o Android não matá-lo enquanto você joga. */
class BoostService : Service() {
    companion object {
        @Volatile var running = false
        const val ACTION_STOP = "com.g20.gamingboost.STOP"
        private const val CHANNEL = "boost"
        private const val CLEAN_EVERY_TICKS = 12
    }

    private val handler = Handler(Looper.getMainLooper())
    private val exec = Executors.newSingleThreadExecutor()
    private var wifiLock: WifiManager.WifiLock? = null
    private var tick = 0

    private val loop = object : Runnable {
        override fun run() {
            if (tick % CLEAN_EVERY_TICKS == 0) exec.execute { Booster.cleanReport(this@BoostService) }
            tick++
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, buildNotification())
            handler.postDelayed(this, 10_000)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == ACTION_STOP) { shutdown(); stopSelf(); return START_NOT_STICKY }
        startForeground(1, buildNotification())
        if (!running) {
            running = true
            Booster.prefs(this).edit().putBoolean("active", true).apply()
            Booster.applyTweaks(this)
            try {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "g20:boost").apply {
                    setReferenceCounted(false); acquire()
                }
            } catch (_: Exception) {}
            tick = 0
            handler.post(loop)
        }
        return START_STICKY
    }

    private fun shutdown() {
        if (!running) return
        running = false
        handler.removeCallbacks(loop)
        try { wifiLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        wifiLock = null
        Booster.restoreTweaks(this)
        Booster.prefs(this).edit().putBoolean("active", false).apply()
        stopForeground(true)
    }

    override fun onDestroy() {
        shutdown()
        exec.shutdown()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Modo Jogo", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BoostService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val free = Booster.memInfo(this).availMem shr 20
        val temp = Booster.batteryTemp(this)
        val tempText = if (temp >= 0) String.format(Locale.US, "%.1f°C", temp) else "--"
        val warn = if (Booster.hot(this))
            "⚠ Aquecendo" + (if (Booster.charging(this)) " — tire do carregador" else " — reduza o brilho") + " • " else ""
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Modo Jogo ativo")
            .setContentText("$warn$free MB livres • $tempText • ${Booster.currentHz(this).toInt()} Hz")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_delete, "Parar", stop)
            .build()
    }
}
