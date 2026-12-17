package com.pixelkarma.picpop

import kotlin.math.*

// Signed distance to the visible edge in raster pixels. Keep fractional edge coverage.
// Two chamfer passes give rounded corners without a search proportional to brush radius.
class AlphaField(val width: Int, val height: Int, private val alpha: ByteArray) {
    private val distance=FloatArray(width*height)
    private val diagonal=sqrt(2f)
    init {
        require(alpha.size==distance.size)
        for (i in distance.indices) {
            val a=alpha[i].toInt() and 255
            distance[i]=if (a in 1..254) a/255f-.5f else if(a==0) -1e6f else 1e6f
        }
        pass(1)
        pass(-1)
    }
    private fun pass(step: Int) {
        for(k in distance.indices) {
            val i=if(step==1) k else distance.lastIndex-k
            val x=i%width
            val left=x-step in 0 until width
            val right=x+step in 0 until width
            val row=i-step*width
            if (left) relax(i,i-step,1f)
            if (row in distance.indices) {
                relax(i,row,1f)
                if (left) relax(i,row-step,diagonal)
                if (right) relax(i,row+step,diagonal)
            }
        }
    }
    private fun relax(i: Int, j: Int, cost: Float) {
        val a=distance[i]
        val b=distance[j]
        val next=if ((a<0)!=(b<0)) cost*.5f else abs(b)+cost
        if (next<abs(a)) distance[i]=if (a<0) -next else next
    }
    fun spread(amount: Float): ByteArray {
        if (amount==0f) return alpha
        return ByteArray(alpha.size) { i ->
            ((distance[i]+amount+.5f).coerceIn(0f,1f)*255).roundToInt().toByte()
        }
    }
    fun stroke(size: Float, side: StrokeSide): ByteArray {
        val outer=spread(size*side.outside)
        val inner=spread(-size*(1-side.outside))
        return ByteArray(alpha.size) { i -> (outer[i]-inner[i]).toByte() }
    }
}

val StrokeSide.outside get() = when(this) {
    StrokeSide.Outside -> 1f
    StrokeSide.Center -> .5f
    StrokeSide.Inside -> 0f
}
