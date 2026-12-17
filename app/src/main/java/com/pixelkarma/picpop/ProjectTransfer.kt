package com.pixelkarma.picpop

import android.content.Context
import android.graphics.Typeface
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.security.MessageDigest

internal fun Context.writeProject(file:File,output:OutputStream) {
    val keys=file.restore().references()
    ProjectArchive.write(output,file,keys) { key ->
        if (key.isCustomShape()) File(filesDir,key).inputStream()
        else if (key.isFontFile()) File(filesDir,"fonts/$key").inputStream()
        else {
            // This also cleans assets imported by older versions, including undo states.
            val temp=File.createTempFile("archive-image-",null,cacheDir)
            try {
                val bitmap=image(key)
                try { temp.outputStream().use { bitmap.writeClean(it) } }
                finally { bitmap.recycle() }
                temp.inputStream()
            } finally { temp.delete() } // Open file descriptor stays readable on Android.
        }
    }
}

private fun History.validateImport() {
    require(documents.size<=31)
    for (d in documents) {
        require(validSize(d.width,d.height) && d.layers.size<=2048)
        require(d.layers.distinctBy { it.id }.size==d.layers.size)
        for (l in d.layers) {
            require(l.artwork==null || l.artwork.isCustomShape() || l.artwork in Artwork.shapes) {"Project needs a newer shape library"}
            require(l.width in .001f..20_000_000f && l.height in .001f..20_000_000f && l.scale in .0001f..100f)
            require(l.size in .001f..8192f && l.text.length<=4000 && l.runs.all { it.start>=0 && it.end in it.start..l.text.length })
            require(l.stretchX in .001f..100f && l.stretchY in .001f..100f && 1-l.shear*l.shearY>.01f)
            require(l.opacity in 0f..1f && l.fillZoom in .01f..10f)
            require(listOf(l.shadow,l.glow,l.stroke,l.shadowSpread,l.glowSpread).all { it in 0f..1024f })
            require(listOf(l.x,l.y,l.angle,l.skew,l.skewY,l.arc,l.offsetX,l.offsetY,l.fillAngle).all { it.isFinite() })
            require(l.strokeAlpha in 0f..1f && l.glowAlpha in 0f..1f && l.shadowAlpha in 0f..1f)
            require(l.lineHeight in .01f..10f && l.arc in -1f..1f)
            require(l.photo?.isCustomShape()!=true && l.originalPhoto?.isCustomShape()!=true)
            require(l.photo?.isFontFile()!=true && l.originalPhoto?.isFontFile()!=true)
        }
    }
}

internal fun Context.readProject(input:java.io.InputStream):File {
    val stage=File(cacheDir,UUID.randomUUID().toString())
    check(stage.mkdir())
    val created=mutableListOf<File>()
    try {
        lateinit var history:History
        val staged=ProjectArchive.read(input,stage) {
            history=it.restore()
            history.validateImport()
            history.references()
        }
        val custom=mutableListOf<Silhouette>()
        val names=staged.mapValues { (key,file) ->
            if(key.isCustomShape()) {
                val shape=file.readShape()
                require(shape.id==key)
                custom.add(shape)
                key
            } else if(key.isFontFile()) {
                require(Typeface.Builder(file).build()!=null) {"Invalid project font"}
                val hash=MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
                val label=Fonts.label(key).filter { it.isLetterOrDigit() || it in " -_" }.take(50)
                "fonts/font-${hash}_${label.ifBlank { "Imported" }}"
            } else {
                val bitmap=decode(file)
                try { file.outputStream().use { bitmap.writeClean(it) } }
                finally { bitmap.recycle() }
                val name=UUID.randomUUID().toString()
                if (key.startsWith("patterns/")) "patterns/$name.png" else name
            }
        }
        for ((key,relative) in names) {
            val dest=File(filesDir,relative)
            if (!dest.exists()) {
                dest.parentFile?.mkdirs()
                created.add(dest)
                staged.getValue(key).copyTo(dest)
            }
        }
        val id=UUID.randomUUID().toString()
        Artwork.register(custom)
        save(id,history.relink(names.mapValues { it.value.removePrefix("fonts/") }))
        return File(filesDir,"$id.json")
    } catch (error:Exception) {
        created.forEach { it.delete() }
        throw error
    } finally { stage.deleteRecursively() }
}
