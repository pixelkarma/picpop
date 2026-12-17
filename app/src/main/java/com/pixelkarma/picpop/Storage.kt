package com.pixelkarma.picpop

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.util.AtomicFile
import org.json.*
import java.io.File
import java.util.UUID

fun decode(file: File): Bitmap = decodeSource(ImageDecoder.createSource(file))

private fun decodeSource(source:ImageDecoder.Source):Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    val longest = maxOf(info.size.width, info.size.height)
    if (longest > 3072) {
        decoder.setTargetSize((info.size.width*3072/longest).coerceAtLeast(1),
            (info.size.height*3072/longest).coerceAtLeast(1))
    }
}

fun Context.importPhoto(uri: Uri): Pair<String, Bitmap> {
    val f = File(filesDir, UUID.randomUUID().toString())
    try {
        val image=decodeSource(ImageDecoder.createSource(contentResolver,uri))
        f.outputStream().use { image.writeClean(it) }
        return f.name to image
    } catch (e: Exception) {
        f.delete()
        throw e
    }
}

enum class Output(val mime: String, val suffix: String, val format: Bitmap.CompressFormat?) {
    PNG("image/png","png",Bitmap.CompressFormat.PNG),
    JPEG("image/jpeg","jpg",Bitmap.CompressFormat.JPEG),
    SVG("image/svg+xml","svg",null),
    @Suppress("DEPRECATION")
    WebP("image/webp","webp",Bitmap.CompressFormat.WEBP)
}

internal fun Bitmap.writeClean(out:java.io.OutputStream,format:Output=Output.PNG) {
    val encoded=File.createTempFile("picpop-encoded-",null)
    try {
        encoded.outputStream().use { check(compress(requireNotNull(format.format),95,it)) }
        ImagePayload.copy(encoded,out)
    } finally { encoded.delete() }
}

fun File.previewFile() = File(parentFile,"$nameWithoutExtension.preview")

