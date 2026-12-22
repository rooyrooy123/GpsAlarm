# 開発メモ

## 必要なもの

- JDK 21
- Android SDK (compileSdk 37)
- Windows 用インストーラーを作る場合: Windows 10 / 11 (標準の IExpress を使います)

## ビルド

```powershell
.\gradlew.bat assembleDebug
```

`app/build/outputs/apk/debug/` に APK ができます。

### リリース

1. 初回だけ署名鍵を作ります。`keystore.properties` と `release.jks` がリポジトリ直下にできます (どちらも `.gitignore` 済み。鍵をなくすと同じアプリとして更新できなくなるので、別の場所にも保管してください)

   ```powershell
   .\scripts\new-keystore.ps1
   ```

2. `app/build.gradle.kts` の `versionCode` と `versionName` を上げ、`CHANGELOG.md` を書きます
3. ビルドします

   ```powershell
   .\gradlew.bat lint assembleRelease
   .\windows\build.ps1 -Version 1.1.0
   ```

4. `app/build/outputs/apk/release/app-release.apk` を `GpsAlarm-1.1.0.apk` に、`windows/dist/GpsAlarmSpeaker-1.1.0-windows.exe` はそのまま、GitHub の Release に添付します

デバッグ版とリリース版は署名が違うため、上書きインストールはできません。デバッグ版を消してから入れてください (アラームは消えます)。

## 構成

```
app/src/main/java/com/gpsalarm/app/
├── data/          Room (Alarm, AlarmDao, AppDatabase), AlarmRepository, ReservedDays (休みの予約), Prefs (SharedPreferences)
├── schedule/      AlarmManager への登録と、次に鳴る時刻の計算、直前の解除を防ぐ SkipLock
├── ringing/       鳴動の前景サービス、音の再生、画面と共有する状態
├── presence/      在宅判定 (Wi-Fi・GPS・気圧)
├── pc/            PC スピーカーとの通信と、鳴らせるかの事前確認
├── notification/  通知チャンネルと通知
├── receiver/      アラーム・起動・ネットワーク変化・通知ボタンの受信
└── ui/            Compose の画面 (一覧・編集・休みの予約・設定・鳴動・初回案内・このアプリについて)

windows/
├── src/           PC 側の本体 (PowerShell + C#)
├── installer/     インストール・アンインストール
└── build.ps1      IExpress で 1 つの exe にまとめる
```

### 鳴るまでの流れ

1. `AlarmScheduler` が次に鳴る時刻を `setAlarmClock` で登録し、事前通知とバブル用に `setExactAndAllowWhileIdle` を登録します
2. 時刻になると `AlarmReceiver` が `AlarmService` (前景サービス) を起動します
3. `AlarmService` が `Presence.judge` で在宅を判定し、家にいれば (Wi-Fi が弱まっている途中なら少し待ってから) `AlarmSoundPlayer` で鳴らし、`RingingActivity` を全画面通知で出します
4. 止め方 (停止・QR・家を出る・緊急停止) と二度寝の見張りは `AlarmService` が管理し、状態は `RingingStore` 経由で画面に流します

### 在宅判定

`Presence.judge` は次の順に見ます。

1. 家の Wi-Fi に十分な強さでつながっていれば在宅
2. 家の Wi-Fi が切れていれば、設定「Wi-Fi が切れたら外出」→ 気圧 (記録した家の気圧との差) → GPS の順に判断
3. Wi-Fi の状態が分からなければ GPS だけで判断

### PC スピーカーの通信

同じ LAN の中だけで、HTTP (TCP 47833) と探索用の UDP (47834) を使います。`/pair` 以外の要求には、PC 側で承認したときに渡す合言葉が必要です。詳しくは `windows/src/Speaker.ps1` の先頭を見てください。

PC 側の `.ps1` と `.cs` は Windows PowerShell 5.1 で読むため BOM 付き UTF-8 (`.editorconfig` で指定済み) にしています。
