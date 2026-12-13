package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SoundCheckSheetTest {
    @Test
    fun onlyFreshUnhiddenGuidanceShowsTheSoundCheck() {
        val results = mutableMapOf<Triple<Boolean, Boolean, Boolean>, Boolean>()
        for (freshStart in listOf(false, true)) {
            for (restored in listOf(false, true)) {
                for (hiddenForever in listOf(false, true)) {
                    results[Triple(freshStart, restored, hiddenForever)] =
                        SoundCheckPolicy.shouldShow(freshStart, restored, hiddenForever)
                }
            }
        }

        assertEquals(8, results.size)
        assertEquals(setOf(Triple(true, false, false)), results.filterValues { it }.keys)
    }

    @Test
    fun resourcesMatchApprovedCopyAndRemovedFirstRunSoundNamesAreAbsent() {
        assertEquals("안내를 시작하려면 위치 권한이 필요해요.", TestStrings.text("first_run_subtitle"))
        assertEquals("알림창에서 지금 상태를 듣고 복귀 안내를 누를 수 있어요", TestStrings.text("first_run_notification_desc"))
        assertEquals("화면을 오래 끄고 걸을 때 안내가 멈추는 것을 막아요", TestStrings.text("first_run_battery_desc"))
        assertEquals("꼭 필요해요", TestStrings.text("first_run_section_required"))
        assertEquals("더 안정적으로 쓰려면 (선택)", TestStrings.text("first_run_section_optional"))
        assertEquals("위치를 허용하면 시작할 수 있어요", TestStrings.text("first_run_start_hint"))
        assertEquals("방금 소리가 들렸나요?", TestStrings.text("guide_sound_check_title"))
        assertEquals("\u2018${TestStrings.text("service_voice_preparing")}\u2019 \uac00 \ub4e4\ub9ac\uc9c0 \uc54a\uc558\ub2e4\uba74 \ubbf8\ub514\uc5b4 \uc74c\ub7c9\uc744 \uc62c\ub824 \uc8fc\uc138\uc694", TestStrings.text("guide_sound_check_body"))
        assertEquals("확인", TestStrings.text("guide_sound_check_confirm"))
        assertEquals("다시 보지 않기", TestStrings.text("guide_sound_check_hide"))

        val strings = File("src/main/res/values/strings.xml").readText()
        val removedNames = listOf(
            "first_run_sound_title",
            "first_run_sound_desc",
            "first_run_sound_sample",
            "first_run_sound_unavailable",
            "first_run_button_listen",
            "first_run_button_listen_again",
            "first_run_button_heard",
            "first_run_lock_screen_note",
        )
        removedNames.forEach { name ->
            assertFalse(strings.contains("name=\"$name\""), "Unexpected retained string: $name")
        }
    }

    @Test
    fun soundCheckSheetIsSilentAndScrollable() {
        val sheet = File("src/main/kotlin/com/trailnav/app/SoundCheckSheet.kt").readText()
        assertFalse(sheet.contains("TtsController"))
        assertFalse(sheet.contains("guide_sound_check_sample"))
        assertTrue(sheet.contains("ScrollView"))
    }
}
