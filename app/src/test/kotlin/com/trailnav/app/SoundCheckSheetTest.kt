package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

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
        assertEquals("‘음성 안내 확인입니다’ 가 들리지 않았다면 미디어 음량을 올려 주세요", TestStrings.text("guide_sound_check_body"))
        assertEquals("음성 안내 확인입니다", TestStrings.text("guide_sound_check_sample"))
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
}
