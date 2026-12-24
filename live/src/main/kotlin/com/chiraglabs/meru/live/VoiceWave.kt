package com.chiraglabs.meru.live

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Your voice as a wave, the newest loudness on the right. Decoration only; the words beside it say the same. */
@Composable
fun VoiceWave(voice: Voice, modifier: Modifier = Modifier) = VoiceRing(voice, modifier)
