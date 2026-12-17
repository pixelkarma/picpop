package com.pixelkarma.picpop

import android.graphics.*
import kotlin.math.*
import kotlinx.coroutines.CancellationException

private fun LayerBlend.native()=when(this) {
    LayerBlend.Normal -> BlendMode.SRC_OVER
    LayerBlend.Multiply -> BlendMode.MULTIPLY
    LayerBlend.Screen -> BlendMode.SCREEN
    LayerBlend.Overlay -> BlendMode.OVERLAY
    LayerBlend.Darken -> BlendMode.DARKEN
    LayerBlend.Lighten -> BlendMode.LIGHTEN
    LayerBlend.Difference -> BlendMode.DIFFERENCE
}

private val tiles=mutableMapOf<Pair<Dither,Int>,Bitmap>()

private fun Layer.patternPaint():Paint {
    val n=ditherMatrix
    val tile=synchronized(tiles) {
        tiles.getOrPut(dither to n) {
            val pixels=thresholdTile(dither,n)
            for(i in pixels.indices) {
                val v=((pixels[i]+.5f)*255/pixels.size).roundToInt()
                pixels[i]=Color.rgb(v,v,v)
            }
            Bitmap.createBitmap(pixels,n,n,Bitmap.Config.ARGB_8888)
        }
    }
    return Paint().apply {
        shader=BitmapShader(tile,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT).apply {
            setLocalMatrix(Matrix().apply { setScale(ditherSize,ditherSize) })
        }
        isFilterBitmap=false
        alpha=128
        blendMode=BlendMode.SRC_ATOP
    }
}

// SRC_ATOP mixes the threshold tile with the finished layer, retaining its
// exact coverage. A steep luminance ramp on restore turns that mix into ink.
private fun Layer.thresholdPaint():Paint {
    val gain=256f
    val bias=127.5f-gain*(127.5f+ditherWeight*63.75f)
    val row=floatArrayOf(.2126f*gain,.7152f*gain,.0722f*gain,0f,bias)
    return Paint().apply {
        val channels=if (ditherColor==DitherColor.RGB) floatArrayOf(
            gain,0f,0f,0f,bias, 0f,gain,0f,0f,bias, 0f,0f,gain,0f,bias
        ) else row+row+row
        colorFilter=ColorMatrixColorFilter(channels+floatArrayOf(0f,0f,0f,1f,0f))
    }
}

internal fun Canvas.drawFill(layer:Layer,images:Map<String,Bitmap>) {
    if (layer.fillOpacity<=0f) return
    if (layer.fillOpacity<1f) saveLayerAlpha(null,(layer.fillOpacity*255).roundToInt())
    drawContent(layer,images)
    if (layer.fillOpacity<1f) restore()
}

internal fun Layer.ditherTint()=if (ditherColor==DitherColor.Duotone && dither!=Dither.Off)
    ColorMatrixColorFilter(inkMatrix(ditherDark,ditherLight)) else null

internal fun Canvas.drawObject(layer:Layer,images:Map<String,Bitmap>,previews:EffectPreviews?,limit:Int,angle:Float?) {
    if (layer.opacity<=0f) return
    val start=save()
    translate(layer.x,layer.y)
    if (layer.opacity<1f || layer.blend!=LayerBlend.Normal) {
        saveLayer(null,Paint().apply {
            alpha=(layer.opacity*255).roundToInt()
            blendMode=layer.blend.native()
        })
    }
    val result=when {
        layer.dither!=Dither.FloydSteinberg -> null
        previews==null -> diffuse(layer.diffusionInput(),images,limit,angle,16_000_000)
        else -> previews.diffusion[layer.id]?.value
    }
    // A cached whole-layer pass already contains the effects. Keep its scope
    // until the replacement is ready, so effects are never doubled or dropped.
    val whole=result?.source?.ditherGlobal ?: layer.ditherGlobal
    fun drawPass() {
        val pass=save()
        val tint=layer.ditherTint()
        if (result!=null) {
            result.drawOn(this,layer,tint)
        } else {
            if (layer.dither.usesMatrix) {
                if (tint!=null) saveLayer(null,Paint().apply { colorFilter=tint })
                saveLayer(null,layer.thresholdPaint())
            }
            save()
            if (whole && layer.hasEffects) drawEffects(layer,images,previews,limit,angle)
            else { transformObject(layer); drawFill(layer,images) }
            restore()
            if (layer.dither.usesMatrix) drawPaint(layer.patternPaint())
        }
        restoreToCount(pass)
    }
    if (!whole && layer.hasEffects) drawEffects(layer,images,previews,limit,angle) { drawPass() }
    else drawPass()
    if (result!=null && previews==null && !isHardwareAccelerated) result.bitmap.recycle()
    restoreToCount(start)
}

