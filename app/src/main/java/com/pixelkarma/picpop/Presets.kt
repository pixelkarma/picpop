package com.pixelkarma.picpop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class CanvasPreset(val title:String,val width:Int,val height:Int)
private val defaults=listOf(CanvasPreset("Square",1080,1080),CanvasPreset("Portrait",1080,1350),
    CanvasPreset("Story",1080,1920),CanvasPreset("Landscape",1920,1080))

internal fun validPresets(rows:List<CanvasPreset>)=rows.isNotEmpty() &&
    rows.all { it.title.isNotBlank() && it.title.length<=48 && it.title.none(Char::isISOControl) &&
        !it.title.equals("Screen",true) && validSize(it.width,it.height) } &&
    rows.distinctBy { it.title.lowercase() }.size==rows.size

internal fun encodePresets(rows:List<CanvasPreset>)=rows.joinToString("\n") { "${it.width} ${it.height} ${it.title}" }
internal fun readPresets(data:String?)=data?.lines()?.mapNotNull { line ->
    val fields=line.split(' ',limit=3)
    if(fields.size!=3) null else CanvasPreset(fields[2],fields[0].toIntOrNull() ?: 0,fields[1].toIntOrNull() ?: 0)
}?.takeIf(::validPresets) ?: defaults

internal fun List<CanvasPreset>.movePreset(from:Int,to:Int)=toMutableList().apply {
    add(to,removeAt(from))
}.toList()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PresetSettings(e:Editor,close:()->Unit) {
    val rows=e.presets
    var editing by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf<CanvasPreset?>(null) }
    BackHandler(onBack=close)
    Scaffold(topBar={
        TopAppBar(title={Text("New project")},navigationIcon={
            IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"Settings") }
        },actions={IconButton({editing=rows.size}) { Icon(Icons.Default.Add,"Add preset") }})
    }) { padding ->
        Column(Modifier.padding(padding)) {
            Text("Drag to reorder. The first size is the default.",Modifier.padding(16.dp),
                style=MaterialTheme.typography.bodyMedium)
            val list=rememberLazyListState()
            val drag=remember { RowDrag() }
            val handle=drag.handle(list,rows,{it.title},{true}) { from,to -> e.savePresets(rows.movePreset(from,to)) }
            val moving=drag.moving
            val displayed=if(moving==null) rows else rows.movePreset(rows.indexOfFirst { it.title==moving },drag.destination)
            LazyColumn(Modifier.fillMaxSize().then(handle),state=list) {
                itemsIndexed(displayed) { i,item ->
                    val lifted=moving==item.title
                    Row(Modifier.fillMaxWidth().height(68.dp).zIndex(if(lifted) 1f else 0f).graphicsLayer {
                        if(lifted) list.layoutInfo.visibleItemsInfo.firstOrNull { it.index==i }?.let {
                            translationY=drag.center-it.offset-it.size/2f
                        }
                    }.background(if(lifted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface),
                        verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).fillMaxHeight().clickable { editing=i }.padding(start=16.dp),
                            verticalArrangement=Arrangement.Center) {
                            Text(item.title,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text("${item.width} × ${item.height} px",style=MaterialTheme.typography.bodySmall)
                        }
                        IconButton({deleting=item},enabled=rows.size>1) { Icon(Icons.Default.Delete,"Delete ${item.title}") }
                        Box(Modifier.size(48.dp).semantics {
                            contentDescription="Reorder ${item.title}"
                            if (rows.size==1) disabled()
                            else customActions=Order.entries.filter { it.destination(i,rows.lastIndex)!=i }.map { order ->
                                CustomAccessibilityAction(order.title) {
                                    e.savePresets(rows.movePreset(i,order.destination(i,rows.lastIndex)))
                                    true
                                }
                            }
                        },contentAlignment=Alignment.Center) { Grip() }
                    }
                }
            }
        }
    }
    deleting?.let { item ->
        AlertDialog({deleting=null},title={Text("Delete ${item.title}?")},
            confirmButton={TextButton({e.savePresets(rows-item); deleting=null},enabled=rows.size>1) {Text("Delete")}},
            dismissButton={TextButton({deleting=null}) {Text("Cancel")}})
    }
    editing?.let { index ->
        val initial=rows.getOrNull(index)
        var title by remember { mutableStateOf(initial?.title.orEmpty()) }
        var width by remember { mutableStateOf((initial ?: rows.first()).width.toString()) }
        var height by remember { mutableStateOf((initial ?: rows.first()).height.toString()) }
        val preset=CanvasPreset(title.trim(),width.toIntOrNull() ?: 0,height.toIntOrNull() ?: 0)
        val next=rows.toMutableList().apply { if(initial==null) add(preset) else set(index,preset) }.toList()
        val duplicate=preset.title.equals("Screen",true) || rows.indices.any { it!=index && rows[it].title.equals(preset.title,true) }
        AlertDialog({editing=null},title={Text(if(initial==null) "Add preset" else "Edit preset")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title,{title=it.filterNot(Char::isISOControl).take(48)},Modifier.fillMaxWidth(),
                    label={Text("Title")},singleLine=true,isError=duplicate)
                if(duplicate) Text("That title is already in use.",color=MaterialTheme.colorScheme.error)
                Dimensions(width,height) { w,h -> width=w; height=h }
            }
        },confirmButton={TextButton({e.savePresets(next); editing=null},enabled=validPresets(next)) {Text("Save")}},
            dismissButton={TextButton({editing=null}) {Text("Cancel")}})
    }
}
