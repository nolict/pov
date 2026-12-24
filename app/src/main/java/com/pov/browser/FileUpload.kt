package com.pov.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext

/** A page waiting for files; [callback] must be answered once, or the page can never ask again. */
class FileRequest(
    val tabId: Long,
    val accept: List<String>,
    val multiple: Boolean,
    val callback: ValueCallback<Array<Uri>>,
)

/** The MIME types behind an `accept` attribute, which also takes extensions; empty means any file. */
internal fun uploadTypes(accept: List<String>, typeOf: (String) -> String?): List<String> {
    val wanted = accept.flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    val types = wanted.map { if (it.startsWith(".")) typeOf(it.drop(1)) else it.takeIf { type -> '/' in type } }
    // One unknown extension must not hide the files the page asked for.
    return if (null in types || "*/*" in types) emptyList() else types.filterNotNull().distinct()
}

/** Shows Android's file picker, which needs no storage permission. */
@Composable
fun FilePicker(controller: BrowserController, request: FileRequest) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data?.takeIf { result.resultCode == Activity.RESULT_OK }
        val clip = data?.clipData
        val picked = if (clip != null) List(clip.itemCount) { clip.getItemAt(it).uri } else listOfNotNull(data?.data)
        // Another app answers here: it must not make the page read Pov's own files.
        val safe = picked.filter { uri ->
            uri?.scheme == ContentResolver.SCHEME_CONTENT &&
                uri.authority.orEmpty().substringAfterLast('@').let { it.isNotEmpty() && !it.startsWith(context.packageName) }
        }
        controller.finishFileRequest(request, safe)
    }
    LaunchedEffect(request) {
        val types = uploadTypes(request.accept, MimeTypeMap.getSingleton()::getMimeTypeFromExtension)
        val intent = Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(types.singleOrNull() ?: "*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, request.multiple)
        if (types.size > 1) intent.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
        try {
            picker.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.file_picker_missing, Toast.LENGTH_SHORT).show()
            controller.finishFileRequest(request, emptyList())
        }
    }
}