internal class DiffusedLayer(val bitmap:Bitmap,val bounds:RectF,val source:Layer) {
    private val basis=source.previewBasis()

    fun drawOn(canvas:Canvas,target:Layer,tint:ColorFilter?) {
        val current=target.previewBasis()
        if (!basis.contentEquals(current)) {
            val transform=Matrix()
            if (transform.setPolyToPoly(basis,0,current,0,3)) canvas.concat(transform)
        }
        canvas.drawBitmap(bitmap,null,bounds,Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter=tint })
    }
}

internal fun diffuse(layer:Layer, images:Map<String,Bitmap>, limit:Int, angle:Float?,
                     budget:Int, frame:EffectFrame?=null, checkActive:()->Unit={}):DiffusedLayer {
    // Include the transformed silhouette, blur tails and global shadow offset.
    val pad=layer.stroke*layer.strokeSide.outside+
        max(if (layer.shadow>0) layer.shadowSpread+3*layer.shadow else 0f,
            if (layer.glow>0) layer.glowSpread+3*layer.glow else 0f)+6f
    val padded=layer.copy(width=layer.width+2*pad,height=layer.height+2*pad)
    val r=Math.toRadians(layer.angle.toDouble())
    val corners=padded.corners()
    val x=ceil(corners.maxOf { abs(it.x*cos(r)-it.y*sin(r)) }).toFloat()
    val y=ceil(corners.maxOf { abs(it.x*sin(r)+it.y*cos(r)) }).toFloat()
    val bounds=RectF(-x,-y,x,y)
    if (layer.shadow>0) {
        val offset=layer.shadowOffset(angle)
        bounds.union(floor(offset.x-x),floor(offset.y-y),ceil(offset.x+x),ceil(offset.y+y))
    }
    val scale=minOf(1f,sqrt(budget/(bounds.width()*bounds.height())),8192f/max(bounds.width(),bounds.height()))
    val w=ceil(bounds.width()*scale).toInt().coerceAtLeast(1)
    val h=ceil(bounds.height()*scale).toInt().coerceAtLeast(1)
    val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    Canvas(bitmap).apply {
        scale(w/bounds.width(),h/bounds.height())
        translate(-bounds.left,-bounds.top)
        if (layer.hasEffects) drawEffects(layer,images,null,limit,angle,frame)
        else { transformObject(layer); drawFill(layer,images) }
    }
    val cell=(layer.ditherSize*scale).roundToInt().coerceAtLeast(1)
    val diffusion=FloydSteinberg(w,cell,layer.ditherWeight,layer.ditherColor==DitherColor.RGB)
    // Batch bitmap transfers even for one-pixel cells. Error rows continue
    // across batches, and obsolete previews can stop without finishing a frame.
    val batch=cell*max(1,32/cell)
    val pixels=IntArray(w*batch)
    try {
        for (top in 0 until h step batch) {
            checkActive()
            val rows=min(batch,h-top)
            bitmap.getPixels(pixels,0,w,0,top,w,rows)
            for (y in 0 until rows step cell) diffusion.band(pixels,min(cell,rows-y),y*w)
            bitmap.setPixels(pixels,0,w,0,top,w,rows)
        }
    } catch (cancelled:CancellationException) {
        bitmap.recycle()
        throw cancelled
    }
    return DiffusedLayer(bitmap,bounds,layer)
}
