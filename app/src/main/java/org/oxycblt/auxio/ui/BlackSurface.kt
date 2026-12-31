/*
 * Copyright (c) 2026 Auxio Project
 * BlackSurface.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import org.oxycblt.auxio.R

private const val BORDER_COLOR = 0xFF2E2E2E.toInt()

val Context.isBlackSurface: Boolean
    get() =
        MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface, 0) ==
            Color.BLACK

fun Drawable?.blackenSurface(context: Context) {
    if (!context.isBlackSurface) return
    val shape =
        when (this) {
            is MaterialShapeDrawable -> this
            is InsetDrawable -> drawable as? MaterialShapeDrawable
            else -> null
        } ?: return
    shape.fillColor = ColorStateList.valueOf(Color.BLACK)
    shape.setStroke(context.resources.displayMetrics.density, BORDER_COLOR)
    // The elevation overlay would otherwise lighten the black again.
    shape.setElevation(0f)
}

fun Dialog.blackenWindow() {
    window?.decorView?.background.blackenSurface(context)
}
