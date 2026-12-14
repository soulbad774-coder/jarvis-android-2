package app.jarvis.android.ui

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private data class SavedHoloProject(
    val id: String,
    val name: String,
    val mode: String,
    val date: String,
    val rawJson: String,
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HoloHubScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var showProjects by remember { mutableStateOf(false) }
    var projects by remember { mutableStateOf(loadHoloProjects(context)) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() ?: return@rememberLauncherForActivityResult
        val mime = context.contentResolver.getType(uri) ?: "image/png"
        val name = queryFileName(context, uri).substringBeforeLast('.')
        val dataUrl = "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
        val escapedUrl = JSONObject.quote(dataUrl)
        val escapedName = JSONObject.quote(name)
        webView?.post {
            webView?.evaluateJavascript("window.onAndroidImageLoaded($escapedUrl, $escapedName)", null)
        }
    }

    LaunchedEffect(Unit) {
        HoloHubBus.commands.collect { cmd ->
            val escaped = JSONObject.quote(cmd)
            webView?.post { webView?.evaluateJavascript("window.jarvisVoiceCommand($escaped)", null) }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF030912))
            .safeDrawingPadding(),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = true
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    webViewClient = WebViewClient()
                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun openGallery() {
                                post { imagePicker.launch("image/*") }
                            }

                            @JavascriptInterface
                            fun saveProject(json: String) {
                                saveHoloProject(ctx, json)
                                post {
                                    projects = loadHoloProjects(ctx)
                                    Toast.makeText(ctx, "Hologram project saved!", Toast.LENGTH_SHORT).show()
                                }
                            }

                            @JavascriptInterface
                            fun saveExport(filename: String, content: String) {
                                val ok = writeDownload(ctx, filename, content.toByteArray(Charsets.UTF_8))
                                post {
                                    Toast.makeText(ctx, if (ok) "Saved $filename to Downloads" else "Export failed", Toast.LENGTH_SHORT).show()
                                }
                            }

                            @JavascriptInterface
                            fun saveExportBase64(filename: String, base64Data: String) {
                                val ok = runCatching {
                                    writeDownload(ctx, filename, Base64.decode(base64Data, Base64.DEFAULT))
                                }.getOrDefault(false)
                                post {
                                    Toast.makeText(ctx, if (ok) "Saved $filename to Downloads" else "Export failed", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        "AndroidBridge",
                    )
                    loadUrl("file:///android_asset/hologram_hub.html")
                    webView = this
                }
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onClose) { Text("← Back", color = Color(0xFF00E5FF)) }
            TextButton(onClick = { showProjects = !showProjects }) {
                Text("Projects (${projects.size})", color = Color(0xFFFFD166))
            }
        }

        if (showProjects) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xE6040D1A))
                    .padding(16.dp),
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("HOLOGRAM PROJECTS", color = Color(0xFF00E5FF))
                        TextButton(onClick = { showProjects = false }) { Text("Close", color = Color.White) }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (projects.isEmpty()) {
                        Text("No saved hologram projects yet. Upload an image and tap Save!", color = Color(0xFFB7EEF9))
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(projects) { idx, item ->
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1E33))) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                        Text(item.name, color = Color.White)
                                        Text("${item.mode.uppercase()} • ${item.date.take(10)}", color = Color(0xFF8BE9FD))
                                        Spacer(Modifier.height(8.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = {
                                                val escaped = JSONObject.quote(item.rawJson)
                                                webView?.post { webView?.evaluateJavascript("window.loadSavedProject($escaped)", null) }
                                                showProjects = false
                                            }) { Text("Open") }
                                            OutlinedButton(onClick = {
                                                duplicateHoloProject(context, item)
                                                projects = loadHoloProjects(context)
                                            }) { Text("Duplicate") }
                                            TextButton(onClick = {
                                                deleteHoloProject(context, idx)
                                                projects = loadHoloProjects(context)
                                            }) { Text("Delete", color = Color(0xFFFF6B6B)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun queryFileName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) return c.getString(0) ?: "Hologram"
    }
    return "Hologram"
}

private fun projectsFile(context: Context): File = File(context.filesDir, "hologram_projects.json")

private fun loadHoloProjects(context: Context): List<SavedHoloProject> {
    val f = projectsFile(context)
    if (!f.exists()) return emptyList()
    val arr = runCatching { JSONArray(f.readText()) }.getOrNull() ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val obj = arr.optJSONObject(i) ?: return@mapNotNull null
        SavedHoloProject(
            id = obj.optString("date", "$i"),
            name = obj.optString("name", "Hologram #$i"),
            mode = obj.optString("mode", "hologram"),
            date = obj.optString("date", ""),
            rawJson = obj.toString(),
        )
    }
}

private fun saveHoloProject(context: Context, json: String) {
    val obj = runCatching { JSONObject(json) }.getOrNull() ?: return
    val f = projectsFile(context)
    val arr = if (f.exists()) runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray()) else JSONArray()
    val updated = JSONArray().apply {
        put(obj)
        for (i in 0 until arr.length()) put(arr.get(i))
    }
    f.writeText(updated.toString())
}

private fun duplicateHoloProject(context: Context, item: SavedHoloProject) {
    val obj = runCatching { JSONObject(item.rawJson) }.getOrNull() ?: return
    obj.put("name", "${item.name} Copy")
    saveHoloProject(context, obj.toString())
}

private fun deleteHoloProject(context: Context, index: Int) {
    val f = projectsFile(context)
    if (!f.exists()) return
    val arr = runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray())
    val next = JSONArray()
    for (i in 0 until arr.length()) if (i != index) next.put(arr.get(i))
    f.writeText(next.toString())
}

private fun writeDownload(context: Context, filename: String, bytes: ByteArray): Boolean = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, filename)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        true
    } else {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        File(dir, filename).writeBytes(bytes)
        true
    }
}.getOrDefault(false)