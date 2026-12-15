package com.chiraglabs.meru.meru

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.chiraglabs.meru.MainActivity
import com.chiraglabs.meru.R

/**
 * Meru's one card in the shade (Meru 0.2 Card board), as the slice 0 spikes
 * found Android 16 behaves:
 * - The card sits on a default-importance channel with no sound and no
 *   vibration; low importance would hide it from the lock screen.
 * - A peek re-posts the same card on a high-importance silent channel, which
 *   shows it at the top of the screen for about five seconds. Anything posted
 *   while it shows stays on that channel, or the peek is cut short; after
 *   that the card goes back to its own channel and never peeks again.
 * - The mala is drawn as an image, once for light and once for dark; the
 *   layout's night variant shows the right one.
 */
object MeruNotifier {

    /** Outside every band the scheduler uses for habits, tasks and snoozes. */
    const val CARD_ID = 1_900_000_100
    const val CH_CARD = "meru_card"
    const val CH_PEEK = "meru_peek"

    /** A peek shows about 5 s; updates in this window stay on the peek channel. */
    const val PEEK_MS = 6_000L

    /**
     * After a peek the card settles back to the shade's buttons. Short enough
     * to wait for inside the broadcast that posted it, so it doesn't depend on
     * an exact alarm, which new installs aren't allowed by default.
     */
    const val SETTLE_MS = 6_500L

    /** An action's Undo stays this long. */
    const val UNDO_MS = 10_000L

    private const val SAFFRON = 0xFFE8891A.toInt()
    private const val INK = 0xFF1A1814.toInt()
    private const val INK_DARK = 0xFFEEEAE3.toInt()
    private const val MISSED = 0xFFBDB6AA.toInt()
    private const val MISSED_DARK = 0xFF5F5B53.toInt()

    @Volatile private var peekUntil = 0L

    /** What the current peek shows: a refresh while it's up keeps its buttons. */
    @Volatile private var lastPeek: MeruCard? = null

    /** While an Undo card shows, refreshes wait (real time). */
    @Volatile var holdUntil = 0L
        private set

    @Volatile private var lastPosted: Int? = null

    /** The card as last built: the bead's service holds it up as its notification (0.3). */
    @Volatile var lastBuilt: Notification? = null
        private set

    /** The last card posted survives the process, so a swiped card isn't brought back by a restart. */
    private fun lastPosted(context: Context): Int =
        lastPosted ?: MeruPrefs.flags(context).getInt(MeruPrefs.FLAG_LAST_CARD, 0).also { lastPosted = it }

    private fun setLastPosted(context: Context, hash: Int) {
        lastPosted = hash
        MeruPrefs.flags(context).edit().putInt(MeruPrefs.FLAG_LAST_CARD, hash).apply()
    }

    /** After a reboot or an update the shade is empty: the next post must show. */
    fun forgetLastPosted(context: Context) = setLastPosted(context, 0)

