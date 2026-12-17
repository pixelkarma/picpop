package com.pixelkarma.picpop

import java.util.UUID
import kotlin.math.*

enum class Kind { Shape, Artistic, Paragraph }
enum class Mask { Rectangle, Oval, Triangle, Diamond }
enum class Edge { Left, Top, Right, Bottom }
data class Run(val start: Int, val end: Int, val flags: Int, val color: Int?)
data class Layer(
    val kind: Kind, val x: Float, val y: Float, val width: Float, val height: Float,
    val id: String = UUID.randomUUID().toString(),
    val color: Int = 0xff2857b8.toInt(), val photo: String? = null,
    val mask: Mask = Mask.Rectangle, val text: String = "", val runs: List<Run> = emptyList(),
    val size: Float = 72f, val font: String = "sans-serif", val arc: Float = 0f, val wave:Boolean=false,
    val fontAxes:Map<String,Float> = emptyMap(),
    val stretchX:Float=1f, val stretchY:Float=1f, val skew: Float = 0f, val skewY: Float = 0f, val flipX: Boolean = false, val flipY: Boolean = false,
    val angle: Float = 0f, val scale: Float = 1f,
    val fillOpacity:Float=1f, val blend:LayerBlend=LayerBlend.Normal,
    val dither:Dither=Dither.Off, val ditherMatrix:Int=8, val ditherSize:Float=2f, val ditherWeight:Float=0f,
    val ditherGlobal:Boolean=true, val ditherColor:DitherColor=DitherColor.Mono,
    val ditherDark:Int=0xff142850.toInt(), val ditherLight:Int=0xffffcf75.toInt(),
    val stroke: Float = 0f, val shadow: Float = 0f,
    val savedStroke:Float=0f, val savedShadow:Float=0f, val savedGlow:Float=0f,
    val originalPhoto: String? = null,
    val strokeSide: StrokeSide = StrokeSide.Center, val strokeAlpha: Float = 1f,
    val shadowX: Float=0f, val shadowY: Float?=null, val shadowSpread: Float=0f,
    val shadowColor: Int=0xff000000.toInt(), val shadowAlpha: Float=.6f,
    val glow: Float=0f, val glowSpread: Float=0f, val glowColor: Int=-1, val glowAlpha: Float=.85f,
    val artwork: String? = null, val opacity: Float = 1f, val strokeColor: Int = -1,
    val gradient: Int? = null, val gradientAngle: Float = 90f, val radial: Boolean = false,
    val fillAngle: Float = 0f, val repeatFill: Boolean = false,
    val fillZoom: Float = 1f, val offsetX: Float = 0f, val offsetY: Float = 0f,
    val brightness: Float = 0f, val contrast: Float = 1f, val saturation: Float = 1f,
    val backdrop: Int? = null, val lineHeight: Float = 1f, val letterSpacing:Float=0f,
    val visible: Boolean = true, val locked: Boolean = false, val name:String?=null
) {
    val title get() = name ?: automaticTitle
    val automaticTitle get() = when {
        kind != Kind.Shape -> text.lineSequence().first().take(30).ifBlank { kind.name }
        artwork?.isCustomShape()==true -> "Custom shape"
        artwork != null -> artwork.replaceFirstChar { it.uppercase() }
        photo != null -> if (photo.startsWith("textures/")) "Texture" else "Photo"
        else -> mask.name
    }
    fun renamed(value:String) = copy(name=value.trim().ifEmpty { null })
    fun localPosition(px: Float, py: Float): Pair<Double, Double> {
        val r = Math.toRadians(angle.toDouble())
        val ry = (py-y)*cos(r) - (px-x)*sin(r)
        val rx = (px-x)*cos(r) + (py-y)*sin(r)
        val det = 1 - shear*shearY
        val dx = (rx-shear*ry)/det
        val dy = (ry-shearY*rx)/det
        val u = dx * 2 / (width*scale*stretchX) * if (flipX) -1 else 1
        val v = dy * 2 / (height*scale*stretchY) * if (flipY) -1 else 1
        return u to v
    }
    fun contains(px: Float, py: Float): Boolean {
        if (locked || !visible) return false
        val (u,v) = localPosition(px,py)
        if (abs(u)>1 || abs(v)>1) return false
        return when (mask) {
            Mask.Rectangle -> true
            Mask.Oval -> u*u+v*v <= 1
            Mask.Triangle -> abs(u) <= (v+1)/2
            Mask.Diamond -> abs(u)+abs(v) <= 1
        }
    }
}

