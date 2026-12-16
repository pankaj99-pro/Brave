package com.fullscreen.tube.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockConcurrencyTest {

    @Test
    fun `request pipeline fast-path and media endpoint rules remain deterministic under concurrent access`(): Unit = runBlocking {
        val jobs = (0 until 16).map { worker ->
            async(Dispatchers.Default) {
                repeat(200) { i ->
                    assertTrue(isMediaResolutionEndpoint("https://www.youtube.com/youtubei/v1/player?key=$i"))
                    assertFalse(isMediaResolutionEndpoint("https://www.youtube.com/youtubei/v1/player/ad_break"))
                    assertFalse(isMediaResolutionEndpoint("https://www.youtube.com/api/stats/ads?worker=$worker"))
                    assertTrue(isFastPathAllowedHost("https://rr3---sn-test.googlevideo.com/videoplayback?id=$i"))
                    assertTrue(isProtectedMediaStreamUrl("https://rr3---sn-test.googlevideo.com/videoplayback?itag=18"))
                }
            }
        }
        jobs.awaitAll()
    }
}
