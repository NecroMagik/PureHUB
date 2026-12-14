package com.necromagik.purehub.service

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings

object CaffeinePreferences {
    private const val PREFS_NAME = "purehub_caffeine_prefs"
    private const val KEY_TIMERS = "caffeine_timer_steps"

    const val INFINITE_MINUTES = -1
    val DEFAULT_STEPS = listOf(3, 5, 10, 30)

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Возвращает все шаги таймера + неудаляемый режим бесконечности (INFINITE_MINUTES) в конце.
     */
    fun getTimerSteps(context: Context): List<Int> {
        val raw = getPrefs(context).getString(KEY_TIMERS, null)
        val customSteps = raw?.split(",")
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.filter { it > 0 }
            ?.distinct()
            ?.sorted()
            ?.ifEmpty { DEFAULT_STEPS }
            ?: DEFAULT_STEPS

        return customSteps + INFINITE_MINUTES
    }

    /**
     * Сохраняет пользовательские шаги (> 0). Бесконечность всегда добавляется автоматически.
     */
    fun saveTimerSteps(context: Context, steps: List<Int>) {
        val filtered = steps.filter { it > 0 }.distinct().sorted()
        val serialized = (if (filtered.isEmpty()) DEFAULT_STEPS else filtered).joinToString(",")
        getPrefs(context).edit().putString(KEY_TIMERS, serialized).apply()
    }

    /**
     * Читает дефолтный тайм-аут отключения экрана из настроек Android (в мс).
     */
    fun getSystemScreenTimeoutMs(context: Context): Long {
        return try {
            Settings.System.getLong(
                context.contentResolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                30_000L
            ).coerceAtLeast(1000L)
        } catch (_: Throwable) {
            30_000L
        }
    }

    /**
     * Форматирует системный тайм-аут для уведомлений и UI (например: "15 сек", "1 мин", "30 мин").
     */
    fun formatSystemTimeout(context: Context): String {
        val totalSeconds = (getSystemScreenTimeoutMs(context) / 1000L).toInt()
        return when {
            totalSeconds < 60 -> "$totalSeconds сек"
            totalSeconds % 60 == 0 -> "${totalSeconds / 60} мин"
            else -> "${totalSeconds / 60} мин ${totalSeconds % 60} сек"
        }
    }
}