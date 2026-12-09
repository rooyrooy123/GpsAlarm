package com.gpsalarm.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpsalarm.app.data.Alarm
import java.time.DayOfWeek

@Composable
fun DayDots(
    days: Int,
    dot: Dp = 22.dp,
    dim: Boolean = false,
    onToggle: ((Int) -> Unit)? = null,
) {
    val on = if (dim) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.secondary
    val onText = if (dim) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSecondary
    val off = MaterialTheme.colorScheme.outlineVariant
    Row(horizontalArrangement = Arrangement.spacedBy(if (dot > 30.dp) 8.dp else 4.dp)) {
        for (d in DayOfWeek.entries) {
            val bit = 1 shl (d.value - 1)
            val active = (days and bit) != 0
            var m = Modifier.size(dot).clip(CircleShape)
            m = if (active) m.background(on) else m.border(1.dp, off, CircleShape)
            if (onToggle != null) {
                m = m.clickable(role = Role.Checkbox) { onToggle(days xor bit) }
                    .semantics { selected = active; contentDescription = "${Alarm.dayName(d)}曜日" }
            }
            Box(m, contentAlignment = Alignment.Center) {
                Text(
                    Alarm.dayName(d),
                    fontSize = if (dot > 30.dp) 15.sp else 11.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) onText else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
