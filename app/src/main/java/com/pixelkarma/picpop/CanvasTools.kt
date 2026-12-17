package com.pixelkarma.picpop

import android.view.WindowManager
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.*

internal val swatches=listOf(0,-1,0xff000000.toInt()) + listOf(
    0xEF4444,0xF97316,0xEAB308,0x22C55E,0x3B82F6,0x6366F1,0x8B5CF6,
    0xB91C1C,0xC2410C,0xA16207,0x15803D,0x1D4ED8,0x4338CA,0x6D28D9,
    0xD4D4D4,0xA3A3A3,0x737373,0x525252,0x262626,0xFE85AD,0x12B6BF,0x2857B8,0x11845B
).map { it or 0xff000000.toInt() }

@Composable
internal fun Swatch(value:Int,chosen:Boolean,select:(Int)->Unit) {
    val label=if(value==0) "Transparent" else "#%06X".format(value and 0xffffff)
    IconButton({select(value)},Modifier.semantics { contentDescription=label; selected=chosen }) {
        val outline=MaterialTheme.colorScheme.outline
        val ring=MaterialTheme.colorScheme.primary
        Canvas(Modifier.size(46.dp)) {
            val r=16.dp.toPx()
            drawCircle(if(value==0) Color.White else Color(value),r)
            drawCircle(outline,r,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            if(value==0) {
                val d=Offset(r*.7f,-r*.7f)
                drawLine(Color(0xFFDD2222),center-d,center+d,3.dp.toPx())
            }
            if(chosen) drawCircle(ring,21.dp.toPx(),style=androidx.compose.ui.graphics.drawscope.Stroke(3.5.dp.toPx()))
        }
    }
}

@Composable
internal fun Dimensions(width:String,height:String,update:(String,String)->Unit) {
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf("Width (px)" to width,"Height (px)" to height).forEachIndexed { i,(label,input) ->
            OutlinedTextField(input,{ raw ->
                val v=raw.filter(Char::isDigit).take(4)
                if(i==0) update(v,height) else update(width,v)
            },Modifier.weight(1f),singleLine=true,label={Text(label)},
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
        }
    }
    if (!validSize(width.toIntOrNull() ?: 0,height.toIntOrNull() ?: 0))
        Text("Use 1–8,192 px per side, up to 16 megapixels.",color=MaterialTheme.colorScheme.error)
}

@Suppress("DEPRECATION")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SizeTabs(e:Editor,initialWidth:Int,initialHeight:Int,startExact:Boolean):Pair<Int,Int> {
    val manager=LocalContext.current.getSystemService(WindowManager::class.java)
    val screen=if(android.os.Build.VERSION.SDK_INT>=30) manager.maximumWindowMetrics.bounds.let { it.width() to it.height() }
        else android.graphics.Point().apply { manager.defaultDisplay.getRealSize(this) }.let { it.x to it.y }
    val presets=e.presets+CanvasPreset("Screen",screen.first,screen.second)
    var exact by remember { mutableStateOf(startExact) }
    var choice by remember { mutableIntStateOf(0) }
    var width by remember { mutableStateOf(initialWidth.toString()) }
    var height by remember { mutableStateOf(initialHeight.toString()) }
    var edited by remember { mutableStateOf(false) }
    val selected=presets[choice]
    TabRow(if(exact) 0 else 1) {
        Tab(exact,{
            if (!exact && !edited) {
                width=selected.width.toString()
                height=selected.height.toString()
            }
            exact=true
        },text={Text("Exact")})
        Tab(!exact,{exact=false},text={Text("Preset")})
    }
    if(exact) {
        Dimensions(width,height) { a,b -> width=a; height=b; edited=true }
        return (width.toIntOrNull() ?: 0) to (height.toIntOrNull() ?: 0)
    }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        presets.forEachIndexed { i,preset ->
            FilterChip(choice==i,{choice=i},{Text(preset.title)})
        }
    }
    if(!validSize(selected.width,selected.height))
        Text("Exceeds 16 MP or 8,192 px per side. Choose Exact to adjust.",color=MaterialTheme.colorScheme.error)
    if(startExact) Text("${selected.width} × ${selected.height} px")
    return selected.width to selected.height
}

