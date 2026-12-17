package com.pixelkarma.picpop

import android.graphics.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import kotlin.math.*

// Only silhouette geometry is rasterized. Colors, offsets and the actual content
// are drawn live so changing ink or rotating never waits on a mask calculation.
internal data class EffectFrame(val key: Layer,val resolution: Float,
    val shadow: Bitmap?,val glow: Bitmap?,val stroke: Bitmap?)
internal class EffectPreviews(
    val masks:Map<String,State<EffectFrame?>> = emptyMap(),
    val diffusion:Map<String,State<DiffusedLayer?>> = emptyMap()
)
private val renderDispatcher=Dispatchers.Default.limitedParallelism(2)
private fun frameLimit(count:Int)=minOf(768,sqrt(7_000_000.0/maxOf(count,1)).toInt())

internal suspend fun warmEffects(doc: Document, images: Map<String,Bitmap>) = withContext(renderDispatcher) {
    val visible=doc.layers.filter { it.visible && it.hasEffects }
    val limit=frameLimit(visible.size)
    visible.associate { it.id to renderFrame(it.effectKey(),images,limit) }
}

@Composable
internal fun rememberEffectPreviews(editor: Editor): EffectPreviews {
    if (editor.id==null) return EffectPreviews()
    val layers=editor.doc.layers.filter { it.hasEffects }
    val images=editor.images
    val committed=editor.history.current.layers.associateBy { it.id }
    val limit=frameLimit(layers.count { it.visible })
    val frames=mutableMapOf<String,State<EffectFrame?>>()
    LaunchedEffect(layers.map { it.id }) { editor.frames.keys.retainAll(layers.map { it.id }.toSet()) }
    for (layer in layers) key(layer.id,layer.photo,images[layer.photo]) {
        val source=remember(layer.photo,images[layer.photo]) { layer.photo?.let { name -> images[name]?.let { mapOf(name to it) } }.orEmpty() }
        val content=layer.effectKey()
        val changing=editor.preview!=null && committed[layer.id]?.effectKey()!=content
        val size=if (!layer.visible) 128 else if (changing) minOf(192,limit) else limit
        val current=rememberUpdatedState(content to size)
        val cached=editor.frames[layer.id]?.takeIf { it.key==content }
        frames[layer.id]=produceState(cached) {
            // Pull the most recent request after finishing a frame. No event queue.
            var last=cached?.let { it.key to size }
            while (true) {
                val work=current.value
                if (work==last) {
                    snapshotFlow { current.value }.first { it!=last }
                    continue
                }
                val next=withContext(renderDispatcher) { renderFrame(work.first,source,work.second) }
                if (current.value==work || work.second<=192) value=next
                if (current.value==work && work.second>192) editor.frames[layer.id]=next
                last=work
            }
        }
    }
    val diffusion=mutableMapOf<String,State<DiffusedLayer?>>()
    val active=editor.doc.layers.filter { it.visible && it.dither==Dither.FloydSteinberg }
    val budget=6_000_000/maxOf(3,active.size)
    for (layer in active) key("diffusion",layer.id,images[layer.photo]) {
        val source=layer.photo?.let { name -> images[name]?.let { mapOf(name to it) } }.orEmpty()
        // Position, opacity and blending are applied when compositing the cached bitmap.
        val content=layer.copy(name=null,x=0f,y=0f,opacity=1f,blend=LayerBlend.Normal,locked=false)
        val input=content.diffusionInput()
        val request=rememberUpdatedState(Triple(input,
            if (input.shadow>0) editor.doc.shadowAngle else null,
            if (input.hasEffects) frames[layer.id]?.value else null))
        diffusion[layer.id]=produceState<DiffusedLayer?>(null,budget) {
            snapshotFlow { request.value }.collectLatest { (item,angle,frame) ->
                if (item.hasEffects && frame?.key!=item.effectKey()) return@collectLatest
                // Keep the previous texture on screen. Only refine after motion settles.
                if (value!=null) delay(140)
                value=withContext(renderDispatcher) {
                    diffuse(item,source,limit,angle,budget,frame) { ensureActive() }
                }
            }
        }
    }
    return EffectPreviews(frames,diffusion)
}

