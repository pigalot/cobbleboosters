package dev.pigalot.cobbleboosters.editor

/**
 * Where everything on the data editor screen goes, for a GUI size (docs/editor-ux.md section 2). Plain maths, no
 * Minecraft classes, so it is unit tested at every size the design names.
 *
 * Rows: height only adds rows; the frame's fixed rows take [FRAME] px and the form gets the rest. Columns: list, form,
 * then side panels, each with a cap; anything left over becomes equal margins.
 */
data class EditorLayout(
    val width: Int,
    val height: Int,
    /** The left column: folder button, search, entry list, New and Duplicate. */
    val folder: Rect,
    val search: Rect,
    val list: Rect,
    val newDup: Rect,
    /** The form column's rows. */
    val tabs: Rect,
    val entryLine: Rect,
    val form: Rect,
    val status: Rect,
    val actions: Rect,
    /** The form column from the entry line down, for Tools and History when they are tabs (no action row). */
    val formTall: Rect,
    /** Panels beside the form; empty when there is no room. */
    val sections: List<Section>,
    /** The dock exists (or would, if not folded): Tools and History are panels, not tabs. */
    val dock: Boolean,
    /** Wide enough for a dock (840+), so the fold button applies. */
    val dockPossible: Boolean,
    /**
     * Under [NARROW] wide: no list column. The entry is picked from [entryButton]'s dropdown (search and list in it);
     * [search], [list] and [entryLine] are empty, and New and Duplicate sit at the right of the action row.
     */
    val narrow: Boolean = false,
    val entryButton: Rect = Rect(0, 0, 0, 0),
) {
    data class Rect(val x: Int, val y: Int, val w: Int, val h: Int) {
        val right get() = x + w
        val bottom get() = y + h

        fun contains(px: Double, py: Double) = px >= x && px < right && py >= y && py < bottom

        fun overlaps(o: Rect) = x < o.right && o.x < right && y < o.bottom && o.y < bottom
    }

    enum class Panel { PREVIEW, PROBLEMS, TOOLS, HISTORY }

    /** A part of the side area showing one of [panels] (tabs in a strip when more than one). */
    data class Section(val rect: Rect, val panels: List<Panel>)

    companion object {
        const val MARGIN = 4
        const val GAP = 6
        const val FRAME = 78
        const val LIST_CAP = 200
        const val FORM_CAP = 640
        const val DOCK_MIN = 220
        const val DOCK_CAP = 420
        const val PREVIEW_COLUMN = 110
        const val PREVIEW_H = 200
        const val CONTENT_CAP = 1706

        /** Narrower than this, the list column gives way to an entry dropdown (section 9.1). */
        const val NARROW = 400

        /** The list's width for a screen width (section 2.2); under [NARROW] there is no list (see [narrow]). */
        fun listWidth(w: Int) = when {
            w < 400 -> 100
            w < 480 -> 120
            w < 640 -> 132
            w < 840 -> 170
            else -> LIST_CAP
        }

        /**
         * The layout for a [w]×[h] GUI. [preview]: the folder's entries have a preview (cards and boosters). [folded]: the
         * dock is folded away (the form takes its room, Tools and History go back to the tabs).
         */
        fun of(w: Int, h: Int, preview: Boolean, folded: Boolean): EditorLayout {
            if (w < NARROW) return narrow(w, h)
            val listW = listWidth(w)
            // Width for the form and anything beside it.
            val avail = w - 2 * MARGIN - listW - GAP
            var form: Int
            var previewCol = 0
            var dock = 0
            var dock2 = 0
            val dockPossible = w >= 840
            when {
                w < 640 -> form = avail
                !dockPossible || folded -> {
                    if (!dockPossible && preview) previewCol = PREVIEW_COLUMN
                    form = (avail - (if (previewCol > 0) previewCol + GAP else 0)).coerceAtMost(FORM_CAP)
                }
                else -> {
                    // The dock starts at its minimum; then the form grows to 520, the dock to its cap, the form to its cap.
                    val shared = avail - GAP
                    dock = DOCK_MIN
                    form = (shared - dock).coerceAtMost(520)
                    var extra = shared - dock - form
                    val dockGrow = extra.coerceAtMost(DOCK_CAP - DOCK_MIN)
                    dock += dockGrow
                    extra -= dockGrow
                    val formGrow = extra.coerceAtMost(FORM_CAP - 520)
                    form += formGrow
                    extra -= formGrow
                    if (extra >= DOCK_CAP + GAP) dock2 = DOCK_CAP
                }
            }
            val content = 2 * MARGIN + listW + GAP + form +
                (if (previewCol > 0) GAP + previewCol else 0) +
                (if (dock > 0) GAP + dock else 0) +
                (if (dock2 > 0) GAP + dock2 else 0)
            val left = ((w - content) / 2).coerceAtLeast(0) + MARGIN

            val listX = left
            val formX = listX + listW + GAP
            val sideX = formX + form + GAP
            val formH = (h - FRAME).coerceAtLeast(40)
            val sections = mutableListOf<Section>()
            val top = MARGIN
            val sideH = h - 2 * MARGIN
            if (previewCol > 0) sections += Section(Rect(sideX, top, previewCol, sideH), listOf(Panel.PREVIEW))
            if (dock > 0) {
                val ps = if (preview) listOf(Panel.PREVIEW, Panel.PROBLEMS) else listOf(Panel.PROBLEMS)
                val th = listOf(Panel.TOOLS, Panel.HISTORY)
                val d = Rect(sideX, top, dock, sideH)
                if (dock2 > 0) {
                    sections += previewOverProblems(d, preview)
                    val d2 = Rect(sideX + dock + GAP, top, dock2, sideH)
                    val half = (sideH - GAP) / 2
                    sections += Section(Rect(d2.x, d2.y, d2.w, half), listOf(Panel.TOOLS))
                    sections += Section(Rect(d2.x, d2.y + half + GAP, d2.w, sideH - half - GAP), listOf(Panel.HISTORY))
                } else if (dock < 406) {
                    if (h < 480) {
                        sections += Section(d, ps + th)
                    } else {
                        sections += Section(Rect(d.x, d.y, d.w, PREVIEW_H), ps)
                        sections += Section(Rect(d.x, d.y + PREVIEW_H + GAP, d.w, sideH - PREVIEW_H - GAP), th)
                    }
                } else if (h < 600) {
                    // Short and wide: two columns.
                    val lw = (dock - GAP) / 2
                    sections += previewOverProblems(Rect(d.x, d.y, lw, sideH), preview)
                    sections += Section(Rect(d.x + lw + GAP, d.y, dock - lw - GAP, sideH), th)
                } else {
                    // Tall: preview and problems side by side on top, Tools and History below at full width.
                    if (preview) {
                        val lw = (dock - GAP) / 2
                        sections += Section(Rect(d.x, d.y, lw, PREVIEW_H), listOf(Panel.PREVIEW))
                        sections += Section(Rect(d.x + lw + GAP, d.y, dock - lw - GAP, PREVIEW_H), listOf(Panel.PROBLEMS))
                    } else {
                        sections += Section(Rect(d.x, d.y, dock, PREVIEW_H), listOf(Panel.PROBLEMS))
                    }
                    sections += Section(Rect(d.x, d.y + PREVIEW_H + GAP, dock, sideH - PREVIEW_H - GAP), th)
                }
            }
            return EditorLayout(
                width = w,
                height = h,
                folder = Rect(listX, MARGIN, listW, 20),
                search = Rect(listX, 26, listW, 18),
                list = Rect(listX, 46, listW, (h - 70).coerceAtLeast(11)),
                newDup = Rect(listX, h - 22, listW, 20),
                tabs = Rect(formX, MARGIN, form, 20),
                entryLine = Rect(formX, 26, form, 12),
                form = Rect(formX, 40, form, formH),
                status = Rect(formX, h - 36, form, 12),
                actions = Rect(formX, h - 22, form, 20),
                formTall = Rect(formX, 40, form, h - 40 - MARGIN),
                sections = sections,
                dock = dock > 0,
                dockPossible = dockPossible,
            )
        }

        /** Under 400 wide: folder and entry buttons on top, then the tabs and the form at full width (section 9.1). */
        private fun narrow(w: Int, h: Int): EditorLayout {
            val inner = w - 2 * MARGIN
            val none = Rect(0, 0, 0, 0)
            val newDupW = 96
            return EditorLayout(
                width = w,
                height = h,
                folder = Rect(MARGIN, MARGIN, 100, 20),
                search = none,
                list = none,
                newDup = Rect(w - MARGIN - newDupW, h - 22, newDupW, 20),
                tabs = Rect(MARGIN, 26, inner, 20),
                entryLine = none,
                form = Rect(MARGIN, 48, inner, (h - 88).coerceAtLeast(40)),
                status = Rect(MARGIN, h - 36, inner, 12),
                actions = Rect(MARGIN, h - 22, inner - newDupW - 4, 20),
                // Above the bottom row: New and Duplicate stay there in Tools and History.
                formTall = Rect(MARGIN, 48, inner, h - 48 - 26),
                sections = emptyList(),
                dock = false,
                dockPossible = false,
                narrow = true,
                entryButton = Rect(MARGIN + 104, MARGIN, inner - 104, 20),
            )
        }

        private fun previewOverProblems(r: Rect, preview: Boolean): List<Section> = if (preview) {
            listOf(
                Section(Rect(r.x, r.y, r.w, PREVIEW_H), listOf(Panel.PREVIEW)),
                Section(Rect(r.x, r.y + PREVIEW_H + GAP, r.w, r.h - PREVIEW_H - GAP), listOf(Panel.PROBLEMS)),
            )
        } else {
            listOf(Section(r, listOf(Panel.PROBLEMS)))
        }
    }
}