data class Document(
    val width: Int, val height: Int, val background: Int = -1,
    val layers: List<Layer> = emptyList(), val shadowAngle:Float?=90f
) {
    fun replace(layer: Layer) = copy(layers = layers.map { if (it.id == layer.id) layer else it })
    fun deleteLayer(id:String) = copy(layers=layers.filterNot { it.id==id && !it.locked })
    fun extend(edge: Edge, pixels: Int): Document {
        val horizontal = edge == Edge.Left || edge == Edge.Right
        val w = width + if (horizontal) pixels else 0
        val h = height + if (horizontal) 0 else pixels
        require(w in 1..8192 && h in 1..8192 && w*h <= 16_000_000)
        return copy(width = w, height = h, layers = layers.map {
            it.copy(x = if (edge == Edge.Left) it.x + pixels else it.x,
                y = if (edge == Edge.Top) it.y + pixels else it.y)
        })
    }
    fun hit(x: Float, y: Float) = layers.lastOrNull { it.contains(x,y) }
}

data class History(val current: Document, val past: List<Document> = emptyList(),
                   val future: List<Document> = emptyList(), val projectName:String?=null) {
    val title get() = current.projectTitle(projectName)
    fun commit(next: Document) = if (next == current) this else copy(current=next,past=(past+current).takeLast(30),future=emptyList())
    fun undo() = if (past.isEmpty()) this else copy(past.last(), past.dropLast(1), future + current)
    fun redo() = if (future.isEmpty()) this else copy(future.last(), past + current, future.dropLast(1))
}

// Canvas transforms and overall opacity are applied after the effect bitmap.
internal fun Layer.effectKey() = copy(name=null,x=0f,y=0f,angle=0f,skew=0f,skewY=0f,stretchX=1f,stretchY=1f,scale=1f,
    fillOpacity=1f,blend=LayerBlend.Normal,dither=Dither.Off,ditherMatrix=8,ditherSize=2f,ditherWeight=0f,
    ditherGlobal=true,ditherColor=DitherColor.Mono,ditherDark=0,ditherLight=0,
    savedStroke=0f,savedShadow=0f,savedGlow=0f,
    brightness=0f,contrast=1f,saturation=1f,
    shadowX=0f,shadowY=null,shadowColor=0,shadowAlpha=1f,strokeColor=0,strokeAlpha=1f,glowColor=0,glowAlpha=1f,
    flipX=false,flipY=false,opacity=1f,visible=true,locked=false)

internal val Layer.hasEffects get() = stroke>0 || shadow>0 || glow>0

data class Corner(val x: Float, val y: Float)

internal enum class HandleMode {
    Scale, Skew, Free;
    fun next() = entries[(ordinal+1)%entries.size]
}

val Layer.shadowDistance get() = hypot(shadowX,shadowY ?: shadow*.65f)

// A null angle preserves the individual X/Y offsets saved in earlier projects.
fun Layer.shadowOffset(globalAngle:Float?):Corner {
    if (globalAngle==null) return Corner(shadowX,shadowY ?: shadow*.65f)
    val r=Math.toRadians(globalAngle.toDouble())
    return Corner(shadowDistance*cos(r).toFloat(),shadowDistance*sin(r).toFloat())
}

val Layer.shear get() = tan(Math.toRadians(skew.toDouble())).toFloat()

val Layer.shearY get() = tan(Math.toRadians(skewY.toDouble())).toFloat()

// Reflect about a canvas axis through the center, including rotation and both shears.
fun Layer.mirror(horizontal: Boolean) = copy(angle=-angle,skew=-skew,skewY=-skewY,
    flipX=flipX xor horizontal,flipY=flipY xor !horizontal)

