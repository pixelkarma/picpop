package com.pixelkarma.picpop

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import java.util.UUID
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

class MainActivity : ComponentActivity() {
    private val editor by viewModels<Editor>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Artwork.load(this)
        Fonts.load(this)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme=picPopColors(isSystemInDarkTheme(),editor.tint)) {
                PicPop(editor)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PicPop(e: Editor) {
    val importProject=rememberLauncherForActivityResult(OpenDocument()) { it?.let(e::importProject) }
    var openFill by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf("") }
    var writing by e::writing
    var masking by e::masking
    val inspecting=panel=="Object" || panel=="Effect" || writing!=null
    val focus=LocalFocusManager.current
    fun commitPanelEdits() {
        val initial=writing
        if (initial!=null) {
            focus.clearFocus()
            val draft=e.doc.layers.find { it.id==initial.id }
            if (draft!=null && draft.text.isNotBlank() && e.doc!=e.history.current) e.commit(e.doc)
            else e.preview=null
            writing=null
            if (e.layer==null) e.selected=null
        } else if (inspecting) {
            e.preview?.let { e.commit(it) }
        }
    }
    fun finishPanel() {
        commitPanelEdits()
        openFill=false
        panel=""
    }
    fun selectLayer(target:Layer?) {
        if (e.selected==target?.id) return
        if (inspecting) {
            if (target==null) finishPanel() else commitPanelEdits()
        }
        e.selected=target?.id
        if (panel=="Object" && target!=null && target.kind!=Kind.Shape) writing=target
    }
    fun startText(item: Layer) {
        if (writing?.id==item.id) return
        finishPanel()
        panel="Object"
        writing=item
        e.selected=item.id
        if (e.layer==null) e.preview=e.doc.copy(layers=e.doc.layers+item)
    }
    fun inspect(name:String) {
        val same=panel==name
        finishPanel()
        val item=e.layer ?: return
        if (!same) {
            if (name=="Object" && item.kind!=Kind.Shape) startText(item) else panel=name
        }
    }
    fun picked(uri:android.net.Uri?) {
        if (uri==null) { e.replacing=null; return }
        if (e.replacing!=null) finishPanel()
        e.import(uri)
    }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { picked(it) }
    val filePicker = rememberLauncherForActivityResult(OpenDocument()) { picked(it) }
    val svg = rememberLauncherForActivityResult(CreateDocument(Output.SVG.mime)) { if (it != null) e.export(it,Output.SVG) }
    val png = rememberLauncherForActivityResult(CreateDocument(Output.PNG.mime)) { if (it != null) e.export(it,Output.PNG) }
    val jpeg = rememberLauncherForActivityResult(CreateDocument(Output.JPEG.mime)) { if (it != null) e.export(it,Output.JPEG) }
    val webp = rememberLauncherForActivityResult(CreateDocument(Output.WebP.mime)) { if (it != null) e.export(it,Output.WebP) }
    fun photo(replace: String? = null) {
        if (replace==null) finishPanel()
        e.replacing = replace
        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(e.message) {
        e.message?.let { snackbar.showSnackbar(it); e.message=null }
    }
    val home = e.id == null
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val direction = LocalLayoutDirection.current
    fun closeDrawer() { scope.launch { drawer.close() } }
    fun finishPosition(apply:Boolean) {
        e.finishPosition(apply)
        val layer=e.layer ?: return
        if (layer.kind==Kind.Shape) panel="Object" else startText(layer)
        openFill=true
    }
    fun leave() {
        when {
            e.busy -> return
            e.positioning -> finishPosition(true)
            drawer.isOpen -> closeDrawer()
            panel.isNotEmpty() || writing!=null -> finishPanel()
            else -> e.exit()
        }
    }
    masking?.let { layer ->
        MaskScreen(e,layer) { masking=null }
        return
    }
    BackHandler(!home || e.busy) { leave() }
    if (home && panel=="Canvas") {
        BackHandler { panel="" }
        NewCanvas(e) { panel="" }
        return
    }
    if (panel=="Settings") {
        SettingsPage(e) {panel=""}
        return
    }
    val previews=rememberEffectPreviews(e)
    // Open the drawer from the toolbar end without mirroring the editor contents.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
    ModalNavigationDrawer(drawerState=drawer, gesturesEnabled=drawer.isOpen, drawerContent={
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            ModalDrawerSheet {
                LayersPanel(e,previews) { closeDrawer() }
            }
        }
    }) {
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
    Box(Modifier.fillMaxSize()) {
    Scaffold(snackbarHost={ SnackbarHost(snackbar) }, topBar={
        if (home) TopAppBar(title={ PicPopTitle() },actions={
            TextButton({importProject.launch(arrayOf("*/*"))}) { Text("Import") }
            IconButton({panel="Settings"}) { Icon(Icons.Default.Settings,"Settings") }
        })
        else if (e.positioning) Surface {
            Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                IconButton({finishPosition(true)}) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"Apply and return") }
                Spacer(Modifier.weight(1f))
                TextButton({e.layer?.let { e.preview=e.doc.replace(it.resetImageFill()) }}) { Text("Reset") }
                TextButton({finishPosition(false)}) { Text("Cancel") }
            }
        }
        else Surface(color=MaterialTheme.colorScheme.surface) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .height(56.dp).horizontalScroll(rememberScrollState()), verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceEvenly) {
                IconButton({ leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"Projects") }
                TextButton({ finishPanel(); e.change(e.history.undo()) },contentPadding=PaddingValues(3.dp),modifier=Modifier.width(48.dp),enabled=e.history.past.isNotEmpty() || writing!=null) { Text("Undo") }
                TextButton({ finishPanel(); e.change(e.history.redo()) },contentPadding=PaddingValues(3.dp),modifier=Modifier.width(48.dp),enabled=e.history.future.isNotEmpty()) { Text("Redo") }
                TextButton({ finishPanel(); panel="Canvas" }) { Text("Canvas") }
                TextButton({ finishPanel(); panel="Export" }) { Text("Export") }
            }
        }
    }, bottomBar={
        if (!home && !e.positioning) EditorBar(e, addPhoto={photo()}, addText={startText(e.newLayer(it))},
            addShape={ e.put(e.newLayer(Kind.Shape)); panel="Object" },edit={inspect("Effect")},properties={inspect("Object")}, mask={finishPanel(); masking=it},
            beforeMenu={finishPanel()}, layers={finishPanel(); scope.launch { drawer.open() }})
    }) { padding ->
        val area = Modifier.fillMaxSize().padding(padding)
        if (home) ProjectHome(e,area,{panel="Canvas"},{photo()})
        else Box(area) {
            Workspace(e,previews,Modifier.fillMaxSize(),inspecting,writing!=null,
                select=::selectLayer, edit={
                    when {
                        it.kind!=Kind.Shape -> startText(it)
                        it.photo!=null -> { finishPanel(); e.positioning=true }
                        else -> panel="Object"
                    }
                })
        }
    }
    // Draw above both Scaffold bars without making the canvas modal.
    if (!home && inspecting) {
        val item=e.layer
        if (item!=null) Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding()) {
            Inspector({finishPanel()}) {
                Properties(e,item,panel=="Effect",openFill,photo={photo(item.id)},file={
                    e.replacing=item.id
                    filePicker.launch(arrayOf("image/*"))
                },paste={finishPanel(); e.pasteImage(item.id)},
                    close={finishPanel()})
            }
        }
    }
    }
    }
    }
    }
    if (panel=="Canvas" || panel=="Export") key(panel) {
        fun dismiss() { e.preview=null; panel="" }
        ModalBottomSheet(onDismissRequest={dismiss()},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
            dragHandle=null,scrimColor=Color.Black.copy(alpha=.14f)) {
            when(panel) {
                "Export" -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    ListItem(headlineContent={Text("Save as pattern")},supportingContent={Text("Reuse this design as a repeating fill")},
                        modifier=Modifier.clickable { dismiss(); e.savePattern() })
                    Output.entries.forEach { output ->
                        ListItem(headlineContent={Text(output.name)},supportingContent={Text(when(output) {
                            Output.SVG -> "Vector shapes and rendered text. Embedded photos may include areas outside the crop."
                            Output.PNG -> "Lossless with transparency"
                            Output.JPEG -> "White background for transparent areas"
                            Output.WebP -> "Compressed with transparency"
                        })},modifier=Modifier.clickable {
                            dismiss()
                            val name=e.history.title.exportName(output.suffix)
                            when(output) {
                                Output.SVG -> svg.launch(name)
                                Output.PNG -> png.launch(name)
                                Output.JPEG -> jpeg.launch(name)
                                Output.WebP -> webp.launch(name)
                            }
                        })
                    }
                }
                "Canvas" -> CanvasPanel(e,previews) {panel=""}
            }
        }
    }
    if (e.busy) androidx.compose.ui.window.Dialog(onDismissRequest={}) { CircularProgressIndicator() }
}

