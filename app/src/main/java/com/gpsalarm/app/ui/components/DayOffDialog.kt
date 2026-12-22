package com.gpsalarm.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.schedule.SkipLock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun DayOffDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var checked by remember { mutableStateOf(false) }
    var wait by remember { mutableIntStateOf(5) }
    val ctx = LocalContext.current
    var restCount by remember { mutableStateOf<Int?>(null) }
    var lockedCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        restCount = AlarmRepository.countRestOfToday(ctx)
        lockedCount = AlarmRepository.countLockedToday(ctx)
    }
    LaunchedEffect(Unit) {
        while (wait > 0) { delay(1000); wait-- }
    }
    val today = LocalDate.now().format(DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPANESE))

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("$today は休み？") },
        text = {
            Column {
                restCount?.let { n ->
                    if (n > 0) Text("今日このあとのアラーム $n 件も鳴らなくなります。", color = MaterialTheme.colorScheme.error)
                }
                if (lockedCount > 0) {
                    Text("鳴る ${SkipLock.minutes(ctx)} 分前を過ぎた $lockedCount 件は、そのまま鳴ります。")
                }
                Text("今日いっぱい、二度寝しても再び鳴りません。", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().clickable { checked = !checked },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = checked, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text("今日の予定を確認した")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = checked && wait == 0,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(if (wait > 0) "休みにする ($wait)" else "休みにする") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("やめる") } },
    )
}
