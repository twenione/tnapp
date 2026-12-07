package com.trailnav.app

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeNoticeTest {
    @Test
    fun emptyOrMissingNoticeHasNoLifetime() {
        assertEquals(0L, HomeNotice.durationMillis(null))
        assertEquals(0L, HomeNotice.durationMillis(""))
        assertEquals(0L, HomeNotice.durationMillis(StringBuilder()))
    }

    @Test
    fun singleLineNoticeLastsFourSeconds() {
        assertEquals(4_000L, HomeNotice.durationMillis("문장"))
        assertEquals(4_000L, HomeNotice.durationMillis(StringBuilder("문장")))
    }

    @Test
    fun multilineNoticeLastsEightSeconds() {
        assertEquals(8_000L, HomeNotice.durationMillis("첫 줄\n둘째 줄"))
    }
}
