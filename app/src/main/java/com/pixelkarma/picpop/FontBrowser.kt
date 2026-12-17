package com.pixelkarma.picpop

import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray

private val previewSlots=Semaphore(2)
private val categories=listOf("All","Variable","Downloaded","Display","Handwriting","Sans serif","Serif","Monospace")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontBrowser(sample: String="", selected: String?=null, choose: ((String)->Unit)?=null, close: ()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val snackbar=remember { SnackbarHostState() }
    var problem by remember { mutableStateOf<String?>(null) }
    fun failure(error: Exception): String = when {
        context.checkSelfPermission(android.Manifest.permission.INTERNET)!=android.content.pm.PackageManager.PERMISSION_GRANTED ||
            error is SecurityException || error.message?.contains("EACCES")==true -> "Network permission is off. Enable Network in PicPop’s app settings."
        error is java.net.UnknownHostException -> "Cannot reach the font host. Check DNS, connectivity and PicPop’s Network permission."
        error is java.net.SocketTimeoutException -> "The font server timed out. Try again."
        error is javax.net.ssl.SSLException -> "A secure connection to the font server failed."
        error is java.io.IOException -> error.message ?: "Could not save this font."
        else -> "Font could not be loaded (${error.javaClass.simpleName})."
    }
    fun checkAccess() {
        if (context.checkSelfPermission(android.Manifest.permission.INTERNET)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            throw SecurityException()
    }
    var page by remember { mutableIntStateOf(if (choose==null) 1 else 0) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }
    var sampleText by remember { mutableStateOf(sample.take(150)) }
    var editSample by remember { mutableStateOf(false) }
    var names by remember { mutableStateOf(Fonts.names()) }
    val active=remember { mutableStateListOf<String>() }
    var deletion by remember { mutableStateOf<String?>(null) }
    val catalog by produceState<List<Family>>(emptyList()) {
        value=withContext(Dispatchers.IO) {
            val data=JSONArray(context.assets.open("fonts.json").bufferedReader().use { it.readText() })
            List(data.length()) { index ->
                val row=data.getJSONObject(index)
                Family(row.getString("f"),row.getString("c"),(row.optJSONArray("A")?.length() ?: 0)>0)
            }
        }
    }
    fun message(text: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) } }
    fun installed(key: String) {
        names=Fonts.names()
        if (choose!=null) choose(key) else message("${Fonts.label(key)} saved")
    }
    fun download(family: Family) {
        if (family.key in active) return
        active.add(family.key)
        scope.launch {
            try { installed(withContext(Dispatchers.IO) { checkAccess(); Fonts.download(family) }) }
            catch (e: CancellationException) { throw e }
            catch (err: Exception) { problem="${family.name} wasn’t downloaded. "+failure(err) }
            finally { active.remove(family.key) }
        }
    }
    val picker=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri!=null) scope.launch {
            try { installed(withContext(Dispatchers.IO) { Fonts.install(context,uri) }) }
            catch (_: Exception) { message("Choose a valid TTF or OTF file up to 32 MB.") }
        }
    }
    var live by remember { mutableStateOf(false) }
    fun remove(key:String) {
        scope.launch {
            val removed=withContext(Dispatchers.IO) { runCatching { Fonts.remove(context,key) }.getOrDefault(false) }
            names=Fonts.names()
            if (!removed) message("Couldn't remove this font. It may be in a project or its history.")
        }
    }
    val details by produceState<Map<String,FontInfo>>(emptyMap(),names) {
        value=withContext(Dispatchers.IO) { names.associateWith { Fonts.info(it) } }
    }
    val byKey=remember(catalog) { catalog.associateBy { it.key } }
    val local=remember(names,query,category,details,byKey) {
        names.filter { key ->
            val info=details[key]
            Fonts.label(key).contains(query.trim(),true) &&
                matchesCategory(category,byKey[key]?.category ?: info?.category,info?.variable==true,key.startsWith("google-"))
        }
    }
    val remote=remember(catalog,query,category,names) {
        catalog.filter { family ->
            family.name.contains(query.trim(),true) &&
                matchesCategory(category,family.category,family.variable,family.key in names)
        }
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        Scaffold(snackbarHost={SnackbarHost(snackbar)},topBar={
            TopAppBar(title={Text(if (choose==null) "Fonts" else "Select font")},navigationIcon={
                IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"Back") }
            },actions={
                IconButton({editSample=!editSample}) { Icon(Icons.Default.Edit,"Change sample text") }
                TextButton({picker.launch(arrayOf("*/*"))}) { Text("Import") }
            })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
                TabRow(page) {
                    listOf("My fonts","Google Fonts").forEachIndexed { i,name ->
                        Tab(i==page,{page=i},text={Text(name)})
                    }
                }
                OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=4.dp),
                    singleLine=true,placeholder={ Text("Search fonts") },leadingIcon={Icon(Icons.Default.Search,null)},
                    trailingIcon={if (query.isNotEmpty()) IconButton({query=""}) {Icon(Icons.Default.Close,"Clear search")}})
                if (editSample) OutlinedTextField(sampleText,{sampleText=it.take(150)},
                    Modifier.fillMaxWidth().padding(horizontal=14.dp),singleLine=true,placeholder={Text("Sample text")})
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=14.dp),
                    horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    categories.forEach { label -> FilterChip(label==category,{category=label},{Text(label)}) }
                }
                if (page==1) {
                    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("${remote.size} families",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                        Text("Online previews",style=MaterialTheme.typography.labelMedium)
                        Switch(live,{
                            if (it) try { checkAccess(); live=true } catch(err:SecurityException) {problem=failure(err)}
                            else live=false
                        },modifier=Modifier.padding(start=8.dp))
                    }
                }
                key(page,query,category) {
                    val online = page==1
                    val rows = remember(online,local,remote) {
                        fontRows(online,local,remote)
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        if (rows.isEmpty()) item { Text("No matching fonts",Modifier.padding(20.dp)) }
                        items(rows,key={ it.first }) { (key,family) ->
                            val saved=key in names
                            val label=Fonts.label(key)
                            val variable=if (saved) details[key]?.variable==true else family?.variable==true
                            var requested by remember { mutableStateOf(false) }
                            val face by produceState<Typeface?>(null,key,saved,live,requested) {
                                value=null
                                if (saved) value=withContext(Dispatchers.IO) { runCatching { Fonts.face(key) }.getOrNull() }
                                else if (family!=null && (live || requested)) {
                                    delay(if (requested) 0 else 400)
                                    try {
                                        value=previewSlots.withPermit { withContext(Dispatchers.IO) { checkAccess(); Fonts.preview(family) } }
                                    } catch (e: CancellationException) { throw e }
                                    catch (err:Exception) {
                                        if (requested || live) { requested=false; live=false; problem=failure(err) }
                                    }
                                }
                            }
                            val example=sampleText.ifBlank { "The quick brown fox jumps over the lazy dog" }
                            val isSelected=key==selected
                            val removable=choose==null && saved && key.isFontFile() && (page==0 || category=="Downloaded")
                            DeleteSwipe({deletion=key},{remove(key)},enabled=removable) {
                                ListItem(
                                    colors=ListItemDefaults.colors(containerColor=if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface),
                                    headlineContent={
                                        Text(if (sampleText.isBlank() || face==null) label else example,
                                            fontFamily=face?.let { FontFamily(it) },fontSize=23.sp,lineHeight=29.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                                    },
                                    supportingContent={
                                        Text((if (variable) "Variable · " else "")+when {
                                            !saved && face==null -> if (requested) "Loading preview…" else "Tap for preview"
                                            sampleText.isNotBlank() -> label
                                            else -> example
                                        },fontFamily=if (sampleText.isBlank()) face?.let { FontFamily(it) } else null,
                                            maxLines=1,overflow=TextOverflow.Ellipsis)
                                    },
                                    trailingContent={
                                        when {
                                            key in active -> CircularProgressIndicator(Modifier.size(22.dp))
                                            !saved && family!=null -> TextButton({download(family)}) {Text("Download")}
                                            saved && page==1 && category!="Downloaded" -> Text("Saved")
                                            isSelected -> Icon(Icons.Default.Check,"Selected")
                                            choose==null && (key.startsWith("google-") || key.startsWith("font-")) ->
                                                IconButton({deletion=key}) {Icon(Icons.Default.Delete,"Remove $label")}
                                            page==1 -> Icon(Icons.Default.Check,"Downloaded")
                                        }
                                    },
                                    modifier=Modifier.clickable {
                                        if (saved) {
                                            if (choose!=null) choose(key) else editSample=true
                                        } else if (face==null) requested=true
                                        else if (family!=null) download(family)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        problem?.let { detail ->
            AlertDialog(onDismissRequest={problem=null},title={Text("Font access")},text={Text(detail)},
                confirmButton={TextButton({problem=null}) {Text("OK")}},
                dismissButton={TextButton({
                    problem=null
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:"+context.packageName)))
                }) { Text("App settings") }})
        }
        deletion?.let { key ->
            AlertDialog(onDismissRequest={deletion=null},title={Text("Remove ${Fonts.label(key)}?")},
                confirmButton={ TextButton({
                    deletion=null
                    remove(key)
                }) {Text("Remove")} },dismissButton={TextButton({deletion=null}) {Text("Cancel")}})
        }
    }
}
