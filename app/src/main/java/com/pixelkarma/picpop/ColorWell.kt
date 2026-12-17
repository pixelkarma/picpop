package com.pixelkarma.picpop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

// Keep the existing presets and add light, medium and deep shades for each hue.
internal val fillColors=(listOf(0,-1) + listOf(
    0xECEFF1,0xCBD5E1,0x94A3B8,0x64748B,0x334155,0x0F172A,0x000000,
    0xFEE2E2,0xFCA5A5,0xEF4444,0xB91C1C,0x7F1D1D,
    0xFFEDD5,0xFDBA74,0xF97316,0xC2410C,0x7C2D12,
    0xFEF9C3,0xFDE047,0xEAB308,0xA16207,0x713F12,
    0xECFCCB,0xBEF264,0x84CC16,0x4D7C0F,0x365314,
    0xDCFCE7,0x86EFAC,0x22C55E,0x15803D,0x14532D,
    0xCCFBF1,0x5EEAD4,0x14B8A6,0x0F766E,0x134E4A,
    0xCFFAFE,0x67E8F9,0x06B6D4,0x0E7490,0x164E63,
    0xDBEAFE,0x93C5FD,0x3B82F6,0x1D4ED8,0x1E3A8A,
    0xE0E7FF,0xA5B4FC,0x6366F1,0x4338CA,0x312E81,
    0xEDE9FE,0xC4B5FD,0x8B5CF6,0x6D28D9,0x4C1D95,
    0xFAE8FF,0xF0ABFC,0xD946EF,0xA21CAF,0x701A75,
    0xFCE7F3,0xF9A8D4,0xEC4899,0xBE185D,0x831843,
    0xFFE4E6,0xFDA4AF,0xF43F5E,0xBE123C,0x881337,
    0xFF0000,0x00FF00,0x0000FF,0x00FFFF,0xFF00FF,0xFFFF00,0x171717
).map { it or 0xff000000.toInt() } + swatches).distinct()

internal fun wellChoices(current:Int) = (listOf(0,current)+fillColors).distinct()

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.checkerboard(step:Float) {
    drawRect(Color.White)
    for(y in 0 until ceil(size.height/step).toInt())
        for(x in y%2 until ceil(size.width/step).toInt() step 2)
            drawRect(Color(0xFFBFC3C9),Offset(x*step,y*step),Size(step,step))
}

@Composable
private fun WellPreview(value:Int) {
    val shape=MaterialTheme.shapes.small
    Canvas(Modifier.fillMaxWidth().height(44.dp).clip(shape)
        .border(1.dp,MaterialTheme.colorScheme.outline,shape)) {
        if (value ushr 24 < 255) {
            checkerboard(10.dp.toPx())
        }
        drawRect(Color(value))
    }
}

@Composable
internal fun ColorWell(label:String,value:Int,modifier:Modifier=Modifier,allowTransparent:Boolean=true,select:(Int)->Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier.clip(MaterialTheme.shapes.small).clickable(role=Role.Button) {open=true}
        .semantics { stateDescription=if(value==0) "Transparent" else "#%06X".format(value and 0xffffff) }
        .padding(4.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,style=MaterialTheme.typography.labelLarge)
        WellPreview(value)
    }
    if (open) {
        val colors=remember(value,allowTransparent) { wellChoices(value).filter { allowTransparent || it!=0 } }
        ColorPopup(label,value,colors,dismiss={open=false}) {
            open=false
            select(it)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorPopup(label:String,value:Int,colors:List<Int>,dismiss:()->Unit,
                        selectedName:String?=null,done:(()->Unit)?=null,select:(Int)->Unit) {
    AlertDialog(onDismissRequest=dismiss,title={Text(label)},text={
        Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment=Alignment.CenterHorizontally) {
            FlowRow(horizontalArrangement=Arrangement.Center) {
                colors.forEach { ink -> Swatch(ink,ink==value,select) }
            }
            if (selectedName!=null) Text(selectedName,Modifier.padding(top=8.dp))
        }
    },confirmButton={
        if (done!=null) TextButton(done) { Text("Done") }
        else TextButton(dismiss) { Text("Cancel") }
    },dismissButton={
        if (done!=null) TextButton(dismiss) { Text("Cancel") }
    })
}
