package dev.pigalot.cobbleboosters.client.ui

import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.gui.GuiGraphics
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pixel-art drawing in the style of Cobblemon's own screens: plates with a light rim on a dark backing, sunken wells,
 * folder-tab steps and notched corners, Cobblemon's button shape, dot fills, a Poké Ball watermark and small icons.
 *
 * Everything is in GUI pixels. Static parts are painted once into a texture ([ImageCanvas], see [PaintedTexture]);
 * parts that change with the mouse (buttons) are painted every frame straight to the screen ([GuiCanvas]).
 */
object Palette {
    const val BACK = 0xFF2F2F2F.toInt()
    const val MID = 0xFF4B4B4B.toInt()
    const val PLATE = 0xFF676767.toInt()
    const val PLATE_LOW = 0xFF5E5E5E.toInt()
    const val RIM = 0xFF8D8D8D.toInt()
    const val LIGHT = 0xFFC6C6C6.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val TEXT_DARK = 0xFF282828.toInt()
    const val DOTS = 0xFF545454.toInt()
    const val DOTS_ON_PLATE = 0xFF4B4B4B.toInt()
    const val TEAL = 0xFF3FB7A5.toInt()
    const val TEAL_TEXT = 0xFF143C37.toInt()

    /** Text on a switched-off button, and dimmed labels. */
    const val TEXT_OFF = 0xFF7A7A7A.toInt()
    const val FAINT = 0xFF8A8A8A.toInt()

    /** An arrow icon on a switched-off button. */
    const val ICON_OFF = 0xFF6A6A6A.toInt()