@Composable
private fun Inspector(close: ()->Unit, content: @Composable ColumnScope.()->Unit) {
    val action by rememberUpdatedState(close)
    var distance by remember { mutableFloatStateOf(0f) }
    val available=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    var expanded by remember { mutableStateOf(false) }
    val maxHeight=if (expanded) available*.92f else minOf(480.dp,available*.65f)
    Surface(Modifier.widthIn(max=640.dp).fillMaxWidth().heightIn(max=maxHeight)
        .graphicsLayer { translationY=distance.coerceAtLeast(0f) },shape=MaterialTheme.shapes.extraLarge,tonalElevation=6.dp,shadowElevation=6.dp) {
        Column {
            Box(Modifier.fillMaxWidth().height(24.dp).pointerInput(Unit) {
                detectVerticalDragGestures(onDragEnd={
                    if (distance>32.dp.toPx()) action()
                    if (distance< -24.dp.toPx()) expanded=true
                    distance=0f
                },onDragCancel={distance=0f}) { change,dy ->
                    change.consume()
                    distance+=dy
                }
            },contentAlignment=Alignment.Center) {
                Surface(Modifier.size(36.dp,4.dp),shape=MaterialTheme.shapes.small,color=MaterialTheme.colorScheme.outline) {}
            }
            content()
        }
    }
}

