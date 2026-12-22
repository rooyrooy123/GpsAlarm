package com.gpsalarm.app.ui.reserve

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gpsalarm.app.data.Alarm
import com.gpsalarm.app.data.AppDatabase
import com.gpsalarm.app.data.ReservedDays
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.schedule.SkipLock
import com.gpsalarm.app.ui.theme.withTabular
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val WEEK = listOf(
    DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY,
)
private val MONTH_FMT = DateTimeFormatter.ofPattern("yyyy年 M月", Locale.JAPANESE)
private val DAY_FMT = DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPANESE)
private const val MONTHS_AHEAD = 12L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkipCalendarScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val reserved by ReservedDays.flow.collectAsStateWithLifecycle()
    val alarms by remember { AppDatabase.get(ctx).alarmDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val today = remember { AlarmTime.today() }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var rangeMode by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<LocalDate?>(null) }

    fun apply(days: Set<LocalDate>, add: Boolean) {
        scope.launch {
            val r = if (add) ReservedDays.update(ctx, add = days) else ReservedDays.update(ctx, remove = days)
            if (r.locked.isNotEmpty()) {
                val list = r.locked.joinToString("、") { it.format(DAY_FMT) }
                Toast.makeText(ctx, "$list は、鳴る ${SkipLock.minutes(ctx)} 分前を過ぎたアラームがあるので予約できません", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun onDay(d: LocalDate) {
        if (!rangeMode) {
            apply(setOf(d), add = d !in reserved)
            return
        }
        val a = anchor
        if (a == null) {
            anchor = d
            return
        }
        val days = generateSequence(minOf(a, d)) { it.plusDays(1) }.takeWhile { it <= maxOf(a, d) }.toSet()
        apply(days, add = !reserved.containsAll(days))
        anchor = null
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("スキップの予約") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp),
        ) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !rangeMode,
                        onClick = { rangeMode = false; anchor = null },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                    ) { Text("1日ずつ") }
                    SegmentedButton(
                        selected = rangeMode,
                        onClick = { rangeMode = true },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                    ) { Text("範囲で選ぶ") }
                }
                val start = anchor
                Text(
                    when {
                        !rangeMode -> "休みの日をタップすると、その日の曜日アラームが鳴らなくなります。"
                        start == null -> "最初の日をタップしてください。"
                        else -> "${start.format(DAY_FMT)} から、最後の日をタップしてください。"
                    },
                    Modifier.padding(top = 12.dp, bottom = 4.dp).height(40.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                MonthHeader(
                    month,
                    canBack = month > YearMonth.from(today),
                    canForward = month < YearMonth.from(today).plusMonths(MONTHS_AHEAD),
                    onMove = { month = month.plusMonths(it.toLong()) },
                )
                MonthGrid(month, today, reserved, anchor, alarms, onDay = ::onDay)
            }
            item {
                HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 8.dp))
                Text("予約した日", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
                if (reserved.isEmpty()) {
                    Text(
                        "まだありません。祝日や長い休みの前に入れておくと、その日だけ鳴りません。前日の 20 時にお知らせします。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(ReservedDays.runs(reserved), key = { it.start.toString() }) { run ->
                val days = generateSequence(run.start) { it.plusDays(1) }.takeWhile { it <= run.endInclusive }.toList()
                val rings = days.sumOf { ReservedDays.alarmsOn(alarms, it).size }
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { month = YearMonth.from(run.start) }) {
                        Text(ReservedDays.rangeText(run), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            (if (days.size > 1) "${days.size}日間 ・ " else "") +
                                if (rings == 0) "鳴る予定のアラームなし" else "アラーム $rings 回を鳴らさない",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { apply(days.toSet(), add = false) }) {
                        Icon(Icons.Default.Close, contentDescription = "${ReservedDays.rangeText(run)} の予約を取り消す")
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthHeader(month: YearMonth, canBack: Boolean, canForward: Boolean, onMove: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onMove(-1) }, enabled = canBack) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "前の月")
        }
        Text(
            month.format(MONTH_FMT),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium.withTabular(),
            textAlign = TextAlign.Center,
        )
        IconButton(onClick = { onMove(1) }, enabled = canForward) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "次の月")
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    today: LocalDate,
    reserved: Set<LocalDate>,
    anchor: LocalDate?,
    alarms: List<Alarm>,
    onDay: (LocalDate) -> Unit,
) {
    val first = month.atDay(1)
    val lead = WEEK.indexOf(first.dayOfWeek)
    val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    Column {
        Row(Modifier.fillMaxWidth()) {
            for (d in WEEK) {
                Text(
                    Alarm.dayName(d),
                    Modifier.weight(1f).padding(vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = weekdayColor(d) ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        for (week in cells.chunked(7)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                for (i in 0 until 7) {
                    val day = week.getOrNull(i)
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        if (day != null) {
                            DayCell(
                                day = day,
                                selectable = day > today,
                                isToday = day == today,
                                reserved = day in reserved,
                                joinsPrev = day.minusDays(1) in reserved && i > 0,
                                joinsNext = day.plusDays(1) in reserved && i < 6,
                                isAnchor = day == anchor,
                                hasAlarm = ReservedDays.alarmsOn(alarms, day).isNotEmpty(),
                                onClick = { onDay(day) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun weekdayColor(d: DayOfWeek): Color? = when (d) {
    DayOfWeek.SUNDAY -> MaterialTheme.colorScheme.error
    DayOfWeek.SATURDAY -> MaterialTheme.colorScheme.secondary
    else -> null
}

@Composable
private fun DayCell(
    day: LocalDate,
    selectable: Boolean,
    isToday: Boolean,
    reserved: Boolean,
    joinsPrev: Boolean,
    joinsNext: Boolean,
    isAnchor: Boolean,
    hasAlarm: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val band = RoundedCornerShape(
        topStartPercent = if (joinsPrev) 0 else 50, bottomStartPercent = if (joinsPrev) 0 else 50,
        topEndPercent = if (joinsNext) 0 else 50, bottomEndPercent = if (joinsNext) 0 else 50,
    )
    val textColor = when {
        reserved -> scheme.onPrimary
        !selectable -> scheme.onSurface.copy(alpha = 0.32f)
        else -> weekdayColor(day.dayOfWeek) ?: scheme.onSurface
    }
    val label = buildString {
        append(day.format(DAY_FMT))
        if (reserved) append("、予約済み")
        if (hasAlarm) append("、アラームあり")
    }
    Box(
        Modifier
            .fillMaxSize()
            .padding(vertical = 3.dp)
            .then(if (reserved) Modifier.background(scheme.primary, band) else Modifier)
            .clip(band)
            .clickable(enabled = selectable, onClick = onClick)
            .semantics { contentDescription = label; selected = reserved },
        contentAlignment = Alignment.Center,
    ) {
        if (isAnchor || (isToday && !reserved)) {
            Box(
                Modifier.size(40.dp).border(
                    width = if (isAnchor) 2.dp else 1.dp,
                    color = if (isAnchor) scheme.primary else scheme.outline,
                    shape = CircleShape,
                ),
            )
        }
        Text(
            day.dayOfMonth.toString(),
            style = MaterialTheme.typography.bodyLarge.withTabular(),
            fontWeight = if (isToday || reserved) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
        )
        if (hasAlarm && selectable) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
                    .size(4.dp)
                    .background(if (reserved) scheme.onPrimary else scheme.secondary, CircleShape),
            )
        }
    }
}
