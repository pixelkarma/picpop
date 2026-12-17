package com.pixelkarma.picpop

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

@Composable
internal fun shapeBrowser(applyShape:(Silhouette)->Unit):()->Unit {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var source by remember { mutableStateOf<android.net.Uri?>(null) }
    var saving by remember { mutableStateOf(false) }
    val picker=rememberLauncherForActivityResult(OpenDocument()) { source=it }
    source?.let { uri ->
        var preview by remember(uri) { mutableStateOf<Silhouette?>(null) }
        var error by remember(uri) { mutableStateOf<String?>(null) }
        LaunchedEffect(uri) {
            try {
                preview=withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { importSvg(it) }
                }
            } catch (cancel:CancellationException) { throw cancel }
            catch (_:Exception) { error="Unable to read this shape. Choose an SVG under 1 MB with visible vector paths." }
        }
        Dialog(onDismissRequest={if(!saving) source=null},
            properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                    Text("Import shape",style=MaterialTheme.typography.headlineSmall)
                    val shape=preview
                    Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                        val ink=MaterialTheme.colorScheme.onSurface.toArgb()
                        if (shape!=null) Canvas(Modifier.padding(24.dp).fillMaxWidth().aspectRatio(1f)) {
                            val canvas=drawContext.canvas.nativeCanvas
                            canvas.save()
                            canvas.translate(size.width/2,size.height/2)
                            val path=android.graphics.Path()
                            shape.drawInto(path,size.minDimension,size.minDimension)
                            canvas.drawPath(path,android.graphics.Paint(1).apply { color=ink })
                            canvas.restore()
                        } else if (error==null) CircularProgressIndicator()
                    }
                    Text(error ?: "Imports the silhouette only. Your layer keeps its fill and effects.",
                        color=if(error==null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                    Row(Modifier.fillMaxWidth().padding(top=16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                        TextButton({source=null},enabled=!saving) { Text("Cancel") }
                        Button({
                            if (shape!=null && !saving) {
                                saving=true
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) { context.filesDir.saveShape(shape) }
                                        Artwork.register(listOf(shape))
                                        source=null
                                        applyShape(shape)
                                    } catch (cancel:CancellationException) { throw cancel }
                                    catch (_:Exception) { error="Could not save this shape. Check available storage." }
                                    finally { saving=false }
                                }
                            }
                        },enabled=shape!=null && !saving) { Text(if(saving) "Importing…" else "Import") }
                    }
                }
            }
        }
    }
    return { picker.launch(arrayOf("image/svg+xml")) }
}
