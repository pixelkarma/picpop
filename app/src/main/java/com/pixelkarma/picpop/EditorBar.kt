package com.pixelkarma.picpop

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// 24dp toolbar glyphs use the same tint and touch targets as the Material icon set.
internal fun glyph(name: String, path: String) =
    ImageVector.Builder(name,24.dp,24.dp,24f,24f)
        .addPath(PathParser().parsePathString(path).toNodes(),fill=SolidColor(Color.Black)).build()

private object Tools {
    val shape = glyph("Object","M12 1L19 11H5Z M2 13H11V22H2Z M18 13A5 5 0 1 0 18 23A5 5 0 1 0 18 13Z")
    val mask = glyph("Mask","M1 6Q12 9 23 6L22 13Q20 20 14 16L12 13L10 16Q4 20 2 13Z M4 10Q5 15 10 12Q8 9 4 10Z M20 10Q16 9 14 12Q19 15 20 10Z")
    val burst = glyph("Effects","M12 0L15 5L21 3L19 9L24 12L19 15L21 21L15 19L12 24L9 19L3 21L5 15L0 12L5 9L3 3L9 5Z M12 7L7 12L12 17L17 12Z")
    val layers = glyph("Layers","M12 2L1 8L12 14L23 8Z M1 12L3 11L12 16L21 11L23 12L12 18Z M1 16L3 15L12 20L21 15L23 16L12 22Z")
    val horizontal = glyph("Flip horizontal","M11 2H13V22H11Z M2 19L9 5V19Z M15 5L22 19H15Z")
    val vertical = glyph("Flip vertical","M2 11H22V13H2Z M5 2L19 9H5Z M5 15H19L5 22Z")
    val photo = glyph("Photo","M2 3H22V21H2Z M4 5V19H20V5Z M5 17L10 11L13 15L16 12L19 17Z M6 7H9V10H6Z")
    val type = glyph("Text","M3 4H21V9H19V7H14V18H17V20H7V18H10V7H5V9H3Z")
    val paragraph = glyph("Paragraph","M3 4H21V6H3Z M3 9H18V11H3Z M3 14H21V16H3Z M3 19H14V21H3Z")
    val duplicate = glyph("Duplicate","M7 2H22V17H7Z M9 4V15H20V4Z M2 7H5V19H17V22H2Z")
    val front = glyph("Front","M3 3H21V5H3Z M12 7L4 15H10V21H14V15H20Z")
    val back = glyph("Back","M3 19H21V21H3Z M12 17L4 9H10V3H14V9H20Z")
    val grip = glyph("Reorder","M7 4H10V7H7Z M14 4H17V7H14Z M7 10H10V13H7Z M14 10H17V13H14Z M7 16H10V19H7Z M14 16H17V19H14Z")
}

@Composable
internal fun PhotoPlaceholder() = Icon(Tools.photo,null,Modifier.size(32.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Grip() = Icon(Tools.grip,null,tint=MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun RowScope.Tool(label: String, icon: ImageVector, enabled: Boolean=true, action: ()->Unit) {
    TextButton(action,Modifier.weight(1f).fillMaxHeight(),enabled=enabled,contentPadding=PaddingValues(0.dp)) {
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Icon(icon,null)
            Text(label,style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Option(label: String, icon: ImageVector, enabled: Boolean=true, action: ()->Unit) {
    DropdownMenuItem(text={ Text(label) },leadingIcon={Icon(icon,null)},enabled=enabled,onClick=action)
}

@Composable
fun EditorBar(e: Editor, addPhoto: ()->Unit, addText: (Kind)->Unit, addShape: ()->Unit, edit: ()->Unit, properties: ()->Unit, mask: (Layer)->Unit, beforeMenu: ()->Unit, layers: ()->Unit) {
    var menu by remember(e.selected) { mutableStateOf("") }
    val target = e.layer
    val editable = target!=null && !target.locked
    fun done(action: ()->Unit) { menu=""; action() }
    Surface(tonalElevation=3.dp) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom+WindowInsetsSides.Horizontal))
            .height(60.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row { Tool("Add",Icons.Default.Add) { beforeMenu(); menu="add" } }
                DropdownMenu(menu=="add",{menu=""}) {
                    Option("Photo",Tools.photo) { done(addPhoto) }
                    Option("Artistic text",Tools.type) { done { addText(Kind.Artistic) } }
                    Option("Paragraph text",Tools.paragraph) { done { addText(Kind.Paragraph) } }
                    Option("Shape",Icons.Default.Star) { done(addShape) }
                }
            }
            Tool("Object",Tools.shape,editable,properties)
            Tool("Effect",Tools.burst,editable,edit)
            if (target?.photo!=null && !target.repeatFill) Tool("Mask",Tools.mask,editable) {mask(target)}
            Tool("Layers",Tools.layers,e.doc.layers.isNotEmpty(),layers)
            Box(Modifier.weight(1f)) {
                Row { Tool("More",Icons.Default.MoreVert,target!=null) { beforeMenu(); menu="more" } }
                if (target!=null) DropdownMenu(menu=="more",{menu=""}) {
                    val row = e.doc.layers.asReversed().indexOfFirst { it.id==target.id }
                    Order.entries.forEach { order ->
                        val icon = when(order) {
                            Order.Front -> Tools.front
                            Order.Forward -> Icons.Default.KeyboardArrowUp
                            Order.Backward -> Icons.Default.KeyboardArrowDown
                            Order.Back -> Tools.back
                        }
                        Option(order.title,icon,editable && order.destination(row,e.doc.layers.lastIndex)!=row) {
                            done { e.commit(e.doc.arrange(target.id,order)) }
                        }
                    }
                    HorizontalDivider()
                    Option("Flip horizontally",Tools.horizontal,editable) { done { e.put(target.mirror(true)) } }
                    Option("Flip vertically",Tools.vertical,editable) { done { e.put(target.mirror(false)) } }
                    HorizontalDivider()
                    Option("Duplicate",Tools.duplicate) { done { e.duplicate(target) } }
                    Option(if (target.locked) "Unlock" else "Lock",Icons.Default.Lock) {
                        done { e.put(target.copy(locked=!target.locked)) }
                    }
                    Option("Deselect",Icons.Default.Close) { done { e.selected=null } }
                    HorizontalDivider()
                    Option("Delete",Icons.Default.Delete,editable) { done { e.commit(e.doc.deleteLayer(target.id)) } }
                }
            }
        }
    }
}
