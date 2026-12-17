package com.pixelkarma.picpop

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID

class Editor(private val app: Application): AndroidViewModel(app) {
    private val prefs=app.getSharedPreferences("editor",0)
    internal var presets by mutableStateOf(readPresets(prefs.getString("canvasPresets",null)))
        private set
    internal fun savePresets(next:List<CanvasPreset>) {
        require(validPresets(next))
        presets=next
        prefs.edit().putString("canvasPresets",encodePresets(next)).apply()
    }
    internal var transparencyGrid by mutableStateOf(prefs.getBoolean("transparencyGrid",false))
        private set
    internal fun setGridVisible(enabled:Boolean) {
        transparencyGrid=enabled
        prefs.edit().putBoolean("transparencyGrid",enabled).apply()
    }
    internal var rotationSnapping by mutableStateOf(prefs.getBoolean("rotationSnapping",true))
        private set
    internal fun toggleRotationSnapping() {
        rotationSnapping=!rotationSnapping
        prefs.edit().putBoolean("rotationSnapping",rotationSnapping).apply()
    }
    internal var tint by mutableStateOf(Tint.entries.find { it.name==prefs.getString("tint",null) } ?: Tint.Blue)
        private set
    internal fun chooseTint(value:Tint) {
        tint=value
        prefs.edit().putString("tint",value.name).apply()
    }
    internal val frames=mutableMapOf<String,EffectFrame>()
    var id by mutableStateOf<String?>(null)
    var history by mutableStateOf(History(Document(1080,1080)))
    var preview by mutableStateOf<Document?>(null)
    val doc get() = preview ?: history.current
    var selected by mutableStateOf<String?>(null)
    val layer get() = doc.layers.find { it.id == selected }
    var images by mutableStateOf<Map<String,Bitmap>>(emptyMap())
    internal val projectSizes=ProjectSizeIndex()
    var files by mutableStateOf(projects())
    var folders by mutableStateOf(prefs.getStringSet("folders",emptySet()).orEmpty().alphabetical())
        private set
    var folder by mutableStateOf("")
    var grid by mutableStateOf(prefs.getBoolean("grid",false))
        private set
    var locations by mutableStateOf(files.associate { it.name to prefs.getString("folder-"+it.name,"").orEmpty() })
        private set

    fun toggleGrid() {
        grid=!grid
        prefs.edit().putBoolean("grid",grid).apply()
    }
    fun createFolder(name:String) {
        if (name.isBlank() || name in folders) return
        folders=(folders+name).alphabetical()
        prefs.edit().putStringSet("folders",folders.toSet()).apply()
    }
    fun moveProject(name:String,target:String) {
        require(target.isEmpty() || target in folders)
        locations=locations+(name to target)
        prefs.edit().putString("folder-"+name,target).apply()
    }
    fun changeFolder(source:String,destination:String?,rename:Boolean=false)=work {
        val change=folderChange(folders,locations,source,destination,rename)
        if (destination==null) deleteFiles(files.filter { it.name in change.affected }.toSet())
        val edit=prefs.edit().putStringSet("folders",change.folders.toSet())
        val next=locations.toMutableMap()
        for (name in change.affected) {
            if (destination==null) {
                next.remove(name)
                edit.remove("folder-"+name)
            } else {
                next[name]=destination
                edit.putString("folder-"+name,destination)
            }
        }
        edit.apply()
        locations=next
        folders=change.folders
        if (folder==source) folder=destination.orEmpty()
    }

    fun renameProject(file:File,title:String,done:()->Unit)=work {
        require(file in files && title.isNotBlank())
        withContext(Dispatchers.IO) {
            previewLock.withLock {
                val current=file.restore()
                app.save(file.nameWithoutExtension,current.copy(projectName=title.trim()))
            }
        }
        files=projects()
        done()
    }

    fun deleteProject(file:File)=work {
        require(file in files)
        deleteFiles(setOf(file))
        locations=locations-file.name
        prefs.edit().remove("folder-"+file.name).apply()
    }

