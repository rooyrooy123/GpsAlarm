package com.gpsalarm.app.ui.components

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp

const val LOCATION_DISCLOSURE =
    "GPS目覚まし は、アラームを鳴らすか決めるために、アプリを閉じているときや使っていないときも位置情報を使います。"

@Composable
fun LocationDisclosureLines() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(LOCATION_DISCLOSURE)
        Text("家の Wi-Fi の名前を確かめるときにも使います。")
        Text("位置情報は端末の中だけで使い、外部には送りません。")
    }
}

@Composable
fun LocationDisclosureDialog(onAccept: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.LocationOn, contentDescription = null) },
        title = { Text("位置情報の使い方") },
        text = { LocationDisclosureLines() },
        confirmButton = { TextButton(onClick = onAccept) { Text("同意して続ける") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("使わない") } },
    )
}

class LocationRequest(val askForeground: () -> Unit, val askBackground: () -> Unit)

@Composable
fun rememberLocationRequest(onResult: () -> Unit = {}): LocationRequest {
    var pending by remember { mutableStateOf<Boolean?>(null) }
    val foreground = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onResult() }
    val background = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onResult() }
    pending?.let { isBackground ->
        LocationDisclosureDialog(
            onAccept = {
                pending = null
                if (isBackground) background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                else foreground.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            },
            onDismiss = { pending = null },
        )
    }
    return remember { LocationRequest({ pending = false }, { pending = true }) }
}
