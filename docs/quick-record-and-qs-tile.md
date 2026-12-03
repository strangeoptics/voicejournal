# Schnellaufnahme (Quick Record) & Schnelleinstellungs-Kachel

Dieses Dokument beschreibt das Feature **Schnellaufnahme über den Sperrbildschirm und die Schnelleinstellungen** in **Voice Journal** – sowohl aus Sicht von Nutzerinnen und Nutzern als auch auf technischer Ebene für Entwicklerinnen und Entwickler.

---

## Überblick

Mit der Schnellaufnahme lassen sich neue Tagebuch-, Aufgaben- oder Einkaufseinträge **mit einem Tipp** per Sprache diktieren – direkt vom **Sperrbildschirm** oder aus jeder anderen App heraus, **ohne das Gerät entsperren zu müssen** und **ohne bestehende Einträge offenzulegen**.

Es stehen dafür zwei Zugangswege bereit, die beide dasselbe geschützte Aufnahme-Overlay ([`QuickRecordActivity`](../app/src/main/java/com/example/voicejournal/QuickRecordActivity.kt)) starten:

1. **Schnelleinstellungs-Kachel (Quick Settings Tile):** dauerhaft in den Android-Schnelleinstellungen verfügbar, ohne permanentes Icon in der Statusleiste und auch nach einem Geräteneustart erhalten.
2. **Dauerhafte Benachrichtigung („Start Listening“):** optionaler Schnellzugriff direkt in der Benachrichtigungsleiste und auf dem Sperrbildschirm.

---

## Teil 1: Nutzer-Dokumentation

### Einrichtung

#### A) Schnelleinstellungs-Kachel hinzufügen (empfohlen)
1. **Voice Journal** öffnen und über das Navigationsmenü (oben links) die **Einstellungen** öffnen.
2. Im Abschnitt **„Schnellaufnahme“** auf **„Schnelleinstellungs-Kachel hinzufügen“** (*Add Quick Settings tile*) tippen.
3. Im erscheinenden Android-Systemdialog das Hinzufügen der Kachel **„Spracheintrag“** (*Voice Entry*) bestätigen. Sobald die Kachel hinzugefügt wurde, wird der Button in den Einstellungen automatisch ausgeblendet (und erscheint wieder, falls die Kachel später entfernt wird).
4. *(Alternativ manuell)*: Die Android-Schnelleinstellungen ganz herunterziehen, auf das Bearbeiten-Symbol tippen und die Kachel **„Spracheintrag“** in den aktiven Bereich ziehen.

#### B) Dauerhafte Benachrichtigung aktivieren (optional)
1. In den **Einstellungen** im Abschnitt **„Schnellaufnahme“** auf **„Benachrichtigung anzeigen“** (*Show notification*) tippen.
2. Falls abgefragt, Benachrichtigungs- und Mikrofonberechtigung zulassen.
3. Die Benachrichtigung bleibt auch nach dem Antippen sichtbar und ist auf dem Sperrbildschirm öffentlich sichtbar, sodass **„Start Listening“** direkt angetippt werden kann.

---

### Verwendung & Ablauf

1. **Auslösen:**
   - Am Sperrbildschirm (oder in einer beliebigen App) die Schnelleinstellungen herunterziehen und auf **„Spracheintrag“** tippen – **oder** auf die dauerhafte Benachrichtigung bzw. **„Start Listening“** tippen.
2. **Sprechen:**
   - Ein abgedunkeltes Overlay mit pulsierendem Mikrofon öffnet sich sofort und startet die Aufnahme.
   - Die gewohnte **Smart-Kategorisierung** funktioniert auch hier: Beginnt der gesprochene Satz mit einem Kategorienamen oder Alias (z. B. *„Kaufen Milch und Brot“* oder *„Todo Steuererklärung machen“*), wird das erste Wort entfernt und der Eintrag automatisch dieser Kategorie zugeordnet. Ohne passendes Schlüsselwort landet der Eintrag in der ersten regulären Kategorie (standardmäßig *„journal“*).
