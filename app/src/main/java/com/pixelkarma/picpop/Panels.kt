package com.pixelkarma.picpop

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.first
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
private fun DitherScope(global:Boolean, change:(Boolean)->Unit) {
    IconToggleButton(global,change,Modifier.semantics {
        contentDescription="Dither entire layer"
        stateDescription=if (global) "Fill and effects" else "Fill only"
    }) {
        val tint=if (global) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        Canvas(Modifier.size(24.dp)) {
            val r=10.dp.toPx()
            val pen=Stroke(1.7.dp.toPx())
            drawCircle(tint,r,style=pen)
            drawOval(tint,center-Offset(r*.46f,r),Size(r*.92f,2*r),style=pen)
            for (y in listOf(-.33f,.33f)) {
                drawLine(tint,center+Offset(-r*.93f,r*y),center+Offset(r*.93f,r*y),pen.width)
            }
        }
    }
}

@Composable
private fun Strip(content: @Composable RowScope.()->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable
private fun EffectSwitch(label:String,enabled:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(enabled,role=Role.Switch,onValueChange=change),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
        Switch(checked=enabled,onCheckedChange=null)
    }
}

private val eye=glyph("Visibility",
    "M1 12Q5 4 12 4Q19 4 23 12Q19 20 12 20Q5 20 1 12Z "+
    "M7 12A5 5 0 1 0 17 12A5 5 0 1 0 7 12Z M9 12A3 3 0 1 1 15 12A3 3 0 1 1 9 12Z")

@Composable
internal fun Modifier.dialogInputFocus():Modifier {
    val focus=remember { FocusRequester() }
    val window=LocalWindowInfo.current
    val keyboard=LocalSoftwareKeyboardController.current
    LaunchedEffect(focus) {
        snapshotFlow { window.isWindowFocused }.first { it }
        focus.requestFocus()
        withFrameNanos { }
        keyboard?.show()
    }
    return focusRequester(focus)
}

@Composable
private fun RenameLayer(item:Layer, dismiss:()->Unit, apply:(String)->Unit) {
    var value by remember(item.id) { mutableStateOf(TextFieldValue(item.title,TextRange(0,item.title.length))) }
    AlertDialog(onDismissRequest=dismiss,title={Text("Rename layer")},text={
        OutlinedTextField(value,{value=it},Modifier.fillMaxWidth().dialogInputFocus(),
            label={Text("Layer name")},placeholder={Text(item.automaticTitle,maxLines=1)},singleLine=true)
    },dismissButton={TextButton(dismiss) {Text("Cancel")}},
        confirmButton={TextButton({apply(value.text)}) {Text("OK")}})
}

