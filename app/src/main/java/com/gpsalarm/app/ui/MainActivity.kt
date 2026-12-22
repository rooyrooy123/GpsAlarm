package com.gpsalarm.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.ringing.Phase
import com.gpsalarm.app.ringing.RingingStore
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.ui.about.AboutScreen
import com.gpsalarm.app.ui.edit.AlarmEditScreen
import com.gpsalarm.app.ui.list.AlarmListScreen
import com.gpsalarm.app.ui.onboarding.OnboardingScreen
import com.gpsalarm.app.ui.reserve.SkipCalendarScreen
import com.gpsalarm.app.ui.ringing.RingingActivity
import com.gpsalarm.app.ui.settings.SettingsScreen
import com.gpsalarm.app.ui.theme.AppTheme
import kotlinx.coroutines.launch

val LocalResumeTick = staticCompositionLocalOf { 0 }

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch { AlarmScheduler.rescheduleAll(applicationContext) }
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalResumeTick provides resumeTick) {
                    val ring by RingingStore.state.collectAsStateWithLifecycle()
                    if (ring.phase != Phase.IDLE && !ring.test) Locked() else AppNav()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }
}

@Composable
private fun Locked() {
    val ctx = LocalContext.current
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Default.Lock, contentDescription = null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text("アラームが止まるまで変更できません", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { ctx.startActivity(Intent(ctx, RingingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("アラームに戻る") }
        }
    }
}

private enum class Screen { List, Edit, Settings, About, Reserve }

@Composable
private fun AppNav() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var onboarded by rememberSaveable { mutableStateOf(prefs.onboarded) }
    var screen by rememberSaveable { mutableStateOf(Screen.List) }
    var editId by rememberSaveable { mutableLongStateOf(0L) }

    if (!onboarded) {
        OnboardingScreen(onFinish = { prefs.onboarded = true; onboarded = true })
        return
    }
    if (screen != Screen.List) {
        BackHandler { screen = if (screen == Screen.About) Screen.Settings else Screen.List }
    }
    when (screen) {
        Screen.Edit -> AlarmEditScreen(
            alarmId = editId,
            onDone = { screen = Screen.List },
            onOpenSettings = { screen = Screen.Settings },
        )
        Screen.Settings -> SettingsScreen(
            onBack = { screen = Screen.List },
            onAbout = { screen = Screen.About },
        )
        Screen.About -> AboutScreen(onBack = { screen = Screen.Settings })
        Screen.Reserve -> SkipCalendarScreen(onBack = { screen = Screen.List })
        Screen.List -> AlarmListScreen(
            onEdit = { id -> editId = id; screen = Screen.Edit },
            onSettings = { screen = Screen.Settings },
            onReserve = { screen = Screen.Reserve },
        )
    }
}