@Composable
internal fun NewCanvas(e:Editor, close:()->Unit) {
    var projectName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var color by remember { mutableIntStateOf(-1) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().widthIn(max=640.dp).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("New project",Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall)
                IconButton(close) { Icon(Icons.Default.Close,"Close") }
            }
            OutlinedTextField(projectName,{projectName=it.take(100)},Modifier.fillMaxWidth(),
                label={Text("Project name")},placeholder={Text("Optional")},singleLine=true)
            val first=e.presets.first()
            val (w,h)=SizeTabs(e,first.width,first.height,startExact=false)
            if (w>0 && h>0) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    val ink=LocalContentColor.current
                    Canvas(Modifier.size(22.dp)) {
                        val scale=size.minDimension/max(w,h)
                        val widthPx=max(1f,w*scale)
                        val heightPx=max(1f,h*scale)
                        drawRect(ink,Offset((size.width-widthPx)/2,(size.height-heightPx)/2),
                            androidx.compose.ui.geometry.Size(widthPx,heightPx))
                    }
                    Text("$w × $h px",color=ink)
                }
            }
            ColorWell("Background",color,Modifier.fillMaxWidth()) {color=it}
            Button({e.start(Document(w,h,color),projectName); close()},Modifier.fillMaxWidth(),
                enabled=validSize(w,h),colors=picPopButtonColors()) {Text("Create")}
        }
    }
}

@Composable
internal fun CanvasPanel(e:Editor, previews:EffectPreviews,close:()->Unit) {
    var tool by remember { mutableStateOf("") }
    val doc=e.doc
    fun apply(next:Document) {
        if(next!=doc) e.commit(next)
        tool=""
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Canvas",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            IconButton(close) { Icon(Icons.Default.Done,"Done") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            FilledTonalButton({tool="Resize"}) { Text("Resize") }
            OutlinedButton({tool="Exact"}) { Text("Exact…") }
            OutlinedButton({tool="Rotate"}) { Text("Rotate") }
        }
        ColorWell("Background",doc.background,Modifier.fillMaxWidth()) { apply(doc.copy(background=it)) }
    }
    when(tool) {
        "Exact" -> {
            var anchor by remember { mutableIntStateOf(4) }
            var target by remember { mutableStateOf(doc.width to doc.height) }
            val (w,h)=target
            AlertDialog({tool=""},title={Text("Resize canvas")},text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    val size=SizeTabs(e,doc.width,doc.height,startExact=true)
                    SideEffect { target=size }
                    Text("Keep this point fixed")
                    repeat(3) { row ->
                        Row(Modifier.align(Alignment.CenterHorizontally)) {
                            repeat(3) { col ->
                                val i=row*3+col
                                val label=listOf("Top left","Top","Top right","Left","Center","Right","Bottom left","Bottom","Bottom right")[i]
                                RadioButton(i==anchor,{anchor=i},Modifier.semantics { contentDescription=label })
                            }
                        }
                    }
                }
            },confirmButton={TextButton({apply(doc.resize(w,h,(w-doc.width)*(anchor%3)/2f,
                (h-doc.height)*(anchor/3)/2f))},enabled=validSize(w,h)){Text("Resize")}},
                dismissButton={TextButton({tool=""}) {Text("Cancel")}})
        }
        "Rotate" -> {
            var turns by remember { mutableIntStateOf(0) }
            val rotated=remember(turns) { (0 until turns).fold(doc) { d,_ -> d.turn(true) } }
            AlertDialog({tool=""},title={Text("Rotate canvas")},text={
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Canvas(Modifier.fillMaxWidth().height(180.dp)) {
                        val scale=minOf(size.width/rotated.width,size.height/rotated.height)
                        drawContext.canvas.nativeCanvas.apply {
                            save()
                            translate((size.width-rotated.width*scale)/2,(size.height-rotated.height*scale)/2)
                            scale(scale,scale)
                            composite(rotated,e.images,previews=previews)
                            restore()
                        }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                        TextButton({turns=(turns+3)%4}) {Text("↶  Left")}
                        TextButton({turns=(turns+1)%4}) {Text("Right  ↷")}
                    }
                }
            },confirmButton={TextButton({apply(rotated)}) {Text("OK")}},
                dismissButton={TextButton({tool=""}) {Text("Cancel")}})
        }
        "Resize" -> Dialog({tool=""},properties=DialogProperties(usePlatformDefaultWidth=false)) {
            VisualResize(doc,e,previews,{tool=""},::apply)
        }
    }
}

