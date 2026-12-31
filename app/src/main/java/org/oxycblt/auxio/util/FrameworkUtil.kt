/*
 * Copyright (c) 2021 Auxio Project
 * FrameworkUtil.kt is part of Auxio.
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
 
package org.oxycblt.auxio.util

import android.content.Context
import android.os.Build
import android.os.TransactionTooLargeException
import android.view.View
import android.view.WindowInsets
import androidx.annotation.RequiresApi
import androidx.appcompat.widget.AppCompatButton
import androidx.core.app.ShareCompat
import androidx.core.graphics.Insets
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import androidx.viewpager2.widget.ViewPager2
import java.lang.reflect.Field
import org.oxycblt.auxio.R
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/** Whether this [View] is using an RTL layout direction. */
val View.isRtl: Boolean
    get() = layoutDirection == View.LAYOUT_DIRECTION_RTL

/** A single scale value **assuming that the View is always center-scaled** */
var View.scale: Float
    get() = scaleX
    set(it) {
        scaleX = it
        scaleY = it
    }

/** Get a [Context] from a [ViewBinding]'s root [View]. */
val ViewBinding.context: Context
    get() = root.context

/**
 * Fix the double ripple that appears in MaterialButton instances due to an issue with AppCompat 1.5
 * or higher.
 */
fun AppCompatButton.fixDoubleRipple() {
    AppCompatButton::class.java.getDeclaredField("mBackgroundTintHelper").apply {
        isAccessible = true
        set(this@fixDoubleRipple, null)
    }
}

private val VP_RECYCLER_FIELD: Field by lazyReflectedField(ViewPager2::class, "mRecyclerView")
private val RV_TOUCH_SLOP_FIELD: Field by lazyReflectedField(RecyclerView::class, "mTouchSlop")

/** Reflect into a [ViewPager2]'s internal [RecyclerView]. */
fun ViewPager2.recycler() = (VP_RECYCLER_FIELD.get(this) as RecyclerView)

/**
 * Get the "System Bar" [Insets] in this [WindowInsets] instance in a version-compatible manner This
 * can be used to prevent [View] elements from intersecting with the navigation bars.
 */
val WindowInsets.systemBarInsetsCompat: Insets
    get() =
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                // API 30+, use window inset map.
                getCompatInsets(WindowInsets.Type.systemBars())
            }
            // API 21+, use window inset fields.
            else -> getSystemWindowCompatInsets()
        }

/**
 * Returns the given [Insets] based on the to the API 30+ [WindowInsets] convention.
 *
 * @param typeMask The type of [Insets] to obtain.
 * @return Compat [Insets] corresponding to the given type.
 * @see WindowInsets.getInsets
 */
@RequiresApi(Build.VERSION_CODES.R)
private fun WindowInsets.getCompatInsets(typeMask: Int) = Insets.toCompatInsets(getInsets(typeMask))

/**
 * Returns "System Bar" [Insets] based on the API 21+ [WindowInsets] convention.
 *
 * @return Compat [Insets] consisting of the [WindowInsets] "System Bar" [Insets] field.
 * @see WindowInsets.getSystemWindowInsets
 */
@Suppress("DEPRECATION")
private fun WindowInsets.getSystemWindowCompatInsets() =
    Insets.of(
        systemWindowInsetLeft,
        systemWindowInsetTop,
        systemWindowInsetRight,
        systemWindowInsetBottom,
    )

/**
 * Share a single [Song].
 *
 * @param song
 */
fun Context.share(song: Song) = share(listOf(song))

/**
 * Share all songs in a [MusicParent].
 *
 * @param parent The [MusicParent] to share.
 */
fun Context.share(parent: MusicParent) = share(parent.songs)

/**
 * Share an arbitrary list of [Song]s.
 *
 * @param songs The [Song]s to share.
 */
fun Context.share(songs: Collection<Song>) {
    if (songs.isEmpty()) return
    L.d("Showing sharesheet for ${songs.size} songs")
    val builder = ShareCompat.IntentBuilder(this)
    val mimeTypes = mutableSetOf<String>()
    for (song in songs) {
        builder.addStream(song.uri)
        mimeTypes.add(song.format.mimeType)
    }

    try {
        builder.setType(mimeTypes.singleOrNull() ?: "audio/*").startChooser()
    } catch (e: TransactionTooLargeException) {
        L.e("Failed to share ${songs.size} songs: Too large")
        showToast(R.string.err_share_too_large)
    } catch (e: Exception) {
        L.e("Failed to share ${songs.size} songs: $e")
        showToast(R.string.err_share_failed)
    }
}
