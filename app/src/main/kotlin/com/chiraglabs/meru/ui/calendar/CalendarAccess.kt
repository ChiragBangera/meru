package com.chiraglabs.meru.ui.calendar

import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.components.PrimaryButton

/**
 * Android said no without asking: it would have to be willing to ask again before the no or after it.
 * [before] and [after]: whether Android says Meru should explain itself, which is only between a first no and the last one.
 */
internal fun refusedForGood(before: Boolean, after: Boolean) = !before && !after

/**
 * Android's yes to calendar access, then [onYes]. Where Android doesn't ask any more, a sheet says so and
 * leads to its settings, and coming back with access given goes on by itself. Returns the call that asks.
 */
@Composable
internal fun rememberCalendarAccess(permissions: Array<String>, onYes: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val yes by rememberUpdatedState(onYes)
    var before by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    fun given() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (given()) yes() else if (refusedForGood(before, activity.explains(permissions))) blocked = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (blocked && given()) { blocked = false; yes() } }
    if (blocked) MeruSheet(onDismissRequest = { blocked = false }) {
        SheetBody(buttons = {
            PrimaryButton("Open Android settings", { context.openAppSettings() }, Modifier.fillMaxWidth())
            QuietButton("Not now") { blocked = false }
        }) {
            SheetTitle("Calendar access is off", Modifier.padding(top = 14.dp))
            SheetWords("Turn it on for Meru in Android’s settings, under Permissions. Then come back here.", Modifier.padding(top = 4.dp, bottom = 14.dp))
        }
    }
    return { before = activity.explains(permissions); ask.launch(permissions) }
}

private fun Activity?.explains(permissions: Array<String>) = this != null && permissions.any(::shouldShowRequestPermissionRationale)
