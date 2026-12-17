package com.pixelkarma.picpop

import android.content.Context
import android.graphics.*
import androidx.core.graphics.PathParser
import org.json.JSONArray
import java.io.File

class Silhouette(val id: String, val group: String, val data: String) {
    private val path = requireNotNull(PathParser.createPathFromPathData(data))
    init { if (group==MY_SHAPES) path.fillType=Path.FillType.EVEN_ODD }
    internal val hasArea get()=!region.isEmpty
    private val region by lazy {
        val scaled = Path()
        path.transform(Matrix().apply { setScale(10f,10f) },scaled)
        // A few supplied outlines extend slightly beyond the nominal 100×100 view box.
        val clip=RectF()
        scaled.computeBounds(clip,true)
        val outer=Rect()
        clip.roundOut(outer)
        Region().apply { setPath(scaled,Region(outer)) }
    }
    internal val bounds:ShapeBounds? by lazy {
        val box=region.bounds
        if (box.isEmpty || box==Rect(0,0,1000,1000)) null
        else ShapeBounds(box.left/1000f,box.top/1000f,box.right/1000f,box.bottom/1000f)
    }
    fun contains(u: Double, v: Double) = region.contains(((u+1)*500).toInt(),((v+1)*500).toInt())
    fun drawInto(target: Path,w: Float,h: Float) {
        path.transform(Matrix().apply { setScale(w/100,h/100); postTranslate(-w/2,-h/2) },target)
    }
}

object Artwork {
    @Volatile var shapes = emptyMap<String,Silhouette>()
        private set
    var textures = emptyList<String>()
        private set
    @Synchronized fun register(items:Collection<Silhouette>) {
        shapes=items.associateBy { it.id }+shapes
    }
    fun load(context: Context) {
        if (shapes.isNotEmpty()) return
        val items = JSONArray(context.assets.open("shapes.json").bufferedReader().use { it.readText() })
        shapes = List(items.length()) {
            val row = items.getJSONArray(it)
            Silhouette(row.getString(0),row.getString(2),row.getString(1))
        }.associateBy { it.id }
        register(File(context.filesDir,"shapes").listFiles().orEmpty().filter { it.extension=="path" }
            .sortedByDescending { it.lastModified() }.mapNotNull { file ->
                runCatching { file.readShape() }.getOrNull()?.takeIf { it.id=="shapes/"+file.name }
            })
        textures = context.assets.list("textures").orEmpty().sortedBy { !it.startsWith("pattern") }
    }
}

fun Context.image(key: String): Bitmap = if (key.startsWith("textures/")) {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(assets,key)) { decoder, info, _ ->
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSampleSize(maxOf(1,maxOf(info.size.width,info.size.height)/768))
    }
} else decode(File(filesDir,key))

fun Layer.hitArtwork(px: Float, py: Float): Boolean {
    if (locked || !visible) return false
    val shape = Artwork.shapes[artwork] ?: return contains(px,py)
    val (u,v) = localPosition(px,py)
    return shape.contains(u,v)
}

fun Layer.fillShader(images: Map<String,Bitmap>): Shader? {
    val image = images[photo]
    if (image!=null) {
        val mode = if (repeatFill || fillZoom<1f) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP
        val frame = fillFrame(image.width,image.height)
        return BitmapShader(image,mode,mode).apply {
            setLocalMatrix(Matrix().apply {
                setScale(frame.factor,frame.factor)
                postTranslate(-image.width*frame.factor/2+frame.travelX*offsetX,
                    -image.height*frame.factor/2+frame.travelY*offsetY)
                postRotate(fillAngle)
            })
        }
    }
    val end = gradient ?: return null
    val a = Math.toRadians(gradientAngle.toDouble())
    val x = kotlin.math.cos(a).toFloat()
    val y = kotlin.math.sin(a).toFloat()
    val extent = (width*kotlin.math.abs(x)+height*kotlin.math.abs(y))/2
    return if (radial) RadialGradient(0f,0f,maxOf(width,height)/2,color,end,Shader.TileMode.CLAMP)
    else LinearGradient(-x*extent,-y*extent,x*extent,y*extent,color,end,Shader.TileMode.CLAMP)
}

fun Layer.adjustments(): ColorMatrixColorFilter? {
    if (brightness==0f && contrast==1f && saturation==1f) return null
    val offset = brightness*255 + (1-contrast)*127.5f
    val matrix = ColorMatrix().apply {
        setSaturation(saturation)
        postConcat(ColorMatrix(floatArrayOf(
            contrast,0f,0f,0f,offset, 0f,contrast,0f,0f,offset,
            0f,0f,contrast,0f,offset, 0f,0f,0f,1f,0f
        )))
    }
    return ColorMatrixColorFilter(matrix)
}

fun Context.smallImage(key: String): Bitmap {
    val source=if (key.startsWith("textures/")) ImageDecoder.createSource(assets,key)
        else ImageDecoder.createSource(File(filesDir,key))
    return ImageDecoder.decodeBitmap(source) { decoder,info,_ ->
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        val scale=minOf(1.0,576.0/maxOf(info.size.width,info.size.height))
        decoder.setTargetSize(maxOf(1,(info.size.width*scale).toInt()),maxOf(1,(info.size.height*scale).toInt()))
    }
}
