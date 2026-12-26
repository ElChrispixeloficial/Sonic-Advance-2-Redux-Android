package com.chrispixel.sa2redux

import android.content.Context
import android.view.Gravity
import java.util.Locale

data class ControlPlacement(val cx: Float, val cy: Float, val sizeDp: Float)

data class ControlLayout(val placements: Map<String, ControlPlacement>) {
    operator fun get(id: String): ControlPlacement? = placements[id]

    fun with(id: String, placement: ControlPlacement): ControlLayout =
        copy(placements = placements + (id to placement))

    companion object {
        const val PREF_NAME = "sa2_control_layout"
        const val PREF_KEY = "layout_v1"
        const val DPAD = "DPAD"
        const val MIN_SIZE_DP = 48f
        const val MAX_SIZE_DP = 260f
        val ID_ORDER = listOf(DPAD, "A", "B", "L", "R", "START", "SELECT")

        fun load(context: Context): ControlLayout? {
            val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(PREF_KEY, null) ?: return null
            val map = HashMap<String, ControlPlacement>()
            for (line in raw.lineSequence()) {
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size != 4 || parts[0] !in ID_ORDER) continue
                val cx = parts[1].toFloatOrNull() ?: continue
                val cy = parts[2].toFloatOrNull() ?: continue
                val size = parts[3].toFloatOrNull() ?: continue
                if (cx !in 0f..1f || cy !in 0f..1f || size !in MIN_SIZE_DP..MAX_SIZE_DP) continue
                map[parts[0]] = ControlPlacement(cx, cy, size)
            }
            return if (ID_ORDER.all { map.containsKey(it) }) ControlLayout(map) else null
        }

        fun save(context: Context, layout: ControlLayout) {
            val text = ID_ORDER.mapNotNull { id ->
                val p = layout.placements[id] ?: return@mapNotNull null
                String.format(Locale.US, "%s %.5f %.5f %.2f", id, p.cx, p.cy, p.sizeDp)
            }.joinToString("\n")
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_KEY, text)
                .apply()
        }

        fun defaults(widthPx: Int, heightPx: Int, density: Float): ControlLayout {
            fun place(sizeDp: Int, gravity: Int, xDp: Int, yDp: Int): ControlPlacement {
                val side = sizeDp * density
                val x = xDp * density
                val y = yDp * density
                val cx = (if ((gravity and Gravity.RIGHT) == Gravity.RIGHT) {
                    widthPx - x - side / 2f
                } else {
                    x + side / 2f
                }) / widthPx.coerceAtLeast(1)
                val cy = (if ((gravity and Gravity.BOTTOM) == Gravity.BOTTOM) {
                    heightPx - y - side / 2f
                } else {
                    y + side / 2f
                }) / heightPx.coerceAtLeast(1)
                return ControlPlacement(cx.coerceIn(0f, 1f), cy.coerceIn(0f, 1f), sizeDp.toFloat())
            }
            return ControlLayout(mapOf(
                DPAD to place(190, Gravity.BOTTOM or Gravity.LEFT, 12, 12),
                "A" to place(72, Gravity.BOTTOM or Gravity.RIGHT, 16, 72),
                "B" to place(72, Gravity.BOTTOM or Gravity.RIGHT, 92, 16),
                "L" to place(64, Gravity.TOP or Gravity.LEFT, 16, 16),
                "R" to place(64, Gravity.TOP or Gravity.RIGHT, 16, 16),
                "START" to place(56, Gravity.TOP or Gravity.RIGHT, 96, 18),
                "SELECT" to place(56, Gravity.TOP or Gravity.LEFT, 96, 18)
            ))
        }

        fun clamp(placement: ControlPlacement, widthPx: Int, heightPx: Int, density: Float): ControlPlacement {
            val w = widthPx.coerceAtLeast(1)
            val h = heightPx.coerceAtLeast(1)
            val maxSize = minOf(w, h) / density * 0.9f
            val size = placement.sizeDp.coerceIn(
                MIN_SIZE_DP,
                maxOf(MIN_SIZE_DP, minOf(MAX_SIZE_DP, maxSize))
            )
            val halfX = size * density / 2f / w
            val halfY = size * density / 2f / h
            return ControlPlacement(
                placement.cx.coerceIn(halfX, (1f - halfX).coerceAtLeast(halfX)),
                placement.cy.coerceIn(halfY, (1f - halfY).coerceAtLeast(halfY)),
                size
            )
        }
    }
}
