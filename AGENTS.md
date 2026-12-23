# AGENTS.md - BabaPhone

Android-Babyphone-App (Kotlin) + PHP-Backend. Oeffentliches Repo: https://github.com/felix-dieterle/BabaPhone

## Regeln
- Keine persoenlichen Daten, Secrets oder echten Server-URLs ins Repo (Repo ist PUBLIC).
- Aenderungen an Signatur/Keystore nur bewusst: Releases sind aktuell mit Debug-Key signiert (Side-Loading).
- versionCode wird in CI aus GITHUB_RUN_NUMBER abgeleitet (1000 + run) - nicht auf feste 1 zuruecksetzen.
- Doku schlank halten: README + TESTING + HOTSPOT_CONCEPT + backend/README. Keine KI-Zusammenfassungsdateien (IMPLEMENTATION_*, PR_SUMMARY, BEFORE_AFTER ...).

## Build / Test (Windows, JDK 17+)
```
set ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk
gradlew.bat testDebugUnitTest assembleDebug --no-daemon
gradlew.bat lint --no-daemon
```
Backend (PHP >= 7.4): `cd backend; composer install; composer test`
Integration: `php -S localhost:8080 -t babyphone` + `./test-backend.sh http://localhost:8080`

## Architektur
- app/src/main/java/de/felixdieterle/babaphone/network/: NSD-Discovery, TCP-Audio-Stream, Hotspot, MobileData (Backend-Client)
- app/src/main/java/de/felixdieterle/babaphone/service/AudioMonitorService.kt: Foreground-Service (microphone)
- app/src/main/java/de/felixdieterle/babaphone/MainActivity.kt, SettingsActivity.kt: UI (ViewBinding)
- backend/babyphone/: PHP-API (register, discover, signal, relay, cleanup), dateibasiert in data/
