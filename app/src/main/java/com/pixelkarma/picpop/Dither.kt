package com.pixelkarma.picpop

enum class LayerBlend { Normal, Multiply, Screen, Overlay, Darken, Lighten, Difference }
enum class DitherColor(val label:String) { Mono("B&W"), RGB("RGB · 8"), Duotone("Duotone") }
enum class Dither { Off, Cluster, Bayer, Lines, FloydSteinberg;

    val usesMatrix get() = this==Cluster || this==Bayer || this==Lines
}

internal val matrixSizes=listOf(2,4,8,16)

// Each rank occurs once. Ties in radial distance are broken in reading order.
internal fun thresholdTile(mode:Dither,n:Int):IntArray {
    require(n in matrixSizes && mode.usesMatrix)
    fun bayer(x:Int,y:Int,size:Int):Int {
        if (size==1) return 0
        val quadrant=((x xor y) and 1)*2+(y and 1)
        return quadrant*(size*size/4)+bayer(x/2,y/2,size/2)
    }
    val tile=IntArray(n*n)
    val order=tile.indices.sortedBy { i ->
        val x=i%n
        val y=i/n
        val dx=x*2+1-n
        val dy=y*2+1-n
        when(mode) {
            Dither.Cluster -> dx*dx+dy*dy
            Dither.Lines -> ((x+y)%n)*n+x
            else -> bayer(x,y,n)
        }
    }
    order.forEachIndexed { rank,i -> tile[i]=rank }
    return tile
}

// Process one horizontal band of cells at a time, keeping only two rows of
// diffusion errors. Transparent gaps absorb errors and never acquire ink.
internal class FloydSteinberg(private val width:Int, private val cell:Int, weight:Float,
                              private val rgb:Boolean=false) {
    private val shift=weight*127.5f
    private val channels=if (rgb) 3 else 1
    private var current=FloatArray(((width+cell-1)/cell+2)*channels)
    private var next=FloatArray(current.size)

    private fun quantize(i:Int, mean:Float, opacity:Float):Int {
        val value=(mean-shift).coerceIn(0f,255f)+current[i]
        val result=if (value>=127.5f) 255 else 0
        val error=(value-result)/16f*opacity
        current[i+channels]+=7*error
        next[i-channels]+=3*error
        next[i]+=5*error
        next[i+channels]+=error
        return result
    }

    fun band(pixels:IntArray, rows:Int, offset:Int=0) {
        var i=channels
        for (left in 0 until width step cell) {
            val right=minOf(left+cell,width)
            var coverage=0
            var red=0
            var green=0
            var blue=0
            for (y in 0 until rows) for (x in left until right) {
                val pixel=pixels[offset+y*width+x]
                val a=pixel ushr 24
                coverage+=a
                red+=a*(pixel shr 16 and 255)
                green+=a*(pixel shr 8 and 255)
                blue+=a*(pixel and 255)
            }
            if (coverage>0) {
                val opacity=coverage/(255f*rows*(right-left))
                val total=coverage.toFloat()
                val ink=if (rgb) {
                    (quantize(i,red/total,opacity) shl 16) or
                        (quantize(i+1,green/total,opacity) shl 8) or quantize(i+2,blue/total,opacity)
                } else {
                    val gray=(2126L*red+7152L*green+722L*blue)/(10000f*total)
                    quantize(i,gray,opacity)*0x010101
                }
                for (y in 0 until rows) for (x in left until right) {
                    val index=offset+y*width+x
                    val alpha=pixels[index] and -0x1000000
                    pixels[index]=if (alpha==0) 0 else alpha or ink
                }
            }
            i+=channels
        }
        val old=current
        current=next
        next=old
        next.fill(0f)
    }
}

// Map thresholded luminance to two inks without changing the alpha channel.
internal fun inkMatrix(dark:Int,light:Int):FloatArray {
    val matrix=FloatArray(20)
    for (i in 0..2) {
        val shift=16-8*i
        val low=dark ushr shift and 255
        val high=light ushr shift and 255
        matrix[5*i]=(high-low)/255f
        matrix[5*i+4]=low.toFloat()
    }
    matrix[18]=1f
    return matrix
}
