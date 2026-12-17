package com.pixelkarma.picpop

import java.io.*
import java.net.*
import kotlin.math.abs

data class Family(val name: String, val category: String, val variable:Boolean=false) {
    val slug = name.lowercase().replace(" ","")
    val key = "google-${slug}_$name"
}

fun fontRows(online: Boolean, local: List<String>, remote: List<Family>): List<Pair<String,Family?>> =
    if (online) remote.map { it.key to it } else local.map { it to null }

private data class FontFile(val name: String, val weight: Int, val italic: Boolean)

// Choose a real face from the family's manifest, including single-weight and italic-only families.
fun primaryFile(metadata: String): String {
    val files = Regex("""(?s)\bfonts\s*\{([^{}]*)\}""").findAll(metadata).mapNotNull { entry ->
        val body=entry.groupValues[1]
        val name=Regex("filename:\\s*\"([^\"/]+\\.[to]tf)\"").find(body)?.groupValues?.get(1) ?: return@mapNotNull null
        val weight=Regex("""weight:\s*(\d+)""").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 400
        FontFile(name,weight,body.contains("style: \"italic\""))
    }
    return files.minByOrNull { abs(it.weight-400) + (if (it.italic) 1000 else 0) + (if ('[' in it.name) 0 else 2000) }?.name
        ?: throw IOException("No supported typeface in this family")
}

object FontCatalog {
    private const val base = "https://raw.githubusercontent.com/google/fonts/main"
    private const val mirror = "https://cdn.jsdelivr.net/gh/google/fonts@main"
    private fun read(address: String, limit: Int, output: OutputStream) {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout=8000
            connection.readTimeout=15000
            connection.instanceFollowRedirects=true
            connection.setRequestProperty("User-Agent","PicPop-Android/0.4")
            if (connection.responseCode==404) throw FileNotFoundException()
            if (connection.responseCode!=200) throw IOException("Font service returned ${connection.responseCode}")
            connection.inputStream.use { input ->
                val data=ByteArray(16384)
                var count=0
                while (true) {
                    val size=input.read(data)
                    if (size<0) break
                    count+=size
                    if (count>limit) throw IOException("Font exceeds size limit")
                    output.write(data,0,size)
                }
                if (count==0) throw IOException("Empty download")
            }
        } finally { connection.disconnect() }
    }

    fun fetch(family: Family, destination: File) {
        try {
            fetchFrom(base,family,destination)
        } catch (first: IOException) {
            if (first is javax.net.ssl.SSLException || first.message?.contains("EACCES")==true) throw first
            try { fetchFrom(mirror,family,destination) }
            catch (second: IOException) { second.addSuppressed(first); throw second }
        }
    }

    private fun fetchFrom(base: String, family: Family, destination: File) {
        require(family.slug.matches(Regex("[a-z0-9]+")))
        for (license in listOf("ofl","apache","ufl")) {
            val path="$base/$license/${family.slug}"
            val metadata=ByteArrayOutputStream()
            try { read("$path/METADATA.pb",512*1024,metadata) }
            catch (_: FileNotFoundException) { continue }
            val file=primaryFile(metadata.toString("UTF-8"))
            val encoded=URLEncoder.encode(file,"UTF-8").replace("+","%20")
            destination.outputStream().use { read("$path/$encoded",32*1024*1024,it) }
            return
        }
        throw IOException("Font is no longer in the catalog")
    }
}

internal fun matchesCategory(filter:String,category:String?,variable:Boolean,downloaded:Boolean) =
    when(filter) {
        "All" -> true
        "Variable" -> variable
        "Downloaded" -> downloaded
        else -> category.equals(filter,true)
    }
