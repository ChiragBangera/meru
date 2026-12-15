package com.chiraglabs.meru.ui.social

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chiraglabs.meru.MeruApp
import com.chiraglabs.meru.data.Schedule
import com.chiraglabs.meru.ui.components.MeruSegmented
import com.chiraglabs.meru.ui.components.MeruSheet
import com.chiraglabs.meru.ui.habits.HabitHistoryViewModel
import com.chiraglabs.meru.ui.habits.HabitHistoryViewModelFactory
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.HabitAccentPalette
import com.chiraglabs.meru.ui.theme.elevation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Share a practice moment (board ShareCard): a 9:16 preview, four layouts,
 * three backgrounds, then save the image or hand it to a story or feed.
 */
@Composable
fun ShareCardSheet(habitId: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as MeruApp
    val vm: HabitHistoryViewModel = viewModel(
        key = "share-$habitId",
        factory = HabitHistoryViewModelFactory(habitId, app.repository),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val habit = state.habit
    val today = remember { Schedule.startOfDayMillis(System.currentTimeMillis()) }
    val moment = remember(habit, state.plan, state.totalMinutes, state.lifetimeCount) {
        habit?.let { ShareMoment.of(it, state.plan?.score, state.totalMinutes, state.lifetimeCount, today) }
    }
    // The card is an image: the hue is the light one whatever the app theme.
    val hue = remember(habit) { habit?.let { HabitAccentPalette.resolve(it.colorKey, it.id, false).main } ?: Color(0xFF716CBB) }

    var layout by rememberSaveable { mutableStateOf(ShareLayout.STATS) }
    var back by rememberSaveable { mutableStateOf(ShareBack.PHOTO) }
    var photoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }
    var saved by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            photoUri = uri
            back = ShareBack.PHOTO
        }
    }
    LaunchedEffect(photoUri) {
        val uri = photoUri ?: return@LaunchedEffect
        // Decode and downscale off the main thread: a 12 MP photo is heavy.
        photo = withContext(Dispatchers.Default) { decodeSampled(context, uri) }?.asImageBitmap()
    }
    LaunchedEffect(saved) {
        if (saved) {
            delay(2000)
            saved = false
        }
    }

    fun render(): Bitmap? = moment?.let { ShareCardArt.export(it, layout, back, photo, hue, measurer) }

    MeruSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Share a practice moment",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = onDismiss, modifier = Modifier.padding(end = 0.dp).size(44.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", modifier = Modifier.size(20.dp))
                }
            }

            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                    val shape = RoundedCornerShape(22.dp)
                    val m = moment
                    Box(
                        Modifier
                            .size(width = 236.dp, height = 420.dp)
                            .elevation(Elevation.E2, shape)
                            .clip(shape)
                            .semantics { contentDescription = m?.let { previewWords(it, layout) } ?: "Preview" },
                    ) {
                        if (m != null) {
                            Canvas(Modifier.matchParentSize()) {
                                ShareCardArt.draw(this, m, layout, back, photo, hue, measurer, preview = true)
                            }
                        }
                    }
                }

                SectionLabel("LAYOUT", top = 16.dp)
                MeruSegmented(
                    options = ShareLayout.entries,
                    selectedOption = layout,
                    onSelect = { layout = it },
                    labelProvider = { it.label },
                    height = 42.dp,
                    modifier = Modifier.fillMaxWidth(),
                )

                SectionLabel("BACKGROUND", top = 14.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShareBack.entries.forEach { b ->
                        BackTile(
                            back = b,
                            selected = b == back,
                            photo = photo,
                            modifier = Modifier.weight(1f),
                        ) {
                            // Photo opens the picker until a photo is chosen, and again to change it.
                            if (b == ShareBack.PHOTO && (photo == null || back == ShareBack.PHOTO)) {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                            back = b
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 26.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val sticker = layout == ShareLayout.STICKER
                val saveLabel = when {
                    saved -> "Saved"
                    sticker -> "Export PNG"
                    else -> "Save image"
                }
                val btn = RoundedCornerShape(18.dp)
                Box(
                    Modifier
                        .height(54.dp)
                        .elevation(Elevation.E1, btn)
                        .clip(btn)
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(enabled = moment != null && !busy, role = Role.Button) {
                            scope.launch {
                                busy = true
                                val bmp = render()
                                if (bmp != null) saved = saveToPictures(context, bmp, moment!!.title)
                                busy = false
                            }
                        }
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(saveLabel, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp), maxLines = 1)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(54.dp)
                        .elevation(Elevation.E2, btn)
                        .clip(btn)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(enabled = moment != null && !busy, role = Role.Button) {
                            scope.launch {
                                busy = true
                                val bmp = render()
                                if (bmp != null) shareImage(context, bmp, moment!!.title)
                                busy = false
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Shrinks rather than cuts off on a narrow phone at large font.
                    BasicText(
                        "Share to story or feed",
                        style = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onPrimary),
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 15.sp),
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, top: androidx.compose.ui.unit.Dp) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = top, bottom = 8.dp),
    )
}

@Composable
private fun BackTile(back: ShareBack, selected: Boolean, photo: ImageBitmap?, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .height(44.dp)
            .elevation(if (selected) Elevation.E2 else Elevation.E1, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .then(if (selected) Modifier.border(2.dp, ink, shape) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val sw = RoundedCornerShape(6.dp)
        Box(
            Modifier
                .size(18.dp)
                .clip(sw)
                .then(
                    when (back) {
                        ShareBack.PHOTO -> if (photo != null) Modifier else Modifier.background(Brush.linearGradient(listOf(Color(0xFF6E7FA0), Color(0xFFF6C28B))))
                        ShareBack.PAPER -> Modifier.background(Color(0xFFF5F3EE))
                        ShareBack.INK -> Modifier.background(Color(0xFF1A1814))
                    },
                )
                .border(1.dp, ink.copy(alpha = if (com.chiraglabs.meru.ui.theme.isDarkScheme) 0.28f else 0.12f), sw),
        ) {
            if (back == ShareBack.PHOTO && photo != null) {
                androidx.compose.foundation.Image(
                    photo,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(back.label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp), maxLines = 1)
    }
}

private fun previewWords(m: ShareMoment, layout: ShareLayout): String = when (layout) {
    ShareLayout.STATS -> "Preview: ${m.kicker.lowercase()}, ${m.big}, ${m.line}"
    ShareLayout.RING -> "Preview: ${m.title} strength ${m.strength}"
    ShareLayout.MINIMAL -> "Preview: ${m.headline.replace('\n', ' ')} ${ShareMoment.TAGLINE}"
    ShareLayout.STICKER -> "Preview: sticker, ${m.title}, ${m.stickerBig}, ${m.stickerLine}"
}

private fun decodeSampled(context: Context, uri: Uri, reqW: Int = ShareCardArt.EXPORT_W, reqH: Int = ShareCardArt.EXPORT_H): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    // Halve while either side is still twice the target.
    while (bounds.outWidth / (sample * 2) >= reqW || bounds.outHeight / (sample * 2) >= reqH) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
} catch (e: Exception) {
    null
}

private fun fileName(title: String) =
    "meru_" + title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "practice" } + "_${System.currentTimeMillis()}.png"

/** Pictures/Meru, which needs no permission. */
private suspend fun saveToPictures(context: Context, bitmap: Bitmap, title: String): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val name = fileName(title)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Meru")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    }.getOrDefault(false)
}

private suspend fun shareImage(context: Context, bitmap: Bitmap, title: String) {
    val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
    val file = withContext(Dispatchers.IO) {
        // Old share images can hold private photos: keep a day's worth at most.
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        shareDir.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { runCatching { it.delete() } }
        File(shareDir, fileName(title)).also { f -> FileOutputStream(f).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Lets the chooser show the image.
        clipData = ClipData.newUri(context.contentResolver, "Meru", uri)
    }
    context.startActivity(Intent.createChooser(intent, null))
}