fun Document.resize(w: Int,h: Int,dx: Float,dy: Float): Document {
    require(validSize(w,h))
    return copy(width=w,height=h,layers=layers.map { it.copy(x=it.x+dx,y=it.y+dy) })
}
fun validSize(w:Int,h:Int) = w in 1..8192 && h in 1..8192 && w*h<=16_000_000

fun Document.turn(right: Boolean) = copy(width=height,height=width,layers=layers.map {
    if (right) it.copy(x=height-it.y,y=it.x,angle=(it.angle+90)%360)
    else it.copy(x=it.y,y=width-it.x,angle=(it.angle-90)%360)
})

// Each vector runs from the layer center to a visible corner, before rotation.
fun Layer.corners(): List<Corner> {
    val w = width*scale*stretchX/2
    val h = height*scale*stretchY/2
    val offset = shear*h
    val rise = shearY*w
    return listOf(Corner(-w-offset,-h-rise),Corner(w-offset,-h+rise),Corner(w+offset,h+rise),Corner(-w+offset,h-rise))
}

fun Layer.edges():List<Corner> {
    val points=corners()
    return points.mapIndexed { i,a ->
        val b=points[(i+1)%4]
        Corner((a.x+b.x)/2,(a.y+b.y)/2)
    }
}

fun Layer.cornerAt(px: Float, py: Float, radius: Float, skewMode:Boolean=false): Corner? {
    if (!visible || locked) return null
    val r = Math.toRadians(angle.toDouble())
    val c = cos(r).toFloat()
    val s = sin(r).toFloat()
    val point = (if (skewMode) edges() else corners()).map { Corner(x+it.x*c-it.y*s,y+it.x*s+it.y*c) }
        .minBy { hypot(px-it.x,py-it.y) }
    return point.takeIf { hypot(px-it.x,py-it.y) <= minOf(radius,hypot(it.x-x,it.y-y)*.55f) }
}

fun Layer.resizeFrom(corner: Corner, dx: Float, dy: Float, range:ClosedFloatingPointRange<Float> = .0001f..100f): Layer {
    val vx = corner.x-x
    val vy = corner.y-y
    val lengthSquared = vx*vx + vy*vy
    if (lengthSquared == 0f) return this
    val factor = 1f + (dx*vx + dy*vy)/(2f*lengthSquared)
    val next = (scale*factor).coerceIn(range)
    val shift = next/scale-1f
    return copy(x=x+vx*shift, y=y+vy*shift, scale=next)
}

// Resolve the drag along both transformed axes, then move the center by
// half the accepted displacement so the diagonal corner stays stationary.
internal fun Layer.stretchFrom(corner:Corner, dx:Float, dy:Float, canvas:Document?=null):Layer {
    if (locked || !visible) return this
    val (u,v)=localPosition(corner.x,corner.y)
    val (du,dv)=localPosition(x+dx,y+dy)
    val requestedW=(displayWidth*(1+sign(u)*du/2)).toFloat()
    val requestedH=(displayHeight*(1+sign(v)*dv/2)).toFloat()
    val w=if (canvas==null) requestedW else requestedW.coerceIn(widthRange(canvas))
    val h=if (canvas==null) requestedH else requestedH.coerceIn(heightRange(canvas))
    val sx=(w/(width*scale)).coerceIn(.001f,100f)
    val sy=(h/(height*scale)).coerceIn(.001f,100f)
    val halfX=(sx-stretchX)*width*scale*sign(u).toFloat()*(if (flipX) -.5f else .5f)
    val halfY=(sy-stretchY)*height*scale*sign(v).toFloat()*(if (flipY) -.5f else .5f)
    val tx=halfX+shear*halfY
    val ty=halfY+shearY*halfX
    val r=Math.toRadians(angle.toDouble())
    return copy(stretchX=sx,stretchY=sy,
        x=x+(tx*cos(r)-ty*sin(r)).toFloat(),y=y+(tx*sin(r)+ty*cos(r)).toFloat())
}