// Bounds are in document pixels. The view refits only after release so the
// grabbed edge stays under the finger. Existing layer dimensions never change.
@Composable
private fun VisualResize(doc:Document,e:Editor,previews:EffectPreviews,cancel:()->Unit,apply:(Document)->Unit) {
    val start=androidx.compose.ui.geometry.Rect(0f,0f,doc.width.toFloat(),doc.height.toFloat())
    var bounds by remember { mutableStateOf(start) }
    var fitted by remember { mutableStateOf(start) }
    val w=bounds.width.roundToInt()
    val h=bounds.height.roundToInt()
    val valid=validSize(w,h)
    val accent=MaterialTheme.colorScheme.primary
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(cancel) {Text("Cancel")}
                Text("Resize canvas",Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                Button({apply(doc.resize(w,h,-bounds.left,-bounds.top))},enabled=valid,colors=picPopButtonColors()) {Text("Resize")}
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.surfaceVariant)) {
                val fit=minOf(constraints.maxWidth/maxOf(1f,fitted.width),constraints.maxHeight/maxOf(1f,fitted.height))*.68f
                val origin=Offset(constraints.maxWidth*.5f,constraints.maxHeight*.5f)-fitted.center*fit
                Canvas(Modifier.fillMaxSize().pointerInput(origin,fit) {
                    if (fit<=0) return@pointerInput
                    var left=false; var right=false; var top=false; var bottom=false
                    var initial=bounds
                    var delta=Offset.Zero
                    detectDragGestures(onDragStart={point ->
                        initial=bounds
                        delta=Offset.Zero
                        val p=(point-origin)/fit
                        val reach=28.dp.toPx()/fit
                        left=p.x<initial.center.x && p.x<=initial.left+reach
                        right=p.x>=initial.center.x && p.x>=initial.right-reach
                        top=p.y<initial.center.y && p.y<=initial.top+reach
                        bottom=p.y>=initial.center.y && p.y>=initial.bottom-reach
                    },onDragEnd={ fitted=bounds },onDragCancel={bounds=initial}) { change,amount ->
                        change.consume()
                        delta+=amount/fit
                        val x=delta.x.roundToInt().toFloat()
                        val y=delta.y.roundToInt().toFloat()
                        bounds=if (!left && !right && !top && !bottom) initial.translate(Offset(x,y))
                        else androidx.compose.ui.geometry.Rect(
                            if(left) min(initial.left+x,initial.right-1) else initial.left,
                            if(top) min(initial.top+y,initial.bottom-1) else initial.top,
                            if(right) max(initial.right+x,initial.left+1) else initial.right,
                            if(bottom) max(initial.bottom+y,initial.top+1) else initial.bottom)
                    }
                }) {
                    val pos=origin+bounds.topLeft*fit
                    val extent=androidx.compose.ui.geometry.Size(bounds.width*fit,bounds.height*fit)
                    if (doc.background ushr 24 < 255 && e.transparencyGrid) canvasGrid(pos,extent)
                    drawContext.canvas.nativeCanvas.apply {
                        save()
                        translate(pos.x,pos.y)
                        scale(fit,fit)
                        composite(doc.resizePreview(w,h,bounds.left,bounds.top),e.images,previews=previews)
                        restore()
                    }
                    drawRect(Color.Black,pos,extent,style=androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
                    drawRect(if(valid) Color.White else Color.Red,pos,extent,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    for (i in 0..2) for(j in 0..2) if(i!=1 || j!=1) {
                        val pt=pos+Offset(extent.width*i/2,extent.height*j/2)
                        drawCircle(Color.White,9.dp.toPx(),pt)
                        drawCircle(accent,6.dp.toPx(),pt)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(if(valid) "$w × $h px" else "Over 8,192 px or 16 MP",Modifier.weight(1f))
                TextButton({bounds=start; fitted=start}) {Text("Reset")}
            }
            Text("Drag edges or corners to resize. Drag inside to reposition the frame.",style=MaterialTheme.typography.bodySmall)
        }
    }
}

private fun Document.resizePreview(w:Int,h:Int,left:Float,top:Float)=copy(width=w,height=h,
    layers=layers.map { it.copy(x=it.x-left,y=it.y-top) })

// Limit work to visible tiles, even when the canvas is magnified.
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.canvasGrid(origin:Offset,extent:androidx.compose.ui.geometry.Size) {
    val step=10.dp.toPx()
    val left=max(0f,origin.x)
    val top=max(0f,origin.y)
    val right=min(size.width,origin.x+extent.width)
    val bottom=min(size.height,origin.y+extent.height)
    if (right<=left || bottom<=top) return
    val c=drawContext.canvas
    c.save()
    c.clipRect(left,top,right,bottom)
    drawRect(Color(0xFFE3E5E9))
    val firstX=((left-origin.x)/step).toInt()
    val lastX=ceil((right-origin.x)/step).toInt()
    for(y in ((top-origin.y)/step).toInt() until ceil((bottom-origin.y)/step).toInt()) {
        for(x in (firstX+(firstX+y)%2) until lastX step 2) {
            drawRect(Color(0xFF979CA5),origin+Offset(x*step,y*step),androidx.compose.ui.geometry.Size(step,step))
        }
    }
    c.restore()
}
