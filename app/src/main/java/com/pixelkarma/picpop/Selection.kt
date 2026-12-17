package com.pixelkarma.picpop

import kotlin.math.abs
import kotlin.math.round

internal fun snapRotation(degrees:Float,enabled:Boolean):Float {
    if (!enabled) return degrees
    val nearest=round(degrees/45f)*45f
    return if (abs(degrees-nearest)<=2f) nearest else degrees
}

// Keep accumulating finger motion even while the displayed angle is snapped.
internal class RotationGesture(private var degrees:Float,private val snapping:Boolean) {
    fun turn(delta:Float):Float {
        degrees=(degrees+delta)%360f
        return snapRotation(degrees,snapping)%360f
    }
}

// Fractions of the supplied shape's drawing area. The source area remains
// unchanged so the image shader, effects and saved documents retain their layout.
internal data class ShapeBounds(val left:Float,val top:Float,val right:Float,val bottom:Float) {
    private val w=right-left
    private val h=bottom-top
    private val u=(left+right-1f)/2
    private val v=(top+bottom-1f)/2

    private fun offset(layer:Layer):Corner {
        val axes=layer.previewBasis()
        return Corner(axes[2]*u+axes[4]*v,axes[3]*u+axes[5]*v)
    }

    fun frame(layer:Layer):Layer {
        val shift=offset(layer)
        return layer.copy(width=layer.width*w,height=layer.height*h,x=layer.x+shift.x,y=layer.y+shift.y)
    }

    fun restore(original:Layer,frame:Layer):Layer {
        val full=frame.copy(
            width=if (frame.width==original.width*w) original.width else frame.width/w,
            height=if (frame.height==original.height*h) original.height else frame.height/h)
        val shift=offset(full)
        return full.copy(x=frame.x-shift.x,y=frame.y-shift.y)
    }
}

internal fun Layer.selectionFrame()=Artwork.shapes[artwork]?.bounds?.frame(this) ?: this

internal fun Layer.transformSelection(transform:(Layer)->Layer):Layer {
    val bounds=Artwork.shapes[artwork]?.bounds ?: return transform(this)
    return bounds.restore(this,transform(bounds.frame(this)))
}

internal fun Layer.insideFrame(px:Float,py:Float):Boolean {
    if (!visible || locked) return false
    val (u,v)=localPosition(px,py)
    return abs(u)<=1.00001 && abs(v)<=1.00001
}

internal val Layer.displayWidth get()=width*scale*stretchX
internal val Layer.displayHeight get()=height*scale*stretchY

// Preserve legacy sizes outside today's limits until the user resizes toward them.
private fun limits(current:Float,low:Float,high:Float):ClosedFloatingPointRange<Float> =
    minOf(current,low,high)..maxOf(current,high)

internal fun Layer.widthRange(doc:Document)=limits(displayWidth,100f,doc.width*2f)
internal fun Layer.heightRange(doc:Document)=limits(displayHeight,100f,doc.height*2f)
internal fun Layer.scaleRange(doc:Document):ClosedFloatingPointRange<Float> {
    val w=width*stretchX
    val h=height*stretchY
    return limits(scale,maxOf(.0001f,100f/w),minOf(100f,doc.width*2f/w,doc.height*2f/h).coerceAtLeast(.0001f))
}

internal fun Layer.wrapRange(doc:Document):ClosedFloatingPointRange<Float> {
    val factor=scale*stretchX
    return limits(width,maxOf(1f,100f/factor),maxOf(1f,doc.width*2f/factor))
}
