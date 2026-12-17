package dev.pigalot.cobbleboosters.client.ui

/** A rectangle in a screen's design pixels, relative to the screen's top-left: a button, a well, a hit area. */
class Area(val x: Int, val y: Int, val w: Int, val h: Int) {
    val right get() = x + w
    val bottom get() = y + h

    fun has(mx: Double, my: Double) = mx >= x && mx < x + w && my >= y && my < y + h
}