    fun lerp(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) + (((b shr shift) and 0xFF) - ((a shr shift) and 0xFF)) * t).roundToInt()
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** [c] with each colour channel multiplied by [f] (alpha kept). */
    fun shade(c: Int, f: Float): Int {
        fun ch(shift: Int) = (((c shr shift) and 0xFF) * f).roundToInt().coerceIn(0, 255)
        return (c and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

/** Something to paint row spans onto. */
interface Canvas {
    /** Fills pixels [x0, x1) of row [y] with [argb]. */
    fun span(y: Int, x0: Int, x1: Int, argb: Int)

    fun rect(x: Int, y: Int, w: Int, h: Int, argb: Int) {
        for (yy in y until y + h) span(yy, x, x + w, argb)
    }
}

/** Paints into a [NativeImage] (one texel per GUI pixel), blending translucent colours. */
class ImageCanvas(val image: NativeImage) : Canvas {
    override fun span(y: Int, x0: Int, x1: Int, argb: Int) {
        if (y < 0 || y >= image.height) return
        val a = argb ushr 24
        if (a == 0) return
        for (x in maxOf(0, x0) until minOf(image.width, x1)) {
            val c = if (a == 255) argb else blend(getArgb(x, y), argb)
            setArgb(x, y, c)
        }
    }

    fun getArgb(x: Int, y: Int): Int {
        val abgr = image.getPixelRGBA(x, y)
        return (abgr and 0xFF00FF00.toInt()) or ((abgr and 0xFF) shl 16) or ((abgr shr 16) and 0xFF)
    }

    fun setArgb(x: Int, y: Int, argb: Int) {
        image.setPixelRGBA(x, y, (argb and 0xFF00FF00.toInt()) or ((argb and 0xFF) shl 16) or ((argb shr 16) and 0xFF))
    }

    private fun blend(under: Int, over: Int): Int {
        val a = (over ushr 24) / 255f
        val ua = (under ushr 24) / 255f
        val out = a + ua * (1 - a)
        if (out <= 0f) return 0
        fun ch(shift: Int) = ((((over shr shift) and 0xFF) * a + ((under shr shift) and 0xFF) * ua * (1 - a)) / out).roundToInt()
        return ((out * 255).roundToInt() shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

/** Paints straight to the screen at an offset (for things drawn every frame). */
class GuiCanvas(private val g: GuiGraphics, private val ox: Int = 0, private val oy: Int = 0) : Canvas {
    override fun span(y: Int, x0: Int, x1: Int, argb: Int) {
        if (x1 > x0) g.fill(ox + x0, oy + y, ox + x1, oy + y + 1, argb)
    }
}

/**
 * A filled shape as one horizontal span per row; all our shapes (rectangles with cut corners, folder steps, notches)
 * are convex along every row, so one span per row describes them.
 */
class Shape(val top: Int, private val left: IntArray, private val right: IntArray) {
    val bottom get() = top + left.size
    val isEmpty get() = left.indices.none { right[it] > left[it] }

    fun span(y: Int): IntArray? {
        val i = y - top
        if (i < 0 || i >= left.size || right[i] <= left[i]) return null
        return intArrayOf(left[i], right[i])
    }

    /** The shape shrunk by one pixel on every side, diagonals included (for rims). */
    fun inset(): Shape {
        val n = left.size
        val l = IntArray(n)
        val r = IntArray(n)
        for (i in 0 until n) {
            if (i == 0 || i == n - 1) continue
            val rows = listOf(i - 1, i, i + 1)
            if (rows.any { right[it] <= left[it] }) continue
            l[i] = rows.maxOf { left[it] } + 1
            r[i] = rows.minOf { right[it] } - 1
        }
        return Shape(top, l, r)
    }

    fun fill(c: Canvas, argb: Int) {
        for (i in left.indices) if (right[i] > left[i]) c.span(top + i, left[i], right[i], argb)
    }

    /** Fills with a vertical gradient from [topColor] (first painted row) to [bottomColor] (last). */
    fun gradient(c: Canvas, topColor: Int, bottomColor: Int) {
        val rows = left.indices.filter { right[it] > left[it] }
        if (rows.isEmpty()) return
        val first = rows.first()
        val last = rows.last()
        for (i in rows) {
            val t = if (last == first) 0f else (i - first).toFloat() / (last - first)
            c.span(top + i, left[i], right[i], Palette.lerp(topColor, bottomColor, t))
        }
    }

    fun contains(x: Int, y: Int) = span(y)?.let { x >= it[0] && x < it[1] } ?: false

    companion object {
        /** Rasterises a polygon (points in order) by sampling each row at its centre. */
        fun polygon(vararg pts: Pair<Number, Number>): Shape {
            val xs = pts.map { it.first.toFloat() }
            val ys = pts.map { it.second.toFloat() }
            val top = ys.min().toInt()
            val bottom = kotlin.math.ceil(ys.max()).toInt()
            val n = bottom - top
            val l = IntArray(n)
            val r = IntArray(n)
            for (i in 0 until n) {
                val y = top + i + 0.5f
                var lo = Float.MAX_VALUE
                var hi = -Float.MAX_VALUE
                for (k in pts.indices) {
                    val x1 = xs[k]
                    val y1 = ys[k]
                    val x2 = xs[(k + 1) % pts.size]
                    val y2 = ys[(k + 1) % pts.size]
                    if ((y1 <= y && y2 > y) || (y2 <= y && y1 > y)) {
                        val x = x1 + (y - y1) / (y2 - y1) * (x2 - x1)
                        lo = minOf(lo, x)
                        hi = maxOf(hi, x)
                    }
                }
                if (lo <= hi) {
                    l[i] = lo.roundToInt()
                    r[i] = hi.roundToInt()
                }
            }
            return Shape(top, l, r)
        }

        /** A rectangle with [cut]-pixel 45 degree corners on the corners named in [corners] ("tl tr bl br"). */
        fun box(x: Int, y: Int, w: Int, h: Int, cut: Int = 0, corners: String = "tl tr bl br"): Shape {
            val tl = if ("tl" in corners) cut else 0
            val tr = if ("tr" in corners) cut else 0
            val bl = if ("bl" in corners) cut else 0
            val br = if ("br" in corners) cut else 0
            return polygon(
                x + tl to y,
                x + w - tr to y,
                x + w to y + tr,
                x + w to y + h - br,
                x + w - br to y + h,
                x + bl to y + h,
                x to y + h - bl,
                x to y + tl,
            )
        }
    }
}

object Paint {
    /** A Cobblemon plate: dark edge, one-pixel light rim, gradient body. */
    fun plate(c: Canvas, s: Shape, top: Int = Palette.PLATE, bottom: Int = Palette.PLATE_LOW, rim: Int = Palette.RIM, edge: Int = Palette.BACK) {
        s.fill(c, edge)
        val r = s.inset()
        r.fill(c, rim)
        r.inset().gradient(c, top, bottom)
    }

    /** A sunken well: dark edge, slightly darker at the top. Lighter than the backing, as Cobblemon's screens are. */
    fun sunk(c: Canvas, s: Shape, top: Int = 0xFF393939.toInt(), bottom: Int = 0xFF444444.toInt()) {
        s.fill(c, Palette.BACK)
        s.inset().gradient(c, top, bottom)
    }

    enum class Button { GREY, ON, OFF, RED }

    /**
     * Cobblemon's button (common/back_button.png): dark outline, rounded top-left, 3 px cut at the bottom right, a
     * one-pixel rim all round, a bright top line, two lighter rows under it, then a flat body.
     */
    fun button(c: Canvas, x: Int, y: Int, w: Int, h: Int, kind: Button, hover: Boolean = false) {
        // top line, band (rows under it, and the rim), body
        val (line, band, body) = when (kind) {
            Button.RED -> Triple(0xFFFF926D.toInt(), 0xFFE7545A.toInt(), if (hover) 0xFFDC4A4C.toInt() else 0xFFD03C3D.toInt())
            Button.ON -> Triple(0xFFC8F5EB.toInt(), 0xFF7FD9CB.toInt(), Palette.TEAL)
            Button.OFF -> Triple(0xFF555555.toInt(), 0xFF4B4B4B.toInt(), 0xFF424242.toInt())
            Button.GREY -> Triple(Palette.LIGHT, if (hover) 0xFFA0A0A0.toInt() else Palette.RIM, if (hover) 0xFF767676.toInt() else Palette.PLATE)
        }
        val cut = if (h >= 9) 3 else 2
        val shape = Shape.polygon(
            x + 2 to y,
            x + w - 1 to y,
            x + w to y + 1,
            x + w to y + h - cut,
            x + w - cut to y + h,
            x + 1 to y + h,
            x to y + h - 1,
            x to y + 2,
        )
        shape.fill(c, Palette.BACK)
        val rim = shape.inset()
        rim.fill(c, band)
        val inner = rim.inset()
        inner.fill(c, body)
        // Bright top line across the rim's top row, lighter band rows under it (one row on small buttons).
        rim.span(y + 1)?.let { c.span(y + 1, it[0], it[1], line) }
        val bandRows = if (h >= 9) 2 else 1
        for (r in 0 until bandRows) inner.span(y + 2 + r)?.let { c.span(y + 2 + r, it[0], it[1], band) }
    }

    /**
     * Cobblemon's dot fill for dead space (tmmachine/base.png): 2x2 squares 5 px apart, rows 4 px apart, alternate rows
     * offset by 3. Only whole dots are drawn.
     */
    fun dots(c: Canvas, x: Int, y: Int, w: Int, h: Int, color: Int = Palette.DOTS) {
        var row = 0
        var yy = y
        while (yy + 2 <= y + h) {
            var xx = x + if (row % 2 == 1) 3 else 0
            while (xx + 2 <= x + w) {
                c.rect(xx, yy, 2, 2, color)
                xx += 5
            }
            yy += 4
            row++
        }
    }

    /** Faint Poké Ball outline, as in Cobblemon's empty portrait panel. */
    fun watermark(c: Canvas, cx: Int, cy: Int, radius: Int, color: Int) {
        val inner = maxOf(2, (radius * 0.3f).roundToInt())
        for (y in cy - radius..cy + radius) {
            for (x in cx - radius..cx + radius) {
                val d = sqrt(((x - cx) * (x - cx) + (y - cy) * (y - cy)).toFloat())
                val ring = d <= radius && d > radius - 2
                val centre = d <= inner && d > inner - 2
                val band = (y == cy || y == cy - 1) && d <= radius && d > inner
                if (ring || centre || band) c.span(y, x, x + 1, color)
            }
        }
    }

    private val ICONS = mapOf(
        "ball" to listOf("..###..", ".#...#.", "#.....#", "###.###", "#.....#", ".#...#.", "..###.."),
        "person" to listOf("..##...", "..##...", ".####..", "#.##.#.", "..##...", ".#..#..", ".#..#.."),
        "spark" to listOf("...#...", "...#...", "..###..", "#######", "..###..", "...#...", "...#..."),
        "plug" to listOf(".#...#.", ".#...#.", "#######", "#######", ".#####.", "...#...", "...#..."),
        "wrench" to listOf("....##.", "...#..#", "...#.#.", "..#.#..", ".#.#...", "#.#....", ".#....."),
        "card" to listOf("#####", "#...#", "#.#.#", "#...#", "#...#", "#####"),
        "left" to listOf("...#", "..##", ".###", "####", ".###", "..##", "...#"),
        "right" to listOf("#...", "##..", "###.", "####", "###.", "##..", "#..."),
        "book" to listOf("#####..", "#...##.", "#.#.#.#", "#...#.#", "#.#.#.#", "#...##.", "#####.."),
        "search" to listOf(".###...", "#...#..", "#...#..", "#...#..", ".####..", ".....#.", "......#"),
        "gem" to listOf("..###..", ".#...#.", "#.#...#", ".#...#.", "..#.#..", "...#...", "......."),
        "gem_full" to listOf(".#####.", "#######", "#######", ".#####.", "..###..", "...#...", "......."),
        "lock" to listOf("..###..", ".#...#.", ".#...#.", "#######", "###.###", "###.###", "#######"),
        "unlock" to listOf("..###..", ".#...#.", ".....#.", "#######", "###.###", "###.###", "#######"),
        "star" to listOf("...#...", "..###..", "#######", ".#####.", "..###..", ".##.##.", "#.....#"),
        "plus" to listOf("...#...", "...#...", "...#...", "#######", "...#...", "...#...", "...#..."),
        "up" to listOf("...#...", "..###..", ".#####.", "#######", "..###..", "..###..", "..###.."),
        "merge" to listOf("#.....#", "##...##", ".##.##.", "..###..", "...#...", "...#...", "...#..."),
        "back" to listOf("..#....", ".##....", "#######", ".##...#", "..#...#", "......#", ".#####."),
        "box" to listOf("#######", "#.....#", "#######", "#.....#", "#..#..#", "#.....#", "#######"),
    )

    fun icon(c: Canvas, name: String, x: Int, y: Int, color: Int) {
        val rows = ICONS[name] ?: return
        rows.forEachIndexed { yy, row -> row.forEachIndexed { xx, ch -> if (ch == '#') c.span(y + yy, x + xx, x + xx + 1, color) } }
    }

    /** Near-black title bar (Cobblemon's Nature/Ability bars). Text is drawn by the screen. */
    fun titleBar(c: Canvas, x: Int, y: Int, w: Int, icon: String?) {
        sunk(c, Shape.box(x, y, w, 11, 1), 0xFF2A2A2A.toInt(), 0xFF303030.toInt())
        if (icon != null) icon(c, icon, x + 3, y + 2, Palette.LIGHT)
    }

    /** A card sleeve around a card at ([x], [y]) of [w] x [h]: sunken, with a faint card outline for when it's empty. */
    fun sleeve(c: Canvas, x: Int, y: Int, w: Int, h: Int) {
        sunk(c, Shape.box(x - 2, y - 2, w + 4, h + 4, 1), 0xFF262626.toInt(), 0xFF323232.toInt())
        val ow = minOf(10, w - 4)
        val oh = minOf(14, h - 4)
        val ox = x + (w - ow) / 2
        val oy = y + (h - oh) / 2
        c.rect(ox, oy, ow, 1, 0xFF444444.toInt())
        c.rect(ox, oy + oh - 1, ow, 1, 0xFF444444.toInt())
        c.rect(ox, oy, 1, oh, 0xFF444444.toInt())
        c.rect(ox + ow - 1, oy, 1, oh, 0xFF444444.toInt())
    }

    /** A machine slot (Cobblemon's TM machine): dark fill, one-pixel lighter rim, shadow on the top and left. */
    fun darkSlot(c: Canvas, x: Int, y: Int) {
        c.rect(x - 1, y - 1, 18, 18, 0xFF5E5E5E.toInt())
        c.rect(x, y, 16, 16, Palette.MID)
        c.rect(x, y, 16, 1, 0xFF404040.toInt())
        c.rect(x, y, 1, 16, 0xFF404040.toInt())
    }

    /** One standard 18x18 inventory slot (vanilla look) around a slot at ([x], [y]). */
    fun slot(c: Canvas, x: Int, y: Int) {
        c.rect(x - 1, y - 1, 18, 18, 0xFF373737.toInt())
        c.rect(x, y, 17, 17, Palette.WHITE)
        c.rect(x, y, 16, 16, 0xFF8B8B8B.toInt())
    }

    /**
     * Fills transparent pixels near anything painted with [Palette.BACK] (within [grow] pixels), then the explicit
     * [extra] shapes: the dark backing that follows the plates' outline, with hand-placed steps of its own.
     */
    fun backing(canvas: ImageCanvas, grow: Int, extra: List<Shape>) {
        val img = canvas.image
        val w = img.width
        val h = img.height
        val painted = BooleanArray(w * h) { (canvas.getArgb(it % w, it / w) ushr 24) != 0 }
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (painted[y * w + x]) continue
                var near = false
                loop@ for (dy in -grow..grow) {
                    val yy = y + dy
                    if (yy < 0 || yy >= h) continue
                    for (dx in -grow..grow) {
                        val xx = x + dx
                        if (xx in 0 until w && painted[yy * w + xx]) {
                            near = true
                            break@loop
                        }
                    }
                }
                if (near) canvas.setArgb(x, y, Palette.BACK)
            }
        }
        for (s in extra) {
            for (y in s.top until s.bottom) {
                val sp = s.span(y) ?: continue
                for (x in maxOf(0, sp[0]) until minOf(w, sp[1])) {
                    if (y in 0 until h && (canvas.getArgb(x, y) ushr 24) == 0) canvas.setArgb(x, y, Palette.BACK)
                }
            }
        }
    }
}
