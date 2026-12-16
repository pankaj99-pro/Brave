package com.fullscreen.tube.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class PrivateIsolationTest {

    @Test
    fun `isolatedTabCount keeps private tab count starting from 1 independent of normal tabs`() {
        val tabs = listOf(
            BrowserTab(id = "n1", isPrivate = false),
            BrowserTab(id = "n2", isPrivate = false),
            BrowserTab(id = "n3", isPrivate = false),
            BrowserTab(id = "p1", isPrivate = true)
        )
        assertEquals(3, PrivateSessionIsolator.isolatedTabCount(tabs, isPrivateMode = false))
        assertEquals(1, PrivateSessionIsolator.isolatedTabCount(tabs, isPrivateMode = true))

        val twoPrivate = tabs + BrowserTab(id = "p2", isPrivate = true)
        assertEquals(2, PrivateSessionIsolator.isolatedTabCount(twoPrivate, isPrivateMode = true))
        assertEquals(3, PrivateSessionIsolator.isolatedTabCount(twoPrivate, isPrivateMode = false))
    }
}
