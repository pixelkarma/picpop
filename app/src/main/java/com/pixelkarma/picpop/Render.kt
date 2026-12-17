package com.pixelkarma.picpop

import android.graphics.*
import android.text.*
import android.text.style.*
import kotlin.math.*

fun Layer.styled() = SpannableString(text).also { out ->
    for (run in runs) {
        fun add(span: Any) = out.setSpan(span, run.start, run.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (run.flags and 3 != 0) add(StyleSpan(run.flags and 3))
        if (run.flags and 4 != 0) add(UnderlineSpan())
        if (run.flags and 8 != 0) add(StrikethroughSpan())
        run.color?.let { add(ForegroundColorSpan(it)) }
    }
}

private fun Layer.pen() = TextPaint(Paint.ANTI_ALIAS_FLAG).also {
    it.textSize = size
    it.letterSpacing = letterSpacing
    it.color = color
    it.typeface = Fonts.face(font,values=fontAxes)
}

private fun Layer.layout(): StaticLayout {
    val paint = pen()
    val styled = styled()
    val w = if (kind == Kind.Paragraph) width else Layout.getDesiredWidth(styled, paint)
    return StaticLayout.Builder.obtain(styled, 0, text.length, paint, ceil(w).toInt().coerceAtLeast(1))
        .setLineSpacing(0f,lineHeight)
        .setAlignment(if (kind == Kind.Artistic) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
        .build()
}

fun Layer.measured(): Layer {
    val l = layout()
    return copy(width = l.width.toFloat(), height = l.height + abs(arc)*l.width/3)
}

private fun Canvas.drawWords(layer: Layer, fill: Shader?, erase:Boolean=false) {
    val layout = layer.layout()
    val adjustment=if (fill is BitmapShader) layer.adjustments() else null
    if (layer.arc == 0f || layer.kind == Kind.Paragraph) {
        translate(-layout.width/2f, -layout.height/2f)
        fill?.setLocalMatrix(Matrix().apply {
            fill.getLocalMatrix(this)
            postTranslate(layout.width/2f,layout.height/2f)
        })
        layout.paint.shader=fill
        layout.paint.colorFilter=adjustment
        if (fill!=null) layout.paint.alpha=255
        if (erase) layout.paint.blendMode=BlendMode.DST_OUT
        layout.draw(this)
        return
    }
    // Move each grapheme with the tangent, keeping letters upright relative to the curve.
    val iterator = android.icu.text.BreakIterator.getCharacterInstance()
    iterator.setText(layer.text)
    val paint = layer.pen()
    paint.shader=fill
    paint.colorFilter=adjustment
    if (erase) paint.blendMode=BlendMode.DST_OUT
    val base = Matrix()
    fill?.getLocalMatrix(base)
    var start = iterator.first()
    while (true) {
        val end = iterator.next()
        if (end == android.icu.text.BreakIterator.DONE) break
        val style = layer.runs.firstOrNull { start in it.start until it.end }
        val flags = style?.flags ?: 0
        paint.typeface = Fonts.face(layer.font, flags and 3,layer.fontAxes)
        paint.isUnderlineText = flags and 4 != 0
        paint.isStrikeThruText = flags and 8 != 0
        paint.color = style?.color ?: layer.color
        if (fill!=null) paint.alpha=255
        val advance = paint.measureText(layer.text, start, end)
        val cx = layout.getPrimaryHorizontal(start) + advance/2 - layer.width/2
        val u = cx * 2 / layer.width
        save()
        val cy = layer.arc * layer.width * (if (layer.wave) sin(PI*u).toFloat()*.5f else u*u - .5f)/3
        val degrees = Math.toDegrees(atan(if (layer.wave) PI*layer.arc*cos(PI*u)/3 else 4.0 * layer.arc * u / 3)).toFloat()
        translate(cx,cy)
        rotate(degrees)
        fill?.setLocalMatrix(Matrix(base).apply { postTranslate(-cx,-cy); postRotate(-degrees) })
        drawText(layer.text, start, end, -advance/2, layout.getLineBaseline(0) - layout.height/2f, paint)
        restore()
        start = end
    }
}

internal fun Layer.outline(): Path = Path().apply {
    val w = width/2
    val h = height/2
    val supplied = Artwork.shapes[artwork]
    if (supplied!=null) supplied.drawInto(this,width,height) else when (mask) {
        Mask.Rectangle -> addRect(-w,-h,w,h,Path.Direction.CW)
        Mask.Oval -> addOval(-w,-h,w,h,Path.Direction.CW)
        Mask.Triangle -> { moveTo(0f,-h); lineTo(w,h); lineTo(-w,h); close() }
        Mask.Diamond -> { moveTo(0f,-h); lineTo(w,0f); lineTo(0f,h); lineTo(-w,0f); close() }
    }
}

internal fun Canvas.transformObject(layer: Layer) {
    rotate(layer.angle)
    skew(layer.shear,layer.shearY)
    scale(layer.stretchX*(if (layer.flipX) -layer.scale else layer.scale),
        layer.stretchY*(if (layer.flipY) -layer.scale else layer.scale))
}

internal fun Canvas.composite(doc: Document, images: Map<String,Bitmap>, selected: String? = null,
                     zoom: Float = 1f, density: Float = 1f, accent: Int = Color.BLUE, handles: HandleMode = HandleMode.Scale,
                     previews: EffectPreviews? = null, renderLimit:Int=4096) {
    save()
    clipRect(0,0,doc.width,doc.height)
    drawColor(doc.background)
    for (layer in doc.layers) if (layer.visible) drawObject(layer,images,previews,renderLimit,doc.shadowAngle)
    restore()
    doc.layers.find { it.id == selected && it.visible }?.selectionFrame()?.let {
        save()
        translate(it.x,it.y)
        rotate(it.angle)
        val points = it.corners()
        val marquee = Path().apply {
            moveTo(points.first().x,points.first().y)
            points.drop(1).forEach { corner -> lineTo(corner.x,corner.y) }
            close()
        }
        val dp = density/zoom
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f*dp
            color = Color.WHITE
        }
        drawPath(marquee,border)
        border.color = Color.BLACK
        border.pathEffect = DashPathEffect(floatArrayOf(5f*dp,5f*dp),0f)
        drawPath(marquee,border)
        border.pathEffect = null
        border.style = Paint.Style.FILL
        fun handle(cx: Float, cy: Float, radius: Float) {
            when (handles) {
                HandleMode.Scale -> drawCircle(cx,cy,radius,border)
                HandleMode.Skew -> drawRect(cx-radius,cy-radius,cx+radius,cy+radius,border)
                HandleMode.Free -> {
                    save()
                    translate(cx,cy)
                    rotate(Math.toDegrees(atan2(cy,cx).toDouble()).toFloat())
                    drawPath(Path().apply {
                        moveTo(radius*1.8f,0f)
                        lineTo(-radius,-radius*1.35f)
                        lineTo(-radius,radius*1.35f)
                        close()
                    },border)
                    restore()
                }
            }
        }
        for ((cx,cy) in if (handles==HandleMode.Skew) it.edges() else points) {
            border.color = Color.BLACK
            handle(cx,cy,6.5f*dp)
            border.color = Color.WHITE
            handle(cx,cy,5.5f*dp)
            border.color = if (it.locked) Color.GRAY else accent
            handle(cx,cy,4f*dp)
        }
        restore()
    }
}

internal fun Canvas.drawContent(layer: Layer,images: Map<String,Bitmap>) {
    val fill=layer.fillShader(images)
    if (layer.kind==Kind.Shape) {
        val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color=if (fill==null) layer.color else Color.WHITE
        paint.shader=fill
        if(layer.photo!=null) paint.colorFilter=layer.adjustments()
        drawPath(layer.outline(),paint)
    } else {
        layer.backdrop?.let { ink ->
            val w=layer.width/2
            val h=layer.height/2
            val mask=layer.cutoutMask()
            // Isolate the backdrop so DST_OUT cannot erase lower layers or the canvas.
            if (mask!=null) saveLayer(-w,-h,w,h,null)
            drawRoundRect(-w,-h,w,h,layer.size*.1f,layer.size*.1f,Paint(Paint.ANTI_ALIAS_FLAG).apply {color=ink})
            if (mask!=null) {
                drawWords(mask,null,erase=true)
                restore()
            }
        }
        save()
        drawWords(layer,fill)
        restore()
    }
}
