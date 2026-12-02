package com.backscreen.wallpaper.rear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipesTest {

    // The 17 Pro Max's back screen.
    private val w = 976
    private val h = 596

    private fun swipe(x0: Number, y0: Number, x1: Number, y1: Number, ms: Long = 150) =
        Swipes.classify(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), ms, w, h)

    @Test
    fun verticalSwipesCycleTheGroupOnlyWhenEnabled() {
        assertNull(swipe(500, 460, 505, 225, ms = 180))
        assertEquals(Swipe.UP, Swipes.classify(500f, 460f, 505f, 225f, 180, w, h, allowCharacterVertical = true))
        assertNull(swipe(500, 320, 505, 505, ms = 180))
        assertEquals(Swipe.DOWN, Swipes.classify(500f, 320f, 505f, 505f, 180, w, h, allowCharacterVertical = true))
        assertNull(Swipes.classify(500f, 550f, 505f, 225f, 180, w, h, allowCharacterVertical = true))
    }

    @Test
    fun swipesMeasuredOnThePhoneCount() {
        // Left from the middle: 34-46% of the width at 2.3-3.3 px/ms.
        assertEquals(Swipe.LEFT, swipe(700, 300, 368, 310, ms = 145))
        assertEquals(Swipe.LEFT, swipe(800, 250, 351, 280, ms = 136))
        // Down from the top: 44-81% of the height.
        assertEquals(Swipe.DOWN, swipe(500, 40, 510, 302, ms = 90))
        assertEquals(Swipe.DOWN, swipe(450, 20, 430, 503, ms = 160))
    }

    @Test
    fun tooShortIsNothing() {
        // Under 30% of the width, or 25% of the height.
        assertNull(swipe(600, 300, 320, 300))
        assertNull(swipe(500, 100, 500, 240))
    }

    @Test
    fun tooSlowIsNothing() {
        assertNull(swipe(700, 300, 300, 300, ms = 1200))
    }

    @Test
    fun diagonalIsNothing() {
        // Both far enough, but neither twice the other.
        assertNull(swipe(800, 50, 400, 350))
    }

    @Test
    fun theWrongWayIsNothing() {
        assertNull(swipe(300, 300, 700, 300))
        assertNull(swipe(500, 500, 500, 100))
    }

    @Test
    fun rightSwipeOpensTheCharacterOnlyWhenAllowed() {
        assertEquals(Swipe.RIGHT, Swipes.classify(330f, 270f, 755f, 278f, 190, w, h, allowRight = true))
        assertNull(Swipes.classify(330f, 560f, 755f, 560f, 190, w, h, allowRight = true))
        assertEquals(Swipe.LEFT, Swipes.classify(755f, 278f, 330f, 270f, 190, w, h, allowRight = true))
    }

    @Test
    fun downwardStartCanBecomeRightSwipeForTheCharacterPage() {
        assertTrue(Swipes.startsPull(340f, 200f, 341f, 215f, slop = 12f, height = h))
        assertEquals(PullRelease.SWIPE_RIGHT, Swipes.release(340f, 200f, 790f, 260f, 200, w, h, allowRight = true))
        assertEquals(PullRelease.BACK, Swipes.release(340f, 200f, 790f, 260f, 200, w, h))
    }

    @Test
    fun xiaomisGestureStripsDontCount() {
        // Starting in Xiaomi's back strip down the right edge.
        assertNull(swipe(930, 300, 500, 300))
        // Just left of it, as a natural swipe on the phone started (x 907).
        assertEquals(Swipe.LEFT, swipe(907, 288, 312, 400, ms = 265))
        // Starting in Xiaomi's Home strip along the bottom.
        assertNull(swipe(700, 560, 300, 560))
    }

    @Test
    fun downOnlyFromTheTopHalf() {
        assertNull(swipe(500, 320, 500, 580))
    }

    @Test
    fun aPullDownStartsInTheTopHalfAndGoesDown() {
        assertTrue(Swipes.startsPull(500f, 40f, 505f, 60f, slop = 13f, height = h))
        // Not yet past the slop, sideways, or from the bottom half.
        assertFalse(Swipes.startsPull(500f, 40f, 500f, 50f, slop = 13f, height = h))
        assertFalse(Swipes.startsPull(500f, 40f, 540f, 60f, slop = 13f, height = h))
        assertFalse(Swipes.startsPull(500f, 320f, 500f, 400f, slop = 13f, height = h))
    }

    @Test
    fun aPullOpensWhenItWentAsFarAsASwipe() {
        assertTrue(Swipes.pullOpens(dx = 10f, dy = 160f, height = h))
        assertFalse(Swipes.pullOpens(dx = 10f, dy = 120f, height = h))
        assertFalse(Swipes.pullOpens(dx = 100f, dy = 160f, height = h))
    }

    @Test
    fun aPushUpCloses() {
        assertTrue(Swipes.pushCloses(dx = 5f, dy = -100f, height = h))
        assertFalse(Swipes.pushCloses(dx = 5f, dy = -60f, height = h))
        assertFalse(Swipes.pushCloses(dx = 5f, dy = 100f, height = h))
        assertFalse(Swipes.pushCloses(dx = 80f, dy = -100f, height = h))
    }

    @Test
    fun aPullThatTurnsLeftIsASwipeLeft() {
        // Starting slightly down made it a pull; overall it's 43% of the width to the left.
        assertTrue(Swipes.startsPull(800f, 200f, 801f, 215f, slop = 12f, height = h))
        assertEquals(PullRelease.SWIPE_LEFT, Swipes.release(800f, 200f, 380f, 260f, 200, w, h))
        // Too short to the left: it just goes back up.
        assertEquals(PullRelease.BACK, Swipes.release(800f, 200f, 650f, 240f, 200, w, h))
    }

    @Test
    fun aPullFarEnoughDownStillOpens() {
        assertEquals(PullRelease.OPEN, Swipes.release(500f, 40f, 510f, 300f, 400, w, h))
        // Far enough, but mostly sideways: neither.
        assertEquals(PullRelease.BACK, Swipes.release(500f, 40f, 300f, 200f, 400, w, h))
    }

    @Test
    fun nothingOnAnUnmeasuredScreen() {
        assertNull(Swipes.classify(700f, 300f, 300f, 300f, 150, 0, 0))
    }

    @Test
    fun backFromXiaomisStripOpensTheCameraOnceTheWallpaperHasSettled() {
        // A swipe on the strip that closed Xiaomi Camera can send a second BACK.
        assertFalse(EdgeSwipe.opensCamera(shownForMs = 300))
        assertFalse(EdgeSwipe.opensCamera(shownForMs = EdgeSwipe.GRACE_MS - 1))
        assertTrue(EdgeSwipe.opensCamera(shownForMs = EdgeSwipe.GRACE_MS))
        assertTrue(EdgeSwipe.opensCamera(shownForMs = 60_000))
    }
}
