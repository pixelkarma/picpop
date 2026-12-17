package com.pixelkarma.picpop

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.PathParser
import androidx.graphics.path.PathIterator
import androidx.graphics.path.PathSegment.Type
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.security.MessageDigest
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import kotlin.math.tan

internal const val MY_SHAPES="My shapes"
private const val LIMIT=1024*1024
private val customKey=Regex("shapes/[a-f0-9]{64}\\.path")
internal fun String.isCustomShape()=customKey.matches(this)
internal fun shapeKey(data:String):String {
    val hash=MessageDigest.getInstance("SHA-256").digest(data.toByteArray()).joinToString("") { "%02x".format(it) }
    return "shapes/$hash.path"
}

// Only store normalized geometry. Never retain the original XML or its external references.
internal fun customShape(data:String):Silhouette {
    require(data.length<=LIMIT && data.startsWith("M"))
    val commands=Regex("""([MLQCZ])([^MLQCZ]*)""")
    for (m in commands.findAll(data)) {
        val count=when(m.groupValues[1]) { "Z"->0; "Q"->4; "C"->6; else->2 }
        val args=m.groupValues[2].trim().let { if(it.isEmpty()) emptyList() else it.split(' ') }
        require(args.size==count && args.all { it.toFloat() in -1f..101f && it.all { ch->ch in "0123456789.-E" } })
    }
    return Silhouette(shapeKey(data),MY_SHAPES,data).also { require(it.hasArea) }
}

internal fun File.readShape():Silhouette {
    require(length() in 1L..LIMIT.toLong())
    return customShape(readText())
}

internal fun File.saveShape(shape:Silhouette) {
    val dest=File(this,shape.id)
    if (dest.exists()) return
    dest.parentFile!!.mkdirs()
    val temp=File.createTempFile("shape",".tmp",dest.parentFile)
    try {
        temp.writeText(shape.data)
        check(temp.renameTo(dest))
    } finally { temp.delete() }
}

private val number=Regex("""[-+]?(?:\d*\.\d+|\d+\.?\d*)(?:[eE][-+]?\d+)?""")
private fun numbers(s:String)=number.findAll(s).map { it.value.toFloat().also { n->require(n in -1e7f..1e7f) } }.toList()
private fun Matrix.applySvg(transform:String) {
    val operations=Regex("""([a-zA-Z]+)\s*\(([^()]*)\)""")
    for (op in operations.findAll(transform)) {
        val a=numbers(op.groupValues[2])
        fun slope(n:Float)=tan(Math.toRadians(n.toDouble())).toFloat()
        when(op.groupValues[1]) {
            "translate" -> preTranslate(a[0],a.getOrElse(1){0f})
            "scale" -> preScale(a[0],a.getOrElse(1){a[0]})
            "rotate" -> if(a.size==1) preRotate(a[0]) else preRotate(a[0],a[1],a[2])
            "skewX" -> preSkew(slope(a[0]),0f)
            "skewY" -> preSkew(0f,slope(a[0]))
            "matrix" -> preConcat(Matrix().apply { setValues(floatArrayOf(a[0],a[2],a[4],a[1],a[3],a[5],0f,0f,1f)) })
            else -> error("Unsupported transform")
        }
    }
}

private fun geometry(tag:String,a:Map<String,String>):Path {
    fun n(key:String,default:Float=0f)=a[key]?.removeSuffix("px")?.toFloat() ?: default
    return Path().apply {
        when(tag) {
            "path" -> {
                val d=a.getValue("d")
                require(d.length<=250000 && d.firstOrNull{!it.isWhitespace()} in listOf('m','M'))
                set(requireNotNull(PathParser.createPathFromPathData(d)))
            }
            "rect" -> {
                val x=n("x"); val y=n("y")
                addRoundRect(x,y,x+n("width"),y+n("height"),n("rx",n("ry")),n("ry",n("rx")),Path.Direction.CW)
            }
            "ellipse","circle" -> {
                val x=n("cx"); val y=n("cy")
                val w=n("rx",n("r")); val h=n("ry",n("r"))
                addOval(x-w,y-h,x+w,y+h,Path.Direction.CW)
            }
            "line" -> { moveTo(n("x1"),n("y1")); lineTo(n("x2"),n("y2")) }
            "polygon","polyline" -> {
                val p=numbers(a.getValue("points"))
                moveTo(p[0],p[1])
                for (i in 2 until p.size step 2) lineTo(p[i],p[i+1])
                if (tag=="polygon") close()
            }
        }
        if (a["fill-rule"]=="evenodd") fillType=Path.FillType.EVEN_ODD
    }
}

