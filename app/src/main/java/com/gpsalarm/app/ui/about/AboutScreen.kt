package com.gpsalarm.app.ui.about

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpsalarm.app.BuildConfig

private data class Library(val name: String, val author: String, val license: String)

private val libraries = listOf(
    Library("AndroidX Core / Activity / Lifecycle", "The Android Open Source Project", "Apache-2.0"),
    Library("Jetpack Compose (UI / Material 3 / Material Icons)", "The Android Open Source Project", "Apache-2.0"),
    Library("Room", "The Android Open Source Project", "Apache-2.0"),
    Library("Kotlin Standard Library", "JetBrains s.r.o. and Kotlin Programming Language contributors", "Apache-2.0"),
    Library("kotlinx.coroutines", "JetBrains s.r.o. and contributors", "Apache-2.0"),
    Library("ZXing Android Embedded", "JourneyApps", "Apache-2.0"),
    Library("ZXing", "ZXing authors", "Apache-2.0"),
)

private val privacy = listOf(
    "位置情報・Wi-Fi の名前・気圧は、アラームを鳴らすか決めるためだけに端末の中で使います。外部のサーバーには送りません。",
    "カメラは、止めるための QR コードを読むときだけ使います。画像は保存しません。",
    "PC のスピーカーで鳴らす設定にしたときだけ、同じ Wi-Fi の中にある自分の PC と通信します。",
    "広告や利用状況の収集は行いません。",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val texts = remember {
        mapOf(
            "Apache-2.0" to readAsset(ctx, "licenses/apache-2.0.txt"),
            "MIT" to readAsset(ctx, "licenses/mit.txt"),
        )
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("このアプリについて") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp)) {
            item {
                Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("GPS目覚まし", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "バージョン ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { Heading("プライバシー") }
            items(privacy) { Text(it, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium) }
            item { Heading("ライセンス") }
            item { LicenseRow("GPS目覚まし", "このアプリ", "MIT", texts["MIT"].orEmpty()) }
            items(libraries) { LicenseRow(it.name, it.author, it.license, texts[it.license].orEmpty()) }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

@Composable
private fun LicenseRow(name: String, author: String, license: String, text: String) {
    var open by rememberSaveable(name) { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyLarge)
                Text("$author ・ $license", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (open) "ライセンス文を閉じる" else "ライセンス文を表示",
            )
        }
        AnimatedVisibility(open) {
            Text(
                text,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

private fun readAsset(ctx: Context, path: String): String =
    runCatching { ctx.assets.open(path).bufferedReader().use { it.readText() } }.getOrDefault("")
