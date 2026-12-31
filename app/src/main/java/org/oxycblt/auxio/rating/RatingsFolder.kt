/*
 * Copyright (c) 2026 Auxio Project
 * RatingsFolder.kt is part of Auxio.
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
 
package org.oxycblt.auxio.rating

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileNotFoundException
import java.io.IOException
import javax.inject.Inject

/**
 * The folder that ratings are exchanged through. The imported file is never written and the
 * exported one is never written by others, so the two sides can't overwrite each other.
 */
class RatingsFolder @Inject constructor(@ApplicationContext private val context: Context) {
    private val resolver = context.contentResolver

    /** Returns null if there is no file. */
    fun readImport(folder: Uri) = list(folder)[IMPORT_NAME]?.let(::read)

    /** Returns null if there is no file. */
    fun readExport(folder: Uri): String? {
        val files = list(folder)
        // Only the new file is left if replacing the old one was interrupted.
        val file = files[EXPORT_NAME] ?: files[NEW_EXPORT_NAME]?.let(::finishExport)
        return file?.let(::read)
    }

    /** Replaces the exported file only after the new one is complete. */
    fun writeExport(folder: Uri, text: String) {
        val files = list(folder)
        files[NEW_EXPORT_NAME]?.let { DocumentsContract.deleteDocument(resolver, it) }
        val new = create(folder, NEW_EXPORT_NAME)
        write(new, text)
        if (read(new) != text) {
            throw IOException("Exported ratings were not saved completely")
        }
        files[EXPORT_NAME]?.let { DocumentsContract.deleteDocument(resolver, it) }
        finishExport(new)
    }

    private fun finishExport(new: Uri) =
        DocumentsContract.renameDocument(resolver, new, EXPORT_NAME) ?: new

    private fun read(uri: Uri): String {
        val stream = resolver.openInputStream(uri) ?: throw FileNotFoundException("$uri")
        return stream.use { it.readBytes().decodeToString() }
    }

    private fun write(uri: Uri, text: String) {
        val stream = resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException("$uri")
        stream.use { it.write(text.encodeToByteArray()) }
    }

    private fun create(folder: Uri, name: String) =
        DocumentsContract.createDocument(
            resolver,
            DocumentsContract.buildDocumentUriUsingTree(
                folder,
                DocumentsContract.getTreeDocumentId(folder),
            ),
            "application/json",
            name,
        ) ?: throw IOException("Could not create $name")

    private fun list(folder: Uri): Map<String, Uri> {
        val children =
            DocumentsContract.buildChildDocumentsUriUsingTree(
                folder,
                DocumentsContract.getTreeDocumentId(folder),
            )
        val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        val cursor =
            resolver.query(children, projection, null, null, null)
                ?: throw IOException("Could not list ratings folder")
        val files = HashMap<String, Uri>()
        cursor.use {
            while (it.moveToNext()) {
                files[it.getString(1)] =
                    DocumentsContract.buildDocumentUriUsingTree(folder, it.getString(0))
            }
        }
        return files
    }

    private companion object {
        const val IMPORT_NAME = "ratings-backup.json"
        const val EXPORT_NAME = "polka-ratings.json"
        const val NEW_EXPORT_NAME = "polka-ratings-new.json"
    }
}
