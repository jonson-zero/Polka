/*
 * Copyright (c) 2026 Auxio Project
 * LiteConditionsView.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.lite

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.RatingBar
import android.widget.Spinner
import androidx.core.view.isVisible
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.smart.Comparison
import org.oxycblt.auxio.music.smart.Condition
import org.oxycblt.auxio.music.smart.Field

@SuppressLint("ViewConstructor")
internal class LiteConditionsView(context: Context, initial: List<Condition>) :
    LinearLayout(context) {
    private val rows = mutableListOf<ConditionRow>()
    private val list = LinearLayout(context).apply { orientation = VERTICAL }

    var onCountChanged: ((Int) -> Unit)? = null

    val conditions
        get() = rows.map { it.condition }.distinct()

    init {
        orientation = VERTICAL
        setPadding(dp(16), dp(8), dp(8), 0)
        addView(list, MATCH, WRAP)
        val add =
            context.text(16f, LiteStyle.accent).apply {
                setText(R.string.lbl_condition_add)
                setPadding(dp(8), dp(14), dp(8), dp(14))
                addTouchFeedback()
                setOnClickListener { add(DEFAULT) }
            }
        addView(add, WRAP, WRAP)
        initial.ifEmpty { listOf(DEFAULT) }.forEach(::add)
    }

    private fun add(condition: Condition) {
        val row = ConditionRow(condition)
        rows.add(row)
        list.addView(row, MATCH, WRAP)
        onCountChanged?.invoke(rows.size)
    }

    private fun remove(row: ConditionRow) {
        rows.remove(row)
        list.removeView(row)
        onCountChanged?.invoke(rows.size)
    }

    private inner class ConditionRow(initial: Condition) : LinearLayout(context) {
        private val spinner = Spinner(context)
        private val stars = RatingBar(context)

        private val option
            get() = OPTIONS[spinner.selectedItemPosition]

        val condition
            get() = Condition(option.field, option.comparison, (stars.rating * 2).toInt())

        init {
            orientation = VERTICAL
            setPadding(0, 0, 0, dp(8))
            spinner.adapter =
                ArrayAdapter(
                        context,
                        android.R.layout.simple_spinner_item,
                        OPTIONS.map { context.getString(it.name) },
                    )
                    .apply {
                        setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                    }
            spinner.setSelection(
                OPTIONS.indexOfFirst {
                    it.field == initial.field && it.comparison == initial.comparison
                },
            )
            spinner.onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long,
                    ) {
                        stars.isVisible = option.comparison != Comparison.MISSING
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) {}
                }
            stars.apply {
                numStars = 5
                stepSize = 0.5f
                rating = initial.value / 2f
                progressTintList = ColorStateList.valueOf(LiteStyle.accent)
                contentDescription = context.getString(R.string.lbl_rate)
                isVisible = initial.comparison != Comparison.MISSING
                setOnRatingBarChangeListener { bar, rating, _ ->
                    if (rating < bar.stepSize) bar.rating = bar.stepSize
                }
            }
            val remove = context.iconButton(R.string.lbl_condition_remove)
            remove.setImageResource(R.drawable.ic_close_24)
            remove.setOnClickListener { remove(this) }
            val top =
                LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(spinner, LayoutParams(0, WRAP, 1f))
                    addView(remove, dp(48), dp(48))
                }
            addView(top, MATCH, WRAP)
            addView(stars, LayoutParams(WRAP, WRAP).apply { marginStart = dp(8) })
        }
    }

    private class Option(val field: Field, val comparison: Comparison, val name: Int)

    private companion object {
        val DEFAULT = Condition(Field.RATING, Comparison.AT_LEAST, 8)
        val OPTIONS =
            listOf(
                Option(Field.RATING, Comparison.AT_LEAST, R.string.lbl_rating_at_least),
                Option(Field.RATING, Comparison.AT_MOST, R.string.lbl_rating_at_most),
                Option(Field.RATING, Comparison.MORE, R.string.lbl_rating_more),
                Option(Field.RATING, Comparison.LESS, R.string.lbl_rating_less),
                Option(Field.RATING, Comparison.EQUAL, R.string.lbl_rating_equal),
                Option(Field.RATING, Comparison.NOT_EQUAL, R.string.lbl_rating_not_equal),
                Option(Field.RATING, Comparison.MISSING, R.string.lbl_rating_missing),
            )
    }
}
