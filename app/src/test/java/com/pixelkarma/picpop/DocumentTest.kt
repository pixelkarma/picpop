package com.pixelkarma.picpop

import org.junit.Assert.*
import org.junit.Test

class DocumentTest {
    @Test fun presetsPersistOrderAndDimensions() {
        val custom=CanvasPreset("Photo 4 × 6",1200,1800)
        val rows=readPresets(null)+custom
        val ordered=rows.movePreset(rows.lastIndex,0)
        assertEquals(custom,ordered.first())
        assertEquals(ordered,readPresets(encodePresets(ordered)))
        assertEquals(rows,ordered.movePreset(0,ordered.lastIndex))
    }

    @Test fun presetsRequireOneValidUniqueSize() {
        val one=CanvasPreset("Post",800,600)
        assertTrue(validPresets(listOf(one)))
        assertFalse(validPresets(emptyList()))
        assertFalse(validPresets(listOf(one,one.copy(title="post"))))
        assertFalse(validPresets(listOf(one.copy(width=0))))
        assertFalse(validPresets(listOf(one.copy(width=8192,height=8192))))
        assertTrue(readPresets("").isNotEmpty())
        assertEquals(readPresets(null),readPresets("0 99 invalid"))
    }

    @Test fun releaseTagsCompareNumericComponents() {
        assertTrue(isNewerRelease("v0.30","0.9"))
        assertTrue(isNewerRelease("v0.30.1","0.30"))
        assertTrue(isNewerRelease("1.0","0.99"))
        assertFalse(isNewerRelease("v0.29","0.30"))
        assertFalse(isNewerRelease("v0.30.0","0.30"))
        assertFalse(isNewerRelease("v0.30","0.30"))
        assertTrue(runCatching { isNewerRelease("latest","0.30") }.isFailure)
    }

    @Test fun svgReaderKeepsGroupStyleAndSkipsHiddenGeometry() {
        val source="""<svg xmlns="http://www.w3.org/2000/svg">
            <defs><path d="M0 0"/></defs><rect display="none"/>
            <g transform="translate(2 4)" style="fill:none;stroke:red">
              <path d="M0 0L2 4" transform="scale(2)"/>
            </g><circle r="10"/></svg>"""
        val tags=mutableListOf<String>()
        readSvg(source.byteInputStream()) { tag,attrs,transforms ->
            tags.add(tag)
            if (tag=="path") {
                assertEquals("none",attrs["fill"])
                assertEquals("red",attrs["stroke"])
                assertEquals(listOf("translate(2 4)","scale(2)"),transforms)
            } else assertTrue(transforms.isEmpty() && "stroke" !in attrs)
        }
        assertEquals(listOf("path","circle"),tags)
    }

    @Test fun svgReaderRejectsInvalidOrOversizedInputs() {
        for (xml in listOf("<html/>","<!DOCTYPE svg><svg/>","<svg>".repeat(70), " ".repeat(1048577))) {
            assertTrue(runCatching { readSvg(xml.byteInputStream()) { _,_,_-> } }.isFailure)
        }
    }

    @Test fun customShapesArePortableAcrossUndoAndRedo() {
        val key=shapeKey("M0 0L100 0L100 100Z")
        assertTrue(key.isCustomShape())
        assertFalse("shapes/../file.path".isCustomShape())
        val item=photo.copy(artwork=key,photo=null)
        assertEquals("Custom shape",item.title)
        val previous=doc.replace(item)
        val history=History(doc,listOf(previous),listOf(previous))
        assertEquals(listOf(key,"source"),history.references())
        assertEquals(key,history.relink(mapOf("source" to "new")).future.single().layers.single().artwork)
    }

    @Test fun rotationSnapsWithinTwoDegreesInEitherDirection() {
        for (i in -8..8) {
            val stop=i*45f
            for (delta in listOf(-2f,-1f,1f,2f)) {
                assertEquals(stop,snapRotation(stop+delta,true),0f)
                assertEquals(stop+delta,snapRotation(stop+delta,false),0f)
            }
            for (delta in listOf(-2.01f,2.01f)) assertEquals(stop+delta,snapRotation(stop+delta,true),0f)
        }
    }

    @Test fun slowRotationEscapesSnappingAndCrossesZero() {
        val gesture=RotationGesture(42.5f,true)
        repeat(9) { assertEquals(45f,gesture.turn(.5f),0f) }
        assertEquals(47.5f,gesture.turn(.5f),0f)
        val wrap=RotationGesture(357f,true)
        repeat(5) { assertEquals(0f,wrap.turn(1f),0f) }
        assertEquals(3f,wrap.turn(1f),0f)
        assertEquals(-44f,RotationGesture(-45f,false).turn(1f),0f)
    }

    private val photo = Layer(Kind.Shape,100f,50f,200f,100f,photo="source")
    private val doc = Document(200,100,layers=listOf(photo))

    @Test fun selectionAcceptsEmptyAreasInsideRotatedShapeOnlyAfterSelection() {
        val oval=photo.copy(mask=Mask.Oval,angle=37f,skew=15f,flipX=true)
        val axes=oval.previewBasis()
        val x=oval.x+.42f*(axes[2]+axes[4])
        val y=oval.y+.42f*(axes[3]+axes[5])
        assertFalse(oval.contains(x,y))
        assertTrue(oval.insideFrame(x,y))
        assertFalse(oval.copy(locked=true).insideFrame(x,y))
        assertFalse(oval.copy(visible=false).insideFrame(x,y))
        assertFalse(oval.insideFrame(x+axes[2],y+axes[3]))
    }

    @Test fun suppliedArtworkFrameTrimsPaddingAndPreservesOriginalCoordinates() {
        val square=photo.copy(width=800f,height=800f)
        val wide=ShapeBounds(0f,.21875f,1f,.78125f).frame(square)
        assertEquals(800f,wide.width)
        assertEquals(450f,wide.height)
        val bounds=ShapeBounds(.125f,.25f,.875f,.75f)
        for (angle in listOf(0f,47f,-92f)) {
            val source=square.copy(angle=angle,skew=14f,flipY=true,scale=.8f)
            val offCenter=ShapeBounds(.125f,.1f,.875f,.6f)
            val box=offCenter.frame(source)
            val axes=source.previewBasis()
            assertEquals(source.x-.15f*axes[4],box.x,.001f)
            assertEquals(source.y-.15f*axes[5],box.y,.001f)
            val enlarged=box.copy(scale=1.3f,angle=angle+31f)
            val result=offCenter.restore(source,enlarged)
            assertEquals(source.width,result.width)
            assertEquals(source.height,result.height)
            assertEquals(enlarged.x,offCenter.frame(result).x,.001f)
            assertEquals(enlarged.y,offCenter.frame(result).y,.001f)
            assertEquals(source,bounds.restore(source,bounds.frame(source)))
        }
    }

