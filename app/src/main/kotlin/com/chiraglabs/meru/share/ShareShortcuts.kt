package com.chiraglabs.meru.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.HabitEntity
import com.chiraglabs.meru.ui.components.habitImageVector
import com.chiraglabs.meru.ui.tasks.TaskIcons
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.theme.InkSaffron
import kotlinx.coroutines.flow.first

/**
 * The direct targets in Android's share sheet (review change 08–09): Add task
 * always, Save for <practice> for the last two practices saved for. Android
 * adds the Meru badge and decides the order; we only publish them.
 */
object ShareShortcuts {
    const val CATEGORY = "com.chiraglabs.meru.category.SHARE_TARGET"
    private const val ADD_TASK = "share_add_task"
    private const val SAVE_FOR = "share_save_for_"
    private const val PRACTICES = 2

    /** Tells Android a target was used, so it ranks higher in the share sheet next time. */
    fun reportUsed(context: Context, habitId: Long?) {
        runCatching { ShortcutManagerCompat.reportShortcutUsed(context, if (habitId == null) ADD_TASK else SAVE_FOR + habitId) }
    }

    /** The habit a "Save for" shortcut points at, or null for Add task / none. */
    fun habitIdOf(shortcutId: String?): Long? = shortcutId?.removePrefix(SAVE_FOR)?.takeIf { shortcutId.startsWith(SAVE_FOR) }?.toLongOrNull()

    /**
     * Rebuilds the targets from the saved links; call after any save, undo or
     * archive. Runs at every app start too, so when the targets are what was
     * last published (and still there) it draws and publishes nothing.
     */
    suspend fun refresh(context: Context) {
        val ctx = context.applicationContext
        val repo = (ctx as MeruApp).repository
        val live = repo.habits.first()
        val picks = repo.recentlySavedForHabitIds().mapNotNull { id -> live.firstOrNull { it.id == id } }.take(PRACTICES)
        val signature = (listOf(ADD_TASK) + picks.map { "${it.id}|${it.title}|${it.colorKey}|${it.icon}" }).joinToString("\n")
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val published = runCatching { ShortcutManagerCompat.getDynamicShortcuts(ctx).size }.getOrDefault(0)
        if (prefs.getString(KEY_SIGNATURE, null) == signature && published == picks.size + 1) return
        val shortcuts = listOf(addTask(ctx)) + picks.mapIndexed { i, h -> saveFor(ctx, h, rank = i + 1) }
        runCatching {
            ShortcutManagerCompat.removeAllDynamicShortcuts(ctx)
            val ok = ShortcutManagerCompat.addDynamicShortcuts(ctx, shortcuts)
            if (ok) prefs.edit().putString(KEY_SIGNATURE, signature).apply()
            if (com.chiraglabs.meru.BuildConfig.DEBUG) android.util.Log.d("Meru", "Share shortcuts: ${shortcuts.map { it.id }} ok=$ok")
        }.onFailure { android.util.Log.w("Meru", "Share shortcuts not published", it) }
    }

    private const val PREFS = "share_shortcuts"
    private const val KEY_SIGNATURE = "published"

    private fun base(ctx: Context, id: String, label: String, icon: Bitmap, rank: Int) =
        ShortcutInfoCompat.Builder(ctx, id)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithAdaptiveBitmap(icon))
            .setCategories(setOf(CATEGORY))
            .setRank(rank)
            .setIntent(Intent(ctx, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain"))

    private fun addTask(ctx: Context): ShortcutInfoCompat =
        base(ctx, ADD_TASK, "Add task", roundIcon(InkSaffron.Ink, InkSaffron.Saffron, TaskIcons.Plus), rank = 0).build()

    private fun saveFor(ctx: Context, h: HabitEntity, rank: Int): ShortcutInfoCompat {
        val hue = HabitAccentPalette.resolve(h.colorKey, h.id, darkTheme = false)
        return base(ctx, SAVE_FOR + h.id, SharePractices.shortcutLabel(h.title), roundIcon(hue.container, hue.main, habitImageVector(h.icon)), rank).build()
    }

    /** An adaptive icon: [bg] fills it, [glyph] sits in the safe zone in [fg]. */
    private fun roundIcon(bg: Color, fg: Color, glyph: ImageVector): Bitmap {
        val size = 216 // 108 dp at 2x; the middle 66 dp is the visible circle
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(bg.toArgb())
        val glyphPx = size * 0.30f
        val scale = glyphPx / glyph.viewportWidth
        val m = Matrix().apply {
            postScale(scale, scale)
            postTranslate((size - glyphPx) / 2f, (size - glyphPx) / 2f)
        }
        drawGroup(c, glyph.root, m, fg.toArgb(), scale)
        return bmp
    }

    private fun drawGroup(c: Canvas, group: VectorGroup, m: Matrix, color: Int, scale: Float) {
        group.forEach { node ->
            when (node) {
                is VectorGroup -> drawGroup(c, node, m, color, scale)
                is VectorPath -> {
                    val p = node.pathData.toPath().asAndroidPath().apply { transform(m) }
                    val stroked = node.stroke != null && node.fill == null
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = color
                        style = if (stroked) Paint.Style.STROKE else Paint.Style.FILL
                        strokeWidth = node.strokeLineWidth * scale * 1.1f
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    c.drawPath(p, paint)
                }
            }
        }
    }
}
