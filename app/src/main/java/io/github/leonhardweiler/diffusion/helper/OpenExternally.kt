package io.github.leonhardweiler.diffusion.helper

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import io.github.leonhardweiler.diffusion.MainActivity
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R
import java.io.File

private const val TAG = "OpenExternally"

fun openFileWithAnotherApp(context: Context, path: String) {
    val file = File(path)

    val uri = runCatching {
        uriOf(context, file)
    }.getOrElse {
        Log.e(TAG, "no uri for $path", it)
        MyApp.appModule.uiHelper.makeToast(
            MyApp.appModule.uiHelper.getString(R.string.error_open_externally, file.name)
        )
        return
    }

    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeTypeOf(file.name))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    val chooser = Intent.createChooser(
        intent,
        MyApp.appModule.uiHelper.getString(R.string.open_with_another_app)
    )

    try {
        context.startActivity(chooser)
    } catch (e: ActivityNotFoundException) {
        Log.e(TAG, "nothing can open $path", e)
        MyApp.appModule.uiHelper.makeToast(
            MyApp.appModule.uiHelper.getString(R.string.error_no_app_for_file, file.name)
        )
    }
}

fun openUrlInBrowser(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, url.toUri())

    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Log.e(TAG, "nothing can open the link")
        MyApp.appModule.uiHelper.makeToast(
            MyApp.appModule.uiHelper.getString(R.string.error_no_app_for_link)
        )
    }
}

private fun mimeTypeOf(fileName: String): String {
    val extension = fileName.substringAfterLast('.', missingDelimiterValue = "")

    return MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(extension.lowercase())
        ?: "*/*"
}

fun uriOf(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

/** [text] may be empty if there are files. */
fun shareWithAnotherApp(context: Context, text: String, paths: List<String>) {
    val ui = MyApp.appModule.uiHelper

    val uris = runCatching {
        paths.map { uriOf(context, File(it)) }
    }.getOrElse {
        Log.e(TAG, "no uri for a file", it)
        ui.makeToast(ui.getString(R.string.error_open_externally, File(paths.first()).name))
        return
    }

    val intent = Intent(if (uris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
        type = paths.map { mimeTypeOf(it.substringAfterLast('/')) }.ifEmpty { listOf("text/plain") }
            .distinct().singleOrNull() ?: "*/*"
        if (text.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, text)

        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
        else if (uris.isNotEmpty()) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    val chooser = Intent.createChooser(intent, null)
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, MainActivity::class.java)))
    context.startActivity(chooser)
}