@OptIn(ExperimentalFoundationApi::class,ExperimentalMaterial3Api::class)
@Composable
internal fun LayersPanel(e: Editor, previews: EffectPreviews, close: ()->Unit) {
    val doc = e.doc
    var page by remember { mutableIntStateOf(0) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        TabRow(page,Modifier.weight(1f)) {
            listOf("Layers","History").forEachIndexed { i, title ->
                Tab(page==i,{page=i},text={Text(title)})
            }
        }
        IconButton(close) { Icon(Icons.Default.Close,"Close") }
    }
    if (page==1) {
        val h=e.history
        val entries = h.past + h.current + h.future.asReversed()
        LazyColumn(Modifier.fillMaxSize()) {
            items(entries.size) { n ->
                val i = entries.lastIndex-n
                val state = entries[i]
                NavigationDrawerItem(label={Text(if (i==h.past.size) "Current" else "Step $i")},
                    badge={Text("${state.layers.size} layers")},selected=i==h.past.size,onClick={
                        e.change(h.copy(state,entries.take(i),entries.drop(i+1).asReversed()))
                        close()
                    })
            }
        }
        return
    }
    var renameId by remember { mutableStateOf<String?>(null) }
    doc.layers.find { it.id==renameId }?.let { layer ->
        RenameLayer(layer,{renameId=null}) { value ->
            if (value!=layer.title) e.commit(doc.replace(layer.renamed(value)))
            renameId=null
        }
    }
    val rows=doc.layers.asReversed()
    val list=rememberLazyListState(initialFirstVisibleItemIndex=rows.indexOfFirst { it.id==e.selected }.coerceAtLeast(0))
    val drag=remember { RowDrag() }
    val reorder=drag.handle(list,rows,{it.id},{!it.locked}) { from,to ->
        e.commit(doc.moveToRow(rows[from].id,to))
    }
    val moving=drag.moving
    val center=drag.center
    val destination=drag.destination
    val displayed=remember(doc,moving,destination) {
        moving?.let { doc.moveToRow(it,destination).layers.asReversed() } ?: rows
    }
    LazyColumn(Modifier.fillMaxSize().then(reorder),state=list) {
        if (rows.isEmpty()) item { Text("No layers yet", Modifier.padding(20.dp)) }
        // Keep scroll anchored to slots while the drag preview swaps their contents.
        itemsIndexed(displayed) { i,item ->
            val chosen=e.selected==item.id
            val lifted=moving==item.id
            val background=when {
                lifted -> MaterialTheme.colorScheme.primaryContainer
                chosen -> MaterialTheme.colorScheme.secondaryContainer
                else -> DrawerDefaults.modalContainerColor
            }
            key(item.id) {
                val swipe=rememberSwipeToDismissBoxState(positionalThreshold={it*.45f})
                fun delete() { e.commit(e.doc.deleteLayer(item.id)) }
                LaunchedEffect(swipe.currentValue) {
                    if (swipe.currentValue==SwipeToDismissBoxValue.EndToStart) delete()
                }
                SwipeToDismissBox(state=swipe,enableDismissFromStartToEnd=false,
                    gesturesEnabled=!item.locked && moving==null,
                    backgroundContent={
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.error).padding(end=18.dp),
                            contentAlignment=Alignment.CenterEnd) {
                            Icon(Icons.Default.Delete,null,tint=MaterialTheme.colorScheme.onError)
                        }
                    },
                    modifier=Modifier.fillMaxWidth().height(56.dp).zIndex(if(lifted) 1f else 0f)
                    .graphicsLayer {
                        if (lifted) list.layoutInfo.visibleItemsInfo.firstOrNull { it.index==i }?.let {
                            translationY=center-it.offset-it.size/2f
                            shadowElevation=5.dp.toPx()
                        }
                    }) {
                    Row(Modifier.fillMaxWidth().height(56.dp).background(background)
                        .semantics {
                            if (!item.locked) customActions=listOf(CustomAccessibilityAction("Delete layer") { delete(); true })
                        }.combinedClickable(onClick={ e.selected=item.id; close() },
                            onLongClickLabel="Rename layer",onLongClick={renameId=item.id})
                        .padding(start=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        val preview=remember(item) { item.copy(x=item.width/2,y=item.height/2,scale=1f,
                            angle=0f,visible=true,opacity=1f,skew=0f,skewY=0f,stretchX=1f,stretchY=1f) }
                        val miniature=remember(preview,doc.shadowAngle) { Document(kotlin.math.ceil(preview.width).toInt().coerceAtLeast(1),
                            kotlin.math.ceil(preview.height).toInt().coerceAtLeast(1),0,listOf(preview),doc.shadowAngle) }
                        Canvas(Modifier.size(36.dp).clipToBounds()) {
                            checkerboard(size.minDimension/6f)
                            val c=drawContext.canvas.nativeCanvas
                            // The diffusion cache already includes rotation, scale and effects.
                            val diffused=previews.diffusion[item.id]?.value
                            if (diffused!=null && diffused.source.ditherGlobal) {
                                val bounds=diffused.bounds
                                val fit=minOf(size.width/bounds.width(),size.height/bounds.height())
                                c.save()
                                c.translate(size.width/2,size.height/2)
                                c.scale(fit,fit)
                                c.translate(-bounds.centerX(),-bounds.centerY())
                                diffused.drawOn(c,diffused.source,item.ditherTint())
                                c.restore()
                                return@Canvas
                            }
                            val ratio=minOf(size.width/miniature.width,size.height/miniature.height)
                            c.save()
                            c.translate((size.width-miniature.width*ratio)/2,(size.height-miniature.height*ratio)/2)
                            c.scale(ratio,ratio)
                            c.composite(miniature,e.images,previews=previews)
                            c.restore()
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(item.title,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
                        IconToggleButton(item.visible,{e.commit(doc.replace(item.copy(visible=it)))}) {
                            Icon(eye,"Visibility of ${item.title}",tint=MaterialTheme.colorScheme.onSurface.copy(alpha=if(item.visible) 1f else .28f))
                        }
                        IconToggleButton(item.locked,{e.commit(doc.replace(item.copy(locked=it)))}) {
                            Icon(Icons.Default.Lock,"Lock",tint=if(item.locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                        }
                        Box(Modifier.width(48.dp).fillMaxHeight().semantics {
                            contentDescription="Reorder ${item.title}"
                            if (item.locked || rows.size<2) disabled()
                            else customActions=Order.entries.filter { it.destination(i,rows.lastIndex)!=i }.map { order ->
                                CustomAccessibilityAction(order.title) {
                                    e.commit(doc.arrange(item.id,order))
                                    true
                                }
                            }
                        }.graphicsLayer { alpha=if (item.locked || rows.size<2) .3f else 1f },
                            contentAlignment=Alignment.Center) { Grip() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Shapes(item: Layer, change: (Layer)->Unit) {
    var group by remember(item.id) { mutableStateOf(Artwork.shapes[item.artwork]?.group ?: "shape") }
    val ink=MaterialTheme.colorScheme.onSurface.toArgb()
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Box(Modifier.weight(1f)) { Strip {
        listOf("shape","abstract","face","head").forEach { name ->
            FilterChip(group==name,{group=name},{Text(name.replaceFirstChar { it.uppercase() })})
        }
        } }
        FilterChip(group==MY_SHAPES,{group=MY_SHAPES},{Text(MY_SHAPES)})
    }
    val browse=if (group==MY_SHAPES) shapeBrowser { shape ->
        change(item.copy(mask=Mask.Rectangle,artwork=shape.id))
    } else null
    val shapes=Artwork.shapes.values.filter { it.group==group }
    key(group) { LazyVerticalGrid(GridCells.Adaptive(50.dp),Modifier.height(166.dp)) {
        if (browse!=null) item { IconButton(browse,Modifier.height(54.dp)) { Icon(folderIcon,"Browse SVG files") } }
        if (group=="shape") items(Mask.entries.size) { i ->
            val mask=Mask.entries[i]
            val sample=remember(mask) { Layer(Kind.Shape,0f,0f,100f,100f,mask=mask) }
            ShapeTile(mask.name,item.artwork==null && item.mask==mask,ink,sample) {
                change(item.copy(mask=mask,artwork=null))
            }
        }
        items(shapes.size) { i ->
            val shape=shapes[i]
            val sample=remember(shape) { Layer(Kind.Shape,0f,0f,100f,100f,artwork=shape.id) }
            ShapeTile(if(group==MY_SHAPES) "Custom shape ${i+1}" else shape.id,item.artwork==shape.id,ink,sample) {
                change(item.copy(mask=Mask.Rectangle,artwork=shape.id))
            }
        }
    } }
}

@Composable
private fun ShapeTile(name: String, selected: Boolean, ink: Int, sample: Layer, select: ()->Unit) {
    IconToggleButton(selected,{select()},Modifier.height(54.dp).background(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,MaterialTheme.shapes.medium)) {
        Canvas(Modifier.size(32.dp).semantics { contentDescription=name }) {
            val c=drawContext.canvas.nativeCanvas
            c.save()
            c.translate(size.width/2,size.height/2)
            c.scale(size.width/100,size.height/100)
            c.drawPath(sample.outline(),android.graphics.Paint(1).apply { color=ink })
            c.restore()
        }
    }
}

@Composable
private fun PatternGrid(e: Editor, item: Layer) {
    val context=LocalContext.current
    val categories=listOf("Patterns","Nature","Hair & skin","My patterns")
    var group by remember { mutableIntStateOf(if (item.photo?.startsWith("patterns/")==true) 3 else 0) }
    Strip {
        categories.forEachIndexed { i,name -> FilterChip(group==i,{group=i},{Text(name)}) }
    }
    val sources=if (group==3) e.personal else Artwork.textures.filter { name ->
        group==when {
            name.startsWith("pattern") -> 0
            name.startsWith("1") || name.startsWith("2") -> 2
            else -> 1
        }
    }.map { "textures/$it" }
    if (sources.isEmpty()) Text("Use Export → Save as pattern to add a design here.")
    key(group) {
        LazyVerticalGrid(GridCells.Adaptive(60.dp),Modifier.height(188.dp)) {
            items(sources.size,key={ sources[it] }) { i ->
                val name=sources[i]
                val bitmap by produceState<android.graphics.Bitmap?>(null,name) {
                    value=withContext(Dispatchers.IO) {
                        val stream=if (name.startsWith("patterns/")) java.io.File(context.filesDir,name).inputStream() else context.assets.open(name)
                        stream.use { android.graphics.BitmapFactory.decodeStream(it,null,android.graphics.BitmapFactory.Options().apply { inSampleSize=4 }) }
                    }
                }
                Box(Modifier.padding(3.dp).height(56.dp)
                    .border(if(item.photo==name) 3.dp else 0.dp, if(item.photo==name) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable {e.useFill(item,name,true)}.padding(3.dp)) {
                    bitmap?.let { Image(it.asImageBitmap(),name.substringAfterLast('/'),Modifier.fillMaxSize(),contentScale=androidx.compose.ui.layout.ContentScale.Crop) }
                }
            }
        }
    }
}

@Composable
fun Properties(e: Editor, item: Layer, effectsOnly: Boolean, openFill:Boolean, photo: ()->Unit, file: ()->Unit, paste: ()->Unit, close: ()->Unit) {
    val unit = minOf(e.doc.width,e.doc.height).toFloat()
    val shape = item.kind==Kind.Shape
    val tabs=if(effectsOnly) listOf("Shape","Stroke","Shadow","Glow","Dither")
        else listOf(if(shape) "Shape" else "Text","Fill","Transform")
    var selected by remember(effectsOnly) { mutableIntStateOf(if(openFill && !effectsOnly) 1 else 0) }
    var range by remember(item.id) { mutableStateOf<IntRange?>(null) }
    val tab=if(effectsOnly) "Effects" else tabs[selected]
    val effect=selected
    fun update(next:Layer) {
        if(e.writing!=null) e.preview=e.doc.replace(next) else e.put(next)
    }
    @Composable fun adjust(label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float)->Layer) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.width(88.dp),style=MaterialTheme.typography.labelMedium)
            Slider(value,{e.preview=e.doc.replace(change(it))},
                Modifier.weight(1f).semantics {contentDescription=label},
                valueRange=range,onValueChangeFinished={if(e.writing==null) e.commit(e.doc)})
            Text(value.roundToInt().toString(),Modifier.width(44.dp),textAlign=androidx.compose.ui.text.style.TextAlign.End,
                style=MaterialTheme.typography.labelMedium)
        }
    }
    @Composable fun fillOpacity() {
        adjust("Fill opacity",item.fillOpacity*100,0f..100f) { item.copy(fillOpacity=it/100) }
    }
    Column(Modifier.fillMaxWidth().padding(bottom=8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TabRow(selected,Modifier.weight(1f)) {
                tabs.forEachIndexed { index,title ->
                    Tab(selected==index,{selected=index}) { Text(title,Modifier.padding(vertical=14.dp),style=MaterialTheme.typography.labelMedium) }
                }
            }
            IconButton(close) { Icon(Icons.Default.Done,"Done") }
        }
        val scroll=rememberScrollState()
        LaunchedEffect(tab,effect) { scroll.scrollTo(0) }
        Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(scroll).padding(horizontal=16.dp,vertical=6.dp)) {
            when(tab) {
                "Shape" -> Shapes(item,::update)
                "Text" -> {
                    TextEditor(item,{ draft ->
                        val current=e.layer ?: return@TextEditor
                        val fresh=e.history.current.layers.none { it.id==draft.id }
                        val previousFit=minOf(1f,e.doc.width*.9f/current.width)
                        val fit=if (fresh && current.kind==Kind.Artistic && current.scale==previousFit) minOf(1f,e.doc.width*.9f/draft.width) else current.scale
                        e.preview=e.doc.replace(draft.copy(x=current.x,y=current.y,angle=current.angle,scale=fit))
                    },selectionChanged={range=it},spacing={
                        adjust("Letter spacing %",item.letterSpacing*100,-8f..50f) {
                            item.copy(letterSpacing=it.roundToInt()/100f).measured()
                        }
                        if (item.kind==Kind.Paragraph) {
                            adjust("Line height %",item.lineHeight*100,85f..200f) {
                                item.copy(lineHeight=it.roundToInt()/100f).measured()
                            }
                        }
                    }) {
                        if (item.kind==Kind.Artistic) {
                            Strip {
                                FilterChip(item.arc==0f,{update(item.copy(arc=0f,wave=false).measured())},{Text("Straight")})
                                FilterChip(item.arc!=0f && !item.wave,{update(item.copy(arc=.4f,wave=false).measured())},{Text("Arch")})
                                FilterChip(item.arc!=0f && item.wave,{update(item.copy(arc=.4f,wave=true).measured())},{Text("Wave")})
                            }
                            adjust("Bend",item.arc*100,-100f..100f) { item.copy(arc=it/100).measured() }
                        } else {
                            adjust("Font size",item.size,1f..maxOf(2f,unit*.4f)) { item.copy(size=it).measured() }
                            adjust("Box width",item.width,item.wrapRange(e.doc)) { item.copy(width=it).measured() }
                        }
                    }
                }
                "Fill" -> {
                    fillOpacity()
                    var source by remember(item.id) { mutableIntStateOf(when {
                        item.photo!=null && item.repeatFill -> 3
                        item.photo!=null -> 2
                        item.gradient!=null -> 1
                        else -> 0
                    }) }
                    Row(Modifier.fillMaxWidth()) {
                        listOf("Solid","Gradient","Image","Patterns").forEachIndexed { index,label ->
                            TextButton({
                                source=index
                                if (index==0) update(item.copy(photo=null,gradient=null))
                                if (index==1) update(item.copy(photo=null,gradient=item.gradient ?: -1))
                            },modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp),
                                colors=ButtonDefaults.textButtonColors(containerColor=if(source==index)
                                    MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)) {
                                Text(label,style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    if (source>=2) {
                        val hasImage=item.photo!=null && item.repeatFill==(source==3)
                        val position={ close(); e.positioning=true }
                        if (source==3) {
                            Text("Choose a pattern",style=MaterialTheme.typography.titleSmall)
                            PatternGrid(e,item)
                            if (hasImage) FilledTonalButton(position) { Text("Position image") }
                        } else {
                            ImageFillWell(e,item,photo,file,paste,position) { sourceLayer ->
                                update(item.withProjectPhoto(sourceLayer))
                            }
                        }
                        if (hasImage) {
                            adjust("Brightness",item.brightness*100,-100f..100f) {item.copy(brightness=it/100)}
                            adjust("Contrast",item.contrast*100,0f..200f) {item.copy(contrast=it/100)}
                            adjust("Saturation",item.saturation*100,0f..200f) {item.copy(saturation=it/100)}
                        }
                    }
                    if (source<2) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        val selectedText=range?.takeIf { !shape && source==0 && it.last<item.text.length }
                        val ink=selectedText?.let { selection ->
                            item.runs.firstOrNull { selection.first in it.start until it.end }?.color
                        } ?: item.color
                        val label=if(source==1) "Start" else if(selectedText==null) "Foreground" else "Selected text"
                        ColorWell(label,ink,Modifier.weight(1f)) {
                            update(if (selectedText==null) item.copy(color=it,photo=null) else item.colorRange(selectedText,it))
                        }
                        if(source==1) ColorWell("End",item.gradient ?: -1,Modifier.weight(1f)) {
                            update(item.copy(gradient=it))
                        }
                        if(!shape && source==0) BackgroundWell(item,Modifier.weight(1f),::update)
                    }
                    if (source==1 && item.gradient!=null && item.photo==null) {
                        Strip {
                            FilterChip(!item.radial,{update(item.copy(radial=false))},{Text("Linear")})
                            FilterChip(item.radial,{update(item.copy(radial=true))},{Text("Radial")})
                        }
                        if (!item.radial) adjust("Angle",item.gradientAngle,0f..360f) {item.copy(gradientAngle=it)}
                    }
                    if (!shape && source!=0) BackgroundWell(item,Modifier.fillMaxWidth(),::update)
                    if (!shape && source==0 && item.color==0 && item.backdrop==null)
                        Text("Choose a background to cut out the lettering.",style=MaterialTheme.typography.bodySmall)
                }
                "Effects" -> {
                    val radius=maxOf(1f,unit*.06f)
                    when(effect) {
                        0 -> {
                            adjust("Opacity %",item.opacity*100,0f..100f) { item.copy(opacity=it/100) }
                            fillOpacity()
                            var expanded by remember { mutableStateOf(false) }
                            Box {
                                OutlinedButton({expanded=true},Modifier.fillMaxWidth()) {
                                    Text("Blend mode",Modifier.weight(1f))
                                    Text(item.blend.name)
                                    Icon(Icons.Default.ArrowDropDown,null)
                                }
                                DropdownMenu(expanded,{expanded=false}) {
                                    LayerBlend.entries.forEach { mode ->
                                        DropdownMenuItem(text={Text(mode.name)},onClick={
                                            expanded=false
                                            update(item.copy(blend=mode))
                                        })
                                    }
                                }
                            }
                        }
                        1 -> {
                            Strip {
                                FilterChip(item.stroke==0f,{update(item.setStroke(null,unit))},{Text("Off")})
                                StrokeSide.entries.forEach { side ->
                                    FilterChip(item.stroke>0f && item.strokeSide==side,
                                        {update(item.setStroke(side,unit))},{Text(side.name)})
                                }
                            }
                            if (item.stroke>0f) {
                                adjust("Width",item.stroke,.5f..radius) {item.copy(stroke=it)}
                                ColorWell("Stroke color",item.strokeColor,Modifier.fillMaxWidth()) {update(item.copy(strokeColor=it))}
                                adjust("Opacity %",item.strokeAlpha*100,0f..100f) {item.copy(strokeAlpha=it/100)}
                            }
                        }
                        2 -> {
                            EffectSwitch("Shadow",item.shadow>0f) {update(item.setShadow(it,unit))}
                            if (item.shadow>0f) {
                                adjust("Blur",item.shadow,.5f..radius) {item.copy(shadow=it)}
                                adjust("Spread",item.shadowSpread,0f..radius) {item.copy(shadowSpread=it)}
                                val angle=e.doc.shadowAngle
                                FilterChip(angle!=null,{
                                    e.commit(e.doc.copy(shadowAngle=if(angle==null) 90f else null))
                                },{Text("Global angle")})
                                if (angle!=null) {
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Text("Angle",Modifier.width(88.dp),style=MaterialTheme.typography.labelMedium)
                                        Slider(angle,{e.preview=e.history.current.copy(shadowAngle=it)},Modifier.weight(1f),
                                            valueRange=0f..360f,onValueChangeFinished={if(e.writing==null) e.commit(e.doc)})
                                        Text("${angle.roundToInt()}°",Modifier.width(44.dp))
                                    }
                                    adjust("Distance",item.shadowDistance,0f..maxOf(radius*3,item.shadowDistance)) {
                                        item.copy(shadowX=0f,shadowY=it)
                                    }
                                } else {
                                    adjust("X",item.shadowX,-radius*2..radius*2) {item.copy(shadowX=it)}
                                    adjust("Y",item.shadowY ?: item.shadow*.65f,-radius*2..radius*2) {item.copy(shadowY=it)}
                                }
                                adjust("Opacity %",item.shadowAlpha*100,0f..100f) {item.copy(shadowAlpha=it/100)}
                                ColorWell("Shadow color",item.shadowColor,Modifier.fillMaxWidth()) {update(item.copy(shadowColor=it))}
                            }
                        }
                        3 -> {
                            EffectSwitch("Glow",item.glow>0f) {update(item.setGlow(it,unit))}
                            if (item.glow>0f) {
                                adjust("Blur",item.glow,.5f..radius) {item.copy(glow=it)}
                                adjust("Spread",item.glowSpread,0f..radius) {item.copy(glowSpread=it)}
                                ColorWell("Glow color",item.glowColor,Modifier.fillMaxWidth()) {update(item.copy(glowColor=it))}
                                adjust("Opacity %",item.glowAlpha*100,0f..100f) {item.copy(glowAlpha=it/100)}
                            }
                        }
                        4 -> {
                            Strip {
                                Dither.entries.forEach { mode ->
                                    val title=if (mode==Dither.FloydSteinberg) "Floyd–Steinberg" else mode.name
                                    FilterChip(item.dither==mode,{update(item.copy(dither=mode))},{Text(title)})
                                }
                            }
                            if (item.dither!=Dither.Off) {
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                        if (item.dither.usesMatrix) {
                                            Text("Matrix",style=MaterialTheme.typography.labelMedium)
                                            matrixSizes.forEach { n ->
                                                FilterChip(item.ditherMatrix==n,{update(item.copy(ditherMatrix=n))},{Text("${n}×$n")})
                                            }
                                        } else Text(if (item.ditherGlobal) "Fill and effects" else "Fill only")
                                    }
                                    DitherScope(item.ditherGlobal) { update(item.copy(ditherGlobal=it)) }
                                }
                                Strip {
                                    DitherColor.entries.forEach { mode ->
                                        FilterChip(item.ditherColor==mode,{update(item.copy(ditherColor=mode))},{Text(mode.label)})
                                    }
                                }
                                if (item.ditherColor==DitherColor.Duotone) {
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        ColorWell("Dark ink",item.ditherDark,Modifier.weight(1f),allowTransparent=false) {
                                            update(item.copy(ditherDark=it))
                                        }
                                        ColorWell("Light ink",item.ditherLight,Modifier.weight(1f),allowTransparent=false) {
                                            update(item.copy(ditherLight=it))
                                        }
                                    }
                                }
                                adjust("Pixel size (px)",item.ditherSize,1f..32f) {item.copy(ditherSize=it.roundToInt().toFloat())}
                                adjust("Ink weight",item.ditherWeight*100,-100f..100f) {item.copy(ditherWeight=it/100)}
                            }
                        }
                    }
                }
                "Transform" -> {
                    val box=item.selectionFrame()
                    adjust("Rotation",item.angle,-360f..360f) { angle ->
                        item.transformSelection { it.copy(angle=snapRotation(angle,e.rotationSnapping)) }
                    }
                    if (item.kind==Kind.Paragraph) {
                        adjust("Box width",item.width,item.wrapRange(e.doc)) {item.copy(width=it).measured()}
                    } else {
                        val range=box.scaleRange(e.doc)
                        adjust("Scale %",item.scale*100,range.start*100..range.endInclusive*100) { percent ->
                            item.transformSelection { it.copy(scale=percent/100) }
                        }
                    }
                    if (shape) {
                        adjust("Width",box.displayWidth,box.widthRange(e.doc)) { pixels ->
                            item.transformSelection { it.copy(width=pixels/(it.scale*it.stretchX)) }
                        }
                        adjust("Height",box.displayHeight,box.heightRange(e.doc)) { pixels ->
                            item.transformSelection { it.copy(height=pixels/(it.scale*it.stretchY)) }
                        }
                    }
                    adjust("Skew X",item.skew,-60f..60f) { angle -> item.transformSelection { it.withSkew(false,angle) } }
                    adjust("Skew Y",item.skewY,-60f..60f) { angle -> item.transformSelection { it.withSkew(true,angle) } }
                    Strip {
                        FilterChip(item.flipX,{update(item.mirror(true))},{Text("Flip X")})
                        FilterChip(item.flipY,{update(item.mirror(false))},{Text("Flip Y")})
                        TextButton({update(item.transformSelection { it.copy(x=e.doc.width/2f,y=e.doc.height/2f) })}) { Text("Center") }
                        TextButton({update(item.copy(skew=0f,skewY=0f,stretchX=1f,stretchY=1f,angle=0f,scale=1f,flipX=false,flipY=false))}) { Text("Reset") }
                    }
                }


            }
        }
    }
}

@Composable
private fun BackgroundWell(item:Layer,modifier:Modifier,update:(Layer)->Unit) {
    ColorWell("Background",item.backdrop ?: 0,modifier) { color ->
        update(item.copy(backdrop=color.takeUnless { it==0 }))
    }
}

internal class RowDrag {
    var moving by mutableStateOf<String?>(null)
        private set
    var center by mutableFloatStateOf(0f)
        private set
    var destination by mutableIntStateOf(0)
        private set

    @Composable
    fun <T> handle(list:LazyListState,rows:List<T>,id:(T)->String,allowed:(T)->Boolean,
                   move:(Int,Int)->Unit):Modifier {
        val onMove by rememberUpdatedState(move)
        fun track() {
            val visible=list.layoutInfo.visibleItemsInfo
            val row=visible.minByOrNull { kotlin.math.abs(it.offset+it.size/2f-center) } ?: return
            destination=row.index
        }
        LaunchedEffect(moving) {
            if (moving!=null) {
                while (isActive) {
                    withFrameNanos { }
                    val info=list.layoutInfo
                    val margin=(info.visibleItemsInfo.firstOrNull()?.size ?: 0)*.8f
                    val delta=when {
                        center < margin -> center-margin
                        center > info.viewportEndOffset-margin -> center-info.viewportEndOffset+margin
                        else -> 0f
                    }
                    if (delta!=0f && list.scrollBy(delta.coerceIn(-margin,margin)*.24f)!=0f) track()
                }
            }
        }
        // Track the pointer on the list, so the handle can scroll out of composition.
        return Modifier.pointerInput(rows,list) {
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                if (down.position.x < size.width-48.dp.toPx()) return@awaitEachGesture
                val entry=list.layoutInfo.visibleItemsInfo.firstOrNull {
                    down.position.y >= it.offset && down.position.y < it.offset+it.size
                } ?: return@awaitEachGesture
                val item=rows.getOrNull(entry.index) ?: return@awaitEachGesture
                if (!allowed(item) || rows.size<2) return@awaitEachGesture
                down.consume()
                destination=entry.index
                center=entry.offset+entry.size/2f
                val grab=down.position.y-center
                try {
                    while (true) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val point=event.changes.firstOrNull { it.id==down.id } ?: break
                        if (point.isConsumed || event.changes.size>1) break
                        point.consume()
                        if (!point.pressed) {
                            if (moving!=null && entry.index!=destination) onMove(entry.index,destination)
                            break
                        }
                        if (moving==null && kotlin.math.abs(point.position.y-down.position.y)<viewConfiguration.touchSlop) continue
                        moving=id(item)
                        center=(point.position.y-grab).coerceIn(0f,size.height.toFloat())
                        track()
                    }
                } finally { moving=null }
            }
        }
    }
}