    @Test fun resizingUsesDocumentPixelsAndPreservesOppositeCornerAtLimits() {
        val canvas=Document(1200,900)
        val limits=photo.scaleRange(canvas)
        val small=photo.resizeFrom(Corner(200f,100f),-1000f,-500f,limits)
        val big=photo.resizeFrom(Corner(200f,100f),5000f,2500f,limits)
        assertEquals(100f,small.displayWidth)
        assertEquals(2400f,big.displayWidth)
        assertNotNull(small.cornerAt(0f,0f,1f))
        assertNotNull(big.cornerAt(0f,0f,1f))
        val tall=photo.copy(width=200f,height=400f)
        assertEquals(1800f,tall.scaleRange(canvas).endInclusive*tall.height)
        val stretched=photo.stretchFrom(Corner(200f,100f),-500f,3000f,canvas)
        assertEquals(100f,stretched.displayWidth)
        assertEquals(1800f,stretched.displayHeight)
        assertEquals(50f,photo.copy(scale=2f).wrapRange(canvas).start)
        assertEquals(1200f,photo.copy(scale=2f).wrapRange(canvas).endInclusive)
    }

    @Test fun swipeUsesReleaseDistanceAndRequiresMoreThanHalfForImmediateDeletion() {
        assertEquals(SwipeAction.Cancel,swipeAction(.1f))
        assertEquals(SwipeAction.Confirm,swipeAction(.25f))
        assertEquals(SwipeAction.Confirm,swipeAction(.50f))
        assertEquals(SwipeAction.Delete,swipeAction(.501f))
        assertEquals(SwipeAction.Confirm,swipeAction(.4f))
        assertEquals(SwipeAction.Cancel,swipeAction(0f))
    }

    @Test fun variableAxesHonorFontRangesAndCustomTags() {
        val info=FontInfo(listOf(FontAxis("wght","Weight",100f,400f,900f),
            FontAxis("wdth","Width",70f,100f,120f),FontAxis("WONK","Wonky",0f,0f,1f)))
        assertTrue(info.variable)
        assertTrue(info.axes[1].spacing)
        assertFalse(info.axes[2].spacing)
        assertEquals(mapOf("wdth" to 70f,"WONK" to .375f),
            info.coordinates(mapOf("wght" to 400f,"wdth" to 20f,"WONK" to .375f,"ital" to 1f)))
        assertEquals(emptyMap<String,Float>(),info.coordinates(mapOf("wght" to Float.NaN)))
        val edited=photo.copy(fontAxes=mapOf("wght" to 750f))
        assertNotEquals(photo.effectKey(),edited.effectKey())
        assertEquals(edited,History(doc).commit(doc.replace(edited)).undo().redo().current.layers.single())
    }

    @Test fun variableFamilyFilterAndMixedFamilyDownloads() {
        assertTrue(matchesCategory("Variable","display",true,false))
        assertFalse(matchesCategory("Variable","serif",false,true))
        assertTrue(matchesCategory("Sans serif","sans serif",true,true))
        assertTrue(matchesCategory("Downloaded",null,false,true))
        val mixed="""fonts { filename: "Example-Regular.ttf" weight: 400 }
            fonts { filename: "Example[wght].ttf" weight: 400 }"""
        assertEquals("Example[wght].ttf",primaryFile(mixed))
    }

    @Test fun variableFontParserRejectsTruncatedFiles() {
        val file=java.io.File.createTempFile("font-test",".ttf")
        try {
            file.writeBytes(byteArrayOf(0,1,0,0,0,1,0,0,0,0,0,0))
            assertFalse(readFontInfo(file).variable)
        } finally { file.delete() }
    }

    @Test fun reflowResizesParagraphWithoutScalingAndPinsOppositeCorner() {
        for (angle in listOf(0f,35f,-90f)) for (flip in listOf(true,false)) {
            val text=photo.copy(kind=Kind.Paragraph,photo=null,text="An example",size=28f,
                letterSpacing=.12f,lineHeight=1.3f,scale=1.4f,skew=15f,skewY=-9f,
                stretchX=1.2f,angle=angle,flipX=flip,flipY=!flip)
            val basis=text.previewBasis()
            for (u in listOf(-.5f,.5f)) for (v in listOf(-.5f,.5f)) {
                val dx=u*basis[2]+v*basis[4]
                val dy=u*basis[3]+v*basis[5]
                val dragged=Corner(text.x+dx,text.y+dy)
                val next=text.wrapFrom(dragged,-u*basis[2],-u*basis[3],800f) { it.copy(height=175f) }
                assertEquals(100f,next.width,.001f)
                assertEquals(text.copy(width=next.width,height=175f,x=next.x,y=next.y),next)
                assertNotNull(next.cornerAt(text.x-dx,text.y-dy,.001f))
            }
        }
    }

    @Test fun paragraphDragLimitsAndSpacingUndo() {
        val text=photo.copy(kind=Kind.Paragraph,size=24f,photo=null)
        val handle=Corner(200f,100f)
        assertEquals(24f,text.wrapFrom(handle,-500f,0f,400f) { it }.width)
        assertEquals(400f,text.wrapFrom(handle,500f,0f,400f) { it }.width)
        val old=doc.replace(text)
        val spaced=text.copy(letterSpacing=-.08f,lineHeight=2f)
        val history=History(old,projectName="Poster").commit(doc.replace(spaced))
        assertEquals(old,history.undo().current)
        assertEquals(spaced,history.undo().redo().current.layers.single())
        assertEquals("Poster",history.title)
    }

    @Test fun resetImageFillPreservesMaskTextAndLayerEffects() {
        for (kind in Kind.entries) {
            val base=photo.copy(kind=kind,originalPhoto="original",text="Test",arc=.4f,
                backdrop=-1,stroke=7f,shadow=10f,angle=35f,fillOpacity=.6f)
            val adjusted=base.copy(brightness=.4f,contrast=1.7f,saturation=.3f)
            assertEquals(base.effectKey(),adjusted.effectKey())
            assertNotEquals(base.diffusionInput(),adjusted.diffusionInput())
            val placed=adjusted.copy(fillZoom=2f,fillAngle=30f,offsetX=.2f,offsetY=-.7f)
            assertEquals(base,placed.resetImageFill())
            val before=doc.replace(placed)
            assertEquals(before,History(before).commit(doc.replace(placed.resetImageFill())).undo().current)
        }
    }

    @Test fun togglesRememberEffectSettingsIndependently() {
        val active=photo.copy(stroke=8f,strokeSide=StrokeSide.Inside,strokeColor=123,strokeAlpha=.4f,
            shadow=12f,shadowSpread=5f,shadowY=14f,shadowAlpha=.8f,glow=16f,glowSpread=10f,glowColor=456)
        val noStroke=active.setStroke(null,1000f)
        assertEquals(0f,noStroke.stroke)
        assertEquals(active.shadow,noStroke.shadow)
        val off=noStroke.setShadow(false,1000f).setGlow(false,1000f)
        assertFalse(off.hasEffects)
        assertEquals(off,off.setShadow(false,1000f).setStroke(null,1000f).setGlow(false,1000f))
        assertEquals(active,off.setShadow(true,500f).setGlow(true,500f).setStroke(StrokeSide.Inside,500f))
        assertEquals(8f,off.setStroke(StrokeSide.Outside,500f).stroke)
        assertEquals(active,History(doc.replace(active)).commit(doc.replace(off)).undo().current.layers.single())
    }

    @Test fun newEffectsStartOffAndTurnOnWithVisibleDimensions() {
        assertFalse(photo.hasEffects)
        for (side in StrokeSide.entries) {
            val enabled=photo.setStroke(side,1080f)
            assertEquals(side,enabled.strokeSide)
            assertTrue(enabled.stroke>0f)
        }
        assertTrue(photo.setShadow(true,1080f).shadow>0f)
        assertTrue(photo.setGlow(true,1080f).glow>0f)
        val remembered=photo.copy(savedShadow=33f,savedStroke=10f,savedGlow=12f)
        assertEquals(photo.effectKey(),remembered.effectKey())
        assertEquals(photo.diffusionInput(),remembered.diffusionInput())
    }

