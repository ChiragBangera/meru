package com.chiraglabs.meru.data

// Times in words (Build plan §2 · Words and numbers): 6:40 am · 6 am · noon ·
// 6:30–7:10 am · 3–3:30 pm. A 24-hour phone gets 06:40 and 06:30–07:10.

/** "6:40 am", "6 am", "noon", "midnight"; "06:40" on a 24-hour phone. */
fun clockWords(minuteOfDay: Int, is24Hour: Boolean = false): String {
    val m = Math.floorMod(minuteOfDay, 24 * 60)
    val h = m / 60
    val mm = m % 60
    if (is24Hour) return String.format(java.util.Locale.US, "%02d:%02d", h, mm)
    if (mm == 0 && h == 12) return "noon"
    if (mm == 0 && h == 0) return "midnight"
    return clockNumber(h, mm) + if (h < 12) " am" else " pm"
}

/** "6:30–7:10 am", "11:40 am–12:20 pm", "3–3:30 pm": am/pm once when both ends share it. */
fun clockRange(startMinute: Int, endMinute: Int, is24Hour: Boolean = false): String {
    if (is24Hour) return clockWords(startMinute, true) + "–" + clockWords(endMinute, true)
    val s = Math.floorMod(startMinute, 24 * 60)
    val e = Math.floorMod(endMinute, 24 * 60)
    val sameHalf = (s < 12 * 60) == (e < 12 * 60) && s / 60 != 12 && e / 60 != 12 && s != 0 && e != 0
    return if (sameHalf) {
        clockNumber(s / 60, s % 60) + "–" + clockWords(e)
    } else {
        clockWords(s) + "–" + clockWords(e)
    }
}

private fun clockNumber(h: Int, mm: Int): String {
    val h12 = if (h % 12 == 0) 12 else h % 12
    return if (mm == 0) "$h12" else String.format(java.util.Locale.US, "%d:%02d", h12, mm)
}