@Composable
private fun Workspace(e: Editor, previews: EffectPreviews, modifier: Modifier, panelOpen: Boolean, typing: Boolean,
                      select: (Layer?)->Unit, edit: (Layer)->Unit) {
    val latestEdit by rememberUpdatedState(edit)
    val latestSelect by rememberUpdatedState(select)
    val haptic=LocalHapticFeedback.current
    val doc = e.doc
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    val workspace = MaterialTheme.colorScheme.surfaceVariant
    val edge=MaterialTheme.colorScheme.onSurface.copy(alpha=.68f)
    val showGrid=e.transparencyGrid
    var handles by remember { mutableStateOf(HandleMode.Scale) }
    LaunchedEffect(e.selected,e.positioning,e.layer?.locked) { handles=HandleMode.Scale }
    var viewScale by remember(e.id,doc.width,doc.height) { mutableFloatStateOf(1f) }
    var viewPan by remember(e.id,doc.width,doc.height) { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(modifier.background(workspace).padding(16.dp)) {
        val fit = minOf(constraints.maxWidth.toFloat()/doc.width,constraints.maxHeight.toFloat()/doc.height)
        val zoom=fit*viewScale
        if (zoom<=0f) return@BoxWithConstraints
        val origin = viewPan+Offset((constraints.maxWidth-doc.width*zoom)/2,(constraints.maxHeight-doc.height*zoom)/2)
        val gestures=if (e.positioning) Modifier.pointerInput(origin,zoom,e.selected) {
            detectTransformGestures { _,pan,scale,angle ->
                val layer=e.layer ?: return@detectTransformGestures
                val image=e.images[layer.photo] ?: return@detectTransformGestures
                val degrees=(layer.fillAngle+angle+540f)%360f-180f
                val next=layer.copy(fillAngle=degrees,fillZoom=(layer.fillZoom*scale).coerceIn(.1f,8f))
                    .moveFill(pan.x/zoom,pan.y/zoom,image.width,image.height)
                e.preview=e.doc.replace(next)
            }
        } else Modifier.pointerInput(doc.width,doc.height,fit,constraints.maxWidth,constraints.maxHeight,panelOpen,typing) {
            var lastTap=0L
            var lastId:String?=null
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false)
                val zoom=fit*viewScale
                val center=Offset(size.width/2f,size.height/2f)
                val origin=center+viewPan-Offset(doc.width*zoom/2,doc.height*zoom/2)
                val start=(down.position-origin)/zoom
                val selected=e.layer
                val selectedId=e.selected
                val hit=e.doc.layers.lastOrNull { it.hitArtwork(start.x,start.y) }
                val frame=selected?.selectionFrame()
                var corner=frame?.cornerAt(start.x,start.y,18.dp.toPx()/zoom,handles==HandleMode.Skew)
                val inside=frame?.insideFrame(start.x,start.y)==true
                val original=if (corner!=null || inside) selected else hit
                val initial=e.doc
                var base=initial
                val rotationGesture=RotationGesture(original?.angle ?: 0f,e.rotationSnapping)
                var moving=original
                var wrapWidth=original?.width ?: 0f
                var navigating=false
                var copied=false
                var moved=false
                var completed=false
                val mayCopy=corner==null && original!=null && !typing
                val deadline=down.uptimeMillis+viewConfiguration.longPressTimeoutMillis
                var remaining=viewConfiguration.longPressTimeoutMillis
                try {
                    while (true) {
                        var event=if (mayCopy && !moved && !copied && !navigating) {
                            withTimeoutOrNull(remaining.coerceAtLeast(1L)) { awaitPointerEvent() }
                        } else awaitPointerEvent()
                        if (event==null) {
                            val source=original ?: break
                            moving=source.copy(id=UUID.randomUUID().toString())
                            base=initial.copyAbove(source,moving)
                            e.preview=base
                            e.selected=moving.id
                            copied=true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            continue
                        }
                        if (selected==null && !copied && !moved && (navigating || event.changes.size>=2 ||
                            (event.changes.first().position-down.position).getDistance()>=viewConfiguration.touchSlop)) {
                            navigating=true
                            lastId=null
                            if (event.changes.none { it.pressed }) break
                            val focus=event.calculateCentroid(useCurrent=false)
                            if (focus.x.isFinite()) {
                                val next=(viewScale*event.calculateZoom()).coerceIn(.25f,24f)
                                val offset=focus-center
                                val pan=offset+(viewPan-offset)*(next/viewScale)+event.calculatePan()
                                val maxX=(size.width+doc.width*fit*next)*.45f
                                val maxY=(size.height+doc.height*fit*next)*.45f
                                viewPan=Offset(pan.x.coerceIn(-maxX,maxX),pan.y.coerceIn(-maxY,maxY))
                                viewScale=next
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        // A second finger supersedes copy-on-hold. A stationary pair can
                        // toggle even a tiny selected layer without covering its handles.
                        if (!moved && !copied && selected!=null && selected.visible && !selected.locked &&
                            event.changes.size==2 && event.changes.all { it.pressed } &&
                            ((event.changes.firstOrNull { it.id==down.id }?.position ?: Offset.Infinite)-down.position).getDistance()<viewConfiguration.touchSlop) {
                            val starts=event.changes.associate { it.id to it.position } + (down.id to down.position)
                            val motion=withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                var next=awaitPointerEvent()
                                while (next.changes.size==2 && next.changes.all { finger ->
                                    val startPosition=starts[finger.id]
                                    finger.pressed && startPosition!=null &&
                                        (finger.position-startPosition).getDistance()<viewConfiguration.touchSlop
                                }) next=awaitPointerEvent()
                                next
                            }
                            lastId=null
                            if (motion==null) {
                                handles=handles.next()
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                break
                            }
                            if (motion.changes.size!=2 || motion.changes.any { !it.pressed }) break
                            event=motion
                        }
                        val point=event.changes.first()
                        remaining=deadline-point.uptimeMillis
                        if (event.changes.none { it.pressed }) {
                            if (moved || copied) {
                                if (!typing) e.commit(e.doc)
                                if (copied) e.selected=moving?.id
                                lastId=null
                            } else {
                                val target=if (corner!=null) selected else hit ?: selected?.takeIf { inside }
                                val double=target!=null && target.id==lastId &&
                                    point.uptimeMillis-lastTap<=viewConfiguration.doubleTapTimeoutMillis
                                latestSelect(target)
                                if (double && !typing) latestEdit(target)
                                lastTap=point.uptimeMillis
                                lastId=if(double) null else target?.id
                            }
                            completed=true
                            break
                        }
                        val delta=point.position-down.position
                        if (!moved && !copied && event.changes.size==1 && delta.getDistance()<viewConfiguration.touchSlop) continue
                        if (original==null || (!copied && !inside && corner==null)) break
                        if (event.changes.size>1) corner=null
                        val pan=if (!moved && event.changes.size==1) delta/zoom else event.calculatePan()/zoom
                        val item=moving ?: break
                        moving=corner?.let { handle ->
                            original.transformSelection { box ->
                                when {
                                    handles==HandleMode.Skew -> box.skewFrom(handle,delta.x/zoom,delta.y/zoom)
                                    box.kind==Kind.Paragraph -> {
                                        val limits=box.wrapRange(doc)
                                        box.wrapFrom(handle,delta.x/zoom,delta.y/zoom,limits.endInclusive,limits.start,Layer::measured)
                                    }
                                    handles==HandleMode.Free -> box.stretchFrom(handle,delta.x/zoom,delta.y/zoom,doc)
                                    else -> box.resizeFrom(handle,delta.x/zoom,delta.y/zoom,box.scaleRange(doc))
                                }
                            }
                        } ?: run {
                            val factor=event.calculateZoom()
                            val rotation=event.calculateRotation()
                            val movedLayer=item.copy(x=item.x+pan.x,y=item.y+pan.y)
                            if (factor==1f && rotation==0f) movedLayer else movedLayer.transformSelection { box ->
                                val rotated=if (rotation==0f) box else box.copy(angle=rotationGesture.turn(rotation))
                                if (factor==1f) rotated
                                else if (box.kind!=Kind.Paragraph) rotated.copy(scale=(box.scale*factor).coerceIn(box.scaleRange(doc)))
                                else {
                                    // Keep subpixel pinch changes between events, even when layout rounds to pixels.
                                    wrapWidth=(wrapWidth*factor).coerceIn(original.wrapRange(doc))
                                    rotated.copy(width=wrapWidth).measured()
                                }
                            }
                        }
                        e.preview=base.replace(moving)
                        moved=true
                        event.changes.forEach { it.consume() }
                    }
                } finally {
                    if (!completed && (copied || moved)) {
                        e.preview=if (typing) initial else null
                        e.selected=selectedId
                    }
                }
            }
        }
        Canvas(Modifier.fillMaxSize().then(gestures)) {
            if (doc.background ushr 24 < 255) {
                val extent=androidx.compose.ui.geometry.Size(doc.width*zoom,doc.height*zoom)
                if (showGrid) canvasGrid(origin,extent)
                drawRect(edge,origin-Offset(.5f,.5f),
                    androidx.compose.ui.geometry.Size(extent.width+1f,extent.height+1f),
                    style=androidx.compose.ui.graphics.drawscope.Stroke(1f))
            }
            val native = drawContext.canvas.nativeCanvas
            native.save()
            native.translate(origin.x,origin.y)
            native.scale(zoom,zoom)
            native.composite(doc,e.images,e.selected,zoom,density,accent,handles,previews)
            native.restore()
        }
        if (!e.positioning && e.selected!=null) {
            FilledTonalButton({latestSelect(null)},Modifier.align(Alignment.TopEnd)) { Text("Deselect") }
        } else if (e.selected==null && (viewScale!=1f || viewPan!=Offset.Zero)) {
            FilledTonalButton({viewScale=1f; viewPan=Offset.Zero},Modifier.align(Alignment.TopEnd)) { Text("Fit") }
        }
    }
}
