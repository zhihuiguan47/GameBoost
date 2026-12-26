package com.yuanbao.gameboost

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

class MonitorService : Service() {

    private lateinit var wm: WindowManager
    private var overlay: View? = null
    private lateinit var tvTitle: TextView
    private lateinit var tvBody: TextView
    private val handler = Handler(Looper.getMainLooper())

    private var currentPkg: String? = null
    private var currentLabel: String = ""
    private var sessionStart = 0L
    private var peakTemp = 0f
    private var cpuSum = 0L
    private var cpuCount = 0

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(1, buildNotification())
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createOverlay()
        handler.post(tick)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        closeSession()
        overlay?.let { runCatching { wm.removeView(it) } }
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val channelId = "gb_monitor"
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(channelId, "游戏监控", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
        return Notification.Builder(this, channelId)
            .setContentTitle("GameBoost 正在监控")
            .setContentText("进游戏会自动显示悬浮窗")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setOngoing(true)
            .build()
    }

    private fun createOverlay() {
        if (overlay != null) return
        val density = resources.displayMetrics.density
        val pad = (10 * density).toInt()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#CC101418"))
            setPadding(pad, pad, pad, pad)
        }
        tvTitle = TextView(this).apply {
            setTextColor(Color.parseColor("#66E0FF"))
            textSize = 11f
            text = "GameBoost"
        }
        tvBody = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            text = "等待游戏启动…"
        }
        box.addView(tvTitle)
        box.addView(tvBody)

        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (8 * density).toInt()
            y = (80 * density).toInt()
        }

        runCatching { wm.addView(box, lp) }
        overlay = box
    }

    private fun refresh() {
        val fg = foregroundPackage()
        if (fg != currentPkg) {
            closeSession()
            if (fg != null && isGame(fg)) {
                currentPkg = fg
                currentLabel = appLabel(fg)
                sessionStart = System.currentTimeMillis()
                peakTemp = 0f; cpuSum = 0; cpuCount = 0
            } else {
                currentPkg = null
            }
        }

        val temp = batteryTemp()
        if (currentPkg != null && temp > peakTemp) peakTemp = temp

        val freqs = cpuFreqs()
        val maxFreq = freqs.maxOrNull() ?: 0
        if (currentPkg != null && maxFreq > 0) { cpuSum += maxFreq; cpuCount++ }

        val mem = memInfo()
        val playing = currentPkg != null

        tvTitle.text = if (playing) currentLabel else "GameBoost · 待机"
        tvBody.text = buildString {
            append("温度 ").append(String.format("%.1f", temp)).append("°C\n")
            append("CPU ").append(maxFreq).append(" MHz\n")
            append("内存 ").append(mem).append("\n")
            if (playing) {
                val sec = (System.currentTimeMillis() - sessionStart) / 1000
                append("本局 ").append(sec / 60).append(":").append(String.format("%02d", sec % 60))
            }
        }
    }

    private fun closeSession() {
        val pkg = currentPkg ?: return
        if (sessionStart > 0 && System.currentTimeMillis() - sessionStart > 30_000) {
            SessionStore.save(this, Session(
                pkg, currentLabel, sessionStart, System.currentTimeMillis(),
                peakTemp, if (cpuCount > 0) (cpuSum / cpuCount).toInt() else 0
            ))
        }
        currentPkg = null
        sessionStart = 0
    }

    private fun foregroundPackage(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 15_000, now)
        var last: String? = null
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
        }
        return last
    }

    private fun isGame(pkg: String): Boolean {
        if (pkg == packageName) return false
        val known = listOf(
            "game", "tmgp", "netease", "mihoyo", "hypergryph", "lilith",
            "supercell", "kingsoft", "perfect", "37online"
        )
        return known.any { pkg.contains(it) } || pkg in userGames
    }

    private fun appLabel(pkg: String): String = runCatching {
        val ai = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(ai).toString()
    }.getOrDefault(pkg)

    private fun batteryTemp(): Float {
        val i = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        return t / 10f
    }

    private fun cpuFreqs(): IntArray {
        val n = Runtime.getRuntime().availableProcessors()
        return IntArray(n) { i ->
            runCatching {
                File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
                    .readText().trim().toInt() / 1000
            }.getOrDefault(0)
        }
    }

    private fun memInfo(): String {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val used = (mi.totalMem - mi.availMem) / 1024 / 1024
        val total = mi.totalMem / 1024 / 1024
        return "$used/$total MB"
    }

    companion object {
        var userGames: Set<String> = emptySet()
    }
}
