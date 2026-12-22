package com.chiraglabs.meru.data

import android.content.Context

/** The app's own database, new and empty for [use], and gone afterwards so no other test in this run meets it closed. */
internal fun <T> withAppDatabase(context: Context, use: (AppDatabase) -> T): T {
    forgetAppDatabase()
    context.deleteDatabase(AppDatabase.FILE_NAME)
    return try { use(AppDatabase.get(context)) } finally { forgetAppDatabase() }
}

private fun forgetAppDatabase() {
    val field = AppDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }
    (field.get(null) as AppDatabase?)?.close()
    field.set(null, null)
}
