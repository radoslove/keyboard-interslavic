package com.radoslove.interslavic

import android.content.Context
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView

/*
 * Rows that keep working from the smallest to the largest system font and
 * screen zoom (owner 261209: "usable at the largest and at the smallest").
 * Measured on a26 (Android 17, font 1.5 and 2.0, zoomed screen): the app's
 * title ran over "Interslove", the label of every ▾ row was squeezed to one
 * letter per line, and the language wheels in 🎓 cut the names. Each row
 * here goes to two lines when one line has no room, instead of squeezing.
 */

/** Label left, value right while both fit; otherwise the value goes under the
 *  label. The label keeps at least its longest word and, when it has to wrap,
 *  at least half the row. */
internal class PairRow(
    ctx: Context, private val label: TextView, private val value: TextView, private val gap: Int,
) : ViewGroup(ctx) {
    private var stacked = false

    init {
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(value, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    override fun onMeasure(ws: Int, hs: Int) {
        val un = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val full = if (MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE / 2
            else MeasureSpec.getSize(ws)
        val w = full - paddingLeft - paddingRight
        value.measure(un, un)
        val vw = value.measuredWidth
        val pads = label.totalPaddingLeft + label.totalPaddingRight
        val labelFull = label.paint.measureText(label.text.toString()) + pads
        val longestWord = (label.text.split(' ').maxOfOrNull { label.paint.measureText(it) } ?: 0f) + pads
        val rest = w - vw - gap
        stacked = rest < maxOf(longestWord, minOf(labelFull, w * 0.5f))
        val h: Int
        if (stacked) {
            label.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), un)
            value.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), un)
            h = label.measuredHeight + value.measuredHeight
        } else {
            label.measure(MeasureSpec.makeMeasureSpec(rest, MeasureSpec.AT_MOST), un)
            h = maxOf(label.measuredHeight, value.measuredHeight)
        }
        val width = if (MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED)
            paddingLeft + paddingRight + if (stacked) maxOf(label.measuredWidth, value.measuredWidth)
                else label.measuredWidth + gap + vw
            else full
        setMeasuredDimension(width, resolveSize(h + paddingTop + paddingBottom, hs))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val left = paddingLeft
        val top = paddingTop
        if (stacked) {
            label.layout(left, top, left + label.measuredWidth, top + label.measuredHeight)
            val vt = top + label.measuredHeight
            value.layout(left, vt, left + value.measuredWidth, vt + value.measuredHeight)
        } else {
            val inner = b - t - paddingTop - paddingBottom
            val lt = top + (inner - label.measuredHeight) / 2
            label.layout(left, lt, left + label.measuredWidth, lt + label.measuredHeight)
            val right = r - l - paddingRight
            val vt = top + (inner - value.measuredHeight) / 2
            value.layout(right - value.measuredWidth, vt, right, vt + value.measuredHeight)
        }
    }
}

/** The bar above the tabs: the icon with "Interslove" at the start and the
 *  tab's name. The name stays centred on the whole bar while it clears the
 *  icon, then moves beside it, then under it (it may wrap there). */
internal class HeadRow(
    ctx: Context, private val brand: View, private val title: TextView,
    private val minH: Int, private val gap: Int,
) : ViewGroup(ctx) {
    private var mode = 0   // 0 centred on the bar, 1 beside the brand, 2 under it
    private var rowH = 0

    init {
        addView(brand, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        // WRAP_CONTENT, so a new tab name lays the bar out again.
        addView(title, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        title.gravity = Gravity.CENTER
    }

    override fun onMeasure(ws: Int, hs: Int) {
        val un = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val full = MeasureSpec.getSize(ws)
        val w = full - paddingLeft - paddingRight
        brand.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), un)
        val bw = brand.measuredWidth
        val tw = title.paint.measureText(title.text.toString()) +
            title.totalPaddingLeft + title.totalPaddingRight
        mode = when {
            (w - tw) / 2 >= bw + gap -> 0
            bw + gap + tw <= w -> 1
            else -> 2
        }
        val tWidth = if (mode == 1) w - bw - gap else w
        title.measure(MeasureSpec.makeMeasureSpec(tWidth, MeasureSpec.EXACTLY), un)
        rowH = maxOf(minH, brand.measuredHeight)
        val h = if (mode == 2) rowH + title.measuredHeight
            else maxOf(rowH, title.measuredHeight)
        setMeasuredDimension(full, resolveSize(h + paddingTop + paddingBottom, hs))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val left = paddingLeft
        val top = paddingTop
        val line = if (mode == 2) rowH else b - t - paddingTop - paddingBottom
        val bt = top + (line - brand.measuredHeight) / 2
        brand.layout(left, bt, left + brand.measuredWidth, bt + brand.measuredHeight)
        val tl = if (mode == 1) left + brand.measuredWidth + gap else left
        val tt = if (mode == 2) top + rowH else top + (line - title.measuredHeight) / 2
        title.layout(tl, tt, tl + title.measuredWidth, tt + title.measuredHeight)
    }
}

/** Two wheels with the swap button between them: side by side while each
 *  wheel has room for its longest name, otherwise one above the other (⇅). */
internal class WheelPair(
    ctx: Context, private val a: NumberPicker, private val swap: Button, private val b: NumberPicker,
    private val margin: Int,
) : LinearLayout(ctx) {
    init {
        gravity = Gravity.CENTER_VERTICAL
        addView(a, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(swap)
        addView(b, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
    }

    private val canSize = android.os.Build.VERSION.SDK_INT >= 29
    /** The wheels' own text size, read once before any shrinking (public from API 29). */
    private val base: Float = if (canSize) a.textSize else 18f * resources.displayMetrics.scaledDensity

    private fun longest(p: NumberPicker): Float {
        val paint = Paint().apply { textSize = base }
        return p.displayedValues?.maxOfOrNull { paint.measureText(it) } ?: 0f
    }

    override fun onMeasure(ws: Int, hs: Int) {
        if (MeasureSpec.getMode(ws) != MeasureSpec.UNSPECIFIED) {
            val w = MeasureSpec.getSize(ws) - paddingLeft - paddingRight
            swap.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val half = (w - swap.measuredWidth) / 2f
            // Side by side first: shrink the wheel text until the longest name
            // fits half the row. Stacked wheels (a26 at font 1.5) each took
            // ~570 px and their faded rows ran into each other around the swap.
            val need = maxOf(longest(a), longest(b))
            val scale = if (need <= 0f) 1f else minOf(1f, (half - margin) / need)
            val side = scale >= 1f || (canSize && scale >= MIN_SCALE)
            if (canSize) {
                val size = if (side) base * scale else base
                for (p in listOf(a, b)) if (p.textSize != size) p.textSize = size
            }
            val want = if (side) HORIZONTAL else VERTICAL
            if (orientation != want) {
                orientation = want
                for (v in listOf(a, b)) (v.layoutParams as LayoutParams).apply {
                    width = if (side) 0 else LayoutParams.MATCH_PARENT
                    weight = if (side) 1f else 0f
                }
                (swap.layoutParams as LayoutParams).gravity = Gravity.CENTER_HORIZONTAL
                swap.text = if (side) "⇄" else "⇅"
            }
        }
        super.onMeasure(ws, hs)
    }

    private companion object { const val MIN_SCALE = 0.6f }
}
