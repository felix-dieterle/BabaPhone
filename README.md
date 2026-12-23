# BabaPhone

Einfache Android-Babyphone-App (Audio-Monitor) für zwei Geräte im selben Netzwerk.
Kind-Gerät sendet, Eltern-Gerät empfängt – als Hintergrunddienst mit Benachrichtigung.

- **Package:** `de.felixdieterle.babaphone`
- **Min. Android:** 7.0 (API 24), Target API 34
- **Lizenz:** MIT

## Funktionen

- **Eltern- / Kind-Modus** mit eigener visueller Kennzeichnung
- **WLAN (Standard):** Gerätefindung per mDNS/NSD, Audio-Streaming über TCP
- **Hotspot-Modus:** Kind-Gerät startet automatisch einen lokalen Hotspot, wenn kein WLAN verfügbar ist (API 26+)
- **Mobile-Daten-Modus:** Verbindung über PHP-Backend (Signaling + Audio-Relay)
- **Mehrere Kind-Geräte** gleichzeitig
- **Einstellungen:** Empfindlichkeit und Lautstärke, persistent gespeichert
- **Audio-Level-Anzeige** im Kind-Modus, Übertragung nur oberhalb der Empfindlichkeitsschwelle

## Installation

APK aus den [Releases](https://github.com/felix-dieterle/BabaPhone/releases) laden und auf beiden Geräten installieren. Mikrofon- und Benachrichtigungsberechtigung erteilen.

## Schnellstart (WLAN)

1. Beide Geräte im selben WLAN.
2. **Kind-Gerät:** „Kind-Modus" wählen, dann „Start Monitoring".
3. **Eltern-Gerät:** „Eltern-Modus" wählen, Kind-Gerät in der Liste antippen, „Start Monitoring".
4. Optional: Einstellungen über das Menü (Empfindlichkeit, Lautstärke).

Hinweise: Kind-Gerät zuerst starten; ohne WLAN automatischer Hotspot im Kind-Modus (SSID/Passwort werden angezeigt, Eltern-Gerät manuell verbinden).

### Mobile-Daten-Modus

1. Backend bereitstellen (siehe [backend/README.md](backend/README.md)).
2. In den App-Einstellungen Backend-URL eintragen und Modus aktivieren.
3. Beide Geräte mit Internet verbinden – Registrierung, Discovery und Relay laufen über das Backend.

## Berechtigungen

- `RECORD_AUDIO` – Mikrofon
- `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `CHANGE_NETWORK_STATE`
- `ACCESS_FINE_LOCATION` / `NEARBY_WIFI_DEVICES` – WLAN-Scan/Hotspot
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS` – Hintergrundüberwachung

## Entwicklung

Voraussetzungen: JDK 17+, Android SDK 34, Gradle Wrapper (mitgeliefert).

```bash
./gradlew assembleDebug        # Debug-APK
./gradlew assembleRelease      # Release-APK (Debug-Signatur)
./gradlew test                 # Unit-Tests Android
./gradlew lint                 # Lint
```

Backend (PHP >= 7.4, Composer):

```bash
cd backend
composer install
composer test                  # PHPUnit
php -S localhost:8080 -t babyphone &   # lokaler Server
./test-backend.sh http://localhost:8080  # Integrationstest
```

Tests im Detail: [TESTING.md](TESTING.md). Hotspot-/Verbindungskonzept: [HOTSPOT_CONCEPT.md](HOTSPOT_CONCEPT.md).

## Projektstruktur

```
app/                      Android-App (Kotlin, ViewBinding)
  src/main/.../network/   Discovery, Audio-Stream, Hotspot, Mobile-Data
  src/main/.../service/   AudioMonitorService (Foreground-Service)
backend/babyphone/        PHP-API: register, discover, signal, relay, cleanup
backend/tests/            PHPUnit-Tests
.github/workflows/        CI (Tests/Lint/Build) und Release (APK bei Push auf main)
```

## CI/CD

- `android-ci.yml`: Unit-Tests, Lint, Debug-Build, PHPUnit + Backend-Integrationstest
- `android-release.yml`: baut bei Push auf `main` eine Release-APK und legt ein GitHub-Release mit Tag `v<versionName>-<run>` an.

## Sicherheit / Grenzen

Dieses Projekt ist ein einfaches Audio-Babyphone, kein zertifiziertes Medizinprodukt. Audio wird derzeit nicht Ende-zu-Ende verschlüsselt; das PHP-Backend hat keine Authentifizierung. Für Produktion: HTTPS erzwingen, `data/` sperren, API-Key/Rate-Limit ergänzen, Debug-Signing durch eigenen Release-Keystore ersetzen.