fun Context.updatePreview(id: String, doc: Document, images: Map<String,Bitmap>) {
    val scale = 288f/maxOf(doc.width,doc.height)
    val bitmap = Bitmap.createBitmap((doc.width*scale).toInt().coerceAtLeast(1),
        (doc.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
    try {
        Canvas(bitmap).apply { scale(scale,scale); composite(doc,images,renderLimit=288) }
        val file=AtomicFile(File(filesDir,"$id.preview"))
        val output=file.startWrite()
        try {
            bitmap.writeClean(output)
            file.finishWrite(output)
        } catch (error:Exception) {
            file.failWrite(output)
            throw error
        }
    } finally { bitmap.recycle() }
}

fun Context.exportImage(uri: Uri, doc: Document, images: Map<String, Bitmap>, output: Output) {
    requireNotNull(contentResolver.openOutputStream(uri,"wt")).use { writeImage(it,doc,images,output) }
}

internal fun writeImage(stream:java.io.OutputStream,doc:Document,images:Map<String,Bitmap>,output:Output) {
    if (output==Output.SVG) return writeSvg(stream,doc,images)
    val bitmap = Bitmap.createBitmap(doc.width,doc.height,Bitmap.Config.ARGB_8888)
    try {
        if (output==Output.JPEG) bitmap.eraseColor(Color.WHITE)
        Canvas(bitmap).composite(doc,images)
        bitmap.writeClean(stream,output)
    } finally { bitmap.recycle() }
}

private fun Layer.json() = JSONObject().apply {
    put("name",name); put("kind",kind.name); put("id",id); put("x",x); put("y",y)
    put("width",width); put("height",height); put("color",color)
    put("photo",photo); put("mask",mask.name); put("text",text)
    if (fontAxes.isNotEmpty()) put("fontAxes",JSONObject(fontAxes))
    put("size",size); put("font",font); put("arc",arc); put("wave",wave)
    put("stretchX",stretchX); put("stretchY",stretchY)
    put("skew",skew); put("skewY",skewY); put("flipX",flipX); put("flipY",flipY)
    put("angle",angle); put("scale",scale)
    if (savedStroke>0f) put("savedStroke",savedStroke)
    if (savedShadow>0f) put("savedShadow",savedShadow)
    if (savedGlow>0f) put("savedGlow",savedGlow)
    put("strokeSide",strokeSide.name)
    put("originalPhoto",originalPhoto)
    put("strokeAlpha",strokeAlpha)
    put("shadowX",shadowX)
    put("shadowY",shadowY)
    put("shadowSpread",shadowSpread)
    put("shadowColor",shadowColor)
    put("shadowAlpha",shadowAlpha)
    put("glow",glow)
    put("glowSpread",glowSpread)
    put("glowColor",glowColor)
    put("glowAlpha",glowAlpha)
    put("stroke",stroke); put("shadow",shadow)
    put("artwork",artwork)
    put("opacity",opacity)
    put("fillOpacity",fillOpacity); put("blend",blend.name)
    put("ditherGlobal",ditherGlobal); put("ditherColor",ditherColor.name)
    put("ditherDark",ditherDark); put("ditherLight",ditherLight)
    put("dither",dither.name); put("ditherMatrix",ditherMatrix)
    put("ditherSize",ditherSize); put("ditherWeight",ditherWeight)
    put("strokeColor",strokeColor)
    put("gradient",gradient)
    put("gradientAngle",gradientAngle)
    put("radial",radial)
    put("fillAngle",fillAngle)
    put("repeatFill",repeatFill)
    put("fillZoom",fillZoom)
    put("offsetX",offsetX)
    put("offsetY",offsetY)
    put("brightness",brightness)
    put("contrast",contrast)
    put("saturation",saturation)
    put("backdrop",backdrop)
    put("lineHeight",lineHeight)
    put("letterSpacing",letterSpacing)
    put("visible",visible); put("locked",locked)
    put("runs",JSONArray().apply {
        for (r in runs) put(JSONArray().put(r.start).put(r.end).put(r.flags).put(r.color ?: JSONObject.NULL))
    })
}

private fun JSONObject.layer(): Layer {
    fun number(key: String) = getDouble(key).toFloat()
    fun optional(key: String, default: Double) = optDouble(key,default).toFloat()
    fun ink(key: String) = if (isNull(key)) null else getInt(key)
    val styles = getJSONArray("runs")
    val axes=optJSONObject("fontAxes")?.let { data ->
        require(data.length()<=128)
        data.keys().asSequence().filter { it.length==4 }.associateWith {
            data.getDouble(it).toFloat().also { value -> require(value.isFinite()) }
        }
    }.orEmpty()
    return Layer(Kind.valueOf(getString("kind")),number("x"),number("y"),number("width"),number("height"),
        id=getString("id"), name=optString("name").ifBlank { null }, color=getInt("color"), photo=optString("photo").ifEmpty { null },
        mask=Mask.valueOf(getString("mask")), text=getString("text"),
        runs=List(styles.length()) { i ->
            val r = styles.getJSONArray(i)
            Run(r.getInt(0),r.getInt(1),r.getInt(2),if (r.isNull(3)) null else r.getInt(3))
        }, size=number("size"), font=getString("font"), arc=number("arc"),wave=optBoolean("wave"),
        fontAxes=axes,stretchX=optional("stretchX",1.0),stretchY=optional("stretchY",1.0),
        skew=optional("skew",0.0),skewY=optional("skewY",0.0),flipX=optBoolean("flipX"),flipY=optBoolean("flipY"),
        angle=number("angle"), scale=number("scale"), stroke=number("stroke"), shadow=number("shadow"),
        originalPhoto=optString("originalPhoto").ifEmpty { null },
        savedStroke=optional("savedStroke",0.0).coerceIn(0f,1024f),
        savedShadow=optional("savedShadow",0.0).coerceIn(0f,1024f),
        savedGlow=optional("savedGlow",0.0).coerceIn(0f,1024f),
        strokeSide=StrokeSide.valueOf(optString("strokeSide",if(getString("kind")=="Shape") "Center" else "Outside")),
        strokeAlpha=optional("strokeAlpha",1.0),shadowX=optional("shadowX",0.0),
        shadowY=if(isNull("shadowY")) null else number("shadowY"),shadowSpread=optional("shadowSpread",0.0),
        shadowColor=optInt("shadowColor",Color.BLACK),shadowAlpha=optional("shadowAlpha",.6),
        glow=optional("glow",0.0),glowSpread=optional("glowSpread",0.0),glowColor=optInt("glowColor",Color.WHITE),
        glowAlpha=optional("glowAlpha",.85),
        artwork=optString("artwork").ifEmpty { null },opacity=optional("opacity",1.0),
        fillOpacity=optional("fillOpacity",1.0).coerceIn(0f,1f),
        blend=LayerBlend.valueOf(optString("blend","Normal")),
        ditherGlobal=optBoolean("ditherGlobal",true),
        ditherColor=DitherColor.valueOf(optString("ditherColor","Mono")),
        ditherDark=optInt("ditherDark",0xff142850.toInt()),ditherLight=optInt("ditherLight",0xffffcf75.toInt()),
        dither=Dither.valueOf(optString("dither","Off")),
        ditherMatrix=optInt("ditherMatrix",8).takeIf { it in matrixSizes } ?: 8,
        ditherSize=optional("ditherSize",2.0).coerceIn(1f,32f),
        ditherWeight=optional("ditherWeight",0.0).coerceIn(-1f,1f),
        strokeColor=optInt("strokeColor",-1),gradient=ink("gradient"),gradientAngle=optional("gradientAngle",90.0),
        fillAngle=optional("fillAngle",0.0),
        repeatFill=optBoolean("repeatFill",optString("photo").startsWith("textures/")),
        radial=optBoolean("radial"),fillZoom=optional("fillZoom",1.0),
        offsetX=optional("offsetX",0.0),offsetY=optional("offsetY",0.0),
        brightness=optional("brightness",0.0),contrast=optional("contrast",1.0),saturation=optional("saturation",1.0),
        backdrop=ink("backdrop"),lineHeight=optional("lineHeight",1.0),
        letterSpacing=optional("letterSpacing",0.0).coerceIn(-.08f,.50f),
        visible=getBoolean("visible"), locked=getBoolean("locked"))
}

private fun Document.json() = JSONObject().put("version",1).put("width",width).put("height",height)
    .put("shadowAngle",shadowAngle).put("background",background).put("layers",JSONArray(layers.map { it.json() }))

internal fun History.projectJson() = current.json().put("projectName",projectName)
    .put("past",JSONArray(past.map { it.json() }))
    .put("future",JSONArray(future.map { it.json() }))

fun Context.save(id: String, history: History) {
    val json = history.projectJson()
    val f = AtomicFile(File(filesDir,"$id.json"))
    val output = f.startWrite()
    try {
        output.write(json.toString().toByteArray())
        f.finishWrite(output)
    } catch (e: Exception) {
        f.failWrite(output)
        throw e
    }
}

internal fun File.projectTitle():String {
    val json=JSONObject(readText())
    return json.optString("projectName").ifBlank { json.document().projectTitle(null) }
}

fun File.document() = JSONObject(readText()).document()

fun File.restore(): History {
    val json = JSONObject(readText())
    fun read(key: String): List<Document> {
        val array = json.optJSONArray(key) ?: return emptyList()
        return List(array.length()) { array.getJSONObject(it).document() }
    }
    return History(json.document(),read("past"),read("future"),json.optString("projectName").ifBlank { null })
}

private fun JSONObject.document(): Document {
    val json = this
    require(json.getInt("version")==1)
    val layers = json.getJSONArray("layers")
    return Document(json.getInt("width"),json.getInt("height"),json.getInt("background"),
        List(layers.length()) { layers.getJSONObject(it).layer() },
        if (json.isNull("shadowAngle")) null else json.getDouble("shadowAngle").toFloat())
}
