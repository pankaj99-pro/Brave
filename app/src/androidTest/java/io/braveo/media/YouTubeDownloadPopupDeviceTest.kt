package io.braveo.media

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fullscreen.tube.ui.theme.BraveTheme
import io.braveo.media.model.DefaultMediaQualityCatalogBuilder
import io.braveo.media.model.YouTubeDownloadStatus
import io.braveo.media.ui.MediaDetectionIndicator
import io.braveo.media.ui.MediaDownloadSheet
import io.braveo.media.youtube.OkHttpInnerTubeTransport
import io.braveo.media.youtube.YouTubeCapabilityClassifier
import io.braveo.media.youtube.YouTubeStreamResolver
import io.braveo.media.youtube.cipher.CipherDeobfuscator
import io.braveo.media.youtube.cipher.CipherExtractor
import io.braveo.media.youtube.cipher.CipherWebView
import io.braveo.media.youtube.cipher.DynamicPlayerJsEngine
import io.braveo.media.youtube.cipher.OkHttpPlayerJsSource
import io.braveo.media.youtube.potoken.PoTokenGenerator
import io.braveo.media.youtube.potoken.PoTokenWebView
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class YouTubeDownloadPopupDeviceTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun liveYouTubeResolutionAndDownloadPopupRenderOnDevice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val httpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        val resolver = YouTubeStreamResolver(
            transport = OkHttpInnerTubeTransport(httpClient),
            cipherDeobfuscator = CipherDeobfuscator(
                playerJsEngine = DynamicPlayerJsEngine(
                    source = OkHttpPlayerJsSource(httpClient),
                    cacheDir = File(context.cacheDir, "test_player_js")
                ),
                extractor = CipherExtractor(),
                runner = CipherWebView(context)
            ),
            poTokenGenerator = PoTokenGenerator { PoTokenWebView(context, httpClient) }
        )
        val classifier = YouTubeCapabilityClassifier(
            streamProbe = resolver,
            clientOrder = YouTubeCapabilityClassifier.PRIORITY_CLIENT_ORDER
        )

        val classification = runBlocking { resolver.classify("jNQXAC9IVRw") }
        assertEquals(
            "Expected SUPPORTED for YouTube video jNQXAC9IVRw, got ${classification.status} (${classification.reason})",
            YouTubeDownloadStatus.SUPPORTED,
            classification.status
        )

        val detection = classifier.toMediaDetectionResult(classification).let {
            it.copy(metadata = it.metadata.copy(title = "Me at the zoo"))
        }
        val catalog = DefaultMediaQualityCatalogBuilder(allowTrackCombination = true).build(detection)
        assertTrue("Expected non-empty format catalog", catalog.hasOptions)

        var showPopup by mutableStateOf(false)
        composeRule.setContent {
            BraveTheme(darkTheme = true) {
                MediaDetectionIndicator(
                    detectionResult = detection,
                    onClick = { showPopup = true }
                )
                if (showPopup) {
                    MediaDownloadSheet(
                        detectionResult = detection,
                        catalog = catalog,
                        onSelectOption = { showPopup = false },
                        onDismiss = { showPopup = false }
                    )
                }
            }
        }

        // Tap the YouTube download indicator pill to open the download popup
        composeRule.onNodeWithText("Download (YT)").assertIsDisplayed().performClick()

        // Verify the YouTube download popup sheet renders title, YouTube badge, tabs, and formats
        composeRule.onNodeWithText("Me at the zoo").assertIsDisplayed()
        composeRule.onNodeWithText("YouTube").assertIsDisplayed()
        composeRule.onNodeWithText("Video").assertIsDisplayed()
        composeRule.onNodeWithText("Audio").assertIsDisplayed()
        composeRule.onAllNodesWithText("Download").onFirst().assertIsDisplayed()
    }
}