// Limit compression before the sheared axes become parallel.
fun Layer.withSkew(vertical:Boolean, degrees:Float): Layer {
    val other=if (vertical) shear else shearY
    val slope=tan(Math.toRadians(degrees.coerceIn(-60f,60f).toDouble())).toFloat()
    val value=if (slope*other>.9f) Math.toDegrees(atan(.9/other)).toFloat() else degrees.coerceIn(-60f,60f)
    return if (vertical) copy(skewY=value) else copy(skew=value)
}

fun Layer.skewFrom(corner: Corner, dx: Float, dy: Float): Layer {
    if (locked) return this
    val r=Math.toRadians(angle.toDouble())
    val c=cos(r).toFloat()
    val s=sin(r).toFloat()
    val (u,v)=localPosition(corner.x,corner.y)
    val vertical=abs(u)>abs(v)+.001
    val side=if (vertical) u*(if (flipX) -1 else 1) else v*(if (flipY) -1 else 1)
    val span=(if (vertical) width*stretchX else height*stretchY)*scale*sign(side).toFloat()
    if (span==0f) return this
    // Project onto the actual transformed edge. Adding a multiple of its
    // tangent to the other basis vector preserves area and the pinned edge.
    val tangent=if (vertical) edges()[2] else edges()[1]
    val length=hypot(tangent.x,tangent.y)
    if (length==0f) return this
    val tx=(tangent.x*c-tangent.y*s)/length
    val ty=(tangent.x*s+tangent.y*c)/length
    val other=if (vertical) shear else shearY
    val slope=if (vertical) shearY else shear
    val stretch=if (vertical) stretchX else stretchY
    val norm=hypot(1f,other)
    val delta=(dx*tx+dy*ty)/(span*norm)
    val ratio=(1+delta*other).coerceIn(.05f/stretch,20f/stretch)
    val adjusted=if (abs(other)>.00001f && ratio!=1+delta*other) (ratio-1)/other else delta
    val degrees=Math.toDegrees(atan(((slope+adjusted)/ratio).toDouble())).toFloat()
    val result=withSkew(vertical,degrees)
    val next=if (vertical) result.shearY else result.shear
    val amount=(next-slope)/(1-next*other)
    val factor=1+amount*other
    val shift=amount*span*norm/2
    return result.copy(x=x+tx*shift,y=y+ty*shift,
        stretchX=if(vertical) stretchX*factor else stretchX,
        stretchY=if(vertical) stretchY else stretchY*factor)
}

// The document paints back to front. The drawer numbers rows in the opposite order.
enum class Order(val title: String) {
    Front("Bring to front"), Forward("Bring forward"),
    Backward("Send backward"), Back("Send to back");

    fun destination(row: Int, last: Int) = when (this) {
        Front -> 0
        Forward -> row - 1
        Backward -> row + 1
        Back -> last
    }.coerceIn(0,last)
}

fun Document.moveToRow(id: String, destination: Int): Document {
    val source = layers.indexOfFirst { it.id == id }
    if (source < 0 || destination !in layers.indices) return this
    val target = layers.lastIndex - destination
    if (source == target) return this
    val result = layers.toMutableList()
    result.add(target,result.removeAt(source))
    return copy(layers=result)
}

fun Document.arrange(id: String, order: Order): Document {
    val index = layers.indexOfFirst { it.id == id }
    if (index < 0) return this
    return moveToRow(id,order.destination(layers.lastIndex-index,layers.lastIndex))
}

// Inverse-rotate the mask bounds into image space. A covered photo cannot expose
// empty corners, even after a turn. A pattern can pan freely across a full tile.
data class FillFrame(val factor: Float, val travelX: Float, val travelY: Float)

internal fun Layer.resetImageFill() = copy(fillZoom=1f,fillAngle=0f,offsetX=0f,offsetY=0f,
    brightness=0f,contrast=1f,saturation=1f)