3. **Beenden oder Abbrechen:**
   - **Automatisch:** Die Aufnahme endet nach einer kurzen Sprechpause automatisch und speichert den Eintrag.
   - **Stopp:** Beendet die Aufnahme sofort und übernimmt den bis dahin gesprochenen Text.
   - **Abbrechen** (oder Zurück-Geste): Verwirft die Aufnahme, ohne etwas zu speichern, und schließt das Overlay.
4. **Bestätigung & Automatisches Schließen:**
   - Nach dem Speichern erscheint kurz eine Bestätigung und das Overlay schließt sich selbstständig.
   - Beim nächsten Öffnen von **Voice Journal** springt die Hauptansicht automatisch zur passenden Kategorie und zum neu angelegten Eintrag.

---

### Datenschutz am Sperrbildschirm

Das Feature ist gezielt so konzipiert, dass Fremde an einem gesperrten Gerät **keinerlei Einblick in private Inhalte** erhalten:

- Es werden **niemals bestehende Einträge** oder die Hauptansicht der App über dem Sperrbildschirm geöffnet.
- Nach dem Schließen kehrt das Gerät direkt zum Sperrbildschirm zurück; das Aufnahme-Overlay erscheint nicht in der Liste der zuletzt verwendeten Apps.
- **Bei gesperrtem Gerät** zeigt die Speicherbestätigung bewusst nur *„Eintrag gespeichert – Sicher im Voice Journal gespeichert“* (ohne Kategorienamen und ohne Textvorschau).
- **Bei entsperrtem Gerät** werden hingegen die erkannte Kategorie und eine kurze Vorschau des gespeicherten Textes angezeigt.
- Fehlt die Mikrofonberechtigung, fordert die App am Sperrbildschirm erst das Entsperren an, bevor der Berechtigungsdialog angezeigt wird.

---

### Hinweise für den Alltag

- **Sprachdienst am Sperrbildschirm:** In den Einstellungen der App kann zwischen dem **Android-Sprachdienst** und der **Google Cloud Speech-to-Text API** gewählt werden. Die Schnellaufnahme übernimmt automatisch alle dort konfigurierten Parameter (Sprachdienst, API-Key, maximale Aufnahmedauer, Stille-Schwellwert). Je nach Android-Hersteller und Google-App-Einstellung kann der systemeigene Android-`SpeechRecognizer` auf manchen Geräten am Sperrbildschirm eingeschränkt sein; im Fehlerfall erscheint eine Meldung mit **„Nochmal“** und **„Schließen“**.
- **Nach einem Geräteneustart:** Vor dem erstmaligen Entsperren nach einem Neustart (*Direct Boot / Before First Unlock*) sind Datenbank und verschlüsselter Keystore durch Android gesperrt; ab dem ersten Entsperren steht die Kachel wie gewohnt zur Verfügung.

---

## Teil 2: Entwickler-Dokumentation

### Architektur & Datenfluss

```mermaid
flowchart TD
    QS["QuickRecordTileService\n(TileService)"] -->|startActivityAndCollapse| QRA
    NOTIF["NotificationHelper\n(VISIBILITY_PUBLIC)"] -->|PendingIntent.getActivity| QRA

    QRA["QuickRecordActivity\n(showWhenLocked, singleInstance,\ntaskAffinity='', Translucent)"] --> SRM["SpeechRecognitionManager\n(Android SpeechRecognizer /\nGoogle Cloud REST)"]
    QRA --> QRVM["QuickRecordViewModel\n(StateFlow<QuickRecordUiState>)"]

    SRM -->|onTextRecognized / onError| QRA
    QRVM --> SR["SettingsRepository\n(SpeechConfig)"]
    QRVM --> VCP["VoiceCategoryParser\n(1st-word category & alias match)"]
    QRVM -->|"withContext(NonCancellable)"| REPO["JournalRepository\n(ensureDefaultCategoriesSeeded,\ninsert, notifyEntryCreated)"]

    REPO -->|entryCreatedEvents| MVM["MainViewModel\n(Auto-switch category & scroll)"]
```

### Beteiligte Dateien

