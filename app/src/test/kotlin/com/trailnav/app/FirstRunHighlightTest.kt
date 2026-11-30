package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class FirstRunHighlightTest {
    @Test
    fun returnsFirstUndoneRowOrNull() {
        assertEquals(0, firstUndoneRow(listOf(false, false, false, false)))
        assertEquals(1, firstUndoneRow(listOf(true, false, false, false)))
        assertEquals(2, firstUndoneRow(listOf(true, true, false, false)))
        assertEquals(1, firstUndoneRow(listOf(true, false, true, false)))
        assertEquals(null, firstUndoneRow(listOf(true, true, true, true)))
        assertEquals(null, firstUndoneRow(emptyList()))
    }

    @Test
    fun privacyNoteIsAccurateAndDoesNotClaimConsent() {
        val note = TestStrings.text("first_run_privacy_note")
        assertEquals(
            "위치와 안내 기록은 이 폰에만 저장돼요. 기록은 직접 ‘기록 보내기’를 할 때만 밖으로 나가요.",
            note,
        )
        assertFalse(note.contains("동의"))
    }

    @Test
    fun consentStringResourceWasRemoved() {
        val strings = File("src/main/res/values/strings.xml").readText()
        val removedConsentName = "first_run_consent_" + "note"
        assertFalse(Regex("<string\\s+name=\"$removedConsentName\"").containsMatchIn(strings))
    }
}
