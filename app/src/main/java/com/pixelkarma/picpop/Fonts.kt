package com.pixelkarma.picpop

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.FontVariationAxis
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import java.io.File
import java.security.MessageDigest

object Fonts {
    private lateinit var directory: File
    private val cache = LruCache<String,Typeface>(20)
    private lateinit var previews: File
    private val previewCache=LruCache<String,Typeface>(10)
    private val locks=Array(20) { Any() }
    private val defaults = listOf("sans-serif","serif","monospace","cursive","sans-serif-condensed","sans-serif-black",
        "sans-serif-light","sans-serif-medium","sans-serif-thin","sans-serif-condensed-medium",
        "serif-monospace","casual","sans-serif-smallcaps")

    fun load(context: Context) {
        previews=File(context.cacheDir,"font-previews").apply { mkdirs() }
        directory = File(context.filesDir,"fonts").apply { mkdirs() }
    }
    fun installed() = directory.list().orEmpty().filter { it.startsWith("font-") || it.startsWith("google-") }
    fun installedBytes()=installed().sumOf { File(directory,it).length() }
    fun names() = (defaults + installed()).sortedBy { label(it).lowercase() }
    fun label(key: String) = if (key.startsWith("font-") || key.startsWith("google-")) key.substringAfter('_') else key
    private val metadata=LruCache<String,FontInfo>(512)
    private data class Instance(val key:String,val values:Map<String,Float>)
    private val variants=LruCache<Instance,Typeface>(24)

    internal fun info(key:String):FontInfo {
        if (!key.isFontFile()) return FontInfo(category=when {
            key=="monospace" || key=="serif-monospace" -> "monospace"
            key=="cursive" -> "handwriting"
            key=="casual" -> "display"
            key=="serif" -> "serif"
            else -> "sans serif"
        })
        return metadata.get(key) ?: readFontInfo(File(directory,key)).also { metadata.put(key,it) }
    }

    fun face(key:String,style:Int=0,values:Map<String,Float> = emptyMap()):Typeface {
        if (!key.isFontFile()) return Typeface.create(key,style)
        val file=File(directory,key)
        val base=cache.get(key) ?: Typeface.createFromFile(file).also { cache.put(key,it) }
        val face=if (values.isEmpty()) base else {
            val instance=Instance(key,values)
            variants.get(instance) ?: run {
                val axes=info(key).coordinates(values).map { (tag,v) -> FontVariationAxis(tag,v) }
                val result=if (axes.isEmpty()) base else Typeface.Builder(file)
                    .setFontVariationSettings(axes.toTypedArray()).build() ?: base
                variants.put(instance,result)
                result
            }
        }
        return if (style==Typeface.NORMAL) face else Typeface.create(face,style)
    }

    private fun lock(key: String) = locks[(key.hashCode() and Int.MAX_VALUE)%locks.size]

    fun preview(family: Family): Typeface = synchronized(lock(family.key)) {
        val key=family.key
        if (File(directory,key).exists()) return face(key)
        val file=File(previews,key)
        if (file.exists()) previewCache.get(key)?.let { return it }
        if (!file.exists()) {
            val temp=File.createTempFile("fetch",".tmp",previews)
            try {
                FontCatalog.fetch(family,temp)
                if (Typeface.Builder(temp).build()==null) throw java.io.IOException("Android could not read the downloaded font file.")
                check(temp.renameTo(file))
            } finally { temp.delete() }
        }
        val result=requireNotNull(Typeface.Builder(file).build())
        previewCache.put(key,result)
        var total=0L
        previews.listFiles().orEmpty().filter { it.name.startsWith("google-") }
            .sortedByDescending { it.lastModified() }.forEach {
                total+=it.length()
                if (total>48L*1024*1024 && it!=file) it.delete()
            }
        result
    }

    fun download(family: Family) = synchronized(lock(family.key)) {
        val key=family.key
        val target=File(directory,key)
        if (target.exists()) return@synchronized key
        val face=preview(family)
        val temp=File.createTempFile("save",".tmp",directory)
        try {
            File(previews,key).copyTo(temp,overwrite=true)
            check(temp.renameTo(target))
            cache.put(key,face)
            key
        } finally { temp.delete() }
    }

    fun remove(context: Context, key: String): Boolean {
        require(key in installed())
        val used=context.filesDir.listFiles().orEmpty().filter { it.extension=="json" }.any { file ->
            val history=file.restore()
            (history.past+history.current+history.future).any { doc -> doc.layers.any { it.font==key } }
        }
        if (used) return false
        cache.remove(key)
        metadata.remove(key)
        variants.evictAll()
        return File(directory,key).delete()
    }

    fun install(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        val name = resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "Imported"
        val label = name.substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9 _-]"),"").take(60)
        val digest = MessageDigest.getInstance("SHA-256")
        val temp = File.createTempFile("import",".tmp",directory)
        try {
            requireNotNull(resolver.openInputStream(uri)).use { input ->
                temp.outputStream().use { output ->
                    val buf=ByteArray(8192)
                    var total=0
                    while(true) {
                        val count=input.read(buf)
                        if (count<0) break
                        total+=count
                        require(total<=32*1024*1024)
                        digest.update(buf,0,count)
                        output.write(buf,0,count)
                    }
                }
            }
            if (Typeface.Builder(temp).build()==null) throw java.io.IOException("Android could not read the downloaded font file.")
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val prefix="font-${hash}_"
            directory.list()?.firstOrNull { it.startsWith(prefix) }?.let { return it }
            val key=prefix+label.ifBlank { "Imported" }
            check(temp.renameTo(File(directory,key)))
            return key
        } finally { temp.delete() }
    }
}
