package com.walkman.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.walkman.tv.playback.LyricLine
import com.walkman.tv.playback.LyricParser
import com.walkman.tv.playback.PlaybackController
import kotlinx.coroutines.delay

/**
 * Index of the lyric line to highlight right now, shifted by the user's 歌词显示时机 setting
 * ([offsetMs] > 0 = show early, < 0 = show late).
 *
 * Reads the player position directly instead of PlaybackState.positionMs: that one only ticks once
 * a second, so lines would switch up to 1s late and a 0.5s offset would be meaningless. Callers
 * only recompose when the line actually changes.
 */
@Composable
fun rememberActiveLyricIndex(
    controller: PlaybackController,
    lyrics: List<LyricLine>,
    offsetMs: Int,
): Int {
    fun current() = LyricParser.activeIndex(controller.livePositionMs, offsetMs, lyrics)
    var active by remember(lyrics, offsetMs) { mutableIntStateOf(current()) }
    LaunchedEffect(lyrics, offsetMs) {
        while (lyrics.isNotEmpty()) {
            active = current()
            delay(LYRIC_POLL_MS)
        }
    }
    return active
}

private const val LYRIC_POLL_MS = 100L