| Datei | Aufgabe |
| --- | --- |
| [`QuickRecordTileService.kt`](../app/src/main/java/com/example/voicejournal/QuickRecordTileService.kt) | Android `TileService` für die Schnelleinstellungen (`onTileAdded`, `onTileRemoved`, `onStartListening`, `onClick`) inkl. Companion-Helfer `requestAddTile(...)` über `StatusBarManager.requestAddTileService` und automatischer Status-Synchronisation in `SettingsRepository`. |
| [`QuickRecordActivity.kt`](../app/src/main/java/com/example/voicejournal/QuickRecordActivity.kt) | Isolierte Compose-Overlay-Activity (`QuickRecordScreen`, `PulsingMicIndicator`), Sperrbildschirm-Flags, Berechtigungs- & Lebenszyklussteuerung sowie Compose-Previews. |
| [`QuickRecordViewModel.kt`](../app/src/main/java/com/example/voicejournal/QuickRecordViewModel.kt) | MVVM-Zustandsverwaltung (`QuickRecordUiState`), `QuickRecordEntryStore`-Abstraktion für reine JVM-Tests, `NonCancellable`-Persistierung und `QuickRecordViewModelFactory` über `Injector`. |
| [`VoiceCategoryParser.kt`](../app/src/main/java/com/example/voicejournal/util/VoiceCategoryParser.kt) | Gemeinsamer reiner Kotlin-Parser für die Erstwort-/Alias-Kategorisierung (genutzt von `MainViewModel` und `QuickRecordViewModel`, schließt virtuelle Kategorie `Gelöscht` ID `-1` aus). |
| [`NotificationHelper.kt`](../app/src/main/java/com/example/voicejournal/util/NotificationHelper.kt) | Baut die dauerhafte Benachrichtigung mit `VISIBILITY_PUBLIC`, `ic_quick_record_mic` und `PendingIntent` direkt auf `QuickRecordActivity.newIntent(context)`. |
| [`SpeechRecognitionManager.kt`](../app/src/main/java/com/example/voicejournal/util/SpeechRecognitionManager.kt) | Ergänzt um `cancelListening()`, `activeSessionId` sowie den Offline-Fallback-Callback `onGoogleCloudNetworkFailure` (`CapturedCloudAudio`). |
| [`GoogleCloudSpeechClient.kt`](../app/src/main/java/com/example/voicejournal/util/GoogleCloudSpeechClient.kt) | Gemeinsamer HTTP-Client (`CloudSpeechTranscriber` / `HttpGoogleCloudSpeechClient`) für Google Cloud Speech-to-Text inkl. Klassifikation von wiederholbaren Netzwerk-/Serverfehlern vs. nicht-wiederholbaren API-Fehlern. |
| [`PendingSpeechQueueStore.kt`](../app/src/main/java/com/example/voicejournal/data/PendingSpeechQueueStore.kt) | Dateibasierter Offline-Zwischenspeicher (`FilePendingSpeechQueueStore` in `noBackupFilesDir/pending_cloud_speech`) mit `WavAudioCodec` (16-Bit-Mono-WAV) und atomaren JSON-Metadaten (Zeitstempel, Zeitzone, Sprache, Zielkategorie/-eintrag). |
| [`PendingSpeechProcessor.kt`](../app/src/main/java/com/example/voicejournal/worker/PendingSpeechProcessor.kt) & [`PendingSpeechRetryWorker.kt`](../app/src/main/java/com/example/voicejournal/worker/PendingSpeechRetryWorker.kt) | `WorkManager`-Retry-Worker (`NetworkType.CONNECTED`, exponentielles Backoff) und Mutex-gesicherter `PendingSpeechProcessor` zum chronologischen Nach-Transkribieren und Speichern mit ursprünglichem Aufnahme-Zeitstempel und Zeitzone. |
| [`JournalRepository.kt`](../app/src/main/java/com/example/voicejournal/data/JournalRepository.kt) | Stellt `ensureDefaultCategoriesSeeded(...)`, `getRealCategoriesList()`, `insert(...)` und `notifyEntryCreated(...)` bereit. |
| [`SettingsScreen.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/SettingsScreen.kt) & [`SettingsActivity.kt`](../app/src/main/java/com/example/voicejournal/SettingsActivity.kt) | Abschnitt „Schnellaufnahme“ in den Einstellungen für die dauerhafte Benachrichtigung (`settings_show_notification`) sowie den dynamisch ausgeblendeten Button `settings_add_qs_tile` inkl. Auswertung der `StatusBarManager`-Rückgabecodes per Toast. |
| [`AndroidManifest.xml`](../app/src/main/AndroidManifest.xml) | Deklaration von `QuickRecordActivity` (Lockscreen- & Task-Isolation) und `QuickRecordTileService` (`BIND_QUICK_SETTINGS_TILE`). |
| [`themes.xml`](../app/src/main/res/values/themes.xml) | Transluzentes Overlay-Theme `Theme.Voicejournal.QuickRecord` (`windowIsTranslucent = true`, transparenter Hintergrund). |
| [`ic_quick_record_mic.xml`](../app/src/main/res/drawable/ic_quick_record_mic.xml) | Einfarbig weißes 24×24dp Material-Symbol (`mic`) für Kachel, Benachrichtigung, Drawer und Aufnahme-UI. |
| [`strings.xml`](../app/src/main/res/values/strings.xml) & [`values-de/strings.xml`](../app/src/main/res/values-de/strings.xml) | Vollständige englische und deutsche Lokalisierung aller UI- und Feedback-Texte. |
| [`QuickRecordViewModelTest.kt`](../app/src/test/java/com/example/voicejournal/QuickRecordViewModelTest.kt) | JUnit-4-Unit-Tests für Kategorisierung, Default-Seeding, Persistenz-Tracking, Fehler- und Zustandsübergänge. |

---

### Sicherheits- & Task-Isolation

In [`AndroidManifest.xml`](../app/src/main/AndroidManifest.xml) wird `QuickRecordActivity` bewusst vollständig vom Task-Stack der `MainActivity` entkoppelt:

```xml
<activity
    android:name=".QuickRecordActivity"
    android:exported="false"
    android:excludeFromRecents="true"
    android:label="@string/title_activity_quick_record"
    android:launchMode="singleInstance"
    android:showWhenLocked="true"
    android:taskAffinity=""
    android:theme="@style/Theme.Voicejournal.QuickRecord"
    android:turnScreenOn="true" />
```

- **`taskAffinity=""` + `launchMode="singleInstance"`:** Startet die Activity in einem eigenen, isolierten Task. Beim Beenden per `finishAndRemoveTask()` wird niemals `MainActivity` dahinter aufgedeckt.
- **`excludeFromRecents="true"`:** Verhindert Einträge in der App-Übersicht.
- **`exported="false"`:** Nur App-eigene `PendingIntent`-Aufrufe (Tile, Notification) dürfen die Activity starten.
- **`showWhenLocked="true"` + `turnScreenOn="true"`** (zusätzlich programmatisch in `onCreate` gesetzt): Erlaubt die Anzeige über dem Sperrbildschirm.
- **Transluzentes Edge-to-Edge-Overlay:** `Theme.Voicejournal.QuickRecord` kombiniert mit `enableEdgeToEdge(...)` und `safeDrawingPadding()` legt die abgedunkelte Material-3-Karte sauber über Sperrbildschirm oder laufende Apps.

---

### UI-Zustandsmaschine & Lebenszyklus-Absicherung

`QuickRecordViewModel` hält den Zustand in einem `StateFlow<QuickRecordUiState>`:

```mermaid
stateDiagram-v2
    [*] --> PermissionRequired : RECORD_AUDIO fehlt
    [*] --> Listening : RECORD_AUDIO vorhanden
    PermissionRequired --> Listening : Berechtigung erteilt\n(ggf. nach requestDismissKeyguard)
    Listening --> Processing : Stopp / Sprechpause erkannt
    Processing --> Saved : Erfolgreich in Room gespeichert
    Processing --> QueuedOffline : Google-Cloud-Netzwerkfehler\n(WAV + Metadaten zwischengespeichert)
    Processing --> Error : Erkennungs-/Speicherfehler\noder leerer Text nach Trigger-Wort
    Listening --> Error : Recognizer-Fehler
    Error --> Listening : "Nochmal"
    Saved --> [*] : Auto-Close (1,1s gesperrt / 1,5s entsperrt)
    QueuedOffline --> [*] : Auto-Close (1,6s gesperrt / 2,0s entsperrt)
```

Wichtige Detailabsicherungen in `QuickRecordActivity` & `QuickRecordViewModel`:

- **Dynamisches `FLAG_KEEP_SCREEN_ON`:** Wird nur in `Listening` und `Processing` gesetzt und in allen anderen Zuständen wieder entfernt, damit der kurze Lockscreen-Timeout die Aufnahme nicht abbricht, der Bildschirm danach aber normal ausgehen kann.
- **Konfigurationsänderungen (z. B. Rotation):** `QuickRecordViewModel.isPersisting` (über `AtomicInteger`) verhindert, dass bei einer Re-Creation während eines laufenden DB-Schreibvorgangs versehentlich eine zweite Aufnahme gestartet wird.
- **Abbruch-Schutz gegen Race Conditions:** Sowohl `QuickRecordActivity.isCancelled` als auch `SpeechRecognitionManager.activeSessionId` stellen sicher, dass verspätete Callbacks nach „Abbrechen“ oder `onStop()` verworfen werden.
- **Hintergrund-Aufräumen (`onStop`):** Wird die Activity während `Listening` weggeschaltet (keine Konfigurationsänderung), ruft sie automatisch `cancelAndFinish()` auf, sodass das Mikrofon nicht unbeabsichtigt offen bleibt.
- **Cold-Start ohne vorherigen App-Start:** Vor dem Parsen ruft `persistRecognizedText(...)` innerhalb von `withContext(NonCancellable)` `entryStore.ensureDefaultCategoriesSeeded()` auf. Selbst wenn die allererste Nutzung der App direkt über die Kachel erfolgt, existieren die Standardkategorien bereits in Room.
- **Manuelle DI & Live-Sync:** `QuickRecordViewModelFactory` bezieht `JournalRepository` und `SettingsRepository` über den Singleton-Service-Locator [`Injector`](../app/src/main/java/com/example/voicejournal/di/Injector.kt). Nach dem Insert informiert `notifyEntryCreated(entry.id)` das `MainViewModel`, sodass `MainActivity` beim nächsten Öffnen auf den neuen Eintrag springt.

---

### Tests ausführen

Die Logik ist über `QuickRecordEntryStore` von Android/Room entkoppelt und läuft als schnelle lokale JVM-Unit-Tests:

```bash
./gradlew :app:testDebugUnitTest --tests "com.example.voicejournal.QuickRecordViewModelTest"
```

Für alle Unit-Tests inkl. `ExampleUnitTest` (Smart-Kategorisierung):

```bash
./gradlew :app:testDebugUnitTest
```

---

## Teil 3: Vorschläge für sinnvolle Erweiterungen

Die folgenden Erweiterungen bauen direkt auf `QuickRecordActivity` und `QuickRecordViewModel` auf und sind nach praktischem Nutzen geordnet:

### 1. Direkter Sperrbildschirm-Eckbutton (`RoleManager.ROLE_NOTES` / `ACTION_CREATE_NOTE`)
- **Nutzen:** Auf Android 14+ (insbesondere Google Pixel & Tablets) lässt sich eine Notizen-App direkt in die linke/rechte untere Ecke des Sperrbildschirms legen – ganz ohne Herunterwischen der Schnelleinstellungen.
- **Umsetzung:** Ein `<intent-filter>` für `android.intent.action.CREATE_NOTE` an einer (oder derselben, dann `exported="true"` mit `Keyguard`-Prüfung) Aufnahme-Activity sowie ein optionaler Button in den Einstellungen über `RoleManager.createRequestRoleIntent(RoleManager.ROLE_NOTES)`.

### 2. Sicherheits-Einstellung „Schnellaufnahme nur entsperrt erlauben“
- **Nutzen:** Sicherheitsbewusste Nutzer möchten evtl. verhindern, dass fremde Personen auf ihrem gesperrten Telefon Einträge in ihr Tagebuch diktieren können.
- **Umsetzung:** Ein Boolean-Flag in `SettingsRepository` (`KEY_ALLOW_LOCKSCREEN_QUICK_RECORD`, Standard `true`). Ist es deaktiviert, prüft `QuickRecordTileService.onClick()` auf `isLocked && isSecure` und verwendet `unlockAndRun { startActivityAndCollapse(...) }` statt sofort zu öffnen.

### 3. Haptisches Feedback (Start & Gespeichert)
- **Nutzen:** Kurze, dezente Vibrationen beim Starten der Aufnahme und beim erfolgreichen Speichern ermöglichen „blindes“ Diktieren unterwegs, ohne auf das Display schauen zu müssen.
- **Umsetzung:** `HapticFeedbackConstants` bzw. `VibrationEffect.createPredefined(EFFECT_CLICK / EFFECT_DOUBLE_CLICK)` in `QuickRecordActivity` bei Eintritt in `Listening` und `Saved` (optional abschaltbar).

### 4. Live-Audiopegel-Animation & optionale Teilergebnisse
- **Nutzen:** Ein pegelgesteuerter Mikrofon-Ring zeigt sofort, ob das Mikrofon tatsächlich Sprache empfängt (besonders hilfreich bei Bluetooth-Headsets oder Umgebungslärm).
- **Umsetzung:** Erweiterung von `SpeechRecognitionManager` um einen `StateFlow<Float>` für normalisierte Lautstärke (aus `RecognitionListener.onRmsChanged` bzw. den PCM-Samples im Google-Cloud-Pfad) sowie optional `partialText` (nur bei `isDeviceLocked == false` anzeigen).

### 5. Aktionen im `Saved`-Zustand (nur im entsperrten Zustand)
- **Nutzen:** Wenn das Gerät entsperrt ist und man aus einer anderen App heraus diktiert hat, möchte man manchmal direkt einen Erkennungsfehler korrigieren, einen weiteren Eintrag anhängen oder versehentliches Diktieren rückgängig machen.
- **Umsetzung:** Im entsperrten `Saved`-Zustand kurze Aktionsbuttons **„Bearbeiten“** (öffnet `EditEntryActivity` mit der neuen UUID), **„Rückgängig“** (Soft-Delete) oder **„Weiter sprechen“** anzeigen und den Auto-Close-Timer bei Interaktion pausieren.

### 6. Konfigurierbare Standard-Kategorie für Schnellaufnahmen
- **Nutzen:** Manche Nutzer möchten alle schnellen Diktate ohne Schlüsselwort gezielt in einer festen Inbox-Kategorie (z. B. *„todo“* oder *„inbox“*) sammeln statt in der ersten Kategorie der Liste.
- **Umsetzung:** Optionale `defaultQuickRecordCategoryId: Int?` in `SettingsRepository`, die in `QuickRecordViewModel.persistRecognizedText(...)` als `currentCategoryId` an `VoiceCategoryParser.parseRecognizedTextForCategory(...)` übergeben wird.

### 7. Offline-Zwischenspeicher / Retry-Queue für Google Cloud Speech *(umgesetzt)*
- **Nutzen:** Im Google-Cloud-Modus geht ein gesprochener Gedanke nicht mehr verloren, wenn unterwegs kurz kein Mobilfunkempfang besteht (`ERROR_NETWORK` / Timeout / 5xx).
- **Umsetzung:** Bei wiederholbarem Netzwerk-/Serverfehler wird die PCM-Aufnahme als 16-Bit-Mono-WAV zusammen mit Aufnahme-Zeitstempel, IANA-Zeitzone, Sprache und optionalem Zielkontext in `noBackupFilesDir/pending_cloud_speech` (privat & vom Cloud-Backup ausgeschlossen) gespeichert und per `PendingSpeechRetryWorker` (`WorkManager` mit `NetworkType.CONNECTED` und exponentiellem Backoff) automatisch nach-transkribiert. `QuickRecordActivity` bestätigt dies datenschutzkonform mit dem Zustand `QueuedOffline`; in der Hauptansicht (`HomeScreen`) zeigt ein Banner ausstehende Offline-Aufnahmen inkl. „Jetzt senden“-Aktion.

### 8. Hardware-Kurzbefehle, App Shortcuts & Android AppFunctions
- **Nutzen:** Auslösen per Rückseiten-Tippen (Pixel *Quick Tap*), Seitentaste/Routinen (Samsung) oder Sprachassistent/Gemini.
- **Umsetzung:** Ein statischer App-Shortcut (`shortcuts.xml`) auf `QuickRecordActivity` (oder eine kurze Trampolin-Activity) sowie perspektivisch eine `AppFunction` für Android 16+.
