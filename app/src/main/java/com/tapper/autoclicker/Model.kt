package com.tapper.autoclicker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Одно действие: тап в точке (x1,y1) или свайп из (x1,y1) в (x2,y2). */
class ClickAction(
    var type: Int = TAP,
    var x1: Float = 0f,
    var y1: Float = 0f,
    var x2: Float = 0f,
    var y2: Float = 0f,
    var delayMs: Long = 300,      // пауза после действия
    var durationMs: Long = 50     // длительность нажатия / свайпа
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        put("x1", x1.toDouble())
        put("y1", y1.toDouble())
        put("x2", x2.toDouble())
        put("y2", y2.toDouble())
        put("delayMs", delayMs)
        put("durationMs", durationMs)
    }

    companion object {
        const val TAP = 0
        const val SWIPE = 1

        fun fromJson(o: JSONObject) = ClickAction(
            o.optInt("type", TAP),
            o.optDouble("x1", 0.0).toFloat(),
            o.optDouble("y1", 0.0).toFloat(),
            o.optDouble("x2", 0.0).toFloat(),
            o.optDouble("y2", 0.0).toFloat(),
            o.optLong("delayMs", 300),
            o.optLong("durationMs", 50)
        )

        /** Новое действие с позицией по умолчанию (по центру экрана, со сдвигом). */
        fun create(ctx: Context, type: Int, index: Int): ClickAction {
            val dm = ctx.resources.displayMetrics
            val w = dm.widthPixels.toFloat()
            val h = dm.heightPixels.toFloat()
            val shift = (index % 6) * 30f * dm.density
            return if (type == TAP) {
                ClickAction(TAP, w / 2f - 90f * dm.density + shift, h * 0.45f + shift, 0f, 0f, 300, 50)
            } else {
                ClickAction(SWIPE, w / 2f + shift, h * 0.65f, w / 2f + shift, h * 0.35f, 500, 300)
            }
        }
    }
}

class Config(
    var cycles: Int = 0,          // 0 = бесконечно
    var stopAfterMin: Int = 0,    // 0 = не останавливать по времени
    var randomPx: Int = 0,        // случайный разброс точки
    var cycleDelayMs: Long = 0    // пауза между циклами
)

object Store {
    private const val PREFS = "autoclicker"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadActions(ctx: Context): MutableList<ClickAction> {
        val raw = prefs(ctx).getString("actions", null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { ClickAction.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun saveActions(ctx: Context, list: List<ClickAction>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("actions", arr.toString()).apply()
    }

    fun loadConfig(ctx: Context): Config {
        val p = prefs(ctx)
        return Config(
            p.getInt("cycles", 0),
            p.getInt("stopAfterMin", 0),
            p.getInt("randomPx", 0),
            p.getLong("cycleDelayMs", 0)
        )
    }

    fun saveConfig(ctx: Context, c: Config) {
        prefs(ctx).edit()
            .putInt("cycles", c.cycles)
            .putInt("stopAfterMin", c.stopAfterMin)
            .putInt("randomPx", c.randomPx)
            .putLong("cycleDelayMs", c.cycleDelayMs)
            .apply()
    }
}
