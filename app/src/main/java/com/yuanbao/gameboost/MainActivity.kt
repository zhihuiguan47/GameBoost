package com.yuanbao.gameboost

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {

    private lateinit var listBox: LinearLayout
    private lateinit var statusText: TextView
    private var showAll = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        checkPermissions()
        loadGames()
    }

    override fun onResume() {
        super.onResume()
        checkPermissions()
        loadGames()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi(): ScrollView {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0E1116"))
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "GameBoost"
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        statusText = TextView(this).apply {
            setTextColor(Color.parseColor("#8899AA"))
            textSize = 12f
            setPadding(0, dp(6), 0, dp(12))
        }
        root.addView(statusText)

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(button("开启监控") { startMonitor() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(button("权限设置") { openPerms() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(btnRow)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
        }
        row2.addView(button("只看游戏") { showAll = false; loadGames() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row2.addView(button("全部应用") { showAll = true; loadGames() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row2)

        root.addView(TextView(this).apply {
            text = "最近会话"
            setTextColor(Color.parseColor("#66E0FF"))
            textSize = 14f
            setPadding(0, dp(14), 0, dp(6))
        })

        val sessions = SessionStore.all(this)
        if (sessions.isEmpty()) {
            root.addView(TextView(this).apply {
                text = "还没有记录。开启监控后进游戏，退出就会自动记一局。"
                setTextColor(Color.parseColor("#667788"))
                textSize = 12f
            })
        } else {
            sessions.take(8).forEach { s ->
                root.addView(TextView(this).apply {
                    val min = s.durationMs / 60000
                    text = "${s.label}  ${min}分钟  峰值${String.format("%.1f", s.peakTemp)}°C"
                    setTextColor(Color.parseColor("#AABBCC"))
                    textSize = 12f
                    setPadding(0, dp(3), 0, dp(3))
                })
            }
        }

        root.addView(TextView(this).apply {
            text = "游戏列表"
            setTextColor(Color.parseColor("#66E0FF"))
            textSize = 14f
            setPadding(0, dp(18), 0, dp(6))
        })

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listBox)

        return ScrollView(this).apply { addView(root) }
    }

    private fun button(text: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = 13f
            setOnClickListener { onClick() }
        }

    private fun loadGames() {
        listBox.removeAllViews()
        val games = GameRepo.scan(this, showAll)
        if (games.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "没找到。先点「权限设置」授予使用情况访问权限。"
                setTextColor(Color.parseColor("#667788"))
                textSize = 12f
            })
            return
        }
        games.forEach { g ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(TextView(this).apply {
                text = g.label
                setTextColor(Color.WHITE)
                textSize = 14f
            })
            info.addView(TextView(this).apply {
                val today = g.todayMs / 60000
                val week = g.weekMs / 60000
                text = "今日 ${today}分 · 近7天 ${week}分"
                setTextColor(Color.parseColor("#778899"))
                textSize = 11f
            })
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(this).apply {
                text = "启动"
                textSize = 12f
                setOnClickListener {
                    MonitorService.userGames = MonitorService.userGames + g.pkg
                    runCatching { startActivity(packageManager.getLaunchIntentForPackage(g.pkg)) }
                    startMonitor()
                }
            })
            listBox.addView(row)
        }
    }

    private fun startMonitor() {
        if (!hasUsageAccess()) {
            Toast.makeText(this, "先授予「使用情况访问」权限", Toast.LENGTH_SHORT).show()
            openPerms(); return
        }
        if (!canDrawOverlay()) {
            Toast.makeText(this, "先授予「显示在其他应用上层」权限", Toast.LENGTH_SHORT).show()
            openPerms(); return
        }
        val i = Intent(this, MonitorService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        Toast.makeText(this, "监控已开启，进游戏试试", Toast.LENGTH_SHORT).show()
    }

    private fun openPerms() {
        AlertDialog.Builder(this)
            .setTitle("需要的权限")
            .setMessage(
                "1. 使用情况访问 —— 用来识别你在玩哪款游戏、统计时长\n\n" +
                "2. 显示在其他应用上层 —— 游戏内悬浮窗\n\n" +
                "3. 勿扰访问（可选）—— 进游戏自动免打扰"
            )
            .setPositiveButton("去设置") { _, _ ->
                runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                if (!canDrawOverlay()) {
                    runCatching {
                        startActivity(Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        ))
                    }
                }
            }
            .setNeutralButton("勿扰权限") { _, _ ->
                runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29)
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName
            )
        else @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName
            )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun canDrawOverlay(): Boolean = Settings.canDrawOverlays(this)

    private fun checkPermissions() {
        val a = if (hasUsageAccess()) "✓" else "✗"
        val b = if (canDrawOverlay()) "✓" else "✗"
        statusText.text = "使用情况访问 $a    悬浮窗 $b"
    }
}