fun Layer.fillFrame(imageWidth: Int, imageHeight: Int): FillFrame {
    val a = Math.toRadians(fillAngle.toDouble())
    val c = abs(cos(a)).toFloat()
    val s = abs(sin(a)).toFloat()
    val w = width*c + height*s
    val h = width*s + height*c
    if (repeatFill) {
        val factor = maxOf(width/imageWidth,height/imageHeight)*fillZoom/2
        return FillFrame(factor,imageWidth*factor/2,imageHeight*factor/2)
    }
    val factor = maxOf(w/imageWidth,h/imageHeight)*fillZoom
    if (fillZoom<1f) return FillFrame(factor,imageWidth*factor/2,imageHeight*factor/2)
    return FillFrame(factor,maxOf(0f,(imageWidth*factor-w)/2),maxOf(0f,(imageHeight*factor-h)/2))
}

fun Layer.moveFill(dx: Float, dy: Float, imageWidth: Int, imageHeight: Int): Layer {
    val (u,v) = localPosition(x+dx,y+dy)
    val a = Math.toRadians(fillAngle.toDouble())
    val frame = fillFrame(imageWidth,imageHeight)
    fun pan(old: Float, delta: Double, travel: Float): Float {
        if (travel<=.0001f) return old
        val value = old+delta.toFloat()/travel
        return if (repeatFill || fillZoom<1f) value-2*floor((value+1)/2) else value.coerceIn(-1f,1f)
    }
    return copy(
        offsetX=pan(offsetX,(u*width*cos(a)+v*height*sin(a))/2,frame.travelX),
        offsetY=pan(offsetY,(v*height*cos(a)-u*width*sin(a))/2,frame.travelY)
    )
}

enum class StrokeSide { Outside, Center, Inside }

fun Document.copyAbove(item: Layer, copy: Layer): Document {
    val index=layers.indexOfFirst { it.id==item.id }
    if (index<0 || item.locked || !item.visible) return this
    return copy(layers=layers.toMutableList().apply { add(index+1,copy) })
}

// Preserve glyph metrics and formatting, inverting only the distinction between
// clear and painted text. Gradient and photo fills have their own alpha.
internal fun Layer.cutoutMask():Layer? {
    if (kind==Kind.Shape || (backdrop ?: 0) ushr 24==0 || photo!=null || gradient!=null) return null
    if (color!=0 && runs.none { it.color==0 }) return null
    fun mask(ink:Int)=if (ink==0) -1 else 0
    return copy(color=mask(color),backdrop=null,runs=runs.map { it.copy(color=it.color?.let(::mask)) })
}

internal fun Layer.colorRange(range:IntRange,ink:Int):Layer {
    require(!range.isEmpty() && range.first>=0 && range.last<text.length)
    val cuts=(listOf(0,range.first,range.last+1,text.length)+runs.flatMap { listOf(it.start,it.end) }).distinct().sorted()
    val next=cuts.zipWithNext().mapNotNull { (a,b) ->
        val old=runs.firstOrNull { a in it.start until it.end }
        val value=if (a in range) ink else old?.color
        val flags=old?.flags ?: 0
        if (value==null && flags==0) null else Run(a,b,flags,value)
    }
    return copy(runs=next)
}

// Fill-only previews can reuse the same pixels across edits to stroke and lighting.
// Duotone ink selection is applied at draw time, after monochrome diffusion.
internal fun Layer.diffusionInput():Layer {
    val source=if (ditherGlobal) this else copy(stroke=0f,shadow=0f,glow=0f,strokeColor=0,
        shadowColor=0,glowColor=0,strokeAlpha=0f,shadowAlpha=0f,glowAlpha=0f,shadowX=0f,
        shadowY=null,shadowSpread=0f,glowSpread=0f,strokeSide=StrokeSide.Center)
    return source.copy(savedStroke=0f,savedShadow=0f,savedGlow=0f,ditherDark=0,ditherLight=0,ditherColor=if (ditherColor==DitherColor.RGB)
        DitherColor.RGB else DitherColor.Mono)
}

// Three non-collinear points relative to the layer center, using the same
// rotation, skew and signed dimensions as Canvas.transformObject.
internal fun Layer.previewBasis():FloatArray {
    val r=Math.toRadians(angle.toDouble())
    val c=cos(r).toFloat()
    val s=sin(r).toFloat()
    val w=width*scale*stretchX*(if (flipX) -1 else 1)
    val h=height*scale*stretchY*(if (flipY) -1 else 1)
    return floatArrayOf(0f,0f,w*(c-s*shearY),w*(s+c*shearY),h*(c*shear-s),h*(s*shear+c))
}

