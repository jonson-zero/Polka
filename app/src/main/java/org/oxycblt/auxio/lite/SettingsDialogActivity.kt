/*
 * Copyright (c) 2026 Auxio Project
 * SettingsDialogActivity.kt is part of Auxio.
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
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.home.tabs.TabCustomizeDialog
import org.oxycblt.auxio.music.interpret.SeparatorsDialog
import org.oxycblt.auxio.music.locations.LocationsDialog
import org.oxycblt.auxio.playback.replaygain.PreAmpCustomizeDialog
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.ui.accent.AccentCustomizeDialog
import org.oxycblt.auxio.util.isNight

internal enum class SettingsDialog(val create: () -> DialogFragment) {
    ACCENT(::AccentCustomizeDialog),
    TABS(::TabCustomizeDialog),
    LOCATIONS(::LocationsDialog),
    SEPARATORS(::SeparatorsDialog),
    PRE_AMP(::PreAmpCustomizeDialog),
}

@AndroidEntryPoint
class SettingsDialogActivity : AppCompatActivity() {
    @Inject lateinit var uiSettings: UISettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppCompatDelegate.setDefaultNightMode(uiSettings.theme)
        val accent = uiSettings.accent
        setTheme(if (isNight && uiSettings.useBlackTheme) accent.blackTheme else accent.theme)
        theme.applyStyle(R.style.ThemeOverlay_Polka_Transparent, true)
        supportFragmentManager.registerFragmentLifecycleCallbacks(
            object : FragmentManager.FragmentLifecycleCallbacks() {
                override fun onFragmentDestroyed(manager: FragmentManager, fragment: Fragment) {
                    if (fragment is DialogFragment && !isChangingConfigurations) finish()
                }
            },
            false,
        )
        if (savedInstanceState == null) {
            val dialog = SettingsDialog.entries[intent.getIntExtra(KEY_DIALOG, 0)]
            dialog.create().show(supportFragmentManager, TAG)
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        // The dialog may have been closed while the activity was recreated.
        supportFragmentManager.executePendingTransactions()
        if (supportFragmentManager.findFragmentByTag(TAG) == null) finish()
    }

    internal companion object {
        private const val KEY_DIALOG = "dialog"
        private const val TAG = "settings_dialog"

        fun intent(context: Context, dialog: SettingsDialog) =
            Intent(context, SettingsDialogActivity::class.java).putExtra(KEY_DIALOG, dialog.ordinal)
    }
}
