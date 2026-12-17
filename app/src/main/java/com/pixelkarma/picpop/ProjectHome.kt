package com.pixelkarma.picpop

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
internal fun PicPopTitle() {
    val family=remember { FontFamily(Font(R.font.pacifico)) }
    var splash by remember { mutableStateOf(false) }
    Text("PicPop",fontFamily=family,fontSize=29.sp,lineHeight=44.sp,
        modifier=Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down=awaitFirstDown()
                val cancelled=withTimeoutOrNull(3000L) {
                    while (true) {
                        val point=awaitPointerEvent().changes.singleOrNull() ?: break
                        if (!point.pressed || point.isConsumed || point.id!=down.id ||
                            (point.position-down.position).getDistance()>viewConfiguration.touchSlop) break
                    }
                    true
                }
                if (cancelled==null) splash=true
            }
        })
    if (splash) Dialog(onDismissRequest={splash=false},
        properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        Image(painterResource(R.drawable.picpop_icon),"PicPop",
            modifier=Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
                awaitPointerEventScope { awaitFirstDown(requireUnconsumed=false).consume() }
                splash=false
            },contentScale=ContentScale.FillWidth)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsPage(e:Editor,close:()->Unit) {
    var editingPresets by rememberSaveable { mutableStateOf(false) }
    if (editingPresets) {
        PresetSettings(e) { editingPresets=false }
        return
    }
    var draft by remember { mutableStateOf<Tint?>(null) }
    var fontsOpen by remember { mutableStateOf(false) }
    val fontBytes by produceState(0L,fontsOpen) {
        if (!fontsOpen) value=withContext(Dispatchers.IO) { Fonts.installedBytes() }
    }
    BackHandler(onBack=close)
    if (fontsOpen) FontBrowser(close={fontsOpen=false})
    Scaffold(topBar={
        TopAppBar(title={ Text("Settings") },navigationIcon={
            IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"Home") }
        })
    }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            ListItem(headlineContent={ Text("Interface tint") },supportingContent={ Text(e.tint.name) },
                trailingContent={Box(Modifier.size(32.dp).background(e.tint.light,MaterialTheme.shapes.extraSmall))},
                modifier=Modifier.clickable { draft=e.tint })
            ListItem(headlineContent={Text("New project")},
                supportingContent={Text("Default size · ${e.presets.first().title}")},
                trailingContent={Text("Presets")},modifier=Modifier.clickable { editingPresets=true })
            ListItem(headlineContent={Text("Transparency checkerboard")},
                trailingContent={Switch(checked=e.transparencyGrid,onCheckedChange=null)},
                modifier=Modifier.toggleable(e.transparencyGrid,role=Role.Switch,onValueChange=e::setGridVisible))
            ListItem(headlineContent={Text("Rotation snapping")},
                supportingContent={Text("Snap within 2° of every 45°")},
                trailingContent={Switch(checked=e.rotationSnapping,onCheckedChange=null)},
                modifier=Modifier.toggleable(e.rotationSnapping,role=Role.Switch) { e.toggleRotationSnapping() })
            ListItem(headlineContent={Text("Fonts")},
                trailingContent={Text("%.2f MB".format(fontBytes/1_000_000.0))},
                modifier=Modifier.clickable {fontsOpen=true})
            VersionSettings()
        }
    }
    draft?.let { current ->
        ColorPopup("Interface tint",current.light.toArgb(),Tint.entries.map { it.light.toArgb() },
            dismiss={draft=null},selectedName=current.name,done={e.chooseTint(current); draft=null}) { ink ->
            draft=Tint.entries.first { it.light.toArgb()==ink }
        }
    }
}