    fun holding(now: Long = System.currentTimeMillis()) = holdUntil > now

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val existing = runCatching { nm.notificationChannels.map { it.id }.toSet() }.getOrDefault(emptySet())
        val missing = buildList {
            if (CH_CARD !in existing) add(
                NotificationChannel(CH_CARD, "Meru’s card", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "One quiet card with what’s left today · no sound"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                },
            )
            if (CH_PEEK !in existing) add(
                NotificationChannel(CH_PEEK, "Meru’s peeks", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "The card shows itself for a moment when something is due · no sound"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                },
            )
        }
        if (missing.isNotEmpty()) nm.createNotificationChannels(missing)
    }

    /** Posts a decision: the peek if there is one, otherwise the card where it rests. */
    fun post(context: Context, loaded: MeruSource.Loaded, frame: MeruFrame) {
        val now = System.currentTimeMillis()
        val peek = frame.peek
        val peeking = peek == null && now < peekUntil
        // The same card again isn't posted, so a swiped card comes back only at the next change.
        val hash = listOf(frame.card, peek, peeking).hashCode()
        if (peek == null && hash == lastPosted(context)) return
        setLastPosted(context, hash)
        val n = when {
            peek != null -> {
                peekUntil = now + PEEK_MS
                lastPeek = peek
                build(context, loaded, peek, CH_PEEK, alert = true, peek = true, undo = null)
            }
            peeking -> build(context, loaded, lastPeek ?: frame.card, CH_PEEK, alert = false, peek = lastPeek != null, undo = null)
            else -> build(context, loaded, frame.card, CH_CARD, alert = false, peek = false, undo = null)
        }
        notify(context, n)
    }

    /** After an action: what happened, with Undo, for 10 s. */
    fun postUndo(context: Context, loaded: MeruSource.Loaded, card: MeruCard, undo: Intent) {
        holdUntil = System.currentTimeMillis() + UNDO_MS
        setLastPosted(context, 0)
        val channel = if (System.currentTimeMillis() < peekUntil) CH_PEEK else CH_CARD
        notify(context, build(context, loaded, card, channel, alert = false, peek = false, undo = undo))
    }

    /** A test peek (Settings › Notifications): the card as it rests now, shown on screen once. */
    fun peekNow(context: Context, loaded: MeruSource.Loaded, card: MeruCard) {
        peekUntil = System.currentTimeMillis() + PEEK_MS
        lastPeek = card
        setLastPosted(context, 0)
        notify(context, build(context, loaded, card, CH_PEEK, alert = true, peek = true, undo = null))
    }

    fun releaseHold() {
        holdUntil = 0L
        lastPosted = 0
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(CARD_ID)
        setLastPosted(context, 0)
        holdUntil = 0L
        peekUntil = 0L
    }

    /**
     * Before this process has built a card (the service restarted after a kill):
     * a quiet "Meru" until the next decision posts the real one, which must then
     * post even if it matches the last card of the old process.
     */
    fun standIn(context: Context): Notification {
        ensureChannels(context)
        setLastPosted(context, 0)
        return NotificationCompat.Builder(context, CH_CARD)
            .setSmallIcon(R.drawable.ic_meru_bead)
            .setColor(SAFFRON)
            .setContentTitle("Meru")
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openToday(context))
            .build()
    }

    private fun notify(context: Context, n: Notification) {
        lastBuilt = n
        ensureChannels(context)
        try {
            NotificationManagerCompat.from(context).notify(CARD_ID, n)
        } catch (_: SecurityException) {
            // Notifications not allowed: Settings › Meru shows the fix.
        }
    }

    private fun build(
        context: Context,
        loaded: MeruSource.Loaded,
        card: MeruCard,
        channel: String,
        alert: Boolean,
        peek: Boolean,
        undo: Intent?,
    ): Notification {
        val text = listOfNotNull(card.body.ifEmpty { null }, card.alert).joinToString(" · ")
        val b = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_meru_bead)
            .setColor(SAFFRON)
            .setSubText("Meru")
            .setContentTitle(card.title)
            .setContentText(text)
            .setShowWhen(false)
            .setOnlyAlertOnce(!alert)
            .setAutoCancel(false)
            .setSilent(false)
            .setCategory(if (peek) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(if (channel == CH_PEEK) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openToday(context))
        val mala = card.mala
        if (!peek && mala != null && mala.isNotEmpty()) {
            val light = beads(context, mala, dark = false, loaded.darkHues)
            val dark = beads(context, mala, dark = true, loaded.darkHues)
            val big = RemoteViews(context.packageName, R.layout.meru_card).apply {
                setTextViewText(R.id.meru_title, card.title)
                setTextViewText(R.id.meru_body, card.body)
                setViewVisibility(R.id.meru_body, if (card.body.isEmpty()) View.GONE else View.VISIBLE)
                setTextViewText(R.id.meru_alert, card.alert ?: "")
                setViewVisibility(R.id.meru_alert, if (card.alert == null) View.GONE else View.VISIBLE)
                setImageViewBitmap(R.id.meru_mala_light, light)
                setImageViewBitmap(R.id.meru_mala_dark, dark)
            }
            val small = RemoteViews(context.packageName, R.layout.meru_card_small).apply {
                setTextViewText(R.id.meru_title, card.title)
                setTextViewText(R.id.meru_count, "${card.kept} of ${card.total} kept")
                setTextViewText(R.id.meru_alert, card.alert ?: "")
                setViewVisibility(R.id.meru_alert, if (card.alert == null) View.GONE else View.VISIBLE)
                setImageViewBitmap(R.id.meru_mala_light, light)
                setImageViewBitmap(R.id.meru_mala_dark, dark)
            }
            b.setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(small)
                .setCustomBigContentView(big)
        } else {
            b.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        for (button in card.buttons.take(3)) {
            b.addAction(0, button.label, MeruActions.pendingIntent(context, loaded, card, button, if (button.action == MeruAction.UNDO) undo else null))
        }
        return b.build()
    }

    private fun openToday(context: Context): PendingIntent = PendingIntent.getActivity(
        context, CARD_ID,
        Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * Today's mala as an image: kept filled in its hue, an open habit a ring,
     * an open task an ink square, a missed one a grey ring. Long days get
     * smaller beads so the string still fits beside the count.
     */
    fun beads(context: Context, mala: List<Bead>, dark: Boolean, darkHues: Map<String, Int>): Bitmap {
        val dp = context.resources.displayMetrics.density
        val n = mala.size.coerceAtLeast(1)
        val sizeDp = (200f / (n * 1.42f)).coerceIn(7f, 12f)
        val size = sizeDp * dp
        val gap = size * 0.42f
        val stroke = (sizeDp / 6f).coerceAtLeast(1.5f) * dp
        val width = (n * size + (n - 1) * gap).toInt().coerceAtLeast(1) + 2
        val bmp = Bitmap.createBitmap(width, size.toInt() + 2, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val ink = if (dark) INK_DARK else INK
        val radius = size * 0.25f
        mala.forEachIndexed { i, bead ->
            val l = 1 + i * (size + gap)
            val t = 1f
            val hue = (if (dark) darkHues[bead.key] else null) ?: bead.hue ?: ink
            val half = stroke / 2
            when {
                bead.state == BeadState.MISSED -> {
                    p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.color = if (dark) MISSED_DARK else MISSED
                    if (bead.task) cv.drawRoundRect(l + half, t + half, l + size - half, t + size - half, radius, radius, p)
                    else cv.drawOval(l + half, t + half, l + size - half, t + size - half, p)
                }
                bead.task -> {
                    p.color = ink
                    if (bead.state == BeadState.KEPT) {
                        p.style = Paint.Style.FILL
                        cv.drawRoundRect(l, t, l + size, t + size, radius, radius, p)
                    } else {
                        p.style = Paint.Style.STROKE; p.strokeWidth = stroke
                        cv.drawRoundRect(l + half, t + half, l + size - half, t + size - half, radius, radius, p)
                    }
                }
                bead.state == BeadState.KEPT -> {
                    p.style = Paint.Style.FILL; p.color = hue
                    cv.drawOval(l, t, l + size, t + size, p)
                }
                else -> {
                    p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.color = hue
                    cv.drawOval(l + half, t + half, l + size - half, t + size - half, p)
                }
            }
        }
        return bmp
    }
}
