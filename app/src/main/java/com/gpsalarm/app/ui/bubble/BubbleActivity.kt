package com.gpsalarm.app.ui.bubble

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.notification.Notifications
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.schedule.SkipLock
import com.gpsalarm.app.ui.theme.AppTheme
import com.gpsalarm.app.ui.theme.TimeText
import kotlinx.coroutines.launch

class BubbleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(AlarmScheduler.EXTRA_ID, -1)
        val at = intent.getLongExtra(AlarmScheduler.EXTRA_AT, 0)
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        Modifier.fillMaxSize().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(AlarmTime.formatHm(at), style = TimeText.large)
                        if (SkipLock.isLocked(applicationContext, at)) {
                            Text(SkipLock.message(applicationContext), textAlign = TextAlign.Center)
                        } else {
                            Button(
                                onClick = {
                                    lifecycleScope.launch {
                                        AlarmRepository.skipOccurrenceByUser(applicationContext, id, at)
                                        Notifications.cancelBefore(applicationContext, id)
                                        finish()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(56.dp).padding(top = 8.dp),
                            ) { Text("この回を解除") }
                        }
                    }
                }
            }
        }
    }
}
