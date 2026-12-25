# Jarvis PRO v9.1 (All 14 Issues Fixed)

## ඇතුළත් සියලුම නව පහසුකම් සහ විසඳුම්
1. **Inline `SpeechRecognizer` (Google White Popup නැත):** ECHO-loop වැළැක්වීම (`UtteranceProgressListener`), `ERROR_NO_MATCH` / `ERROR_RECOGNIZER_BUSY` ආරක්ෂිතව හැසිරවීම.
2. **Animated Dot-Matrix `HolographicFaceView.kt`:** pre-allocated `Paint` objects සමඟ smooth 60fps ඩොට් මුහුණ, mouth glow සහ waveform rings.
3. **Device Controller (`DeviceController.kt`):** Android 11+ `<queries>` සහිතව ඕනෑම ඇප් එකක් open කිරීම, Home Screen යාම, YouTube Search, සහ `CameraAccessException` ආරක්ෂාව සහිත Torch On/Off.
4. **Persistent Conversation History (`GeminiClient.kt`):** `SharedPreferences` තුළ සංවාද මතකය සුරැකේ (background kill වුවද මැකෙන්නේ නැත).
5. **Chunked TTS:** දිග පිළිතුරු කොටස්වලට කඩා නොකැපී කියවීම.
6. **Dark / Light Mode Toggle:** සියලුම අකුරු සහ පසුබිම් වර්ණ නිවැරදි contrast සහිතව මාරු වීම.
7. **GitHub Auto-Update (`SelfUpdateEngine.kt`):** `404` (Published Release නැති විට), `403` (Rate Limit), `Install Unknown Apps` පරීක්ෂාව සහ Indeterminate Progress Bar.
8. **GitHub Actions `build.yml`:** දෝෂ ඇති කළ `android-actions/setup-android@v3` ඉවත් කර SDK licenses accept කිරීම පමණක් තබා ඇත.
9. **Backward Compatible:** `applicationId = "com.nimal.jarvis.v9"`, `versionCode = 10`, `versionName = "9.1"`, සහ පැරණි `jarvis_v9_prefs` දත්ත එහෙමම රැකේ.
