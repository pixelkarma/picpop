package com.pixelkarma.picpop

import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.Base64
import kotlin.math.*

// Only generated IDs and geometry are serialized. No project names, filenames
// or font references are needed by the receiving application.
internal class SvgWriter(private val out:OutputStream) {
    private fun xml(text:String) = out.write(text.toByteArray())
    private fun Int.hex()="#"+(this and 0xffffff).toString(16).padStart(6,'0')
    private fun Int.alpha()=(this ushr 24)/255f

    fun begin(doc:Document,background:Boolean) {
        xml("""<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="${doc.width}" height="${doc.height}" viewBox="0 0 ${doc.width} ${doc.height}" overflow="hidden">""")
        if (background && doc.background.alpha()>0f)
            xml("""<rect width="100%" height="100%" fill="${doc.background.hex()}" fill-opacity="${doc.background.alpha()}"/>""")
    }
    fun end() { xml("</svg>"); out.flush() }

    fun image(w:Float,h:Float,transform:String="",png:(OutputStream)->Unit) {
        xml("""<image width="$w" height="$h" preserveAspectRatio="none" $transform xlink:href="data:image/png;base64,""")
        // Closing the encoder writes its final bytes without closing the SVG.
        Base64.getEncoder().wrap(object:FilterOutputStream(out) {
            override fun write(b:ByteArray,off:Int,len:Int)=out.write(b,off,len)
            override fun close() {}
        }).use(png)
        xml("\"/>")
    }

    private fun Layer.geometry(path:String?):String {
        val x=width/2
        val y=height/2
        if (path!=null) {
            require(path.none { it=='"' || it=='<' || it=='&' })
            val rule=if (artwork?.isCustomShape()==true) "fill-rule=\"evenodd\" clip-rule=\"evenodd\" " else ""
            return """path ${rule}d="$path" transform="translate(${-x} ${-y}) scale(${width/100} ${height/100})" """
        }
        return when(mask) {
            Mask.Rectangle -> """rect x="${-x}" y="${-y}" width="$width" height="$height" """
            Mask.Oval -> """ellipse rx="$x" ry="$y" """
            Mask.Triangle -> """polygon points="0,${-y} $x,$y ${-x},$y" """
            Mask.Diamond -> """polygon points="0,${-y} $x,0 0,$y ${-x},0" """
        }
    }

    fun shape(l:Layer,id:Int,path:String?,iw:Int=0,ih:Int=0,png:(OutputStream)->Unit={}) = with(l) {
        val sx=scale*stretchX*(if (flipX) -1 else 1)
        val sy=scale*stretchY*(if (flipY) -1 else 1)
        xml("""<g transform="translate($x $y) rotate($angle) matrix($sx ${sx*shearY} ${sy*shear} $sy 0 0)" opacity="$fillOpacity">""")
        val geometry=geometry(path)
        val end=gradient
        if (photo!=null) {
            require(iw>0 && ih>0)
            val frame=fillFrame(iw,ih)
            val w=iw*frame.factor
            val h=ih*frame.factor
            val placement="rotate($fillAngle) translate(${-w/2+frame.travelX*offsetX} ${-h/2+frame.travelY*offsetY})"
            if (repeatFill || fillZoom<1f) {
                xml("""<defs><pattern id="p$id" patternUnits="userSpaceOnUse" width="$w" height="$h" patternTransform="$placement">""")
                image(w,h,png=png)
                xml("""</pattern></defs><$geometry fill="url(#p$id)"/>""")
            } else {
                xml("""<defs><clipPath id="c$id"><$geometry/></clipPath></defs><g clip-path="url(#c$id)">""")
                image(w,h,"""transform="$placement"""",png)
                xml("</g>")
            }
        } else if (end!=null) {
            val kind=if (radial) "radialGradient" else "linearGradient"
            val a=Math.toRadians(gradientAngle.toDouble())
            val u=cos(a)
            val v=sin(a)
            val extent=(width*abs(u)+height*abs(v))/2
            val coords=if (radial) """cx="0" cy="0" r="${max(width,height)/2}" """
                else """x1="${-u*extent}" y1="${-v*extent}" x2="${u*extent}" y2="${v*extent}" """
            xml("""<defs><$kind id="g$id" gradientUnits="userSpaceOnUse" $coords>""")
            for ((index,ink) in listOf(color,end).withIndex())
                xml("""<stop offset="$index" stop-color="${ink.hex()}" stop-opacity="${ink.alpha()}"/>""")
            xml("""</$kind></defs><$geometry fill="url(#g$id)"/>""")
        } else xml("""<$geometry fill="${color.hex()}" fill-opacity="${color.alpha()}"/>""")
        xml("</g>")
    }
    fun group(opacity:Float,content:()->Unit) {
        xml("""<g opacity="$opacity">""")
        content()
        xml("</g>")
    }
}
