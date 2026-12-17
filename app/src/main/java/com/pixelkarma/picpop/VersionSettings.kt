package com.pixelkarma.picpop

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val releases="https://github.com/pixelkarma/picpop/releases/latest"

internal fun isNewerRelease(tag:String,installed:String):Boolean {
    fun parts(version:String)=version.removePrefix("v").split('.').map {
        require(it.isNotEmpty() && it.all(Char::isDigit))
        it.toInt()
    }
    val latest=parts(tag)
    val current=parts(installed)
    for (i in 0 until maxOf(latest.size,current.size)) {
        val a=latest.getOrElse(i) { 0 }
        val b=current.getOrElse(i) { 0 }
        if (a!=b) return a>b
    }
    return false
}

private fun latestTag():String {
    val connection=URL("https://api.github.com/repos/pixelkarma/picpop/releases/latest")
        .openConnection() as HttpURLConnection
    try {
        connection.connectTimeout=8000
        connection.readTimeout=8000
        connection.useCaches=false
        connection.setRequestProperty("User-Agent","PicPop-Android")
        check(connection.responseCode==HttpURLConnection.HTTP_OK)
        val json=connection.inputStream.bufferedReader().use { it.readText() }
        return JSONObject(json).getString("tag_name")
    } finally { connection.disconnect() }
}

@Composable
internal fun VersionSettings() {
    val context=LocalContext.current
    val browser=LocalUriHandler.current
    val version=remember(context) {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty()
    }
    val scope=rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    ListItem(headlineContent={Text("Version $version")},trailingContent={
        TextButton(enabled=!checking,onClick={
            checking=true
            scope.launch {
                try {
                    val tag=withContext(Dispatchers.IO) { latestTag() }
                    result=if (isNewerRelease(tag,version)) "PicPop $tag is available." else "PicPop is up to date."
                } catch (cancel:CancellationException) { throw cancel }
                catch (_:Exception) { result="Couldn’t check GitHub. Check your connection and PicPop’s network permission." }
                finally { checking=false }
            }
        }) { Text(if(checking) "Checking…" else "Check for updates") }
    })
    result?.let { message ->
        AlertDialog(onDismissRequest={result=null},title={Text("PicPop updates")},text={Text(message)},
            dismissButton={TextButton({result=null}) { Text("Close") }},
            confirmButton={TextButton({
                try {
                    browser.openUri(releases)
                    result=null
                } catch (_:IllegalArgumentException) { result="No browser available. Visit $releases" }
            }) { Text("View on GitHub") }})
    }
}
