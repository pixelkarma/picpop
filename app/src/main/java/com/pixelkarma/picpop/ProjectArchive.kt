package com.pixelkarma.picpop

import java.io.*
import java.util.zip.*

internal val History.documents get() = listOf(current)+past+future
internal fun History.references(): List<String> = buildSet {
    for (doc in documents) for (layer in doc.layers) {
        layer.artwork?.takeIf { it.isCustomShape() }?.let { add(it) }
        layer.photo?.let { add(it) }
        layer.originalPhoto?.let { add(it) }
        if (layer.font.isFontFile()) add(layer.font)
    }
}.sorted()

internal fun String.isFontFile()=startsWith("google-") || startsWith("font-")

internal fun History.relink(keys: Map<String,String>):History {
    fun remap(doc: Document)=doc.copy(layers=doc.layers.map { layer ->
        layer.copy(photo=layer.photo?.let(keys::getValue),originalPhoto=layer.originalPhoto?.let(keys::getValue),
            font=if(layer.font.isFontFile()) keys.getValue(layer.font) else layer.font)
    })
    return copy(remap(current),past.map(::remap),future.map(::remap))
}

// Version 1 stores the history first, then one numbered file per sorted unique reference.
// Neither archive paths nor filenames from a different device become destination paths.
internal object ProjectArchive {
    private const val header="picpop-1/document.json"
    private const val maxBytes=512L*1024*1024
    private const val maxJson=24L*1024*1024
    fun write(output:OutputStream,document:File,keys:List<String>,open:(String)->InputStream) {
        require(document.length()<=maxJson && keys.size<=2048)
        ZipOutputStream(output.buffered()).use { zip ->
            var remaining=maxBytes
            fun add(name:String,source:InputStream) {
                source.use {
                    zip.putNextEntry(ZipEntry(name))
                    remaining-=it.copyTo(zip)
                    require(remaining>=0) {"Project is over 512 MB"}
                    zip.closeEntry()
                }
            }
            add(header,document.inputStream())
            keys.forEachIndexed { i,k -> add("assets/$i",open(k)) }
        }
    }

    fun read(input:InputStream,stage:File,keys:(File)->List<String>):Map<String,File> {
        ZipInputStream(input.buffered()).use { zip ->
            var remaining=maxBytes
            val buffer=ByteArray(32768)
            fun extract(name:String,file:File,limit:Long) {
                require(zip.nextEntry?.name==name) { "Invalid or incomplete PicPop project" }
                var bytes=0L
                file.outputStream().use { out ->
                    while(true) {
                        val n=zip.read(buffer)
                        if (n<0) break
                        remaining-=n
                        bytes+=n
                        require(remaining>=0 && bytes<=limit) {"Project exceeds size limits"}
                        out.write(buffer,0,n)
                    }
                }
                require(bytes>0)
            }
            val doc=File(stage,"project")
            extract(header,doc,maxJson)
            val refs=keys(doc)
            require(refs.size<=2048)
            val files=refs.mapIndexed { i,key ->
                val file=File(stage,"asset-$i")
                extract("assets/$i",file,if (key.isCustomShape()) 1024L*1024 else if (key.isFontFile()) 32L*1024*1024 else maxBytes)
                key to file
            }.toMap()
            require(zip.nextEntry==null)
            return files
        }
    }
}
