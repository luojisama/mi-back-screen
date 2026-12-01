package com.backscreen.wallpaper.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RootAccessTest {
    @Test
    fun commandPreservesEachArgumentAsALiteral() {
        assertEquals(
            "exec '/system/bin/am' '' 'a b' '\$HOME' 'a'\"'\"'b' '; id'",
            RootAccess.shellCommand(arrayOf("/system/bin/am", "", "a b", "\$HOME", "a'b", "; id")),
        )
    }
}
