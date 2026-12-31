/*
 * Copyright (c) 2026 Auxio Project
 * LiteSettingsView.kt is part of Auxio.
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
import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.R

internal sealed interface LiteSetting {
    class Section(val title: Int) : LiteSetting

    class Toggle(val title: Int, val key: Int, val default: Boolean, val summary: Int?) :
        LiteSetting

    class Choice(
        val title: Int,
        val key: Int,
        val entries: Int,
        val values: Int,
        val default: Int,
    ) : LiteSetting

    class Action(val title: Int, val summary: () -> String, val onClick: () -> Unit) : LiteSetting
}

@SuppressLint("ViewConstructor", "NotifyDataSetChanged", "UseSwitchCompatOrMaterialCode")
internal class LiteSettingsView(
    context: Context,
    private val settings: List<LiteSetting>,
    private val listener: Listener,
) : LinearLayout(context) {
    interface Listener {
        fun onCloseSettings()

        fun onSettingChanged(key: Int)
    }

    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val adapter = SettingAdapter()
    private val manager = LinearLayoutManager(context)
    private val list = RecyclerView(context)

    var position: Int
        get() = manager.findFirstVisibleItemPosition().coerceAtLeast(0)
        set(value) = manager.scrollToPositionWithOffset(value, 0)

    init {
        orientation = VERTICAL
        setBackgroundColor(LiteStyle.background)
        isClickable = true
        list.layoutManager = manager
        list.adapter = adapter
        list.setHasFixedSize(true)
        list.itemAnimator = null
        list.clipToPadding = false

        val close = context.iconButton(R.string.lbl_close_settings)
        close.setImageResource(R.drawable.ic_back_24)
        close.setOnClickListener { listener.onCloseSettings() }
        val title = context.text(18f, LiteStyle.text)
        title.setText(R.string.set_root_title)
        val header =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(close, dp(56), dp(56))
                addView(title)
            }
        addView(header, MATCH, WRAP)
        addView(list, LayoutParams(MATCH, 0, 1f))
    }

    fun setInsets(left: Int, top: Int, right: Int, bottom: Int) {
        setPadding(left, top, right, 0)
        list.updatePadding(bottom = bottom)
    }

    fun refresh() = adapter.notifyDataSetChanged()

    private fun LiteSetting.Toggle.isOn() = prefs.getBoolean(context.getString(key), default)

    private fun LiteSetting.Choice.selected() =
        resources
            .getIntArray(values)
            .indexOf(prefs.getInt(context.getString(key), default))
            .takeIf { it >= 0 } ?: resources.getIntArray(values).indexOf(default)

    private fun choose(setting: LiteSetting.Choice) {
        AlertDialog.Builder(context)
            .setTitle(setting.title)
            .setSingleChoiceItems(setting.entries, setting.selected()) { dialog, which ->
                dialog.dismiss()
                if (which != setting.selected()) {
                    val value = resources.getIntArray(setting.values)[which]
                    prefs.edit { putInt(context.getString(setting.key), value) }
                    refresh()
                    listener.onSettingChanged(setting.key)
                }
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private class SectionHolder(val view: TextView) : RecyclerView.ViewHolder(view)

    private inner class SettingHolder(view: LinearLayout) : RecyclerView.ViewHolder(view) {
        private val title = view.context.text(16f, LiteStyle.text)
        private val summary = view.context.text(13f, LiteStyle.textDim)
        private val switch = Switch(view.context)
        private var setting: LiteSetting? = null

        init {
            view.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            view.gravity = Gravity.CENTER_VERTICAL
            view.minimumHeight = view.dp(60)
            view.setPadding(view.dp(16), view.dp(10), view.dp(16), view.dp(10))
            title.maxLines = 2
            summary.maxLines = 4
            val texts =
                LinearLayout(view.context).apply {
                    orientation = VERTICAL
                    addView(title)
                    addView(summary)
                }
            view.addView(texts, LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(12) })
            switch.isClickable = false
            switch.isFocusable = false
            view.addView(switch, WRAP, WRAP)
            view.addTouchFeedback()
            view.setOnClickListener { onClick() }
        }

        fun bind(setting: LiteSetting) {
            this.setting = setting
            when (setting) {
                is LiteSetting.Section -> return
                is LiteSetting.Toggle -> {
                    title.setText(setting.title)
                    summary.text = setting.summary?.let(context::getString)
                    switch.isChecked = setting.isOn()
                    // Recycled rows would otherwise animate from the state of another setting.
                    switch.jumpDrawablesToCurrentState()
                }
                is LiteSetting.Choice -> {
                    title.setText(setting.title)
                    summary.text =
                        resources.getStringArray(setting.entries).getOrNull(setting.selected())
                }
                is LiteSetting.Action -> {
                    title.setText(setting.title)
                    summary.text = setting.summary()
                }
            }
            switch.isVisible = setting is LiteSetting.Toggle
            summary.isVisible = summary.text.isNotEmpty()
        }

        private fun onClick() {
            when (val setting = setting) {
                is LiteSetting.Toggle -> {
                    val isOn = !setting.isOn()
                    prefs.edit { putBoolean(context.getString(setting.key), isOn) }
                    switch.isChecked = isOn
                    listener.onSettingChanged(setting.key)
                }
                is LiteSetting.Choice -> choose(setting)
                is LiteSetting.Action -> setting.onClick()
                else -> {}
            }
        }
    }

    private inner class SettingAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = settings.size

        override fun getItemViewType(position: Int) =
            if (settings[position] is LiteSetting.Section) TYPE_SECTION else TYPE_SETTING

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            if (viewType == TYPE_SECTION) {
                val section = parent.context.text(14f, LiteStyle.accent)
                section.setPadding(dp(16), dp(20), dp(16), dp(6))
                SectionHolder(section)
            } else {
                SettingHolder(LinearLayout(parent.context))
            }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val setting = settings[position]) {
                is LiteSetting.Section -> (holder as SectionHolder).view.setText(setting.title)
                else -> (holder as SettingHolder).bind(setting)
            }
        }
    }

    private companion object {
        const val TYPE_SECTION = 0
        const val TYPE_SETTING = 1
    }
}
