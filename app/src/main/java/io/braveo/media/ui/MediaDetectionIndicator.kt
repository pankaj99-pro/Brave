/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Tab-scoped, debounced detection indicator shown only for SUPPORTED media.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.ui.theme.LocalBravePalette
import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Maintains debounced, tab-scoped [MediaDetectionResult] state so rapid redirects
 * never flicker download affordances, and clears immediately on tab navigation.
 */
class TabMediaDetectionController(
    private val scope: CoroutineScope,
    private val debounceMs: Long = 300L
) {
    private val _tabResults = MutableStateFlow<Map<String, MediaDetectionResult>>(emptyMap())
    val tabResults: StateFlow<Map<String, MediaDetectionResult>> = _tabResults.asStateFlow()

    private val pendingJobs = mutableMapOf<String, Job>()

    fun onMediaDetected(tabId: String, result: MediaDetectionResult) {
        pendingJobs.remove(tabId)?.cancel()
        if (result.status != MediaDownloadStatus.SUPPORTED) {
            clearTab(tabId)
            return
        }
        pendingJobs[tabId] = scope.launch {
            delay(debounceMs)
            _tabResults.update { current -> current + (tabId to result) }
        }
    }

    fun clearTab(tabId: String) {
        pendingJobs.remove(tabId)?.cancel()
        _tabResults.update { current -> current - tabId }
    }

    fun isIndicatorVisibleForTab(tabId: String): Boolean =
        _tabResults.value[tabId]?.status == MediaDownloadStatus.SUPPORTED
}

@Composable
fun MediaDetectionIndicator(
    detectionResult: MediaDetectionResult?,
    onClick: (MediaDetectionResult) -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = detectionResult != null && detectionResult.status == MediaDownloadStatus.SUPPORTED
    val palette = LocalBravePalette.current

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val result = detectionResult ?: return@AnimatedVisibility
        val isYouTube = result.source is MediaSource.YouTube
        Surface(
            color = palette.accentPrimary,
            shape = RoundedCornerShape(18.dp),
            shadowElevation = 4.dp,
            modifier = Modifier
                .clip(RoundedCornerShape(18.dp))
                .clickable { onClick(result) }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isYouTube) "Download (YT)" else "Download",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
