package com.pixelkarma.picpop

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Paint
import android.graphics.Shader
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

private fun Offset.turn(angle: Float): Offset {
    val radians=Math.toRadians(angle.toDouble())
    val c=cos(radians).toFloat()
    val s=sin(radians).toFloat()
    return Offset(c*x-s*y,s*x+c*y)
}

private data class Brush(val restore: Boolean, val width: Float, val points: MutableList<Offset>, val reset:Boolean=false)

private class MaskSession(val source: Bitmap,val initial: Bitmap) {
    // JPEG decoders may flag even ARGB_8888 bitmaps as opaque.
    val bitmap=initial.copy(Bitmap.Config.ARGB_8888,true).apply { setHasAlpha(true) }
    private val canvas=android.graphics.Canvas(bitmap)
    private val shader=BitmapShader(source,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND }
    private val strokes=mutableListOf<Brush>()
    var cursor by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    var revision by mutableIntStateOf(0)
    fun segment(stroke: Brush, a: Offset, b: Offset) {
        paint.shader=if(stroke.restore) shader else null
        paint.blendMode=if(stroke.restore) BlendMode.SRC else BlendMode.CLEAR
        paint.strokeWidth=stroke.width
        if (a==b) canvas.drawCircle(a.x,a.y,stroke.width/2,paint)
        else canvas.drawLine(a.x,a.y,b.x,b.y,paint)
        revision++
    }
    fun add(stroke: Brush) {
        while(strokes.size>cursor) strokes.removeAt(strokes.lastIndex)
        strokes.add(stroke)
        total=strokes.size
        cursor=total
    }
    fun replay(count: Int) {
        cursor=count.coerceIn(0,total)
        bitmap.eraseColor(0)
        canvas.drawBitmap(initial,0f,0f,null)
        for(i in 0 until cursor) {
            val stroke=strokes[i]
            if (stroke.reset) {
                bitmap.eraseColor(0)
                canvas.drawBitmap(source,0f,0f,null)
            }
            stroke.points.forEachIndexed { n,b -> segment(stroke,stroke.points[maxOf(0,n-1)],b) }
        }
        revision++
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaskScreen(e: Editor, layer: Layer, close: ()->Unit) {
    val context=LocalContext.current
    val image=e.images[layer.photo]
    val session by produceState<MaskSession?>(null,layer.id) {
        try {
            value=withContext(Dispatchers.IO) {
                val initial=requireNotNull(image)
                MaskSession(layer.originalPhoto?.let { context.image(it) } ?: initial,initial)
            }
        } catch (_: Exception) { e.message="Could not open the original photo"; close() }
    }
    fun finish() {
        if (e.busy) return
        val state=session
        if (state==null || state.cursor==0) close() else e.applyMask(layer,state.bitmap,close)
    }
    BackHandler { finish() }
    var restore by remember { mutableStateOf(false) }
    var brush by remember { mutableFloatStateOf(34f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var angle by remember { mutableFloatStateOf(0f) }
    val dark=isSystemInDarkTheme()
    val snack=remember { SnackbarHostState() }
    LaunchedEffect(e.message) { e.message?.let { snack.showSnackbar(it); e.message=null } }
    Scaffold(snackbarHost={SnackbarHost(snack)},topBar={
        TopAppBar(title={Text("Mask")},navigationIcon={
            IconButton(::finish) {Icon(Icons.AutoMirrored.Filled.ArrowBack,"Apply and return")}
        },actions={
            val state=session
            TextButton({state?.replay(state.cursor-1)},enabled=state!=null && state.cursor>0) {Text("Undo")}
            TextButton({state?.replay(state.cursor+1)},enabled=state!=null && state.cursor<state.total) {Text("Redo")}
            TextButton({zoom=1f; pan=Offset.Zero; angle=0f},enabled=kotlin.math.abs(zoom-1f)>.001f) {Text("Fit")}
        })
    },bottomBar={
        Surface(tonalElevation=3.dp) {
            BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=8.dp,vertical=4.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min=maxWidth),
                    verticalAlignment=Alignment.CenterVertically) {
                    val colors=MaterialTheme.colorScheme
                    Surface(shape=CircleShape,color=colors.surfaceDim,border=BorderStroke(1.dp,colors.outlineVariant)) {
                        Row(Modifier.selectableGroup()) {
                            listOf("Erase","Restore").forEachIndexed { index,label ->
                                val selected=restore==(index==1)
                                Surface(selected=selected,onClick={restore=index==1},shape=CircleShape,
                                    color=if (selected) colors.tertiary else Color.Transparent,
                                    contentColor=if (selected) colors.onTertiary else colors.onSurface) {
                                    Box(Modifier.heightIn(min=48.dp).padding(horizontal=12.dp),
                                        contentAlignment=Alignment.Center) {
                                        Text(label,style=MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton({
                        session?.let {
                            it.add(Brush(false,0f,mutableListOf(),true))
                            it.replay(it.total)
                        }
                    },enabled=session!=null) {Text("Reset")}
                }
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
            val state=session
            if (state==null || e.busy) CircularProgressIndicator() else {
                val bitmap=state.bitmap
                val imageCenter=Offset(bitmap.width/2f,bitmap.height/2f)
                var cursor by remember { mutableStateOf<Offset?>(null) }
                val filter=remember { Paint(Paint.FILTER_BITMAP_FLAG) }
                Canvas(Modifier.fillMaxSize().pointerInput(state,brush,restore) {
                    val fit=minOf(size.width.toFloat()/bitmap.width,size.height.toFloat()/bitmap.height)
                    val center=Offset(size.width/2f,size.height/2f)
                    fun local(p:Offset)=(p-center-pan).turn(-angle)/(fit*zoom)+imageCenter
                    awaitEachGesture {
                        val first=awaitFirstDown()
                        val stroke=Brush(restore,brush.dp.toPx()/(fit*zoom),mutableListOf())
                        var navigating=false
                        var committed=false
                        try {
                            var point=local(first.position)
                            cursor=first.position
                            while(true) {
                                val event=awaitPointerEvent()
                                if (event.changes.size>1 && !navigating) {
                                    navigating=true
                                    cursor=null
                                    if(stroke.points.isNotEmpty()) state.replay(state.cursor)
                                }
                                if (navigating) {
                                    if (event.changes.count { it.pressed && it.previousPressed }>=2) {
                                        val anchor=event.calculateCentroid(useCurrent=false)
                                        val turn=event.calculateRotation()
                                        val next=(zoom*event.calculateZoom()).coerceIn(.25f,32f)
                                        val relative=anchor-center
                                        pan=relative+(pan-relative).turn(turn)*(next/zoom)+event.calculatePan()
                                        zoom=next
                                        angle=(angle+turn)%360
                                    }
                                } else {
                                    val p=event.changes.first()
                                    val next=local(p.position)
                                    if (stroke.points.isEmpty()) {
                                        stroke.points.add(point)
                                        state.segment(stroke,point,point)
                                    }
                                    if (next!=point) {
                                        state.segment(stroke,point,next)
                                        stroke.points.add(next)
                                    }
                                    point=next
                                    cursor=p.position
                                }
                                event.changes.forEach { it.consume() }
                                if(event.changes.none { it.pressed }) break
                            }
                            if (!navigating) state.add(stroke)
                            committed=true
                        } finally {
                            cursor=null
                            if (!committed && !navigating) state.replay(state.cursor)
                        }
                    }
                }) {
                    val fit=minOf(size.width/bitmap.width,size.height/bitmap.height)
                    val scale=fit*zoom
                    val native=drawContext.canvas.nativeCanvas
                    native.save()
                    native.translate(center.x+pan.x,center.y+pan.y)
                    native.rotate(angle)
                    native.translate(-imageCenter.x*scale,-imageCenter.y*scale)
                    native.clipRect(0f,0f,bitmap.width*scale,bitmap.height*scale)
                    val clip=native.clipBounds
                    val step=12.dp.toPx()
                    val tile=Paint()
                    native.drawColor(if (dark) 0xff303036.toInt() else 0xffeeeeee.toInt())
                    tile.color=if (dark) 0xff494951.toInt() else 0xffcdcdcd.toInt()
                    for(y in (clip.top/step).toInt()..(clip.bottom/step).toInt())
                        for(x in (clip.left/step).toInt()..(clip.right/step).toInt())
                            if ((x+y)%2==0) native.drawRect(x*step,y*step,(x+1)*step,(y+1)*step,tile)
                    native.scale(scale,scale)
                    state.revision
                    native.drawBitmap(bitmap,0f,0f,filter)
                    native.restore()
                    cursor?.let {
                        drawCircle(Color.Black,brush.dp.toPx()/2,it,style=androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                        drawCircle(Color.White,brush.dp.toPx()/2,it,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                    }
                }
                Surface(Modifier.align(Alignment.TopCenter).padding(12.dp).widthIn(max=360.dp).fillMaxWidth(),
                    shape=CircleShape,color=MaterialTheme.colorScheme.surface.copy(alpha=.93f),shadowElevation=3.dp) {
                    Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text("Brush",style=MaterialTheme.typography.labelLarge)
                        Slider(brush,{brush=it},Modifier.weight(1f).semantics { contentDescription="Brush size" },
                            valueRange=3f..140f)
                    }
                }
            }
        }
    }
}