internal fun Document.projectTitle(name:String?):String =
    name?.trim()?.takeIf { it.isNotEmpty() }
        ?: layers.lastOrNull { it.text.isNotBlank() }?.automaticTitle?.trim()?.takeIf { it.isNotEmpty() }
        ?: "Untitled"

internal fun String.exportName(extension:String):String {
    val sanitized=map { if (it.isISOControl() || it in "/\\:*?\"<>|") '_' else it }
        .joinToString("").trim { it.isWhitespace() || it=='.' }
    val base=if (sanitized.endsWith(".$extension",ignoreCase=true))
        sanitized.dropLast(extension.length+1) else sanitized
    // Keep the name within the filesystem byte limit, including multibyte characters.
    val clipped=StringBuilder()
    var bytes=0
    for (point in base.codePoints().toArray()) {
        bytes+=when { point<=127 -> 1; point<=2047 -> 2; point<=65535 -> 3; else -> 4 }
        if (bytes>240) break
        clipped.appendCodePoint(point)
    }
    return clipped.toString().trimEnd().ifEmpty { "Untitled" }+".$extension"
}

// A duplicate layer shares its photo. Patterns and undo-only assets are not photos.
internal fun Document.projectPhotos():List<Layer> = layers.asReversed()
    .filter { it.photo!=null && !it.repeatFill && '/' !in it.photo }
    .distinctBy { it.photo }

internal fun Layer.withProjectPhoto(source:Layer):Layer {
    val key=requireNotNull(source.photo)
    if (key==photo && !repeatFill) return this
    return copy(photo=key,originalPhoto=source.originalPhoto,repeatFill=false,
        fillAngle=0f,fillZoom=1f,offsetX=0f,offsetY=0f)
}

// Zero is the existing off state in the renderer and older project files.
// Keep the previous dimension separately while the effect is switched off.
internal fun Layer.setStroke(side:StrokeSide?,unit:Float):Layer = when {
    side==null -> if (stroke>0f) copy(savedStroke=stroke,stroke=0f) else this
    stroke>0f -> copy(strokeSide=side)
    else -> copy(strokeSide=side,stroke=savedStroke.takeIf { it>0f } ?: maxOf(1f,unit*.005f),savedStroke=0f)
}

internal fun Layer.setShadow(enabled:Boolean,unit:Float):Layer = when {
    enabled==(shadow>0f) -> this
    enabled -> copy(shadow=savedShadow.takeIf { it>0f } ?: maxOf(1f,unit*.015f),savedShadow=0f)
    else -> copy(savedShadow=shadow,shadow=0f)
}

internal fun Layer.setGlow(enabled:Boolean,unit:Float):Layer = when {
    enabled==(glow>0f) -> this
    enabled -> copy(glow=savedGlow.takeIf { it>0f } ?: maxOf(1f,unit*.015f),savedGlow=0f)
    else -> copy(savedGlow=glow,glow=0f)
}

// Drag along the paragraph's own X axis. Its height is determined by layout.
// Reposition the center to keep the opposite corner pinned after reflow.
internal fun Layer.wrapFrom(corner:Corner,dx:Float,dy:Float,maxWidth:Float,minWidth:Float=minOf(width,maxOf(size,1f)),measure:(Layer)->Layer):Layer {
    val (u,v)=localPosition(corner.x,corner.y)
    val du=localPosition(x+dx,y+dy).first
    val requested=(width*(1+sign(u)*du/2)).toFloat()
    val next=copy(width=requested.coerceIn(minWidth,maxOf(width,maxWidth))).let(measure)
    val before=previewBasis()
    val after=next.previewBasis()
    fun shift(axis:Int)=((after[axis+2]-before[axis+2])*sign(u)+(after[axis+4]-before[axis+4])*sign(v)).toFloat()/2
    return next.copy(x=x+shift(0),y=y+shift(1))
}
