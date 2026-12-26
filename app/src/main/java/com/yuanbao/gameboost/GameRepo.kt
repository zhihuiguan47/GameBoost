package com.yuanbao.gameboost

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import java.util.Calendar

data class GameInfo(
    val pkg: String,
    val label: String,
    val todayMs: Long,
    val weekMs: Long
)

object GameRepo {

    private val KEYWORDS = listOf(
        "game", "games", "游戏", "王者", "荣耀", "和平", "精英", "原神", "崩坏",
        "明日方舟", "阴阳师", "第五人格", "金铲铲", "蛋仔", "光遇", "迷你世界",
        "穿越火线", "英雄联盟", "永劫无间", "逆水寒", "天涯明月刀", "梦幻西游",
        "supercell", "tencent.tmgp", "netease", "mihoyo", "hypergryph", "lilith"
    )

    fun scan(context: Context, includeAll: Boolean = false): List<GameInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= 33)
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        else @Suppress("DEPRECATION") pm.queryIntentActivities(intent, 0)

        val usage = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val dayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val weekStart = dayStart - 6 * 86400_000L

        val stats = usage.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, weekStart, now)
            ?: emptyList()
        val map = stats.groupBy { it.packageName }

        return resolved.mapNotNull { ri ->
            val ai = ri.activityInfo?.applicationInfo ?: return@mapNotNull null
            val pkg = ai.packageName
            if (pkg == context.packageName) return@mapNotNull null

            val label = pm.getApplicationLabel(ai).toString()
            val isGameFlag = (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
            val hitKeyword = KEYWORDS.any {
                pkg.lowercase().contains(it) || label.lowercase().contains(it)
            }
            if (!includeAll && !isGameFlag && !hitKeyword) return@mapNotNull null

            val entries = map[pkg] ?: emptyList()
            val today = entries.filter { it.lastTimeUsed >= dayStart }.sumOf { it.totalTimeInForeground }
            val week = entries.sumOf { it.totalTimeInForeground }

            GameInfo(pkg, label, today, week)
        }.sortedByDescending { it.todayMs }
    }
}