internal fun readSvg(input:InputStream,element:(String,Map<String,String>,List<String>)->Unit) {
    val bytes=java.io.ByteArrayOutputStream()
    val buffer=ByteArray(8192)
    while(true) {
        val n=input.read(buffer)
        if(n<0) break
        require(bytes.size()+n<=LIMIT) { "SVG must be under 1 MB." }
        bytes.write(buffer,0,n)
    }
    val xml=bytes.toString("UTF-8").removePrefix("\uFEFF")
    require("<!DOCTYPE" !in xml && "<!ENTITY" !in xml && '\u0000' !in xml)
    data class Frame(val styles:Map<String,String>,val transforms:List<String>,val skip:Boolean)
    val stack=mutableListOf<Frame>()
    val inherited=setOf("fill","fill-opacity","fill-rule","stroke","stroke-opacity","stroke-width","stroke-linecap","stroke-linejoin","visibility")
    var total=0
    SAXParserFactory.newInstance().apply { isNamespaceAware=true }.newSAXParser().parse(InputSource(StringReader(xml)),object:DefaultHandler() {
        override fun resolveEntity(publicId:String?,systemId:String?):InputSource=error("External reference")
        override fun startElement(uri:String,localName:String,qName:String,attributes:Attributes) {
            require(++total<=4096 && stack.size<64)
            if (stack.isEmpty()) require(localName=="svg")
            val parent=stack.lastOrNull()
            val a=parent?.styles.orEmpty().toMutableMap()
            for(i in 0 until attributes.length) a[attributes.getLocalName(i)]=attributes.getValue(i).trim()
            a["style"]?.split(';')?.filter { ':' in it }?.forEach { a[it.substringBefore(':').trim()]=it.substringAfter(':').trim() }
            val skip=parent?.skip==true || localName in setOf("defs","clipPath","mask","metadata","symbol","pattern","marker") ||
                a["display"]=="none" || a["opacity"]?.toFloatOrNull()==0f
            val transforms=parent?.transforms.orEmpty()+listOfNotNull(a["transform"])
            stack.add(Frame(a.filterKeys { it in inherited },transforms,skip))
            if(!skip && a["visibility"]!="hidden" && localName in setOf("path","rect","circle","ellipse","polygon","polyline","line"))
                element(localName,a,transforms)
        }
        override fun endElement(uri:String,localName:String,qName:String) { stack.removeAt(stack.lastIndex) }
    })
}

internal fun importSvg(input:InputStream):Silhouette {
    val merged=Path()
    var count=0
    readSvg(input) { tag,a,transforms ->
        require(++count<=512)
        val path=geometry(tag,a)
        val matrix=Matrix().apply { transforms.forEach { applySvg(it) } }
        fun include(part:Path) {
            part.transform(matrix)
            val box=RectF()
            part.computeBounds(box,true)
            require(listOf(box.left,box.top,box.right,box.bottom).all { it in -1e8f..1e8f })
            check(merged.op(part,Path.Op.UNION))
        }
        if (a["stroke"] !in listOf(null,"none","transparent") && a["stroke-opacity"]?.toFloatOrNull()!=0f) {
            val paint=Paint().apply {
                style=Paint.Style.STROKE
                strokeWidth=a["stroke-width"]?.removeSuffix("px")?.toFloat() ?: 1f
                strokeCap=when(a["stroke-linecap"]) { "round"->Paint.Cap.ROUND; "square"->Paint.Cap.SQUARE; else->Paint.Cap.BUTT }
                strokeJoin=when(a["stroke-linejoin"]) { "round"->Paint.Join.ROUND; "bevel"->Paint.Join.BEVEL; else->Paint.Join.MITER }
            }
            if(paint.strokeWidth>0f) include(Path().also { paint.getFillPath(path,it) })
        }
        if (a["fill"] !in listOf("none","transparent") && a["fill-opacity"]?.toFloatOrNull()!=0f) include(path)
    }
    val bounds=RectF()
    merged.computeBounds(bounds,true)
    require(!bounds.isEmpty)
    merged.transform(Matrix().apply { setRectToRect(bounds,RectF(0f,0f,100f,100f),Matrix.ScaleToFit.CENTER) })
    val data=buildString {
        val iterator=PathIterator(merged,tolerance=.01f)
        while(iterator.hasNext()) {
            val s=iterator.next()
            val cmd=when(s.type) {
                Type.Move->'M'; Type.Line->'L'; Type.Quadratic->'Q'; Type.Cubic->'C'; Type.Close->'Z'
                Type.Done->break
                Type.Conic->error("Unsupported curve")
            }
            append(cmd)
            for (i in (if(cmd=='M') 0 else 1) until s.points.size) {
                val p=s.points[i]
                append(' ').append(p.x).append(' ').append(p.y)
            }
            require(length<=LIMIT)
        }
    }
    return customShape(data)
}
