package com.fullscreen.tube.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestPipelineMediaBypassTest {

    @Test
    fun `allows trusted YouTube media resolution endpoints`() {
        assertTrue(isMediaResolutionEndpoint("https://www.youtube.com/iframe_api"))
        assertTrue(isMediaResolutionEndpoint("https://www.youtube.com/s/player/74edf1a3/player_ias.vflset/en_US/base.js"))
        assertTrue(isMediaResolutionEndpoint("https://www.youtube.com/youtubei/v1/player?prettyPrint=false"))
        assertTrue(isMediaResolutionEndpoint("https://music.youtube.com/youtubei/v1/player"))
        assertTrue(isMediaResolutionEndpoint("https://www.youtube.com/api/jnn/v1/Create"))
    }

    @Test
    fun `keeps ad telemetry and non-YouTube domains blocked from media bypass`() {
        assertFalse(isMediaResolutionEndpoint("https://www.youtube.com/youtubei/v1/player/ad_break"))
        assertFalse(isMediaResolutionEndpoint("https://www.youtube.com/youtubei/v1/log_event"))
        assertFalse(isMediaResolutionEndpoint("https://www.youtube.com/api/stats/ads"))
        assertFalse(isMediaResolutionEndpoint("https://evil.example.com/youtubei/v1/player"))
    }
}
