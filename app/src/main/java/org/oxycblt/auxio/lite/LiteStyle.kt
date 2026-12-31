/*
 * Copyright (c) 2026 Auxio Project
 * LiteStyle.kt is part of Auxio.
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

import android.content.Context
import android.content.SharedPreferences
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.google.android.material.R as MR
import org.oxycblt.auxio.R
import org.oxycblt.auxio.home.tabs.Tab
import org.oxycblt.auxio.music.MusicType
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.util.isNight

internal object LiteStyle {
    var background = 0
        private set

    var text = 0
        private set

    var textDim = 0
        private set

    var accent = 0
        private set

    var empty = 0
        private set

    var bar = 0
        private set

    var pressed = 0
        private set

    var areCoversRound = true
        private set

    fun load(context: Context, settings: UISettings) {
        val isBlack = context.isNight && settings.useBlackTheme
        val accent = settings.accent
        val themed = ContextThemeWrapper(context, if (isBlack) accent.blackTheme else accent.theme)
        val value = TypedValue()
        fun color(attr: Int): Int {
            themed.theme.resolveAttribute(attr, value, true)
            return if (value.resourceId != 0) themed.getColor(value.resourceId) else value.data
        }
        background = color(MR.attr.colorSurface)
        text = color(MR.attr.colorOnSurface)
        textDim = color(MR.attr.colorOnSurfaceVariant)
        this.accent = color(androidx.appcompat.R.attr.colorPrimary)
        empty = color(MR.attr.colorSurfaceContainerHighest)
        bar = color(MR.attr.colorSurfaceContainer)
        pressed = text and 0xFFFFFF or (0x26 shl 24)
        areCoversRound = settings.roundMode
    }

    fun accentStyle(settings: UISettings) = ACCENT_STYLES[settings.accent.index]

    private val ACCENT_STYLES =
        intArrayOf(
            R.style.Accent_Polka_Red,
            R.style.Accent_Polka_Pink,
            R.style.Accent_Polka_Purple,
            R.style.Accent_Polka_DeepPurple,
            R.style.Accent_Polka_Indigo,
            R.style.Accent_Polka_Blue,
            R.style.Accent_Polka_DeepBlue,
            R.style.Accent_Polka_Cyan,
            R.style.Accent_Polka_Teal,
            R.style.Accent_Polka_Green,
            R.style.Accent_Polka_DeepGreen,
            R.style.Accent_Polka_Lime,
            R.style.Accent_Polka_Yellow,
            R.style.Accent_Polka_Orange,
            R.style.Accent_Polka_Brown,
            R.style.Accent_Polka_Grey,
            R.style.Accent_Polka_Dynamic,
        )
}

internal fun setInitialStyle(context: Context) {
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    if (prefs.contains(KEY_INITIAL_STYLE)) return
    prefs.edit {
        putBoolean(KEY_INITIAL_STYLE, true)
        putInt(context.getString(R.string.set_key_theme), AppCompatDelegate.MODE_NIGHT_YES)
        putBoolean(context.getString(R.string.set_key_black_theme), true)
        putBoolean(context.getString(R.string.set_key_square_covers), true)
        setInitialTabs(context, prefs)
    }
}

private fun SharedPreferences.Editor.setInitialTabs(context: Context, prefs: SharedPreferences) {
    val key = context.getString(R.string.set_key_home_tabs)
    if (prefs.getInt(key, Tab.SEQUENCE_DEFAULT) != Tab.SEQUENCE_DEFAULT) return
    putInt(
        key,
        Tab.toIntCode(
            arrayOf(
                Tab.Visible(MusicType.ALBUMS),
                Tab.Visible(MusicType.ARTISTS),
                Tab.Visible(MusicType.PLAYLISTS),
                Tab.Invisible(MusicType.SONGS),
                Tab.Invisible(MusicType.GENRES),
            ),
        ),
    )
}

private const val KEY_INITIAL_STYLE = "polka_initial_style"
