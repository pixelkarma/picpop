package com.pixelkarma.picpop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private fun Float.axisNumber()=toString().removeSuffix(".0")

@Composable
internal fun FontControls(info:FontInfo,layer:Layer,spacing:Boolean,change:(Map<String,Float>)->Unit) {
    if (!info.variable) return
    val values=layer.fontAxes
    if (!spacing) {
        var expanded by remember(layer.font) { mutableStateOf(false) }
        val preset=info.presets.find { it.values==values }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (info.presets.isEmpty()) Text("Variable font",style=MaterialTheme.typography.labelLarge)
                else OutlinedButton({expanded=true},Modifier.fillMaxWidth()) {
                    Text(preset?.name ?: if (values.isEmpty()) "Default" else "Custom",
                        Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
                    Icon(Icons.Default.ArrowDropDown,"Font presets")
                }
                DropdownMenu(expanded,{expanded=false},modifier=Modifier.heightIn(max=320.dp)) {
                    info.presets.forEach { style ->
                        DropdownMenuItem(text={Text(style.name)},onClick={expanded=false; change(style.values)})
                    }
                }
            }
            TextButton({change(emptyMap())},enabled=values.isNotEmpty()) { Text("Reset axes") }
        }
    }
    for (axis in info.axes) if (axis.spacing==spacing) key(layer.font,axis.tag) {
        val value=values[axis.tag]?.coerceIn(axis.min,axis.max) ?: axis.default
        var edit by remember { mutableStateOf<String?>(null) }
        fun set(next:Float) = change(info.coordinates(values+(axis.tag to next)))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(axis.label,Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
            TextButton({set(axis.default)},enabled=value!=axis.default) {Text("Reset")}
            TextButton({edit=value.axisNumber()}) {Text(value.axisNumber())}
        }
        Slider(value,{set(it)},Modifier.fillMaxWidth().semantics {contentDescription=axis.label},
            valueRange=axis.min..axis.max)
        edit?.let { input ->
            val number=input.replace(',','.').toFloatOrNull()?.takeIf { it in axis.min..axis.max }
            AlertDialog(onDismissRequest={edit=null},title={Text(axis.label)},text={
                OutlinedTextField(input,{edit=it.take(16)},Modifier.dialogInputFocus(),singleLine=true,
                    label={Text(axis.tag)},supportingText={Text("${axis.min.axisNumber()} to ${axis.max.axisNumber()}")},
                    keyboardOptions=KeyboardOptions(keyboardType=if(axis.min<0) KeyboardType.Text else KeyboardType.Decimal))
            },confirmButton={TextButton({number?.let(::set); edit=null},enabled=number!=null){Text("OK")}},
                dismissButton={TextButton({edit=null}){Text("Cancel")}})
        }
    }
}
