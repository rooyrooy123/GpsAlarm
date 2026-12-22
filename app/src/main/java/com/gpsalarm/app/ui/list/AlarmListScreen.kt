package com.gpsalarm.app.ui.list

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gpsalarm.app.data.Alarm
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.data.AppDatabase
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.data.ReservedDays
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.schedule.SkipLock
import com.gpsalarm.app.ui.LocalResumeTick
import com.gpsalarm.app.ui.Permissions
import com.gpsalarm.app.ui.components.DayDots
import com.gpsalarm.app.ui.components.DayOffDialog
import com.gpsalarm.app.ui.components.PresenceCard
import com.gpsalarm.app.ui.components.soundIcon
import com.gpsalarm.app.ui.components.soundName
import com.gpsalarm.app.ui.components.stopIcon
import com.gpsalarm.app.ui.components.stopName
import com.gpsalarm.app.ui.theme.TimeText
import java.time.DayOfWeek
import kotlinx.coroutines.launch

private const val FILTER_ALL = "all"
private const val FILTER_ONCE = "once"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmListScreen(onEdit: (Long) -> Unit, onSettings: () -> Unit, onReserve: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val alarms by remember { AppDatabase.get(ctx).alarmDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val prefs = remember { Prefs(ctx) }
    var filter by remember {
        val saved = prefs.listFilter
        val ok = saved == FILTER_ALL || saved == FILTER_ONCE || DayOfWeek.entries.any { it.name == saved }
        mutableStateOf(if (ok) saved else FILTER_ALL)
    }
    LaunchedEffect(filter) { prefs.listFilter = filter }
    var toDelete by remember { mutableStateOf<Alarm?>(null) }
    val resume = LocalResumeTick.current
    var dayOff by remember(resume) { mutableStateOf(prefs.dayOffToday()) }
    var showDayOff by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var selecting by remember { mutableStateOf(false) }
    val sel = selected intersect alarms.map { it.id }.toSet()
    val reserved by ReservedDays.flow.collectAsStateWithLifecycle()

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun endSelect() { selecting = false; selected = emptySet() }
    fun toggleSel(id: Long) { selected = if (id in selected) selected - id else selected + id }

    BackHandler(enabled = selecting) { endSelect() }

    val shown = alarms.filter { a ->
        when (filter) {
            FILTER_ALL -> true
            FILTER_ONCE -> a.isOneShot()
            else -> !a.isOneShot() && a.ringsOn(DayOfWeek.valueOf(filter))
        }
    }
    val next = alarms.mapNotNull { AlarmTime.nextTrigger(it) }.minOrNull()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (selecting) {
                TopAppBar(
                    title = { Text("${sel.size} 件") },
                    navigationIcon = {
                        IconButton(onClick = { endSelect() }) { Icon(Icons.Default.Close, contentDescription = "選択をやめる") }
                    },
                    actions = {
                        TextButton(onClick = { selected = selected + shown.map { it.id } }) { Text("すべて選ぶ") }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text("GPS目覚まし", style = MaterialTheme.typography.titleLarge)
                            if (next != null) {
                                Text("次 ${AlarmTime.format(next)}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    actions = {
                        IconButton(onClick = { selecting = true }) { Icon(Icons.Default.Checklist, contentDescription = "次の 1 回だけ使うアラームを選ぶ") }
                        IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, contentDescription = "設定") }
                    },
                )
            }
        },
        floatingActionButton = {
            if (!selecting) {
                ExtendedFloatingActionButton(
                    onClick = { onEdit(0L) },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("アラームを追加") },
                )
            }
        },
        bottomBar = {
            if (selecting) {
                Surface(tonalElevation = 3.dp) {
                    Button(
                        enabled = sel.isNotEmpty(),
                        onClick = {
                            scope.launch {
                                val r = AlarmRepository.useOnce(ctx, sel)
                                val msg = buildString {
                                    if (r.created.isEmpty()) append("作成済みのため追加なし")
                                    else append(r.created.mapNotNull { AlarmTime.nextTrigger(it) }.sorted()
                                        .joinToString("、") { AlarmTime.format(it) } + " に 1 回だけ鳴ります")
                                    if (r.overlap > 0) append("\n${r.overlap} 件は元のアラームも同じ時刻に鳴ります")
                                }
                                toast(msg)
                                endSelect()
                                filter = FILTER_ONCE
                            }
                        },
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).height(52.dp),
                    ) { Text("次の 1 回だけ鳴らす") }
                }
            }
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp,
                bottom = pad.calculateBottomPadding() + 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!selecting) {
                item { PermissionBanner(onSettings) }
                if (prefs.homeSet || !prefs.homeSsid.isNullOrEmpty()) item { PresenceCard(startExpanded = false) }

                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = {
                                scope.launch {
                                    toast(skipDayMessage(ctx, "今日", AlarmRepository.skipDay(ctx, AlarmTime.today())))
                                }
                            },
                            label = { Text("今日をスキップ") },
                            leadingIcon = { Icon(Icons.Default.EventBusy, contentDescription = null, Modifier.size(18.dp)) },
                        )
                        AssistChip(
                            onClick = {
                                scope.launch {
                                    toast(skipDayMessage(ctx, "明日", AlarmRepository.skipDay(ctx, AlarmTime.today().plusDays(1))))
                                }
                            },
                            label = { Text("明日をスキップ") },
                            leadingIcon = { Icon(Icons.Default.EventBusy, contentDescription = null, Modifier.size(18.dp)) },
                        )
                        AssistChip(
                            onClick = onReserve,
                            label = { Text(if (reserved.isEmpty()) "休みを予約" else "休みを予約 (${reserved.size}日)") },
                            leadingIcon = { Icon(Icons.Default.CalendarMonth, contentDescription = null, Modifier.size(18.dp)) },
                        )
                        if (dayOff) {
                            AssistChip(
                                onClick = { AlarmRepository.undoDayOffNow(ctx); dayOff = false },
                                label = { Text("今日は休み") },
                                leadingIcon = { Icon(Icons.Default.Weekend, contentDescription = null, Modifier.size(18.dp)) },
                                trailingIcon = { Icon(Icons.Default.Close, contentDescription = "休みを取り消す", Modifier.size(18.dp)) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                            )
                        } else {
                            AssistChip(
                                onClick = { showDayOff = true },
                                label = { Text("今日は休み") },
                                leadingIcon = { Icon(Icons.Default.Weekend, contentDescription = null, Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
            }

            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = filter == FILTER_ALL, onClick = { filter = FILTER_ALL }, label = { Text("すべて") })
                    FilterChip(selected = filter == FILTER_ONCE, onClick = { filter = FILTER_ONCE }, label = { Text("1回だけ") })
                    for (d in DayOfWeek.entries) {
                        FilterChip(selected = filter == d.name, onClick = { filter = d.name }, label = { Text(Alarm.dayName(d)) })
                    }
                }
            }

            items(shown, key = { it.id }) { a ->
                AlarmCard(
                    a,
                    source = alarms.firstOrNull { it.id == a.onceFrom && a.onceFrom != 0L },
                    selecting = selecting,
                    checked = a.id in sel,
                    onClick = { if (selecting) toggleSel(a.id) else onEdit(a.id) },
                    onLongClick = { selecting = true; toggleSel(a.id) },
                    onToggle = { on ->
                        scope.launch {
                            if (AlarmRepository.saveByUser(ctx, a.copy(enabled = on)) == null) toast(SkipLock.message(ctx))
                        }
                    },
                    onSkip = { scope.launch { toast(AlarmRepository.toggleSkipNext(ctx, a)) } },
                    onCopy = { scope.launch { AlarmRepository.duplicate(ctx, a); toast("コピーしました") } },
                    onDelete = { toDelete = a },
                )
            }
        }
    }

    if (showDayOff) {
        DayOffDialog(
            onConfirm = {
                AlarmRepository.dayOffNow(ctx)
                dayOff = true
                showDayOff = false
            },
            onDismiss = { showDayOff = false },
        )
    }

    toDelete?.let { a ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("${a.timeText()} を削除") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { if (!AlarmRepository.deleteByUser(ctx, a)) toast(SkipLock.message(ctx)) }
                    toDelete = null
                }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("キャンセル") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlarmCard(
    a: Alarm,
    source: Alarm?,
    selecting: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onSkip: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    val next = AlarmTime.nextTrigger(a)
    val skipping = AlarmTime.hasFutureSkip(a)
    val dim = !a.enabled
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    Card(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.cardColors(
            containerColor = when {
                checked -> MaterialTheme.colorScheme.primaryContainer
                dim -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                else -> MaterialTheme.colorScheme.surface
            },
        ),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selecting) Checkbox(checked = checked, onCheckedChange = { onClick() })
                Text(
                    a.timeText(),
                    style = TimeText.card,
                    color = if (dim) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    if (a.isOneShot()) {
                        Text("1回だけ", style = MaterialTheme.typography.labelLarge, color = faint)
                    } else {
                        DayDots(a.days, dim = dim)
                    }
                    if (a.label.isNotBlank()) {
                        Text(a.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                }
                if (!selecting) Switch(checked = a.enabled, onCheckedChange = onToggle)
            }
            Row(
                Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(soundIcon(a), contentDescription = null, Modifier.size(16.dp), tint = faint)
                Text(" ${soundName(ctx, a)}", style = MaterialTheme.typography.bodySmall, color = faint)
                Spacer(Modifier.width(12.dp))
                Icon(stopIcon(a.stopMethod()), contentDescription = null, Modifier.size(16.dp), tint = faint)
                Text(" ${stopName(a.stopMethod())}", style = MaterialTheme.typography.bodySmall, color = faint)
            }
            if (source != null) {
                Text("${source.timeText()} ${source.daysText()} から 1 回だけ", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = 2.dp))
            }
            if (!selecting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (a.enabled) {
                        Text(
                            if (skipping) "次回スキップ中" else next?.let { AlarmTime.format(it) } ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (skipping) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                        )
                        TextButton(onClick = onSkip) {
                            Text(
                                when {
                                    skipping -> "スキップを取り消す"
                                    a.onceFrom != 0L -> "取りやめる"
                                    else -> "次回をスキップ"
                                }
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onCopy) { Icon(Icons.Default.ContentCopy, contentDescription = "コピー", tint = faint) }
                    IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "削除", tint = faint) }
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun PermissionBanner(onSettings: () -> Unit) {
    val ctx = LocalContext.current
    LocalResumeTick.current
    val missing = buildList {
        if (!Permissions.notifications(ctx)) add("通知")
        if (!Permissions.exactAlarm(ctx)) add("正確なアラーム")
        if (!Permissions.fullScreen(ctx)) add("全画面通知")
    }
    if (missing.isEmpty()) return
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(10.dp))
            Text("${missing.joinToString("、")}が未許可", Modifier.weight(1f), fontWeight = FontWeight.Medium)
            TextButton(onClick = onSettings) { Text("許可する") }
        }
    }
}

private fun skipDayMessage(context: Context, day: String, r: AlarmRepository.DaySkip): String {
    val locked = if (r.locked > 0) "\n鳴る ${SkipLock.minutes(context)} 分前を過ぎた ${r.locked} 件はそのまま鳴ります" else ""
    return when {
        r.skipped > 0 -> "${day}の ${r.skipped} 件をスキップしました$locked"
        r.locked > 0 -> "${day}のアラームは解除できる時間を過ぎています$locked"
        else -> "${day}これから鳴るアラームはありません"
    }
}
