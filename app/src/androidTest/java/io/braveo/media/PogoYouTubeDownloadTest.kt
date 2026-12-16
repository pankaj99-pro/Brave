package io.braveo.media

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fullscreen.tube.MainActivity
import io.braveo.media.download.db.MediaDownloadDatabase
import io.braveo.media.download.db.MediaDownloadState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class PogoYouTubeDownloadTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun searchPogoPlayVideoAndDownloadOnDevice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val dao = MediaDownloadDatabase.getInstance(context).mediaDownloadDao()

        // Clear prior Room records so we observe this exact download
        runBlocking {
            dao.observeAll().first().forEach { dao.deleteById(it.id) }
        }

        // 1. Tap YouTube on the home page if we landed on NewTabPage
        runCatching {
            composeRule.waitUntil(timeoutMillis = 4_000L) {
                composeRule.onAllNodesWithText("YouTube").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onAllNodesWithText("YouTube").onFirst().performClick()
        }

        // 2. Locate the active WebView and load YouTube search for "pogo"
        val webView = waitForWebView(timeoutMs = 15_000L)
        assertNotNull("Expected YouTubeWebView to be attached", webView)

        var currentUrl: String? = null
        instrumentation.runOnMainSync { currentUrl = webView!!.url }
        if (currentUrl?.contains("/watch?v=") != true) {
            instrumentation.runOnMainSync {
                webView!!.loadUrl("https://m.youtube.com/results?search_query=pogo")
            }

            // 3. Wait for a video result link and click it to start playback
            val clickedWatch = waitUntil(timeoutMs = 30_000L) {
                var found = false
                instrumentation.runOnMainSync {
                    webView!!.evaluateJavascript(
                        """
                        (function(){
                          var links = document.querySelectorAll('ytm-video-with-context-renderer a[href*="/watch?v="], a[href*="/watch?v="]');
                          for (var i = 0; i < links.length; i++) {
                            if (links[i].href && links[i].href.indexOf('/watch?v=') !== -1) {
                              links[i].click();
                              return 'clicked';
                            }
                          }
                          return '';
                        })();
                        """.trimIndent()
                    ) { res ->
                        if (res?.contains("clicked") == true) found = true
                    }
                }
                Thread.sleep(700L)
                found
            }
            assertTrue("Expected to find and click a 'pogo' YouTube video result", clickedWatch)
        }

        Thread.sleep(2500L)
        saveScreenshot("step1_playing_video.png")

        // 4. Wait for the "Download Media" pill to appear once YouTubeStreamResolver classifies SUPPORTED
        composeRule.waitUntil(timeoutMillis = 30_000L) {
            composeRule.onAllNodesWithText("Download Media").fetchSemanticsNodes().isNotEmpty()
        }
        saveScreenshot("step2_download_button.png")
        composeRule.onAllNodesWithText("Download Media").onFirst().performClick()

        // 5. Verify download popup sheet is open and prefer 480p (or fallback to first available Download row)
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Download").fetchSemanticsNodes().isNotEmpty()
        }
        saveScreenshot("step3_download_popup.png")

        val has480p = composeRule.onAllNodesWithText("480p").fetchSemanticsNodes().isNotEmpty()
        if (has480p) {
            composeRule.onAllNodesWithText("480p").onFirst().performClick()
        } else {
            composeRule.onAllNodesWithText("Download").onFirst().performClick()
        }

        // 6. Wait for Room + WorkManager download to complete on device (or fail with exact error)
        var lastSnapshotTime = System.currentTimeMillis()
        val completed = waitUntil(timeoutMs = 120_000L) {
            val latest = runBlocking { dao.observeAll().first().firstOrNull() }
            if (System.currentTimeMillis() - lastSnapshotTime > 8_000L) {
                lastSnapshotTime = System.currentTimeMillis()
                saveScreenshot("step4_downloading_progress.png")
            }
            if (latest != null) {
                if (latest.state == MediaDownloadState.FAILED.name) {
                    saveScreenshot("step5_download_failed.png")
                    throw AssertionError(
                        "Download failed on device: state=${latest.state}, client=${latest.clientName}, " +
                            "quality=${latest.qualityLabel}, bytes=${latest.downloadedBytes}/${latest.totalBytes}, " +
                            "error=${latest.errorMessage}"
                    )
                }
                latest.state == MediaDownloadState.COMPLETED.name
            } else {
                false
            }
        }
        saveScreenshot("step5_download_completed.png")
        assertTrue("Expected Pogo YouTube download to reach COMPLETED within 120s", completed)

        val finalEntity = runBlocking { dao.observeAll().first().first() }
        assertEquals(MediaDownloadState.COMPLETED.name, finalEntity.state)
        assertTrue("Expected downloadedBytes > 0", finalEntity.downloadedBytes > 0L)
        assertNotNull("Expected published MediaStore output URI", finalEntity.finalOutputUri)
    }

    private fun saveScreenshot(fileName: String) {
        runCatching {
            val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
            val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "test_shots")
                .apply { mkdirs() }
            FileOutputStream(File(dir, fileName)).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            bmp.recycle()
        }
    }

    private fun waitForWebView(timeoutMs: Long): WebView? {
        var found: WebView? = null
        waitUntil(timeoutMs) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                found = findWebView(composeRule.activity.window.decorView)
            }
            found != null
        }
        return found
    }

    private fun findWebView(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findWebView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(500L)
        }
        return false
    }
}
