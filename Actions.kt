package com.smartgallery.finder.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast

object Actions {
    fun share(ctx: Context, p: Pic) {
        val uri = Uri.parse(p.uri)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"; putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(i, "Share image"))
    }

    fun openInGallery(ctx: Context, p: Pic) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(p.uri), "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { ctx.startActivity(i) } catch (e: Exception) { Toast.makeText(ctx, "No app can open this image.", Toast.LENGTH_SHORT).show() }
    }

    /** Opens the folder in the Files app when possible; otherwise copies the path. */
    fun openFolder(ctx: Context, p: Pic) {
        val rel = p.folder.trimEnd('/')
        try {
            val uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$rel")
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR))
        } catch (e: Exception) {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("path", rel))
            Toast.makeText(ctx, "Folder path copied: $rel", Toast.LENGTH_LONG).show()
        }
    }
}
