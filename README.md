# Nex Note (com.nex.note) - Kotlin + Compose Material 3
Android 11-16. Upload semua isi folder ini (termasuk .github) ke repo, lalu buka tab Actions > Build APK > unduh artifact NexNote-release.

Tanda tangan tetap (disarankan) - isi Settings > Secrets and variables > Actions:
- KEYSTORE_BASE64 : isi file .jks dalam base64
- KEYSTORE_PASSWORD : password keystore dan key (samakan)
- KEY_ALIAS : alias key

Buat keystore: keytool -genkeypair -v -keystore nex.jks -alias nex -keyalg RSA -keysize 2048 -validity 10000
Lalu: base64 -w0 nex.jks
