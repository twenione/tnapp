package com.trailnav.app

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BottomSheetOrderTest {
    private val sourceRoot = Path.of("src/main/kotlin/com/trailnav/app")

    private fun source(fileName: String): String =
        Files.newInputStream(sourceRoot.resolve(fileName)).use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun showBottomSheetAttachesWindowAndAppliesPositionBeforeShow() {
        val uiKit = source("UiKit.kt")
        val helperStart = uiKit.indexOf("fun showBottomSheet(dialog: AlertDialog)")
        assertTrue(helperStart >= 0, "UiKit.showBottomSheet must exist")
        val helper = uiKit.substring(helperStart).substringBefore("fun sheetHandle(")
        val windowCheck = helper.indexOf("checkNotNull(dialog.window)")
        val apply = helper.indexOf("applyBottomSheet(dialog)")
        val show = helper.indexOf("dialog.show()")

        assertTrue(windowCheck >= 0 && windowCheck < apply, "window must be checked before positioning")
        assertTrue(apply >= 0 && show > apply, "bottom-sheet position must be applied before show")
    }

    @Test
    fun activitiesDoNotApplyBottomSheetAfterShow() {
        assertFalse(source("GuideActivity.kt").contains("applyBottomSheet"))
        assertFalse(source("MainActivity.kt").contains("applyBottomSheet"))
    }

    @Test
    fun threeCallSitesUseTheSharedBottomSheetHelper() {
        assertEquals(1, source("GuideActivity.kt").countOccurrences("UiKit.showBottomSheet("))
        assertEquals(2, source("MainActivity.kt").countOccurrences("UiKit.showBottomSheet("))
    }

    @Test
    fun soundCheckSheetKeepsItsPreShowPositioningOrder() {
        val soundSheet = source("SoundCheckSheet.kt")
        val apply = soundSheet.indexOf("UiKit.applyBottomSheet(dialog)")
        val show = soundSheet.indexOf("dialog.show()")
        assertTrue(apply >= 0 && show > apply)
    }

    @Test
    fun noBottomSheetPositioningRemainsInsideAnOnShowListener() {
        val files = listOf("GuideActivity.kt", "MainActivity.kt", "SoundCheckSheet.kt")
        files.forEach { fileName ->
            val bodies = onShowListenerBodies(source(fileName))
            assertFalse(
                bodies.any { it.contains("applyBottomSheet(") },
                "$fileName must not position a sheet from onShow",
            )
        }
    }

    private fun onShowListenerBodies(source: String): List<String> {
        val bodies = mutableListOf<String>()
        var searchFrom = 0
        while (true) {
            val listener = source.indexOf("setOnShowListener", searchFrom)
            if (listener < 0) return bodies
            val open = source.indexOf('{', listener)
            if (open < 0) return bodies
            var depth = 0
            var close = open
            while (close < source.length) {
                when (source[close]) {
                    '{' -> depth++
                    '}' -> depth--
                }
                if (depth == 0) break
                close++
            }
            assertTrue(depth == 0, "unterminated setOnShowListener block")
            bodies += source.substring(open + 1, close)
            searchFrom = close + 1
        }
    }

    private fun String.countOccurrences(needle: String): Int {
        var count = 0
        var index = 0
        while (true) {
            index = indexOf(needle, index)
            if (index < 0) return count
            count++
            index += needle.length
        }
    }
}
