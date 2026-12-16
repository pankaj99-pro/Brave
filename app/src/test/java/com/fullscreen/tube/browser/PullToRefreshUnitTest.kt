package com.fullscreen.tube.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PullToRefreshUnitTest {

    @Test
    fun `allows pull-to-refresh only from top zone when WebView cannot scroll up`() {
        assertTrue(
            shouldInterceptPullToRefresh(
                isRefreshing = false,
                isRefreshEnabled = true,
                scrollY = 0,
                canScrollUp = false,
                startY = 300f,
                hostHeight = 2000,
                dy = 80f,
                dx = 5f,
                touchSlop = 24
            )
        )
    }

    @Test
    fun `blocks pull-to-refresh in lower comments and description area even when scrollY is 0`() {
        assertFalse(
            shouldInterceptPullToRefresh(
                isRefreshing = false,
                isRefreshEnabled = true,
                scrollY = 0,
                canScrollUp = false,
                startY = 1100f,
                hostHeight = 2000,
                dy = 120f,
                dx = 0f,
                touchSlop = 24
            )
        )
    }

    @Test
    fun `blocks pull-to-refresh when WebView canScrollVertically(-1) is true`() {
        assertFalse(
            shouldInterceptPullToRefresh(
                isRefreshing = false,
                isRefreshEnabled = true,
                scrollY = 0,
                canScrollUp = true,
                startY = 200f,
                hostHeight = 2000,
                dy = 120f,
                dx = 0f,
                touchSlop = 24
            )
        )
    }
}