    private suspend fun deleteFiles(targets:Set<File>) {
        if (targets.isEmpty()) return
        try {
            withContext(Dispatchers.IO) {
                previewLock.withLock {
                    // Keep fonts, named patterns and images used in any surviving history.
                    val disposable=runCatching {
                        val candidates=targets.flatMap { it.restore().references() }.filter { key ->
                            runCatching { UUID.fromString(key).toString()==key }.getOrDefault(false)
                        }.toMutableSet()
                        for (other in projects()) {
                            if (candidates.isEmpty()) break
                            if (other !in targets) candidates.removeAll(other.restore().references().toSet())
                        }
                        candidates
                    }.getOrNull()
                    for (file in targets) {
                        check(file.delete()) { "Could not delete project" }
                        file.previewFile().delete()
                    }
                    disposable?.forEach { File(app.filesDir,it).delete() }
                }
            }
        } finally {
            files=projects()
        }
    }
    fun importProject(uri:Uri)=work {
        val file=withContext(Dispatchers.IO) {
            requireNotNull(app.contentResolver.openInputStream(uri)).use { app.readProject(it) }
        }
        moveProject(file.name,folder)
        personal=patternKeys()
        files=projects()
        message="Project imported"
    }
    fun transfer(file:File,output:Output?,destination:Uri?,copied:()->Unit={})=work {
        val project=output==null
        require(file in files)
        val clip=withContext(Dispatchers.IO) {
            val temp=if(destination==null) {
                val dir=File(app.cacheDir,"sharing").apply { mkdirs() }
                dir.listFiles()?.filter { it.lastModified()<System.currentTimeMillis()-86400000L }?.forEach { it.deleteRecursively() }
                val folder=File(dir,UUID.randomUUID().toString()).apply { check(mkdir()) }
                File(folder,file.projectTitle().exportName(output?.suffix ?: "picpop"))
            } else null
            val stream=temp?.outputStream() ?: requireNotNull(app.contentResolver.openOutputStream(requireNotNull(destination),"wt"))
            stream.use { out ->
                if (output==null) app.writeProject(file,out)
                else {
                    val doc=file.document()
                    val photos=doc.layers.filter { it.visible }.mapNotNull { it.photo }.distinct().associateWith { app.image(it) }
                    writeImage(out,doc,photos,output)
                }
            }
            temp?.let {
                val uri=androidx.core.content.FileProvider.getUriForFile(app,"${app.packageName}.share",it)
                android.content.ClipData.newUri(app.contentResolver,it.name,uri)
            }
        }
        if (clip!=null) {
            app.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
            copied()
        } else message=if (project) "Project exported" else "Image exported"
    }
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var replacing: String? = null
    var writing by mutableStateOf<Layer?>(null)
    var masking by mutableStateOf<Layer?>(null)
    var positioning by mutableStateOf(false)
    private val patternDir = File(app.filesDir,"patterns").apply { mkdirs() }
    var personal by mutableStateOf(patternKeys())
    private fun patternKeys() = patternDir.listFiles().orEmpty().filter { it.extension=="png" }
        .sortedByDescending { it.lastModified() }.map { "patterns/"+it.name }

    fun savePattern() = work {
        val source = doc
        val assets = images
        withContext(Dispatchers.IO) {
            val factor=minOf(1f,1024f/maxOf(source.width,source.height))
            val tile=Bitmap.createBitmap(maxOf(1,(factor*source.width).toInt()),
                maxOf(1,(factor*source.height).toInt()),Bitmap.Config.ARGB_8888)
            val temp=File.createTempFile("tile",".tmp",patternDir)
            try {
                android.graphics.Canvas(tile).apply { scale(factor,factor); composite(source,assets,renderLimit=1024) }
                temp.outputStream().use { tile.writeClean(it) }
                check(temp.renameTo(File(patternDir,UUID.randomUUID().toString()+".png")))
            } finally { tile.recycle(); temp.delete() }
        }
        personal=patternKeys()
        message="Saved to My patterns"
    }
    fun finishPosition(apply: Boolean) {
        val result=preview
        preview=null
        positioning=false
        if (apply && result!=null && result!=history.current) commit(result)
    }
    private var saving: Job? = null
    private var failed = false
    private var thumbnail: Job? = null
    private val previewLock=Mutex()
    suspend fun thumbnail(file: File): Bitmap? = withContext(Dispatchers.IO) {
        val cache=file.previewFile()
        val existing=if (cache.lastModified()>=file.lastModified()) android.graphics.BitmapFactory.decodeFile(cache.path) else null
        existing ?: previewLock.withLock {
            runCatching {
                val stamp=file.lastModified()
                val doc=file.document()
                val photos=doc.layers.filter { it.visible }.mapNotNull { it.photo }.distinct()
                    .associateWith { app.smallImage(it) }
                if (file.lastModified()==stamp) app.updatePreview(file.nameWithoutExtension,doc,photos)
                android.graphics.BitmapFactory.decodeFile(cache.path)
            }.getOrNull()
        }
    }

