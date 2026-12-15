package com.chiraglabs.meru.widget

import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.chiraglabs.meru.ui.theme.InkSaffron

/** The widgets' colours: Meru's own tokens, light or dark by the app's Appearance. */
internal class WidgetPaint(dark: Boolean) {
    val card = (if (dark) InkSaffron.CardDark else InkSaffron.Card).toArgb()
    val ink = (if (dark) InkSaffron.InkDark else InkSaffron.Ink).toArgb()
    val ink2 = (if (dark) InkSaffron.Ink2Dark else InkSaffron.Ink2).toArgb()
    val ink3 = (if (dark) InkSaffron.Ink3Dark else InkSaffron.Ink3).toArgb()
    val sunken = (if (dark) InkSaffron.LiftedDark else InkSaffron.Sunken).toArgb()
    val line = (if (dark) Color(0xFF2A2723) else Color(0xFFEEEBE5)).toArgb()
    val nowText = (if (dark) InkSaffron.SaffronNowDark else InkSaffron.SaffronText).toArgb()
    val nowFill = InkSaffron.SaffronLight.toArgb()
    val onNow = Color(0xFF2A1A10).toArgb()
    val kept = (if (dark) InkSaffron.KeptDark else InkSaffron.Kept).toArgb()
    val onKept = (if (dark) InkSaffron.PaperDark else Color.White).toArgb()
    val overdue = (if (dark) Color(0xFFF08A7C) else Color(0xFFC2412F)).toArgb()
    /** The Calendar widget's quiet bar beside each thing (board 2). */
    val bar = (if (dark) Color(0xFF3A3631) else Color(0xFFE6E1D8)).toArgb()
}

internal fun RemoteViews.words(view: Int, text: CharSequence, color: Int) {
    setTextViewText(view, text)
    setTextColor(view, color)
    setViewVisibility(view, if (text.isEmpty()) View.GONE else View.VISIBLE)
}

internal fun RemoteViews.tint(view: Int, color: Int) = setInt(view, "setColorFilter", color)

internal fun RemoteViews.show(view: Int, on: Boolean) = setViewVisibility(view, if (on) View.VISIBLE else View.GONE)

internal fun RemoteViews.pill(frame: Int, bg: Int, text: Int, label: String, fill: Int, ink: Int) {
    show(frame, true)
    setTextViewText(text, label)
    setTextColor(text, ink)
    tint(bg, fill)
}