    @Test fun projectPhotoListDeduplicatesAndExcludesPatternsAndEmptyLayers() {
        val hidden=photo.copy(id="hidden",photo="portrait",visible=false)
        val items=listOf(photo,hidden,photo.copy(id="copy"),
            photo.copy(id="none",photo=null),photo.copy(id="tile",photo="patterns/custom.png",repeatFill=true),
            photo.copy(id="built-in",photo="textures/pattern.png"),photo.copy(id="repeat",photo="repeated",repeatFill=true))
        assertEquals(listOf("source","portrait"),doc.copy(layers=items).projectPhotos().map { it.photo })
        assertTrue(doc.copy(layers=emptyList()).projectPhotos().isEmpty())
    }

    @Test fun reusingMaskedPhotoKeepsItsOriginalAndTargetShape() {
        val source=photo.copy(photo="masked",originalPhoto="original")
        val target=photo.copy(id="target",mask=Mask.Oval,fillZoom=2f,fillAngle=45f,offsetX=.6f,stroke=5f)
        val result=target.withProjectPhoto(source)
        assertEquals(target.copy(photo="masked",originalPhoto="original",fillAngle=0f,fillZoom=1f,offsetX=0f),result)
        assertEquals(target,target.withProjectPhoto(photo))
    }

    // Metadata-free 10 x 10 red/green images. Android's test compiler excludes java.desktop.
    private val png=java.util.Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAoAAAAKCAIAAAACUFjqAAAAFklEQVQY02P8z4ACGFH5TAx4wUiVBgBmPAITTE1irQAAAABJRU5ErkJggg==")
    private val jpeg=java.util.Base64.getDecoder().decode(
        "/9j/2wBDAAMCAgICAgMCAgIDAwMDBAYEBAQEBAgGBgUGCQgKCgkICQkKDA8MCgsOCwkJDRENDg8QEBEQCgwSExIQEw8QEBD/2wBDAQMDAwQDBAgEBAgQCwkLEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBD/wAARCAAKAAoDAREAAhEBAxEB/8QAFAABAAAAAAAAAAAAAAAAAAAAB//EABoQAAICAwAAAAAAAAAAAAAAAAADBAc2dbP/xAAWAQEBAQAAAAAAAAAAAAAAAAAHCQj/xAAgEQABAgUFAAAAAAAAAAAAAAAAAgQBAwYJNDdydLG0/9oADAMBAAIRAxEAPwA+oPMJmsZ1UZjq7CRvh0oabgumbHnyvO6HwOyPIB0HmEzWM6qESrsJG+HSiw1wXTNjz5XndD4HZHk//9k=")