    private fun projects() = app.filesDir.listFiles().orEmpty().filter { it.extension=="json" }.sortedByDescending { it.lastModified() }
    private fun work(task: suspend () -> Unit) {
        busy = true
        viewModelScope.launch {
            try { task() }
            catch (e: Exception) { message = e.message ?: "Could not complete operation" }
            finally { busy = false }
        }
    }
    private fun persist() {
        val key = id ?: return
        val snapshot = history
        val assets=images
        val previous = saving
        saving = viewModelScope.launch {
            previous?.join()
            // Newer history contains the prior edit. Skip obsolete queued writes.
            if (snapshot!==history || key!=id) return@launch
            try {
                withContext(Dispatchers.IO) { app.save(key,snapshot) }
                failed = false
                if (snapshot===history && key==id) {
                    thumbnail?.cancel()
                    thumbnail=viewModelScope.launch {
                        delay(450)
                        previewLock.withLock {
                            withContext(Dispatchers.IO) { runCatching { app.updatePreview(key,snapshot.current,assets) } }
                        }
                    }
                }
            } catch (e: Exception) {
                failed = true
                message = "Could not save project"
            }
        }
    }
    fun exit() = work {
        if (failed) persist()
        saving?.join()
        if (!failed) {
            // Recent projects already regenerate a missing or stale thumbnail asynchronously.
            thumbnail?.cancel()
            frames.clear()
            id = null
            selected = null
            images = emptyMap()
            files = projects()
        }
    }
    fun start(document: Document, projectName:String="") {
        history = History(document,projectName=projectName.trim().ifBlank { null })
        selected = null
        id = UUID.randomUUID().toString()
        moveProject("$id.json",folder)
        persist()
    }
    fun open(file: File) = work {
        val (d, photos) = withContext(Dispatchers.IO) {
            val d = file.restore()
            d to d.current.layers.mapNotNull { it.photo }.distinct().associateWith { app.image(it) }
        }
        frames.clear()
        frames.putAll(warmEffects(d.current,photos))
        images = photos
        history = d
        id = file.nameWithoutExtension
    }
    fun change(next: History) {
        preview = null
        val needed = next.current.layers.mapNotNull { it.photo }.toSet()
        val missing = needed - images.keys
        fun install(loaded: Map<String,Bitmap>) {
            images = images.filterKeys { it in needed } + loaded
            history = next
            if (layer == null) selected = null
            persist()
        }
        if (missing.isEmpty()) install(emptyMap()) else work {
            install(withContext(Dispatchers.IO) { missing.associateWith { app.image(it) } })
        }
    }
    fun commit(next: Document) = change(history.commit(next))
    fun put(item: Layer) {
        commit(if (doc.layers.any { it.id == item.id }) doc.replace(item) else doc.copy(layers = doc.layers + item))
        selected = item.id
    }
    fun duplicate(item: Layer) {
        val offset = minOf(doc.width,doc.height)*.04f
        put(item.copy(id=UUID.randomUUID().toString(),x=item.x+offset,y=item.y+offset,locked=false))
    }
    fun newLayer(kind: Kind): Layer {
        val unit = minOf(doc.width,doc.height).toFloat()
        return Layer(kind,doc.width/2f,doc.height/2f,if (kind==Kind.Paragraph) doc.width*.8f else unit*.5f,
            unit*.5f, size=unit*.075f, color=if (kind==Kind.Shape) 0xff2857b8.toInt() else 0xff171717.toInt())
    }
    fun useFill(item: Layer, key: String, repeat: Boolean) = work {
        if (key !in images) images = images + (key to withContext(Dispatchers.IO) { app.image(key) })
        put(item.copy(photo=key,originalPhoto=null,repeatFill=repeat,fillAngle=0f,fillZoom=1f,offsetX=0f,offsetY=0f))
    }
    fun pasteImage(target: String) {
        val clipboard=app.getSystemService(android.content.ClipboardManager::class.java)
        val uri=runCatching {
            val clip=clipboard.primaryClip ?: return@runCatching null
            (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }.firstOrNull {
                it.scheme=="content" && app.contentResolver.getType(it)?.startsWith("image/")==true
            }
        }.getOrNull()
        if (uri==null) message="No image available on the clipboard" else {
            replacing=target
            import(uri)
        }
    }
    fun import(uri: Uri) = work {
        val target = doc.layers.find { it.id == replacing }
        replacing = null
        val (name, image) = withContext(Dispatchers.IO) { app.importPhoto(uri) }
        images = images + (name to image)
        if (id == null) {
            val w = image.width.toFloat()
            val h = image.height.toFloat()
            val first = Layer(Kind.Shape,w/2,h/2,w,h,photo=name)
            start(Document(image.width,image.height,layers=listOf(first)))
            return@work
        }
        if (target != null) {
            put(target.copy(photo=name,originalPhoto=null,repeatFill=false,fillAngle=0f,fillZoom=1f,offsetX=0f,offsetY=0f))
            positioning=true
        } else {
            val scale = minOf(doc.width.toFloat()/image.width,doc.height.toFloat()/image.height)
            val w = image.width*scale
            val h = image.height*scale
            put(Layer(Kind.Shape,doc.width/2f,doc.height/2f,w,h,photo=name))
        }
    }
    fun applyMask(item: Layer, bitmap: Bitmap, complete: ()->Unit) = work {
        val key=UUID.randomUUID().toString()
        withContext(Dispatchers.IO) {
            File(app.filesDir,key).outputStream().use { bitmap.writeClean(it) }
        }
        images=images+(key to bitmap)
        put(item.copy(photo=key,originalPhoto=item.originalPhoto ?: item.photo))
        complete()
    }
    fun export(uri: Uri, output: Output) = work {
        val snapshot = doc
        val assets = images
        withContext(Dispatchers.IO) { app.exportImage(uri,snapshot,assets,output) }
        message = "$output saved"
    }
}
