package com.pixelkarma.picpop

import java.io.File

internal data class ProjectSizes(
    val projects:Map<String,Long>,
    val folders:Map<String,Long>,
    val total:Long
)

internal fun Long.asMegabytes():String = if (this in 1..9999) "<0.01 MB"
    else "%.2f MB".format(this/1_000_000.0)

// Only the list of asset keys is cached. Recheck file sizes on each Home visit.
internal class ProjectSizeIndex {
    private data class Entry(val stamp:Long,val length:Long,val keys:List<String>)
    private val cache=mutableMapOf<File,Entry>()

    @Synchronized
    fun measure(files:List<File>,locations:Map<String,String>,
                references:(File)->List<String> = { it.restore().references() }):ProjectSizes {
        cache.keys.retainAll(files.toSet())
        val lengths=mutableMapOf<File,Long>()
        val folders=mutableMapOf<String,MutableSet<File>>()
        val sizes=files.associate { file ->
            val stamp=file.lastModified()
            val length=file.length()
            val entry=cache[file]?.takeIf { it.stamp==stamp && it.length==length }
                ?: Entry(stamp,length,runCatching { references(file) }.getOrDefault(emptyList()))
                    .also { cache[file]=it }
            val parts=mutableSetOf(file)
            for (key in entry.keys) {
                if (key.startsWith("textures/")) continue // Bundled with the application.
                parts.add(File(file.parentFile,if (key.isFontFile()) "fonts/$key" else key))
            }
            val folder=locations[file.name].orEmpty()
            if (folder.isNotEmpty()) folders.getOrPut(folder) { mutableSetOf() }.addAll(parts)
            lengths[file]=length
            file.name to parts.sumOf { part -> lengths.getOrPut(part) { part.length() } }
        }
        return ProjectSizes(sizes,folders.mapValues { (_,parts) -> parts.sumOf { lengths.getValue(it) } },
            lengths.values.sum())
    }
}