    @Test fun svgIncludesClippedPhotosTiledPatternsAndVectorGradients() {
        val bytes=java.io.ByteArrayOutputStream()
        val svg=SvgWriter(bytes)
        svg.begin(Document(300,100,0),true)
        val circle=photo.copy(width=100f,x=50f,mask=Mask.Oval,name="private layer")
        svg.shape(circle,0,null,10,10) {it.write(png)}
        svg.shape(circle.copy(x=150f,repeatFill=true,fillAngle=30f),1,null,10,10) {it.write(png)}
        svg.shape(circle.copy(x=250f,photo=null,color=0xff0000ff.toInt(),gradient=-1),2,"M0 0H100V100H0Z")
        svg.end()
        val data=bytes.toByteArray()
        val xml=javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware=true }
            .newDocumentBuilder().parse(data.inputStream())
        assertEquals("0 0 300 100",xml.documentElement.getAttribute("viewBox"))
        for (tag in listOf("clipPath","pattern","linearGradient","path"))
            assertEquals(1,xml.getElementsByTagName(tag).length)
        assertEquals(2,xml.getElementsByTagName("ellipse").length)
        val images=xml.getElementsByTagName("image")
        assertEquals(2,images.length)
        for (i in 0..1) {
            val uri=(images.item(i) as org.w3c.dom.Element).getAttributeNS("http://www.w3.org/1999/xlink","href")
            assertTrue(uri.startsWith("data:image/png;base64,"))
            assertArrayEquals(png,java.util.Base64.getDecoder().decode(uri.substringAfter(',')))
        }
        assertFalse(String(data).contains("private layer"))
        assertTrue(String(data).contains("rotate(30.0)"))
        assertTrue(String(data).contains("clip-path=\"url(#c0)\""))
        assertTrue(String(data).contains("fill=\"url(#p1)\""))
    }

    @Test fun svgUsesTransformedGeometryAndPreservesTransparentColors() {
        val bytes=java.io.ByteArrayOutputStream()
        val svg=SvgWriter(bytes)
        svg.begin(doc,true)
        svg.group(.7f) {
            svg.shape(photo.copy(photo=null,flipX=true,scale=2f,angle=45f,color=0x80445566.toInt()),0,null)
            svg.shape(photo.copy(photo=null,radial=true,gradient=-1),1,null)
        }
        svg.end()
        val text=bytes.toString("UTF-8")
        assertTrue(text.contains("rotate(45.0) matrix(-2.0"))
        assertTrue(text.contains("fill=\"#445566\" fill-opacity=\"0.50196"))
        assertTrue(text.contains("radialGradient"))
        assertTrue(text.contains("opacity=\"0.7\""))
        assertFalse(text.contains("<image"))
    }

    @Test fun homeStorageCountsEachSharedAssetOncePerScope() {
        val dir=java.nio.file.Files.createTempDirectory("picpop-storage").toFile()
        try {
            fun part(name:String,n:Int)=java.io.File(dir,name).apply {
                parentFile.mkdirs()
                writeBytes(ByteArray(n))
            }
            val a=part("a.json",10)
            val b=part("b.json",20)
            part("photo",100)
            part("fonts/google-example",200)
            part("textures/built-in",1000)
            part("patterns/tile",40)
            val index=ProjectSizeIndex()
            val sizes=index.measure(listOf(a,b),mapOf(a.name to "One",b.name to "One")) {
                listOf("photo","photo","google-example","textures/built-in")+
                    if (it==a) listOf("patterns/tile") else emptyList()
            }
            assertEquals(350L,sizes.projects[a.name])
            assertEquals(320L,sizes.projects[b.name])
            assertEquals(370L,sizes.total)
            assertEquals(370L,sizes.folders["One"])
            val moved=index.measure(listOf(a,b),mapOf(a.name to "Two"))
            assertEquals(350L,moved.folders["Two"])
            assertEquals(370L,moved.total)
            a.appendText("change")
            assertEquals(16L,index.measure(listOf(a),emptyMap()) { emptyList() }.total)
            assertEquals(0L,index.measure(emptyList(),emptyMap()).total)
        } finally { dir.deleteRecursively() }
    }

    @Test fun homeSizesUseDecimalMegabytesAndIdentifyTinyProjects() {
        assertEquals("1.25 MB".replace('.',java.text.DecimalFormatSymbols.getInstance().decimalSeparator),
            1_250_000L.asMegabytes())
        assertTrue(500L.asMegabytes().startsWith("<"))
    }

    @Test fun projectTitlesSurviveHistoryAndPortableAssetRelinking() {
        val text=photo.copy(kind=Kind.Paragraph,photo=null,text="First line\nSecond line",name="Caption")
        val automatic=History(doc.replace(text))
        assertEquals("First line",automatic.title)
        assertEquals("Untitled",History(doc).title)
        val named=automatic.copy(projectName="Summer 2026").commit(doc)
        assertEquals("Summer 2026",named.undo().title)
        assertEquals("Summer 2026",named.undo().redo().title)
        assertEquals("Summer 2026",named.relink(mapOf("source" to "new")).title)
        assertEquals("Summer 2026.picpop",named.title.exportName("picpop"))
        val branch=named.undo().commit(doc.copy(width=100))
        assertTrue(branch.future.isEmpty())
        assertEquals("Summer 2026",branch.title)
    }

    @Test fun exportNamesAreSafeForDocumentsAndClipboardFiles() {
        assertEquals("Summer.png","Summer".exportName("png"))
        assertEquals("Summer.picpop","Summer.PICPOP".exportName("picpop"))
        assertEquals("A_B_C.png"," A/B:C ".exportName("png"))
        assertEquals("Untitled.png","...".exportName("png"))
        val name="🌲".repeat(100).exportName("picpop")
        assertTrue(name.toByteArray().size<=255)
        assertEquals("🌲".repeat(60)+".picpop",name)
    }

    @Test fun renameKeepsContentAndCanReturnToAutomaticTitles() {
        val text=photo.copy(kind=Kind.Paragraph,photo=null,text="First line\nSecond line")
        val named=text.renamed("  Caption  ")
        assertEquals("Caption",named.title)
        assertEquals(text.text,named.text)
        assertEquals(text.effectKey(),named.effectKey())
        assertEquals("Caption",named.copy(text="Updated").title)
        assertEquals("First line",named.renamed("  ").title)
        val history=History(doc).commit(doc.replace(photo.renamed("Portrait")))
        assertEquals("Photo",history.undo().current.layers.single().title)
        assertEquals("Portrait",history.undo().redo().current.layers.single().title)
    }

    @Test fun swipeDeletesOnlyTheRequestedUnlockedLayerAndCanUndo() {
        val locked=photo.copy(id="locked",locked=true)
        val hidden=photo.copy(id="hidden",visible=false)
        val original=doc.copy(layers=listOf(photo,hidden,locked))
        assertEquals(original,original.deleteLayer(locked.id))
        val history=History(original).commit(original.deleteLayer(hidden.id))
        assertEquals(listOf(photo,locked),history.current.layers)
        assertEquals(original,history.undo().current)
        assertTrue(doc.deleteLayer(photo.id).layers.isEmpty())
    }

    @Test fun inlineFillKeepsStylesAndOtherWords() {
        val item=photo.copy(kind=Kind.Paragraph,text="one two",runs=listOf(Run(0,5,3,-1)))
        val changed=item.colorRange(4..6,0)
        assertEquals(listOf(Run(0,4,3,-1),Run(4,5,3,0),Run(5,7,0,0)),changed.runs)
        assertEquals(item.color,changed.color)
    }

    @Test fun rgbDiffusionKeepsEachChannelAndCoverageIndependent() {
        val row=intArrayOf(0xffff0000.toInt(),0xff00ff00.toInt(),0xff0000ff.toInt(),0x6000ffff,0)
        val expected=row.clone()
        FloydSteinberg(row.size,1,0f,true).band(row,1)
        assertArrayEquals(expected,row)
        val reds=IntArray(3){0xff640000.toInt()}
        FloydSteinberg(3,1,0f,true).band(reds,1)
        assertArrayEquals(intArrayOf(0xff000000.toInt(),0xffff0000.toInt(),0xff000000.toInt()),reds)
    }

    @Test fun duotoneMapsBothEndpointsWithoutChangingAlpha() {
        val m=inkMatrix(0xff1234ef.toInt(),0xffedcb01.toInt())
        for ((i,channel) in listOf(0x12,0x34,0xef).withIndex())
            assertEquals(channel.toFloat(),m[5*i+4],.001f)
        for ((i,channel) in listOf(0xed,0xcb,0x01).withIndex())
            assertEquals(channel.toFloat(),m[5*i]*255+m[5*i+4],.001f)
        assertArrayEquals(floatArrayOf(0f,0f,0f,1f,0f),m.copyOfRange(15,20),0f)
    }

    @Test fun fillDiffusionIgnoresEffectsAndPaletteEdits() {
        val layer=photo.copy(stroke=10f,shadow=8f,glow=2f,dither=Dither.FloydSteinberg)
        assertTrue(layer.ditherGlobal)
        assertTrue(layer.diffusionInput().hasEffects)
        val fill=layer.copy(ditherGlobal=false,ditherColor=DitherColor.Duotone)
        assertFalse(fill.diffusionInput().hasEffects)
        assertEquals(layer.effectKey(),fill.effectKey())
        assertEquals(fill.diffusionInput(),fill.copy(ditherLight=-1,stroke=0f,shadow=16f,glowColor=0).diffusionInput())
        assertNotEquals(fill.diffusionInput(),fill.copy(ditherColor=DitherColor.RGB).diffusionInput())
        assertEquals(layer,History(doc.replace(layer)).commit(doc.replace(fill)).undo().current.layers.single())
    }

    @Test fun cachedDitherAxesMatchMarqueeDuringTransform() {
        for (angle in listOf(0f,38f,-91f,179f)) for (flip in listOf(false,true)) {
            val layer=photo.copy(angle=angle,scale=1.37f,skew=-29f,skewY=12f,flipX=flip,
                flipY=!flip,stretchX=.52f,stretchY=1.95f,width=176f,height=225f)
            val b=layer.previewBasis()
            for (u in listOf(-.5f,.5f)) for (v in listOf(-.5f,.5f)) {
                val x=layer.x+u*b[2]+v*b[4]
                val y=layer.y+u*b[3]+v*b[5]
                assertNotNull(layer.cornerAt(x,y,.001f))
                val (localX,localY)=layer.localPosition(x,y)
                assertEquals(u*2.0,localX,.001)
                assertEquals(v*2.0,localY,.001)
            }
        }
    }

    @Test fun diffusionBatchBoundariesAreInvisible() {
        val pixels=IntArray(5*35){ (it*1234567) or 0xff000000.toInt() }
        val a=FloydSteinberg(5,3,0f,true)
        val b=FloydSteinberg(5,3,0f,true)
        for (top in 0 until 35 step 3) {
            val rows=minOf(3,35-top)
            val copy=pixels.copyOfRange(top*5,(top+rows)*5)
            a.band(copy,rows)
            b.band(pixels,rows,top*5)
            assertArrayEquals(copy,pixels.copyOfRange(top*5,(top+rows)*5))
        }
    }

    @Test fun diffusionHasNoMatrix() {
        assertEquals(listOf(Dither.Cluster,Dither.Bayer,Dither.Lines),Dither.entries.filter { it.usesMatrix })
        assertTrue(runCatching { thresholdTile(Dither.FloydSteinberg,4) }.isFailure)
    }

    @Test fun diffusionPropagatesAcrossRowsButNotAcrossTransparentGaps() {
        val gray=0xff646464.toInt()
        val black=0xff000000.toInt()
        val filter=FloydSteinberg(3,1,0f)
        val row=IntArray(3){gray}
        filter.band(row,1)
        assertArrayEquals(intArrayOf(black,-1,black),row)
        row.fill(gray)
        filter.band(row,1)
        assertArrayEquals(intArrayOf(black,-1,black),row)
        val gap=intArrayOf(gray,0,gray)
        FloydSteinberg(3,1,0f).band(gap,1)
        assertArrayEquals(intArrayOf(black,0,black),gap)
        val single=intArrayOf(gray)
        val narrow=FloydSteinberg(1,1,0f)
        narrow.band(single,1)
        single[0]=gray
        narrow.band(single,1)
        assertEquals(-1,single[0])
    }

    @Test fun diffusionPreservesAlphaAndHandlesPartialCells() {
        val pixels=intArrayOf(-1,0x40000000,0xff111111.toInt(),0,0x20ffffff,0)
        FloydSteinberg(3,2,0f).band(pixels,2)
        assertArrayEquals(intArrayOf(-1,0x40ffffff,0xff000000.toInt(),0,0x20ffffff,0),pixels)
        val dark=intArrayOf(0xffbbbbbb.toInt())
        FloydSteinberg(1,1,1f).band(dark,1)
        assertEquals(0xff000000.toInt(),dark[0])
    }

    @Test fun matricesCoverAllThresholdsOnce() {
        for (n in matrixSizes) {
            val tiles=listOf(Dither.Bayer,Dither.Cluster,Dither.Lines).map { thresholdTile(it,n).toList() }
            for (tile in tiles) assertEquals((0 until n*n).toList(),tile.sorted())
            if (n>=4) assertEquals(3,tiles.distinct().size)
        }
    }

    @Test fun fillAndFinalEffectsDoNotChangeSilhouetteOrHistory() {
        val layer=photo.copy(stroke=10f,strokeAlpha=1f)
        val next=layer.copy(fillOpacity=.5f,opacity=.75f,blend=LayerBlend.Multiply,
            dither=Dither.Cluster,ditherMatrix=4,ditherWeight=.35f,ditherSize=3f)
        assertEquals(layer.effectKey(),next.effectKey())
        assertEquals(1f,next.strokeAlpha,0f)
        val history=History(doc.replace(layer)).commit(doc.replace(next))
        assertEquals(next,history.undo().redo().current.layers.single())
    }

    private fun clean(data:ByteArray):ByteArray {
        val f=java.io.File.createTempFile("payload","tmp")
        return try {
            f.writeBytes(data)
            val out=java.io.ByteArrayOutputStream()
            ImagePayload.copy(f,out)
            out.toByteArray()
        } finally { f.delete() }
    }

    @Test fun pngAndJpegStripTagsAndPreserveEncodedImageBytes() {
        for ((format,original) in listOf("png" to png,"jpeg" to jpeg)) {
            val marker=if (format=="jpeg") byteArrayOf(-1,-32,0,7)+"JFIF\u0000".toByteArray()+
                byteArrayOf(-1,-31,0,8)+"Exif!!".toByteArray()+
                byteArrayOf(-1,-2,0,8)+"secret".toByteArray()
                else byteArrayOf(0,0,0,6)+"tEXtsecret".toByteArray()+ByteArray(4)
            val at=if(format=="jpeg") 2 else 33
            val tagged=original.copyOfRange(0,at)+marker+original.copyOfRange(at,original.size)
            val result=clean(tagged)
            val bytes=result.toString(Charsets.ISO_8859_1)
            for(tag in listOf("secret","tEXt","Exif","JFIF")) assertFalse(bytes.contains(tag))
            assertArrayEquals(original,result)
        }
    }

    @Test fun webpStripsAncillaryChunksAndRewritesContainerSize() {
        fun chunk(id:String,data:ByteArray)=id.toByteArray()+byteArrayOf(data.size.toByte(),0,0,0)+data+ByteArray(data.size%2)
        fun riff(chunks:ByteArray)="RIFF".toByteArray()+byteArrayOf((chunks.size+4).toByte(),0,0,0)+"WEBP".toByteArray()+chunks
        fun header(flags:Int)=chunk("VP8X",byteArrayOf(flags.toByte())+ByteArray(9))
        val pixels=chunk("ALPH",byteArrayOf(1,2,3))+chunk("VP8 ",byteArrayOf(4,5))
        val tags=listOf("EXIF","ICCP","XMP ").map { chunk(it,"secret".toByteArray()) }.reduce { a,b -> a+b }
        assertArrayEquals(riff(header(16)+pixels),clean(riff(header(62)+tags+pixels)))
    }

    @Test fun fillPickerShowsTransparencyAndCurrentColorFirstWithoutDuplicates() {
        assertTrue(fillColors.size>=80)
        for (color in listOf(0,-1,0xff171717.toInt(),0xff824256.toInt())) {
            val choices=wellChoices(color)
            assertEquals(0,choices.first())
            assertEquals(if (color==0) 0 else 1,choices.indexOf(color))
            assertEquals(choices.distinct(),choices)
            assertTrue(choices.containsAll(swatches))
        }
    }

    @Test fun clearLettersCutThroughOnlyTheirOwnBackground() {
        val layer=photo.copy(kind=Kind.Artistic,photo=null,text="Hello",color=0,backdrop=-1,arc=.5f,
            runs=listOf(Run(0,2,3,null),Run(2,4,4,0xff0099aa.toInt())))
        val mask=requireNotNull(layer.cutoutMask())
        assertEquals(-1,mask.color)
        assertNull(mask.backdrop)
        assertEquals(layer.arc,mask.arc,0f)
        assertEquals(layer.runs.first(),mask.runs.first())
        assertEquals(Run(2,4,4,0),mask.runs.last())
        assertNull(layer.copy(backdrop=null).cutoutMask())
        assertNull(layer.copy(gradient=-1).cutoutMask())
        assertNull(layer.copy(photo="source").cutoutMask())
        assertNull(layer.copy(kind=Kind.Shape).cutoutMask())
    }

    @Test fun transparentWordKeepsTheRestOfAParagraphPainted() {
        val layer=photo.copy(kind=Kind.Paragraph,photo=null,text="One two",color=-1,backdrop=0xff446688.toInt())
        assertNull(layer.cutoutMask())
        val mask=requireNotNull(layer.copy(runs=listOf(Run(4,7,1,0))).cutoutMask())
        assertEquals(0,mask.color)
        assertEquals(Run(4,7,1,-1),mask.runs.single())
    }

    @Test fun renameKeepsAllProjectsAndSortsFolderNames() {
        val change=folderChange(listOf("Zebra","Cats","Apple"),mapOf("a" to "Cats","b" to "Cats","c" to "Apple"),
            "Cats","birds",rename=true)
        assertEquals(listOf("Apple","birds","Zebra"),change.folders)
        assertEquals(setOf("a","b"),change.affected)
        assertEquals("birds",change.destination)
    }

    @Test fun deleteFolderSeparatesDeleteFromMovingHomeOrToAnotherFolder() {
        val locations=mapOf("a" to "Cats","b" to "Dogs","c" to "","d" to "Cats")
        for (target in listOf(null,"","Dogs")) {
            val change=folderChange(listOf("Cats","Dogs"),locations,"Cats",target)
            assertEquals(listOf("Dogs"),change.folders)
            assertEquals(setOf("a","d"),change.affected)
            assertEquals(target,change.destination)
        }
    }

    @Test fun folderActionsRejectSelfMovesDuplicateNamesAndMissingDestinations() {
        val folders=listOf("Cats","Dogs")
        fun invalid(target:String,rename:Boolean)=runCatching {
            folderChange(folders,emptyMap(),"Cats",target,rename)
        }.isFailure
        assertTrue(invalid("Cats",false))
        assertTrue(invalid("Other",false))
        assertTrue(invalid("Dogs",true))
        assertTrue(invalid("",true))
    }

    @Test fun edgeDragFollowsTheRotatedSkewedEdgeAndPinsBothOppositeCorners() {
        fun world(layer:Layer,p:Corner):Corner {
            val r=Math.toRadians(layer.angle.toDouble())
            val c=Math.cos(r).toFloat()
            val s=Math.sin(r).toFloat()
            return Corner(layer.x+p.x*c-p.y*s,layer.y+p.x*s+p.y*c)
        }
        for (rotation in listOf(-67f,0f,31f,90f,171f)) for(i in 0..3) {
            val l=photo.copy(angle=rotation,skew=18f,skewY=-27f,scale=1.3f,flipX=true)
            val a=world(l,l.corners()[i])
            val b=world(l,l.corners()[(i+1)%4])
            val dx=(b.x-a.x)*.08f
            val dy=(b.y-a.y)*.08f
            val handle=world(l,l.edges()[i])
            val hit=l.cornerAt(handle.x,handle.y,18f,true)!!
            val after=l.skewFrom(hit,dx-dy*.3f,dy+dx*.3f)
            for(j in 0..3) {
                val old=world(l,l.corners()[j])
                val now=world(after,after.corners()[j])
                val moved=j==i || j==(i+1)%4
                assertEquals(old.x+(if(moved) dx else 0f),now.x,.002f)
                assertEquals(old.y+(if(moved) dy else 0f),now.y,.002f)
            }
            val next=after.localPosition(handle.x+dx,handle.y+dy)
            val before=l.localPosition(handle.x,handle.y)
            assertEquals(before.first,next.first,.0001)
            assertEquals(before.second,next.second,.0001)
        }
    }

    @Test fun projectArchivePreservesAssetsAcrossHistoryAndRelinksCopies() {
        val current=doc.replace(photo.copy(photo="cutout",originalPhoto="source",font="font-1_Custom"))
        val previous=doc.replace(photo.copy(photo="patterns/test.png",font="google-pacifico_Pacifico"))
        val history=History(current,listOf(previous),listOf(doc))
        val refs=history.references()
        assertEquals(listOf("cutout","font-1_Custom","google-pacifico_Pacifico","patterns/test.png","source"),refs)
        val stage=java.nio.file.Files.createTempDirectory("picpop-test").toFile()
        try {
            val manifest=java.io.File(stage,"input").apply {writeText("test history")}
            val buffer=java.io.ByteArrayOutputStream()
            ProjectArchive.write(buffer,manifest,refs) { it.byteInputStream() }
            val unpacked=ProjectArchive.read(buffer.toByteArray().inputStream(),stage) {
                assertEquals(manifest.readText(),it.readText())
                refs
            }
            refs.forEach { assertEquals(it,unpacked.getValue(it).readText()) }
            val clone=history.relink(refs.associateWith { "copy-$it" })
            assertEquals("copy-source",clone.current.layers.single().originalPhoto)
            assertEquals("copy-cutout",clone.current.layers.single().photo)
            assertEquals("copy-patterns/test.png",clone.undo().current.layers.single().photo)
            assertEquals("copy-google-pacifico_Pacifico",clone.undo().current.layers.single().font)
            assertEquals("copy-source",clone.redo().current.layers.single().photo)
            assertEquals("source",history.current.layers.single().originalPhoto)
        } finally { stage.deleteRecursively() }
    }

    @Test fun rejectsMissingAssetsAndUnexpectedPaths() {
        val stage=java.nio.file.Files.createTempDirectory("picpop-bad").toFile()
        try {
            for (path in listOf("../bad","assets/3","")) {
                val out=java.io.ByteArrayOutputStream()
                java.util.zip.ZipOutputStream(out).use { zip ->
                    zip.putNextEntry(java.util.zip.ZipEntry("picpop-1/document.json"))
                    zip.write(1)
                    if(path.isNotEmpty()) {
                        zip.putNextEntry(java.util.zip.ZipEntry(path))
                        zip.write(2)
                    }
                }
                assertTrue(runCatching {
                    ProjectArchive.read(out.toByteArray().inputStream(),stage) { listOf("photo") }
                }.isFailure)
            }
        } finally { stage.deleteRecursively() }
    }

    @Test fun mirrorIsInCanvasAxesEvenAfterRotationAndSkew() {
        for (angle in listOf(0f,45f,90f,170f)) for (horizontal in listOf(true,false)) {
            val layer=photo.copy(angle=angle,skew=30f,skewY=-15f,flipY=true,scale=.7f)
            val reflected=layer.mirror(horizontal)
            val (u,v)=layer.localPosition(135f,62f)
            val (a,b)=reflected.localPosition(if(horizontal)65f else 135f,if(horizontal)62f else 38f)
            assertEquals(u,a,.0001)
            assertEquals(v,b,.0001)
            assertEquals(layer,reflected.mirror(horizontal))
        }
    }

    @Test fun globalShadowDirectionIgnoresObjectAndCanvasTransforms() {
        val layer=photo.copy(shadow=8f,shadowX=3f,shadowY=4f,angle=75f,skewY=15f,flipX=true)
        val offset=layer.shadowOffset(90f)
        assertEquals(0f,offset.x,.001f)
        assertEquals(5f,offset.y,.001f)
        assertEquals(offset,layer.mirror(false).shadowOffset(90f))
        assertEquals(Corner(3f,4f),layer.shadowOffset(null))
        val rotated=doc.copy(layers=listOf(layer),shadowAngle=180f).turn(true)
        assertEquals(-5f,rotated.layers.single().shadowOffset(rotated.shadowAngle).x,.001f)
    }

    @Test fun resizeAndQuarterTurnsPreserveLayerScaleAndOffsets() {
        val changed=doc.resize(250,80,50f,-20f)
        assertEquals(photo.copy(x=150f,y=30f),changed.layers.single())
        assertEquals(changed,changed.turn(true).turn(false))
        assertEquals(photo.scale,changed.turn(true).layers.single().scale)
        assertEquals(80,changed.turn(true).width)
        assertEquals(250,changed.turn(true).height)
        assertFalse(validSize(8192,8192))
    }

    @Test fun skewSideSlidesVerticallyAndKeepsLeftEdgeFixed() {
        val handle=photo.cornerAt(200f,50f,10f,true)!!
        val result=photo.skewFrom(handle,6f,50f)
        assertEquals(0f,result.skew,0f)
        assertEquals(.25f,result.shearY,.001f)
        assertEquals(50f,result.edges()[3].y+result.y,.001f)
        assertEquals(100f,result.edges()[1].y+result.y,.001f)
        val clamped=result.withSkew(true,60f).withSkew(false,60f)
        assertTrue(clamped.shear*clamped.shearY<.91f)
    }

    @Test fun reducedFillZoomRepeatsAnUnscaledSourceTile() {
        val layer=photo.copy(fillZoom=.5f)
        assertEquals(.5f,layer.fillFrame(200,100).factor,.001f)
        assertEquals(.2f,layer.moveFill(110f,0f,200,100).offsetX,.001f)
    }

    @Test fun effectPreviewIgnoresTransformsButTracksPixelChanges() {
        val layer=photo.copy(stroke=10f,glow=8f,shadow=12f)
        val key=layer.effectKey()
        assertEquals(key,layer.copy(x=9f,y=23f,scale=2f,skew=42f,angle=90f,
            opacity=.5f,flipX=true,flipY=true).effectKey())
        assertNotEquals(key,layer.copy(stroke=11f).effectKey())
        assertEquals(key,layer.copy(shadowX=4f,strokeColor=0,glowColor=0).effectKey())
        assertNotEquals(key,layer.copy(glowSpread=4f).effectKey())
        assertNotEquals(key,layer.copy(photo="new").effectKey())
    }

    @Test fun skewSlidesTopEdgeAndAnchorsBottom() {
        val result=photo.skewFrom(Corner(0f,0f),100f,75f)
        assertEquals(-45f,result.skew,.001f)
        assertEquals(100f,result.x+result.corners().first().x,.001f)
        assertEquals(0f,result.x+result.corners().last().x,.001f)
        assertEquals(photo.scale,result.scale)
    }

    @Test fun skewFollowsRotatedScaledLayerAndClampsAtSliderLimits() {
        val rotated=photo.copy(angle=90f,scale=2f,flipY=true)
        val corner=Corner(0f,250f)
        val result=rotated.skewFrom(corner,50f,200f)
        assertEquals(45f,result.skew,.001f)
        assertEquals(150f,result.y,.001f)
        assertEquals(100f,result.x,.001f)
        val limited=result.skewFrom(Corner(0f,450f),0f,3000f)
        assertEquals(60f,limited.skew,.001f)
        assertEquals(-150f,limited.y+limited.corners().first().x,.001f)
    }

    @Test fun captionSpaceKeepsPhotoSize() {
        for (edge in Edge.entries) {
            val d = doc.extend(edge,75)
            val left = edge==Edge.Left
            val top = edge==Edge.Top
            assertEquals(photo.copy(x=if(left) 175f else 100f,y=if(top) 125f else 50f),d.layers.single())
            assertEquals(if(left || edge==Edge.Right) 275 else 200,d.width)
            assertEquals(if(top || edge==Edge.Bottom) 175 else 100,d.height)
        }
    }
    @Test fun hitTestsUseTransformedGeometry() {
        val oval = photo.copy(mask=Mask.Oval,angle=90f,scale=.5f)
        assertTrue(oval.contains(100f,90f))
        assertFalse(oval.contains(130f,50f))
        assertFalse(oval.contains(120f,90f))
    }
    @Test fun topmostUnlockedVisibleLayerWins() {
        val word = photo.copy(id="word")
        val d = doc.copy(layers=listOf(photo,word))
        assertEquals(word,d.hit(100f,50f))
        assertEquals(photo,d.replace(word.copy(locked=true)).hit(100f,50f))
        assertEquals(photo,d.replace(word.copy(visible=false)).hit(100f,50f))
    }
    @Test fun historyBranchesAndRetainsStyles() {
        val text = photo.copy(kind=Kind.Artistic,text="Go!",runs=listOf(Run(0,2,3,-1)))
        val typed = doc.replace(text)
        val h = History(doc).commit(typed)
        assertEquals(doc,h.undo().current)
        assertEquals(typed,h.undo().redo().current)
        assertTrue(h.undo().commit(doc.extend(Edge.Left,1)).future.isEmpty())
        assertEquals(h,h.commit(typed))
    }
    @Test fun historyIsBounded() {
        val end = (1..50).fold(History(doc)) { h,n -> h.commit(doc.extend(Edge.Right,n)) }
        assertEquals(30,end.past.size)
    }
    @Test(expected=IllegalArgumentException::class) fun preventOversizeCanvas() {
        Document(4096,3000).extend(Edge.Bottom,1000)
    }
    @Test fun handleModesCycleBackToScale() {
        assertEquals(HandleMode.Skew,HandleMode.Scale.next())
        assertEquals(HandleMode.Free,HandleMode.Skew.next())
        assertEquals(HandleMode.Scale,HandleMode.Free.next())
    }

    @Test fun freeCornerResizesAxesIndependentlyWithoutChangingContent() {
        val wide=photo.stretchFrom(Corner(200f,100f),100f,0f)
        assertEquals(photo.copy(x=150f,stretchX=1.5f),wide)
        val tall=photo.stretchFrom(Corner(0f,0f),0f,-100f)
        assertEquals(photo.copy(y=0f,stretchY=2f),tall)
        val compressed=photo.stretchFrom(Corner(0f,0f),800f,900f)
        assertTrue(compressed.stretchX>0f && compressed.stretchY>0f)
        assertNotNull(compressed.cornerAt(200f,100f,1f))
    }

    @Test fun freeCornerTracksFingerAndAnchorsDiagonalAfterTransforms() {
        for (rotation in listOf(-67f,0f,31f,90f,171f)) for (i in 0..3) {
            val l=photo.copy(angle=rotation,skew=18f,skewY=-27f,scale=1.3f,
                stretchX=.75f,stretchY=1.6f,flipX=i%2==0,flipY=i<2)
            val r=Math.toRadians(rotation.toDouble())
            val c=Math.cos(r).toFloat()
            val s=Math.sin(r).toFloat()
            val p=l.corners()[i]
            val vx=p.x*c-p.y*s
            val vy=p.y*c+p.x*s
            val corner=l.cornerAt(l.x+vx,l.y+vy,1f)!!
            val result=l.stretchFrom(corner,28f,-16f)
            assertNotNull(result.cornerAt(corner.x+28f,corner.y-16f,.001f))
            assertNotNull(result.cornerAt(l.x-vx,l.y-vy,.001f))
            assertEquals(l.angle,result.angle)
            assertEquals(l.scale,result.scale)
        }
    }

    @Test fun cornerDragPinsOppositeCorner() {
        val corner=requireNotNull(photo.cornerAt(200f,100f,15f))
        val enlarged=photo.resizeFrom(corner,200f,100f)
        assertEquals(2f,enlarged.scale,.001f)
        assertNotNull(enlarged.cornerAt(0f,0f,1f))
        assertNotNull(enlarged.cornerAt(400f,200f,1f))
    }
    @Test fun rotatedOvalCornerCanBeDraggedOutsideTheMask() {
        val item=photo.copy(mask=Mask.Oval,angle=90f)
        assertFalse(item.contains(50f,150f))
        val corner=requireNotNull(item.cornerAt(50f,150f,16f))
        val enlarged=item.resizeFrom(corner,-50f,100f)
        assertNotNull(enlarged.cornerAt(150f,-50f,1f))
        assertEquals(1.5f,enlarged.scale,.001f)
    }
    @Test fun noHandlesForLockedHiddenOrCenter() {
        assertNull(photo.copy(locked=true).cornerAt(0f,0f,10f))
        assertNull(photo.copy(visible=false).cornerAt(0f,0f,10f))
        assertNull(photo.copy(scale=.01f).cornerAt(100f,50f,20f))
    }
    @Test fun skewUsesSameGeometryForSelectionAndDrawing() {
        val item=photo.copy(skew=45f)
        assertTrue(item.contains(220f,90f))
        assertFalse(item.contains(10f,90f))
        assertNotNull(item.cornerAt(250f,100f,1f))
        assertEquals(-150f,item.corners().first().x,.001f)
    }
    @Test fun flipChangesTriangleHitTest() {
        val triangle=photo.copy(mask=Mask.Triangle)
        assertFalse(triangle.contains(150f,10f))
        assertTrue(triangle.copy(flipY=true).contains(150f,10f))
    }
    @Test fun editedAppearanceSurvivesUndoAndCanvasExpansion() {
        val styled=photo.copy(opacity=.3f,stroke=4f,gradient=-1,artwork="star",contrast=1.5f,fillZoom=2f)
        val history=History(doc).commit(doc.replace(styled)).commit(doc.replace(styled).extend(Edge.Top,100))
        assertEquals(styled,history.undo().current.layers.single())
        assertEquals(styled.copy(y=150f),history.undo().redo().current.layers.single())
    }
    private fun stack() = doc.copy(layers=listOf("a","b","c","d").map { photo.copy(id=it) })
    private fun Document.ids() = layers.joinToString("") { it.id }

    @Test fun arrangeUsesPaintOrder() {
        val d=stack()
        assertEquals("acdb",d.arrange("b",Order.Front).ids())
        assertEquals("acbd",d.arrange("b",Order.Forward).ids())
        assertEquals("acbd",d.arrange("c",Order.Backward).ids())
        assertEquals("cabd",d.arrange("c",Order.Back).ids())
        assertSame(d,d.arrange("a",Order.Backward))
        assertSame(d,d.arrange("d",Order.Forward))
        assertEquals("b",d.arrange("b",Order.Front).hit(50f,50f)?.id)
    }
    @Test fun dragUsesReversedDrawerIndicesAndSingleUndo() {
        val d=stack()
        val result=d.moveToRow("a",1)
        assertEquals("bcad",result.ids())
        assertEquals("abcd",d.ids())
        assertEquals(d,History(d).commit(result).undo().current)
        assertSame(d,d.moveToRow("c",1))
        assertSame(d,d.moveToRow("gone",0))
    }
    @Test fun rotatedFillCoversAllMaskCornersAtEveryAngle() {
        for (degrees in -180..180 step 5) {
            val item=photo.copy(fillAngle=degrees.toFloat())
            val frame=item.fillFrame(300,400)
            val a=Math.toRadians(degrees.toDouble())
            for (x in listOf(-100,100)) for (y in listOf(-50,50)) {
                val u=x*Math.cos(a)+y*Math.sin(a)
                val v=y*Math.cos(a)-x*Math.sin(a)
                assertTrue(Math.abs(u)+frame.travelX<=150*frame.factor+.001)
                assertTrue(Math.abs(v)+frame.travelY<=200*frame.factor+.001)
            }
        }
    }
    @Test fun panningRespectsShapeAndFillRotation() {
        val item=photo.copy(angle=90f,fillAngle=90f,fillZoom=2f)
        val panned=item.moveFill(20f,0f,200,200)
        assertTrue(panned.offsetX<0)
        assertEquals(0f,panned.offsetY,.001f)
        assertEquals(item,panned.copy(offsetX=0f,offsetY=0f))
        assertTrue(item.copy(flipY=true).moveFill(20f,0f,200,200).offsetX>0)
    }
    @Test fun tiledFillsWrapWhileOrdinaryPhotosStopAtEdges() {
        val item=photo.copy(fillZoom=2f)
        assertEquals(1f,item.moveFill(510f,0f,200,100).offsetX,.001f)
        val tiled=item.copy(repeatFill=true)
        assertEquals(.1f,tiled.moveFill(410f,0f,200,100).offsetX,.001f)
        assertEquals(0f,photo.moveFill(50f,20f,200,100).offsetX,0f)
    }
    @Test fun fontMetadataSelectsNativeFileRatherThanInventingWeights() {
        val regular="""fonts {
            style: "normal"
            weight: 400
            filename: "Example[wdth,wght].ttf"
        }"""
        val italic="""fonts { style: "italic" weight: 400 filename: "Slanted.ttf" }"""
        val light="""fonts { style: "normal" weight: 300 filename: "Light.ttf" }"""
        assertEquals("Example[wdth,wght].ttf",primaryFile(italic+light+regular))
        assertEquals("Slanted.ttf",primaryFile(italic))
        assertEquals("Light.ttf",primaryFile(light))
        assertEquals("bebasneue",Family("Bebas Neue","display").slug)
    }
    @Test fun changingFontPagesKeepsOldLazyKeysValid() {
        val families=List(1911) { Family("Face $it","serif") }
        val local=MutableList(13) { "Local $it" }
        val old=fontRows(true,local,families)
        val current=fontRows(false,local,families)
        local.clear()
        assertEquals(families[13].key,old[13].first)
        assertEquals(1911,old.size)
        assertEquals("Local 12",current[12].first)
        assertEquals(13,current.size)
        assertNull(current.last().second)
    }
    @Test fun copyDragAndDropPreservesSourceAndOrder() {
        val d=stack()
        val source=d.layers[1]
        val twin=source.copy(id="z")
        val preview=d.copyAbove(source,twin)
        assertEquals("abzcd",preview.ids())
        assertEquals(source.x,preview.layers[2].x,0f)
        val end=preview.replace(twin.copy(x=222f,y=110f))
        assertEquals(source,end.layers[1])
        assertEquals(d,History(d).commit(end).undo().current)
        assertSame(d,d.copyAbove(source.copy(locked=true),twin))
    }
    @Test fun transparentMasksNeverGenerateRectangleEffects() {
        val field=AlphaField(7,7,ByteArray(49))
        assertTrue(field.spread(40f).all { it==0.toByte() })
        for (side in StrokeSide.entries) assertTrue(field.stroke(6f,side).all { it==0.toByte() })
        assertTrue(photo.copy(originalPhoto="original",photo="empty").contains(100f,50f))
    }
    @Test fun strokePlacementFollowsVisiblePixels() {
        val pixels=ByteArray(81) { if (it%9 in 3..5 && it/9 in 3..5) (-1).toByte() else 0 }
        val field=AlphaField(9,9,pixels)
        val outer=field.stroke(1f,StrokeSide.Outside)
        val inner=field.stroke(1f,StrokeSide.Inside)
        val centered=field.stroke(2f,StrokeSide.Center)
        assertEquals(255,outer[38].toInt() and 255)
        assertEquals(0,outer[39].toInt())
        assertEquals(255,inner[39].toInt() and 255)
        assertEquals(0,inner[38].toInt())
        assertEquals(0,inner[40].toInt())
        assertTrue(centered[38]==outer[38] && centered[39]==inner[39])
        assertEquals(0,field.spread(1f)[0].toInt())
    }
    @Test fun cutoutAndEffectsSurviveHistory() {
        val cutout=photo.copy(originalPhoto=photo.photo,photo="cutout",glow=5f,shadowSpread=6f,shadowX=-20f)
        val h=History(doc).commit(doc.replace(cutout))
        assertEquals(photo,h.undo().current.layers.single())
        assertEquals(cutout,h.undo().redo().current.layers.single())
    }
}
