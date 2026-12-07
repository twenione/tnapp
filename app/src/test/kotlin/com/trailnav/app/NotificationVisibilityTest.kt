package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class NotificationVisibilityTest {
    @Test
    fun serviceAlertAndChannelDeclarePublicLockScreenVisibility() {
        // Source-pinned by design: keep these two explicit Android visibility declarations present once.
        val source = File("src/main/kotlin/com/trailnav/app/TrailForegroundService.kt").readText()

        assertEquals(1, source.countOccurrences(".setVisibility(NotificationCompat.VISIBILITY_PUBLIC)"))
        assertEquals(1, source.countOccurrences("lockscreenVisibility = Notification.VISIBILITY_PUBLIC"))
    }
}

private fun String.countOccurrences(needle: String): Int {
    var count = 0
    var offset = 0
    while (true) {
        val found = indexOf(needle, offset)
        if (found < 0) return count
        count += 1
        offset = found + needle.length
    }
}
