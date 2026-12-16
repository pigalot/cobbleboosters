package dev.pigalot.cobbleboosters.binder

/**
 * Where everything on the binder screen goes, in GUI pixels from the screen's top-left. Shared by [BinderMenu] (slot
 * positions, on both sides) and the client's BinderScreen (drawing), so the two can't drift apart.
 *
 * Three columns under a header row: left (title, trainer cards, equipped effects / collection filters), centre (the
 * open binder or the collection grid, then the inventory), right (party item cards / the binder page next to the
 * collection, then add-ons or collection info). [W] x [H] fits a 1080p window at GUI scale 4.
 */
object BinderLayout {
    const val W = 440
    const val H = 264

    /** Top line of the header row, and its bottom. Columns start [GAP] below. */
    const val TOP = 3
    const val HEADER_BOTTOM = 22
    const val GAP = 3
    const val BODY_TOP = HEADER_BOTTOM + GAP

    const val LEFT_X = 4
    const val LEFT_W = 114
    const val CENTRE_X = 122
    const val CENTRE_W = 214
    const val RIGHT_X = 340
    const val RIGHT_W = 96

    /** The frame around the open binder (or the collection grid). */
    const val FRAME_Y = BODY_TOP
    const val FRAME_H = 137
    const val FRAME_BOTTOM = FRAME_Y + FRAME_H

    // ---- binder: cover, two pages, spine ----
    const val PAGE_W = 91
    const val SPINE_W = 12
    const val COVER_W = PAGE_W * 2 + SPINE_W + 8
    const val COVER_X = CENTRE_X + (CENTRE_W - COVER_W) / 2
    const val COVER_Y = FRAME_Y + 3
    const val COVER_H = 131
    const val PAGE_Y = COVER_Y + 4
    const val PAGE_H = COVER_H - 8

    /** A Pokémon card in a pocket: the card item drawn at 2x (16 px item = 32 px tall card). */
    const val CARD_W = 23
    const val CARD_H = 32
    const val CARD_SCALE = 2f
    const val POCKET_STEP_X = 28
    const val POCKET_STEP_Y = 37

    fun pageX(page: Int) = COVER_X + 4 + page * (PAGE_W + SPINE_W)

    /** Top-left of the card in pocket [cell] (0-8) of the open spread's [page] (0 left, 1 right). */
    fun pocketX(page: Int, cell: Int) = pageX(page) + 6 + (cell % 3) * POCKET_STEP_X
    fun pocketY(cell: Int) = PAGE_Y + 12 + (cell / 3) * POCKET_STEP_Y

    // ---- left column: trainer cards ----
    const val TRAINER_Y = BODY_TOP
    const val TRAINER_CARD_W = 20
    const val TRAINER_CARD_H = 28
    const val TRAINER_SCALE = 1.75f
    const val TRAINER_STEP_X = 26
    const val TRAINER_STEP_Y = 33
    const val TRAINER_PER_ROW = 3

    fun trainerRows(count: Int) = maxOf(1, (count + TRAINER_PER_ROW - 1) / TRAINER_PER_ROW)

    /** The trainer plate's height: title bar, a well with the rows of sleeves, padding. */
    fun trainerWellH(count: Int) = 20 + trainerRows(count) * TRAINER_STEP_Y

    fun trainerX(i: Int, count: Int): Int {
        val row = i / TRAINER_PER_ROW
        val inRow = minOf(TRAINER_PER_ROW, count - row * TRAINER_PER_ROW)
        val width = inRow * TRAINER_STEP_X - 2
        return LEFT_X + (LEFT_W - width) / 2 + 2 + (i % TRAINER_PER_ROW) * TRAINER_STEP_X
    }

    fun trainerY(i: Int) = TRAINER_Y + 18 + (i / TRAINER_PER_ROW) * TRAINER_STEP_Y

    // ---- right column: party rows with their item card ----
    const val PARTY_Y = BODY_TOP
    const val PARTY_STEP = 21
    const val PARTY_ROW_H = 20
    const val ITEM_CARD_W = 12
    const val ITEM_CARD_H = 16

    fun partyY(i: Int) = PARTY_Y + i * PARTY_STEP
    fun itemCardX() = RIGHT_X + RIGHT_W - 17
    fun itemCardY(i: Int) = partyY(i) + 2

    // ---- right column on the Collection tab: one binder page (the strip) ----
    fun stripX(cell: Int) = RIGHT_X + (RIGHT_W - (POCKET_STEP_X * 2 + CARD_W + 4)) / 2 + 2 + (cell % 3) * POCKET_STEP_X
    fun stripY(cell: Int) = BODY_TOP + 10 + (cell / 3) * POCKET_STEP_Y

    // ---- centre bottom: inventory ----
    const val INV_PANEL_W = 176
    const val INV_PANEL_X = CENTRE_X + (CENTRE_W - INV_PANEL_W) / 2
    const val INV_PANEL_Y = FRAME_BOTTOM + 15
    const val INV_X = INV_PANEL_X + 7
    const val INV_Y = INV_PANEL_Y + 4

    /** The add-ons / collection info panel under the right column. */
    const val LOWER_RIGHT_Y = FRAME_BOTTOM + GAP
}
