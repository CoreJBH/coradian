package com.corejbh.coradian.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands one file to the share sheet through the app's FileProvider.
 *
 * The URI is the only thing the receiving app is granted, and it is a cache
 * copy, never the vault file itself — sharing a note cannot edit or delete it.
 */
fun shareFile(context: Context, file: File, mimeType: String, title: String = "Share") {
    val uri = try {
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    } catch (_: Exception) {
        return
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, title).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(chooser)
}