private val newFolderIcon=glyph("New folder","M2 4H10L12 6H22V20H2Z M11 9V12H8V14H11V17H13V14H16V12H13V9Z")
internal val folderIcon=glyph("Folder","M2 5H10L12 7H22V20H2Z")
private val gridIcon=glyph("Thumbnails","M3 3H11V11H3Z M13 3H21V11H13Z M3 13H11V21H3Z M13 13H21V21H13Z")

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProjectHome(e:Editor,modifier:Modifier,blank:()->Unit,photo:()->Unit) {
    var projectTitle by rememberSaveable { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var action by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf("") }
    var folderName by rememberSaveable { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    val target=e.files.firstOrNull { it.name==selected }
    val image=rememberLauncherForActivityResult(CreateDocument("image/png")) { uri ->
        if (target!=null && uri!=null) e.transfer(target,Output.PNG,uri)
    }
    val svg=rememberLauncherForActivityResult(CreateDocument(Output.SVG.mime)) { uri ->
        if (target!=null && uri!=null) e.transfer(target,Output.SVG,uri)
    }
    val project=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (target!=null && uri!=null) e.transfer(target,null,uri)
    }
    val root=e.folder.isEmpty()
    BackHandler(!root && !e.busy) { e.folder="" }
    val projects=e.files
    val locations=e.locations
    val files=projects.filter { locations[it.name].orEmpty()==e.folder }
    val sizes by produceState<ProjectSizes?>(null,projects,locations,revision) {
        value=withContext(Dispatchers.IO) { e.projectSizes.measure(projects,locations) }
    }
    Column(modifier.padding(horizontal=16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val padding=PaddingValues(horizontal=6.dp,vertical=10.dp)
            Button(blank,Modifier.weight(1f),contentPadding=padding,colors=picPopButtonColors()) {
                Icon(Icons.Default.Add,null)
                Spacer(Modifier.width(4.dp))
                Text("Blank")
            }
            OutlinedButton(photo,Modifier.weight(1f),contentPadding=padding) {
                Icon(Icons.Default.Add,null)
                Spacer(Modifier.width(4.dp))
                Text("Photo")
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            if (!root) {
                IconButton({e.folder=""}) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"Home") }
                Text(e.folder,Modifier.weight(1f).clickable {e.folder=""}.padding(vertical=12.dp),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
            } else {
                TextButton({input=""; action="New folder"}) {
                    Icon(newFolderIcon,null,Modifier.size(22.dp))
                    Text("Folder",Modifier.padding(start=6.dp))
                }
                Spacer(Modifier.weight(1f))
            }
            sizes?.let { StorageLabel(if (root) it.total else it.folders[e.folder] ?: 0L) }
            IconButton(e::toggleGrid) {
                if(e.grid) Icon(Icons.AutoMirrored.Filled.List,"List view") else Icon(gridIcon,"Thumbnail view")
            }
        }
        HorizontalDivider()
        key(e.folder,e.grid) {
            LazyVerticalGrid(if(e.grid) GridCells.Adaptive(112.dp) else GridCells.Fixed(1),
                verticalArrangement=Arrangement.spacedBy(6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),
                contentPadding=PaddingValues(bottom=16.dp)) {
                if(root) items(e.folders,key={"folder-$it"},span={GridItemSpan(maxLineSpan)}) { name ->
                    DeleteSwipe({folderName=name; action="Delete folder"},
                        {e.changeFolder(name,"")},label="Move files to Home") {
                        Row(Modifier.fillMaxWidth().combinedClickable(
                            onClick={e.folder=name},onLongClickLabel="Folder options",
                            onLongClick={folderName=name; action="Folder menu"}
                        ).height(52.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Icon(folderIcon,null)
                            Text(name,Modifier.weight(1f).padding(start=12.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
                            sizes?.let { StorageLabel(it.folders[name] ?: 0L) }
                        }
                        DropdownMenu(action=="Folder menu" && folderName==name,{action=""}) {
                            DropdownMenuItem(text={Text("Rename")},onClick={input=name; action="Rename folder"})
                            DropdownMenuItem(text={Text("Delete")},onClick={action="Delete folder"})
                        }
                    }
                }
                items(files,key={it.name}) { file ->
                    val title by produceState<String?>(null,file,revision) {
                        value=withContext(Dispatchers.IO) {
                            runCatching { file.projectTitle() }.getOrNull() ?: "Untitled"
                        }
                    }
                    val thumb by produceState<android.graphics.Bitmap?>(null,file) { value=e.thumbnail(file) }
                    val label=title ?: "Untitled"
                    val tile=e.grid
                    DeleteSwipe({selected=file.name; projectTitle=label; action="Delete"},
                        {e.deleteProject(file)}) {
                        Row(Modifier.fillMaxWidth().combinedClickable(onClick={e.open(file)},onLongClickLabel="Project options",
                            onLongClick={selected=file.name; projectTitle=label; input=label; action="Menu"}).padding(vertical=4.dp).padding(end=if(tile) 0.dp else 12.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            val size=if(tile) Modifier.fillMaxWidth().aspectRatio(1f) else Modifier.size(64.dp)
                            Box(size.background(MaterialTheme.colorScheme.surfaceVariant,MaterialTheme.shapes.small),
                                contentAlignment=Alignment.Center) {
                                val bitmap=thumb
                                if (bitmap!=null) Image(bitmap.asImageBitmap(),label,Modifier.fillMaxSize())
                                else Icon(Icons.Default.Create,label)
                            }
                            if(!tile) Column(Modifier.weight(1f).padding(start=14.dp)) {
                                Text(label,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                                Text(DateFormat.getDateTimeInstance().format(Date(file.lastModified())),
                                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (!tile) sizes?.projects?.get(file.name)?.let { StorageLabel(it) }
                        }
                        DropdownMenu(action=="Menu" && selected==file.name,{action=""}) {
                            listOfNotNull("Edit","Export","Move to".takeIf { e.folders.isNotEmpty() },"Delete").forEach { option ->
                                DropdownMenuItem(text={Text(option)},onClick={action=option})
                            }
                        }
                    }
                }
            }
        }
    }
    if(action.isEmpty() || action=="Menu" || action=="Folder menu") return
    val cancel={action=""}
    if (action=="Delete folder") {
        DeleteFolderDialog(folderName,e.folders-folderName,filesInFolder=e.files.count { e.locations[it.name]==folderName },
            cancel=cancel,proceed={destination -> e.changeFolder(folderName,destination); cancel()})
        return
    }
    if (action=="Export" && target!=null) {
        HomeExport(projectTitle,e.busy,cancel,save={output ->
            val picker=when(output) { null -> project; Output.SVG -> svg; else -> image }
            picker.launch(projectTitle.exportName(output?.suffix ?: "picpop"))
            cancel()
        },copy={output,copied -> e.transfer(target,output,null,copied)})
        return
    }
    val editing=action=="Edit"
    val creating=action=="New folder"
    val naming=creating || action=="Rename folder"
    val confirm=naming || editing || action=="Delete"
    AlertDialog(onDismissRequest=cancel,title={Text(if(editing) "Edit project" else action)},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when(action) {
                "New folder","Rename folder" -> OutlinedTextField(input,{input=it.take(80)},Modifier.dialogInputFocus(),singleLine=true,label={Text("Folder name")})
                "Edit" -> OutlinedTextField(input,{input=it.take(100)},singleLine=true,label={Text("Project title")})
                "Delete" -> Text("Delete “$projectTitle” and its history? This cannot be undone.")
                "Move to" -> (listOf("")+e.folders).forEach { folder ->
                    TextButton({e.moveProject(selected,folder);cancel()},enabled=folder!=e.folder) {Text(folder.ifEmpty {"Home"})}
                }

            }
        }
    },confirmButton={
        if(confirm) TextButton({
            when(action) {
                "New folder" -> e.createFolder(input.trim())
                "Rename folder" -> e.changeFolder(folderName,input.trim(),rename=true)
                "Edit" -> target?.let { file -> e.renameProject(file,input) { revision++ } }
                "Delete" -> target?.let(e::deleteProject)
            }
            cancel()
        },enabled=if (editing) input.isNotBlank() else !naming || (input.isNotBlank() && input.trim() !in e.folders)) {
            Text(if (editing) "OK" else if (creating) "Create" else if (action=="Delete") "Delete" else "Rename")
        }
    },dismissButton={TextButton(cancel){Text("Cancel")}})
}

@Composable
private fun DeleteFolderDialog(name:String,others:List<String>,filesInFolder:Int,
                               cancel:()->Unit,proceed:(String?)->Unit) {
    var destination by rememberSaveable(name) { mutableStateOf<String?>("") }
    @Composable fun option(value:String?,label:String) {
        val chosen=destination==value
        Row(Modifier.fillMaxWidth().selectable(chosen,role=Role.RadioButton,onClick={destination=value})
            .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
            RadioButton(chosen,onClick=null)
            Text(label,Modifier.padding(start=14.dp,top=6.dp,bottom=6.dp))
        }
    }
    AlertDialog(onDismissRequest=cancel,title={
        Text("Delete “$name”?",maxLines=2,overflow=TextOverflow.Ellipsis)
    },text={
        Column(Modifier.fillMaxWidth().heightIn(max=384.dp).verticalScroll(rememberScrollState()).selectableGroup()) {
            option(null,"Delete files")
            if (destination==null && filesInFolder>0) {
                Text(if (filesInFolder==1) "This permanently deletes 1 project and its history."
                    else "This permanently deletes $filesInFolder projects and their history.",
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
            }
            option("","Move to Home")
            if (others.isNotEmpty()) HorizontalDivider()
            for (folder in others) option(folder,folder)
        }
    },dismissButton={ TextButton(cancel) { Text("Cancel") } },
        confirmButton={ TextButton({proceed(destination)}) { Text("Continue") } })
}

internal enum class SwipeAction { Cancel, Confirm, Delete }

internal fun swipeAction(fraction:Float)=when {
    fraction>.5f -> SwipeAction.Delete
    fraction>=.25f -> SwipeAction.Confirm
    else -> SwipeAction.Cancel
}

@Composable
internal fun DeleteSwipe(requestDelete:()->Unit,delete:()->Unit,enabled:Boolean=true,
                         label:String="Delete",content:@Composable ()->Unit) {
    if (!enabled) { content(); return }
    var distance by remember { mutableFloatStateOf(0f) }
    val confirm by rememberUpdatedState(requestDelete)
    val remove by rememberUpdatedState(delete)
    Box(Modifier.fillMaxWidth().clipToBounds().pointerInput(Unit) {
        // Evaluate the visible distance at release, never a fling's predicted endpoint.
        detectHorizontalDragGestures(
            onDragCancel={distance=0f},
            onDragEnd={
                val action=swipeAction(distance)
                distance=0f
                when(action) {
                    SwipeAction.Delete -> remove()
                    SwipeAction.Confirm -> confirm()
                    SwipeAction.Cancel -> Unit
                }
            }
        ) { change,dx ->
            change.consume()
            distance=(distance-dx/size.width.coerceAtLeast(1)).coerceIn(0f,1f)
        }
    }) {
        if (distance>0f) {
            val armed=swipeAction(distance)==SwipeAction.Delete
            Row(Modifier.matchParentSize().background(if(armed) Color(0xFFFF2020) else Color(0xFF81333B))
                .padding(end=12.dp),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                if (armed) Text(label,Modifier.padding(end=6.dp),color=Color.White,style=MaterialTheme.typography.labelMedium,maxLines=1)
                Icon(Icons.Default.Delete,null,tint=Color.White)
            }
        }
        Box(Modifier.fillMaxWidth().graphicsLayer { translationX=-size.width*distance }
            .background(MaterialTheme.colorScheme.background)) { content() }
    }
}

@Composable
private fun HomeExport(title:String,busy:Boolean,cancel:()->Unit,save:(Output?)->Unit,
                       copy:(Output?,()->Unit)->Unit) {
    var output by rememberSaveable { mutableStateOf<Output?>(Output.PNG) }
    var copied by remember(output) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied=false
        }
    }
    AlertDialog(onDismissRequest=cancel,title={Text("Export")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(title,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
            Column(Modifier.selectableGroup()) {
                listOf(Output.PNG to "Image (.png)",Output.SVG to "SVG (.svg)",null to "Project (.picpop)").forEach { (format,label) ->
                    val chosen=output==format
                    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).selectable(chosen,enabled=!busy,
                        role=Role.RadioButton,onClick={output=format}),verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(chosen,null)
                        Text(label,Modifier.padding(start=12.dp))
                    }
                }
            }
            when(output) {
                null -> "Includes images, fonts and undo history."
                Output.SVG -> "Vector shapes and rendered text. Embedded photos may include areas outside the crop."
                else -> null
            }?.let { Text(it,style=MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(14.dp))
            Button({save(output)},Modifier.fillMaxWidth(),enabled=!busy,colors=picPopButtonColors()) {
                Text("Save to disk")
            }
            OutlinedButton({copy(output) { copied=true }},Modifier.fillMaxWidth(),enabled=!busy && !copied) {
                Text(if (copied) "Copied" else "Copy to clipboard")
            }
        }
    },confirmButton={TextButton(cancel) {Text("Close")}})
}

@Composable
private fun StorageLabel(bytes:Long) {
    Text(bytes.asMegabytes(),Modifier.padding(start=8.dp),maxLines=1,
        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
}
