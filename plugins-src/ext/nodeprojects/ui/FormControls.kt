package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 输入框：标签在上，淡色底，无下划线；壁纸和实底上都可读 */
@Composable
internal fun FormField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    hint: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    mono: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    Column(modifier) {
        if (label.isNotEmpty()) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = subtle(), modifier = Modifier.padding(start = 2.dp, bottom = 5.dp))
        }
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(LocalContentColor.current.copy(alpha = 0.07f)).padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(placeholder, fontSize = 14.sp, fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default, color = subtle(0.38f), maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = singleLine,
                minLines = minLines,
                textStyle = TextStyle(
                    color = LocalContentColor.current,
                    fontSize = 14.sp,
                    fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (hint != null) Text(hint, fontSize = 11.sp, color = subtle(0.5f), modifier = Modifier.padding(start = 2.dp, top = 4.dp))
    }
}

/** 等分的分段选项，选中项是主色淡底 */
@Composable
internal fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(LocalContentColor.current.copy(alpha = 0.07f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (on) primary.copy(alpha = 0.2f) else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { onSelect(value) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) primary else subtle(0.8f))
            }
        }
    }
}

internal data class EnvEntry(val key: String, val value: String)

/** 环境变量：每行一对 KEY / VALUE，值按原样传递 */
@Composable
internal fun EnvEditor(entries: List<EnvEntry>, onChange: (List<EnvEntry>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("环境变量", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = subtle(), modifier = Modifier.padding(start = 2.dp))
        entries.forEachIndexed { index, entry ->
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FormField(
                    "", entry.key, { onChange(entries.toMutableList().also { list -> list[index] = entry.copy(key = it) }) },
                    Modifier.weight(0.42f), placeholder = "KEY", mono = true,
                )
                FormField(
                    "", entry.value, { onChange(entries.toMutableList().also { list -> list[index] = entry.copy(value = it) }) },
                    Modifier.weight(0.58f), placeholder = "VALUE", mono = true,
                )
                IconButton(onClick = { onChange(entries.toMutableList().also { it.removeAt(index) }) }, Modifier.padding(top = 2.dp).size(40.dp)) {
                    Icon(Icons.Rounded.Close, "删除变量", Modifier.size(18.dp), tint = subtle())
                }
            }
        }
        TextButton(onClick = { onChange(entries + EnvEntry("", "")) }) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("添加变量")
        }
        Text("值可以包含 =，内容不会被转义或展开。", fontSize = 11.sp, lineHeight = 15.sp, color = subtle(0.5f), modifier = Modifier.padding(start = 2.dp))
    }
}
