package com.pixelkarma.picpop

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

internal data class FontAxis(val tag:String,val label:String,val min:Float,val default:Float,val max:Float) {
    val spacing get() = tag in setOf("wdth","XTRA","SPAC","TRAK","KERN","MONO","YTAS","YTDE","YTLC","YTUC","YTFI") ||
        listOf("spacing","tracking","width","kerning").any { label.contains(it,true) }
}

internal data class FontPreset(val name:String,val values:Map<String,Float>)
internal data class FontInfo(val axes:List<FontAxis> = emptyList(),val presets:List<FontPreset> = emptyList(),
                             val category:String?=null) {
    val variable get()=axes.isNotEmpty()

    fun coordinates(values:Map<String,Float>):Map<String,Float> = buildMap {
        for (axis in axes) {
            val value=values[axis.tag]?.takeIf { it.isFinite() }?.coerceIn(axis.min,axis.max) ?: continue
            if (value!=axis.default) put(axis.tag,value)
        }
    }
}

private fun ByteBuffer.u16(at:Int)=getShort(at).toInt() and 65535
private fun ByteBuffer.fixed(at:Int)=getInt(at)/65536f
private fun ByteBuffer.tag(at:Int)=String(array(),at,4,Charsets.US_ASCII)

private fun ByteBuffer.names():Map<Int,String> {
    val strings=u16(4)
    val names=mutableMapOf<Int,String>()
    for (i in 0 until u16(2)) {
        val at=6+12*i
        if (at+12>limit()) break
        val platform=u16(at)
        if (platform!=3 && platform!=0) continue
        val id=u16(at+6)
        val size=u16(at+8)
        val pos=strings+u16(at+10)
        if (size !in 2..512 || pos+size>limit()) continue
        if (id !in names || u16(at+4)==0x409) {
            val label=String(array(),pos,size,Charsets.UTF_16BE).trim()
            if (label.isNotEmpty()) names[id]=label
        }
    }
    return names
}

// The font's fvar directory is authoritative, including nonstandard axes.
// Read only the required SFNT tables, never the glyph data.
internal fun readFontInfo(file:File):FontInfo = runCatching {
    RandomAccessFile(file,"r").use { input ->
        if (input.readInt()==0x74746366) {
            input.seek(12)
            input.seek(input.readInt().toLong()+4)
        }
        val count=input.readUnsignedShort()
        require(count in 1..512)
        input.skipBytes(6)
        val tables=mutableMapOf<String,Pair<Int,Int>>()
        repeat(count) {
            val tag=String(ByteArray(4).also { input.readFully(it) },Charsets.US_ASCII)
            input.readInt()
            tables[tag]=input.readInt() to input.readInt()
        }
        fun table(tag:String):ByteBuffer? {
            val (pos,size)=tables[tag] ?: return null
            if (pos<0 || size !in 1..4194304 || pos.toLong()+size>input.length()) return null
            input.seek(pos.toLong())
            return ByteBuffer.wrap(ByteArray(size).also { input.readFully(it) })
        }
        val post=table("post")
        val os=table("OS/2")?.takeIf { it.limit()>=42 }
        val category=when {
            post!=null && post.limit()>=16 && post.getInt(12)!=0 -> "monospace"
            os==null -> null
            os.get(32).toInt()==3 || os.get(30).toInt()==10 -> "handwriting"
            os.get(32).toInt()==4 || os.get(30).toInt()==9 -> "display"
            os.get(30).toInt()==8 -> "sans serif"
            os.get(30).toInt() in 1..7 -> "serif"
            os.get(32).toInt()==2 && os.get(35).toInt()==9 -> "monospace"
            os.get(32).toInt()==2 && os.get(33).toInt() in 11..15 -> "sans serif"
            os.get(32).toInt()==2 && os.get(33).toInt() in 2..10 -> "serif"
            else -> null
        }
        val f=table("fvar") ?: return@use FontInfo(category=category)
        val labels=table("name")?.names().orEmpty()
        require(f.u16(0)==1)
        val offset=f.u16(4)
        val n=f.u16(8)
        val stride=f.u16(10)
        val instances=f.u16(12)
        val record=f.u16(14)
        require(offset>=16 && n in 1..128 && stride>=20 && offset+n*stride<=f.limit())
        val axes=List(n) { i ->
            val at=offset+i*stride
            val tag=f.tag(at)
            val low=f.fixed(at+4)
            val normal=f.fixed(at+8)
            val high=f.fixed(at+12)
            require(tag.all { it in ' '..'~' } && normal in low..high)
            val name=labels[f.u16(at+18)] ?: when(tag) {
                "wght" -> "Weight"
                "wdth" -> "Width"
                "opsz" -> "Optical size"
                "ital" -> "Italic"
                "slnt" -> "Slant"
                "GRAD" -> "Grade"
                else -> tag
            }
            FontAxis(tag,name,low,normal,high)
        }
        val info=FontInfo(axes.filter { it.min<it.max },category=category)
        val start=offset+n*stride
        if (record<4+4*n || instances>4096 || start+instances*record>f.limit()) return@use info
        info.copy(presets=(0 until instances).mapNotNull { i ->
            val at=start+i*record
            val label=labels[f.u16(at)] ?: return@mapNotNull null
            val values=axes.mapIndexed { j,axis -> axis.tag to f.fixed(at+4+4*j) }.toMap()
            FontPreset(label,info.coordinates(values))
        }.distinctBy { it.values })
    }
}.getOrDefault(FontInfo())
