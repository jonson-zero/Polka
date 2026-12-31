/*
 * Copyright (c) 2026 Auxio Project
 * AppIcon.kt is part of Auxio.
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

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.preference.PreferenceManager
import org.oxycblt.auxio.Auxio
import org.oxycblt.auxio.R
import org.oxycblt.auxio.lite.LiteActivity

enum class AppIcon(val id: Int, val nameRes: Int, private val alias: String) {
    SHELF(0, R.string.set_app_icon_shelf, "org.oxycblt.auxio.launcher.Shelf"),
    NOTE(1, R.string.set_app_icon_note, "org.oxycblt.auxio.launcher.Note");

    private fun component(context: Context) = ComponentName(context.packageName, alias)

    private fun setEnabled(context: Context, isEnabled: Boolean) {
        val state =
            when {
                isEnabled == (this == SHELF) -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                isEnabled -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
        context.packageManager.setComponentEnabledSetting(
            component(context),
            state,
            PackageManager.DONT_KILL_APP,
        )
    }

    companion object {
        private const val SHORTCUT_SHUFFLE_ID = "shortcut_shuffle"

        private fun chosen(context: Context): AppIcon {
            val id =
                PreferenceManager.getDefaultSharedPreferences(context)
                    .getInt(context.getString(R.string.set_key_app_icon), SHELF.id)
            return entries.find { it.id == id } ?: SHELF
        }

        private fun current(context: Context): AppIcon {
            val state = context.packageManager.getComponentEnabledSetting(NOTE.component(context))
            return if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) NOTE else SHELF
        }

        fun addShortcuts(context: Context) = addShortcuts(context, current(context))

        /**
         * Android closes the task that was opened with the replaced icon, so this must only be
         * called once the app is out of sight.
         */
        fun applyChosen(activity: Activity) {
            val icon = chosen(activity)
            val old = current(activity)
            if (icon == old) return
            // With the screen just turned off, the user expects to come back to the app.
            if (!activity.getSystemService(PowerManager::class.java).isInteractive) return
            // A file picker opened from the app shares its task and would be closed as well.
            val tasks = activity.getSystemService(ActivityManager::class.java).appTasks
            val isPickerOpen = tasks.any {
                val top = it.taskInfo?.topActivity
                top != null && top.packageName != activity.packageName
            }
            if (isPickerOpen) return
            val context = activity.applicationContext
            icon.setEnabled(context, true)
            // A shortcut disappears together with the launcher entry it belongs to.
            addShortcuts(context, icon)
            old.setEnabled(context, false)
        }

        private fun addShortcuts(context: Context, icon: AppIcon) {
            ShortcutManagerCompat.addDynamicShortcuts(
                context,
                listOf(
                    ShortcutInfoCompat.Builder(context, SHORTCUT_SHUFFLE_ID)
                        .setActivity(icon.component(context))
                        .setShortLabel(context.getString(R.string.lbl_shuffle_shortcut_short))
                        .setLongLabel(context.getString(R.string.lbl_shuffle_shortcut_long))
                        .setIcon(
                            IconCompat.createWithResource(
                                context,
                                R.drawable.ic_shortcut_shuffle_24,
                            ),
                        )
                        .setIntent(
                            Intent(context, LiteActivity::class.java)
                                .setAction(Auxio.INTENT_KEY_SHORTCUT_SHUFFLE),
                        )
                        .build(),
                ),
            )
        }
    }
}
