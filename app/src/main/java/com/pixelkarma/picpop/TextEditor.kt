package com.pixelkarma.picpop

import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import android.text.*
import android.text.style.*
import android.widget.EditText
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

// Show transparent runs in the editor while retaining their real color in the document.
private class TransparentInk : CharacterStyle(), UpdateAppearance {
    override fun updateDrawState(paint:TextPaint) {
        paint.color=0xff344258.toInt()
        paint.bgColor=0xffdbeafe.toInt()
    }
}

private fun Layer.editableText()=SpannableString(styled()).apply {
    for (span in getSpans(0,length,ForegroundColorSpan::class.java)) {
        if (span.foregroundColor!=0) continue
        setSpan(TransparentInk(),getSpanStart(span),getSpanEnd(span),getSpanFlags(span))
        removeSpan(span)
    }
}

// Android's selection offsets and stored run boundaries are both UTF-16.
private fun Spanned.runs(): List<Run> = buildList {
    var i = 0
    while (i < length) {
        val end = nextSpanTransition(i,length,CharacterStyle::class.java)
        var flags = 0
        var color: Int? = null
        for (span in getSpans(i,end,CharacterStyle::class.java)) {
            if (getSpanFlags(span) and Spanned.SPAN_COMPOSING != 0) continue
            when (span) {
            is StyleSpan -> flags = flags or span.style
            is UnderlineSpan -> flags = flags or 4
            is StrikethroughSpan -> flags = flags or 8
            is TransparentInk -> color=0
            is ForegroundColorSpan -> color = span.foregroundColor
            }
        }
        if (flags != 0 || color != null) add(Run(i,end,flags,color))
        i = end
    }
}

private fun EditText.format(flag: Int = 0, ink: Int? = null) {
    val source = text
    if (source.isEmpty()) return
    val a = if (selectionStart == selectionEnd) 0 else minOf(selectionStart, selectionEnd)
    val b = if (selectionStart == selectionEnd) source.length else maxOf(selectionStart, selectionEnd)
    val existing = source.runs()
    val cuts = (listOf(0,a,b,source.length) + existing.flatMap { listOf(it.start,it.end) }).distinct().sorted()
    val inside = existing.filter { it.start < b && it.end > a }
    val remove = inside.filter { it.flags and flag != 0 }.sumOf { minOf(it.end,b)-maxOf(it.start,a) } == b-a
    val updated = cuts.zipWithNext().mapNotNull { (start,end) ->
        val old = existing.firstOrNull { start in it.start until it.end }
        var flags = old?.flags ?: 0
        var color = old?.color
        if (start in a until b) {
            flags = if (remove) flags and flag.inv() else flags or flag
            if (ink != null) color = ink
            if (ink == null && flag == 0) { color = null; flags = 0 }
        }
        if (color == null && flags == 0) null else Run(start,end,flags,color)
    }
    setText(Layer(Kind.Artistic,0f,0f,0f,0f,text=source.toString(),runs=updated).editableText())
    setSelection(a,b)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditor(layer: Layer, apply: (Layer) -> Unit,selectionChanged:(IntRange?)->Unit, spacing:@Composable ()->Unit, formatting:@Composable ()->Unit) {
    val context = LocalContext.current
    val field = remember(layer.id) {
        object:EditText(context) {
            override fun onSelectionChanged(start:Int,end:Int) {
                super.onSelectionChanged(start,end)
                selectionChanged(if (start>=0 && end>=0 && start!=end)
                    minOf(start,end) until maxOf(start,end) else null)
            }
        }.apply {
            background=null
            setSingleLine(layer.kind == Kind.Artistic)
            maxLines = if (layer.kind == Kind.Artistic) 1 else 6
            filters = arrayOf(InputFilter.LengthFilter(4000))
            setText(layer.editableText())
            setSelection(length())
            hint = "Enter text"
            setTextColor(if (layer.color==0) 0xff171717.toInt() else layer.color)
            setBackgroundColor(if (android.graphics.Color.luminance(layer.color) > .45f) 0xff303030.toInt() else -1)
            setHintTextColor(0xff888888.toInt())
        }
    }
    val font=layer.font
    val info by produceState(FontInfo(),font) {
        value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Fonts.info(font) }
    }
    var tab by remember { mutableIntStateOf(0) }
    var browsing by remember { mutableStateOf(false) }
    fun sync(chosen:String=font) {
        val content=field.text
        val value=if (layer.kind==Kind.Artistic) content.toString().replace('\n',' ') else content.toString()
        apply(layer.copy(text=value,runs=content.runs(),font=chosen,fontAxes=if (chosen==font) layer.fontAxes else emptyMap()).measured())
    }
    val latest by rememberUpdatedState({ sync() })
    DisposableEffect(field) {
        val watcher=object: TextWatcher {
            override fun afterTextChanged(s: Editable?) { latest() }
            override fun beforeTextChanged(s: CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s: CharSequence?,start:Int,before:Int,count:Int) {}
        }
        field.addTextChangedListener(watcher)
        onDispose { field.removeTextChangedListener(watcher) }
    }
    Column {
        key(layer.id) {
            AndroidView(factory={field},update={it.typeface=Fonts.face(font,values=layer.fontAxes)},
                modifier=Modifier.fillMaxWidth().heightIn(min=52.dp,max=140.dp))
        }
        TabRow(tab) {
            listOf("Text","Spacing","Distort").forEachIndexed { i,title ->
                Tab(i==tab,{tab=i}) {
                    Text(title,Modifier.padding(vertical=12.dp),style=MaterialTheme.typography.labelMedium,maxLines=1)
                }
            }
        }
        Column(Modifier.padding(vertical=6.dp)) {
            when(tab) {
                0 -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
                    listOf("Bold","Italic","Underline","Strikethrough").forEachIndexed { i,label ->
                        IconButton({field.format(1 shl i)},Modifier.semantics { contentDescription=label }) {
                            Text("BIUS"[i].toString(),fontWeight=if(i==0) FontWeight.Bold else FontWeight.Normal,
                                fontStyle=if (i==1) FontStyle.Italic else FontStyle.Normal,
                                textDecoration=when(i) { 2 -> TextDecoration.Underline; 3 -> TextDecoration.LineThrough; else -> null })
                        }
                    }
                    IconButton({browsing=true},Modifier.semantics { contentDescription="Choose font" }) {
                        Text("Aa",style=MaterialTheme.typography.titleMedium)
                    }
                    TextButton({field.format()}) {Text("Clear")}
                }
                1 -> spacing()
                2 -> formatting()
            }
            if (tab!=2) FontControls(info,layer,tab==1) { values ->
                apply(layer.copy(fontAxes=values).measured())
            }
        }
    }
    if (browsing) FontBrowser(sample=field.text.toString(),selected=font,
        choose={sync(it); browsing=false},close={browsing=false})
}

