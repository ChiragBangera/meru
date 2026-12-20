package com.chiraglabs.meru.live

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * What the app that holds Meru Live decides. Inside Meru, voice reaches Meru's data directly
 * and Play updates the app; the separate GitHub app reaches Meru through its voice door and
 * updates itself. Set once, in the host's Application.onCreate.
 */
object LiveHost {
    /** The Meru to talk to, or why there's none. Default: Meru's voice door (the separate app). */
    @Volatile var findMeru: (Context) -> Pair<MeruPort?, String> = { RealMeru.find(it) }

    /** The screen the widget and the notification open, to talk ([LiveWidget.TALK]) or just to look (null). */
    @Volatile var open: (Context, String?) -> Intent = { context, action ->
        if (action == null) Intent(context, MainActivity::class.java)
        else Intent(action).setComponent(ComponentName(context, "com.chiraglabs.meru.live.WidgetEntry"))
    }

    /** Only the separate GitHub app updates itself; inside Meru, Play does. */
    @Volatile var selfUpdate: Boolean = false

    /** The host app's version, for the menu. */
    fun version(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
}
