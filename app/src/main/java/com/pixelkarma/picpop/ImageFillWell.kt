package com.pixelkarma.picpop

import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
private fun PhotoTile(image:Bitmap?,label:String,modifier:Modifier,selected:Boolean=false,click:()->Unit) {
    val shape=MaterialTheme.shapes.medium
    val colors=MaterialTheme.colorScheme
    Box(modifier.clip(shape).background(colors.surfaceVariant)
        .border(if (selected) 2.dp else 1.dp,if (selected) colors.primary else colors.outlineVariant,shape)
        .semantics { contentDescription=label }.clickable(role=Role.Button,onClick=click),
        contentAlignment=Alignment.Center) {
        if (image==null) PhotoPlaceholder()
        else Image(image.asImageBitmap(),null,Modifier.fillMaxSize().drawBehind {
            if (image.hasAlpha()) checkerboard(8.dp.toPx())
        },contentScale=ContentScale.Fit)
    }
}

// Check only the advertised types until the user actually requests a paste.
@Composable
private fun clipboardHasPhoto():Boolean {
    val clipboard=LocalContext.current.getSystemService(ClipboardManager::class.java)
    fun available()=runCatching {
        val description=clipboard.primaryClipDescription ?: return@runCatching false
        (0 until description.mimeTypeCount).any {
            val type=description.getMimeType(it)
            type.startsWith("image/") && type!="image/svg+xml"
        }
    }.getOrDefault(false)
    val focused=LocalWindowInfo.current.isWindowFocused
    var enabled by remember(clipboard) { mutableStateOf(false) }
    LaunchedEffect(focused) { if (focused) enabled=available() }
    DisposableEffect(clipboard) {
        val listener=ClipboardManager.OnPrimaryClipChangedListener { enabled=available() }
        clipboard.addPrimaryClipChangedListener(listener)
        onDispose { clipboard.removePrimaryClipChangedListener(listener) }
    }
    return enabled
}

@Composable
internal fun ImageFillWell(e:Editor,item:Layer,photo:()->Unit,file:()->Unit,paste:()->Unit,
                           position:()->Unit,choose:(Layer)->Unit) {
    var open by remember(item.id) { mutableStateOf(false) }
    var browsing by remember(item.id) { mutableStateOf(false) }
    val bitmap=if (item.repeatFill) null else e.images[item.photo]
    Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        PhotoTile(bitmap,if (bitmap==null) "Choose fill image" else "Change fill image",Modifier.size(80.dp)) {
            browsing=false
            open=true
        }
        if (bitmap!=null) FilledTonalButton(position) { Text("Position image") }
    }
    if (!open) return
    val photos=remember(e.doc,e.images) { e.doc.projectPhotos().filter { it.photo in e.images } }
    fun dismiss() { open=false }
    AlertDialog(onDismissRequest={if (browsing) browsing=false else dismiss()},
        title={ Text(if (browsing) "Project photos" else "Choose image") },
        text={
            if (browsing) {
                LazyVerticalGrid(GridCells.Adaptive(76.dp),Modifier.fillMaxWidth().heightIn(max=340.dp),
                    horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(photos,key={requireNotNull(it.photo)}) { source ->
                        PhotoTile(e.images[source.photo],source.title,Modifier.aspectRatio(1f),source.photo==item.photo) {
                            dismiss()
                            choose(source)
                        }
                    }
                }
            } else {
                val canPaste=clipboardHasPhoto()
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    @Composable fun option(label:String,enabled:Boolean=true,action:()->Unit) {
                        TextButton(action,Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=enabled) {
                            Text(label,Modifier.weight(1f))
                        }
                    }
                    option("Photos") { dismiss(); photo() }
                    option("Files") { dismiss(); file() }
                    option("Project photos (${photos.size})",photos.isNotEmpty()) { browsing=true }
                    if (canPaste) option("From clipboard") { dismiss(); paste() }
                }
            }
        },confirmButton={ TextButton(::dismiss) {Text("Cancel")} },
        dismissButton={ if (browsing) TextButton({browsing=false}) {Text("Back")} })
}
