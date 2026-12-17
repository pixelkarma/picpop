package com.pixelkarma.picpop

import android.graphics.*
import java.io.OutputStream

internal fun writeSvg(stream:OutputStream,doc:Document,images:Map<String,Bitmap>) {
    val svg=SvgWriter(stream.buffered())
    val layers=doc.layers.filter { it.visible && it.opacity>0f }
    // Blends depend on every layer behind them. Composite that prefix once
    // for viewers without SVG blend support, keeping later shapes editable.
    val merged=layers.indexOfLast { it.blend!=LayerBlend.Normal }
    svg.begin(doc,merged<0)
    fun raster(draw:(Canvas)->Unit) {
        val pixels=Bitmap.createBitmap(doc.width,doc.height,Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(pixels))
            svg.image(doc.width.toFloat(),doc.height.toFloat()) { pixels.writeClean(it) }
        } finally { pixels.recycle() }
    }
    if (merged>=0) raster { it.composite(doc.copy(layers=layers.take(merged+1)),images) }
    for (i in merged+1 until layers.size) {
        val layer=layers[i]
        if (layer.kind!=Kind.Shape || layer.dither!=Dither.Off) {
            raster { it.drawObject(layer,images,null,4096,doc.shadowAngle) }
            continue
        }
        fun fill() {
            if (layer.fillOpacity<=0f) return
            val bitmap=layer.photo?.let { images.getValue(it) }
            svg.shape(layer,i,Artwork.shapes[layer.artwork]?.data,bitmap?.width ?: 0,bitmap?.height ?: 0) { out ->
                val source=requireNotNull(bitmap)
                val adjustment=layer.adjustments()
                if (adjustment==null) source.writeClean(out) else {
                    val adjusted=Bitmap.createBitmap(source.width,source.height,Bitmap.Config.ARGB_8888)
                    try {
                        Canvas(adjusted).drawBitmap(source,0f,0f,Paint().apply { colorFilter=adjustment })
                        adjusted.writeClean(out)
                    } finally { adjusted.recycle() }
                }
            }
        }
        svg.group(layer.opacity) {
            if (!layer.hasEffects) fill() else {
                // The renderer invokes fill after shadow/glow and before stroke.
                // Emit each side separately so the vector fill stays accessible.
                val pixels=Bitmap.createBitmap(doc.width,doc.height,Bitmap.Config.ARGB_8888)
                try {
                    val canvas=Canvas(pixels)
                    canvas.translate(layer.x,layer.y)
                    canvas.drawEffects(layer,images,null,4096,doc.shadowAngle) {
                        if (layer.shadow>0 || layer.glow>0) {
                            svg.image(doc.width.toFloat(),doc.height.toFloat()) { pixels.writeClean(it) }
                            pixels.eraseColor(Color.TRANSPARENT)
                        }
                        fill()
                    }
                    if (layer.stroke>0)
                        svg.image(doc.width.toFloat(),doc.height.toFloat()) { pixels.writeClean(it) }
                } finally { pixels.recycle() }
            }
        }
    }
    svg.end()
}
