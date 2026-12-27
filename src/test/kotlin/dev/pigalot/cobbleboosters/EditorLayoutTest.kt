package dev.pigalot.cobbleboosters

import dev.pigalot.cobbleboosters.editor.EditorLayout
import dev.pigalot.cobbleboosters.editor.EditorLayout.Panel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EditorLayoutTest {
    private val sizes = listOf(
        320 to 240, 399 to 300, 427 to 240, 480 to 270, 640 to 360, 853 to 480, 960 to 540, 1147 to 480, 1280 to 720, 1920 to 1080, 960 to 270,
        480 to 540
    )

    @Test
    fun everythingFitsAndNothingOverlaps() {
        for ((w, h) in sizes) {
            for (preview in listOf(true, false)) {
                for (folded in listOf(false, true)) {
                    val l = EditorLayout.of(w, h, preview, folded)
                    val rects = (
                        if (l.narrow) {
                            listOf(l.folder, l.entryButton, l.newDup, l.tabs, l.form, l.status, l.actions)
                        } else {
                            listOf(l.folder, l.search, l.list, l.newDup, l.tabs, l.entryLine, l.form, l.status, l.actions)
                        }
                        ) + l.sections.map { it.rect }
                    // Tools and History (the tall form) mustn't run under New and Duplicate.
                    assertFalse(l.formTall.overlaps(l.newDup), "$w×$h formTall ${l.formTall} overlaps newDup ${l.newDup}")
                    for (r in rects) {
                        assertTrue(r.x >= 0 && r.y >= 0 && r.right <= w && r.bottom <= h && r.w > 0 && r.h > 0, "$w×$h $r off screen")
                    }
                    for (i in rects.indices) {
                        for (j in i + 1 until rects.size) {
                            assertFalse(rects[i].overlaps(rects[j]), "$w×$h preview=$preview folded=$folded: ${rects[i]} overlaps ${rects[j]}")
                        }
                    }
                    assertTrue(l.form.w <= EditorLayout.FORM_CAP, "$w×$h form ${l.form.w} over its cap")
                    // Narrow: no entry line, so the frame is the two top rows, the status strip and the actions.
                    assertEquals(h - if (l.narrow) 88 else EditorLayout.FRAME, l.form.h, "$w×$h form height")
                    // The rows add up to the height.
                    assertEquals(h - 2, l.actions.bottom, "$w×$h actions")
                    assertEquals(h - 2, l.newDup.bottom, "$w×$h new and duplicate")
                }
            }
        }
    }

    @Test
    fun narrowMatchesTheDesign() {
        // Section 9.1: 320×240, folder 100 + entry 208, form 312×152.
        val l = EditorLayout.of(320, 240, preview = true, folded = false)
        assertTrue(l.narrow)
        assertEquals(100, l.folder.w)
        assertEquals(208, l.entryButton.w)
        assertEquals(312, l.form.w)
        assertEquals(152, l.form.h)
        assertFalse(EditorLayout.of(400, 240, preview = true, folded = false).narrow)
    }

    @Test
    fun widthsMatchTheDesign() {
        // W to (list, form, dock, second dock), from docs/editor-ux.md section 2.2.
        val expected = mapOf(
            427 to listOf(120, 293, 0, 0),
            480 to listOf(132, 334, 0, 0),
            853 to listOf(200, 413, 220, 0),
            960 to listOf(200, 520, 220, 0),
            1147 to listOf(200, 520, 407, 0),
            1280 to listOf(200, 640, 420, 0),
            1920 to listOf(200, 640, 420, 420),
        )
        for ((w, want) in expected) {
            val l = EditorLayout.of(w, 480, preview = true, folded = false)
            val docks = l.sections.filter { it.panels.any { p -> p == Panel.TOOLS || p == Panel.HISTORY } }.map { it.rect }
            val dockW = if (l.dock) l.sections.maxOf { it.rect.right } - l.sections.minOf { it.rect.x } else 0
            assertEquals(want[0], l.list.w, "$w list")
            assertEquals(want[1], l.form.w, "$w form")
            if (want[3] > 0) {
                assertEquals(want[2] + EditorLayout.GAP + want[3], dockW, "$w both docks")
            } else {
                assertEquals(want[2], dockW, "$w dock")
            }
            assertEquals(l.dock, docks.isNotEmpty(), "$w Tools and History beside the form")
        }
        // 640: the preview column in card folders, the full width elsewhere.
        assertEquals(340, EditorLayout.of(640, 360, preview = true, folded = false).form.w)
        assertEquals(456, EditorLayout.of(640, 360, preview = false, folded = false).form.w)
        // 1920: content capped at 1706, centred.
        assertEquals(107 + EditorLayout.MARGIN, EditorLayout.of(1920, 1080, preview = true, folded = false).folder.x)
        // Folded at 853, the form takes the dock's room.
        assertEquals(639, EditorLayout.of(853, 480, preview = true, folded = true).form.w)
    }

    @Test
    fun dockSplitFollowsWidthAndHeight() {
        fun panels(w: Int, h: Int) = EditorLayout.of(w, h, preview = true, folded = false).sections.map { it.panels }
        // Narrow dock, short: one section with four tabs.
        assertEquals(listOf(listOf(Panel.PREVIEW, Panel.PROBLEMS, Panel.TOOLS, Panel.HISTORY)), panels(960, 270))
        // Narrow dock, tall: stacked.
        assertEquals(listOf(listOf(Panel.PREVIEW, Panel.PROBLEMS), listOf(Panel.TOOLS, Panel.HISTORY)), panels(853, 480))
        // Wide dock, short (ultrawide): preview over problems beside Tools and History.
        assertEquals(listOf(listOf(Panel.PREVIEW), listOf(Panel.PROBLEMS), listOf(Panel.TOOLS, Panel.HISTORY)), panels(1147, 480))
        // Wide dock, tall: preview and problems side by side, Tools and History below.
        assertEquals(listOf(listOf(Panel.PREVIEW), listOf(Panel.PROBLEMS), listOf(Panel.TOOLS, Panel.HISTORY)), panels(1280, 720))
        // Two docks: all four in view.
        assertEquals(listOf(listOf(Panel.PREVIEW), listOf(Panel.PROBLEMS), listOf(Panel.TOOLS), listOf(Panel.HISTORY)), panels(1920, 1080))
        // No preview in the folder: problems take its room.
        assertEquals(
            listOf(listOf(Panel.PROBLEMS), listOf(Panel.TOOLS, Panel.HISTORY)),
            EditorLayout.of(1147, 480, preview = false, folded = false).sections.map { it.panels },
        )
        // Under 840, no dock: a preview column at 640 in card folders, nothing at 480.
        assertEquals(listOf(listOf(Panel.PREVIEW)), panels(640, 360))
        assertTrue(panels(480, 270).isEmpty())
    }
}