internal fun Canvas.drawEffects(layer: Layer, images: Map<String,Bitmap>, previews: EffectPreviews?, limit:Int, shadowAngle:Float?,
                                cached:EffectFrame?=null, fill:(Canvas.()->Unit)?=null) {
    val frame=cached ?: if (previews==null) renderFrame(layer,images,limit) else previews.masks[layer.id]?.value
    fun mask(bitmap:Bitmap?,color:Int,opacity:Float) {
        if (bitmap==null || frame==null) return
        val ink=Paint(Paint.FILTER_BITMAP_FLAG).apply {
            this.color=color
            alpha=(Color.alpha(color)*opacity).roundToInt()
        }
        val w=bitmap.width/(2*frame.resolution)
        val h=bitmap.height/(2*frame.resolution)
        drawBitmap(bitmap,null,RectF(-w,-h,w,h),ink)
        if (previews==null && cached==null) bitmap.recycle()
    }
    if (layer.shadow>0 && frame?.shadow!=null) {
        save()
        val offset=layer.shadowOffset(shadowAngle)
        translate(offset.x,offset.y)
        transformObject(layer)
        mask(frame.shadow,layer.shadowColor,layer.shadowAlpha)
        restore()
    }
    save()
    transformObject(layer)
    if (layer.glow>0) mask(frame?.glow,layer.glowColor,layer.glowAlpha)
    if (fill==null) drawFill(layer,images) else {
        restore()
        fill()
        save()
        transformObject(layer)
    }
    if (layer.stroke>0) mask(frame?.stroke,layer.strokeColor,layer.strokeAlpha)
    restore()
}

private fun renderFrame(layer: Layer,images: Map<String,Bitmap>,limit: Int): EffectFrame {
    val outer=layer.stroke*layer.strokeSide.outside
    val padding=outer+max(if(layer.shadow>0) layer.shadowSpread else 0f,if(layer.glow>0) layer.glowSpread else 0f)+4f
    val fullW=layer.width+2*padding
    val fullH=layer.height+2*padding
    val factor=minOf(1f,limit/max(fullW,fullH),sqrt(5_000_000f/(fullW*fullH)))
    val w=(ceil(fullW*factor).toInt()+3)/4*4
    val h=ceil(fullH*factor).toInt().coerceAtLeast(1)
    val simple=layer.kind==Kind.Shape && if (layer.photo!=null) images[layer.photo]?.hasAlpha()==false
        else Color.alpha(layer.color)==255 && Color.alpha(layer.gradient ?: -1)==255
    val path=if (simple) layer.outline() else null
    fun raster(draw:Canvas.()->Unit):Bitmap {
        val content=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        Canvas(content).apply { translate(w/2f,h/2f); scale(factor,factor); draw() }
        return content.extractAlpha().also { content.recycle() }
    }
    val original=lazy { raster { drawContent(layer,images) } }
    val alpha by original
    val field by lazy {
        val bytes=ByteArray(alpha.rowBytes*h)
        alpha.copyPixelsToBuffer(ByteBuffer.wrap(bytes))
        AlphaField(w,h,if (alpha.rowBytes==w) bytes else ByteArray(w*h) { bytes[it/w*alpha.rowBytes+it%w] })
    }
    fun bitmap(bytes:ByteArray):Bitmap {
        val result=Bitmap.createBitmap(w,h,Bitmap.Config.ALPHA_8)
        val padded=if (result.rowBytes==w) bytes else ByteArray(result.rowBytes*h).also { buffer ->
            for (row in 0 until h) bytes.copyInto(buffer,row*result.rowBytes,row*w,(row+1)*w)
        }
        result.copyPixelsFromBuffer(ByteBuffer.wrap(padded))
        return result
    }
    fun spread(amount:Float):Bitmap = when {
        amount==0f -> alpha
        path!=null -> raster { drawPath(path,Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style=Paint.Style.FILL_AND_STROKE; strokeJoin=Paint.Join.ROUND; strokeWidth=amount*2
        }) }
        else -> bitmap(field.spread(amount*factor))
    }
    fun blurred(radius:Float,amount:Float):Bitmap? {
        if (radius<=0f) return null
        val src=spread(outer+amount)
        val blurred=src.extractAlpha(Paint().apply {
            maskFilter=BlurMaskFilter(maxOf(.1f,radius*factor),BlurMaskFilter.Blur.NORMAL)
        },null)
        if (outer+amount>0) src.recycle()
        return blurred
    }
    val stroke=when {
        layer.stroke<=0 -> null
        path==null -> bitmap(field.stroke(layer.stroke*factor,layer.strokeSide))
        else -> raster {
            val side=layer.strokeSide
            if (side==StrokeSide.Inside) clipPath(path)
            if (side==StrokeSide.Outside) clipOutPath(path)
            drawPath(path,Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style=Paint.Style.STROKE; strokeJoin=Paint.Join.ROUND
                strokeWidth=layer.stroke*(if (side==StrokeSide.Center) 1 else 2)
            })
        }
    }
    return EffectFrame(layer,factor,blurred(layer.shadow,layer.shadowSpread),blurred(layer.glow,layer.glowSpread),stroke).also {
        if (original.isInitialized()) alpha.recycle()
    }
}
