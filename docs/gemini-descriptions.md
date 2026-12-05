# KI-Kurzerklärung (Gemini-Textbeschreibung)

Dieses Dokument beschreibt das Feature **KI-Kurzerklärung (Gemini-Textbeschreibung)** in **Voice Journal** – sowohl aus Sicht von Nutzerinnen und Nutzern als auch auf technischer Ebene für Entwicklerinnen und Entwickler.

## Überblick

Mit der **KI-Kurzerklärung** lassen sich markierte Wörter, Fachbegriffe, Abkürzungen oder kurze Textpassagen direkt im Tagebucheditor per Gemini kurz und sachlich auf Deutsch erklären. Die generierte Beschreibung kann vor dem Einfügen frei bearbeitet, an einer beliebigen Stelle im Eintrag platziert, in die Zwischenablage kopiert oder direkt im Glossar gespeichert und im Text verlinkt werden.

- **Hybride KI-Architektur:** Unterstützt sowohl die **Gemini Cloud API** (`gemini-2.5-flash` über Google AI Studio) als auch **Gemini Nano (On-Device / Offline)** über ML Kit GenAI & Android AICore – inklusive automatischem Fallback im Modus **Auto**.
- **Kontextbewusste Erklärungen:** Optional wird ein kompakter Textausschnitt rund um die Markierung (±150 Zeichen) mitgesendet, damit mehrdeutige Begriffe (z. B. *„Java“* oder *„Bank“*) richtig eingeordnet werden.
- **Konfigurierbarer System-Prompt:** Stil, Länge und Sprache der Antworten lassen sich in den Einstellungen über einen eigenen System-Prompt anpassen und jederzeit auf den Standard zurücksetzen.
- **Flexibles Einfügen im Editor:** Direkt hinter der Markierung einfügen, per interaktivem **Platzierungs-Banner** eine beliebige Cursor-Position im Text wählen oder den Entwurf in die Zwischenablage kopieren.
- **Nahtlose Glossar- & Web-Client-Integration:** Eine generierte Erklärung lässt sich per einem Tipp als Glossar-Eintrag speichern und im Text als `?Begriff` verlinken; außerdem steht **„Mit Gemini vorschlagen“** in allen Glossar-Dialogen der Android-App sowie über den lokalen Webserver-Proxy (`POST /gemini/describe`) direkt im Browser-Glossar bereit (siehe auch [Glossar-Dokumentation](./glossary.md)).

---

## Teil 1: Nutzer-Dokumentation

### Einrichtung in den Einstellungen

Öffne das Seitenmenü der App und wähle **Einstellungen** → Abschnitt **„Gemini KI-Assistent“**.

#### 1. Modus auswählen (**„Gemini-Beschreibung (KI)“**)

Über die drei Segment-Buttons lässt sich festlegen, wie Anfragen verarbeitet werden:

| Modus | Untertitel in der App | Verhalten |
| --- | --- | --- |
| **Auto** *(Standard)* | *Online (Cloud) zuerst, Offline als Fallback* | Nutzt bei hinterlegtem Gemini-API-Key zuerst **Gemini Cloud**. Besteht keine Internetverbindung oder schlägt die Cloud-Anfrage fehl, springt **Gemini Nano** offline ein. Ohne hinterlegten API-Key wird direkt **Gemini Nano** verwendet. |
| **On-Device** | *Offline über Android AICore* | Arbeitet vollständig lokal auf dem Gerät über **Gemini Nano** – es werden keine Texte ins Internet gesendet. |
| **Cloud** | *Über Google AI Studio API* | Nutzt ausschließlich die **Gemini Cloud API** (`gemini-2.5-flash`). Erfordert einen eigenen Gemini-API-Key. |

#### 2. Gemini API Key (AI Studio) hinterlegen *(für „Auto“ & „Cloud“)*

1. Tippe im Bereich **„Gemini KI-Assistent“** auf **„Gemini API Key (AI Studio)“**, um das Eingabefeld auszuklappen.
2. Erstelle bei Bedarf kostenlos in [Google AI Studio](https://aistudio.google.com/apikey) einen API-Key und füge ihn in das Feld ein (das Augen-Symbol blendet den Key bei Bedarf ein oder aus).
3. Der Key wird lokal verschlüsselt gespeichert und ist unabhängig vom Google-Cloud-API-Key der Spracherkennung.

#### 3. Gemini Nano Offline-Modell einrichten *(für „Auto“ & „On-Device“)*

Auf unterstützten Geräten mit Android AICore zeigt die Status-Karte **„Gemini Nano Offline-Modell“** den aktuellen Zustand an:

- **Bereit:** Gemini Nano ist sofort offline nutzbar.
- **Download:** Tippe auf **„Modell herunterladen“** (einmaliger Download per WLAN). Der Fortschritt wird live angezeigt.
- **Nicht verfügbar:** Das Gerät unterstützt Gemini Nano (noch) nicht; nutze in diesem Fall den Modus **Cloud** oder **Auto** mit API-Key.
- Über **„Status prüfen“** lässt sich die Verfügbarkeit jederzeit neu abfragen.

#### 4. Kontext & System-Prompt anpassen

- **Umgebenden Kontext mitsenden** *(standardmäßig aktiviert)*: Sendet einen kurzen Textausschnitt rund um die Markierung mit, damit mehrdeutige Begriffe eindeutig zugeordnet werden können. Deaktiviere den Schalter, wenn ausschließlich das markierte Wort übermittelt werden soll.
- **System-Prompt**: Tippe auf die Zeile **„System-Prompt“**, um das Bottom Sheet **„System-Prompt bearbeiten“** zu öffnen. Hier kannst du die Anweisung an Gemini frei anpassen (z. B. kürzer, einfacher formuliert oder in einer anderen Sprache). Mit **„Zurücksetzen“** wird der Standard-Prompt wiederhergestellt, mit **„Übernehmen“** gespeichert.

---

### Verwendung im Tagebucheditor

1. Öffne einen bestehenden Eintrag zum Bearbeiten oder erstelle einen neuen Eintrag (`EditEntryActivity`).
2. **Markiere** im Textfeld ein Wort, einen Fachbegriff oder einen kurzen Satz.
3. Sobald eine nicht-leere Markierung aktiv ist, erscheint oben in der Leiste das **✨-Symbol** (*„Mit Gemini beschreiben“*).
4. Tippe auf **✨**. Es öffnet sich das Bottom Sheet **„Gemini-Beschreibung“** mit der markierten Phrase und einer Ladeanzeige.
5. Nach wenigen Augenblicken erscheint das Ergebnis im bearbeitbaren Feld **„Beschreibung (bearbeitbar)“** inklusive Herkunfts-Badge (**„Gemini Cloud“** oder **„Gemini Nano (Offline)“**).

Im Bottom Sheet stehen folgende Aktionen zur Verfügung:

| Aktion | Wirkung |
| --- | --- |
| **Textfeld bearbeiten** | Den Vorschlag vor dem Übernehmen beliebig korrigieren oder kürzen. |
| **Kopieren** | Kopiert die Beschreibung in die Zwischenablage. |
| **Neu generieren** | Fordert für dieselbe Markierung einen neuen Vorschlag an. |
| **Stelle im Text wählen…** | Schließt das Bottom Sheet und blendet oberhalb des Textfelds ein **Platzierungs-Banner** (*„Tippe im Text auf die gewünschte Stelle“*) ein. Tippe an die gewünschte Stelle im Eintrag (oder markiere zu ersetzenden Text) und bestätige mit **„Hier einfügen“**. Über **„Bearbeiten“** kehrst du zurück ins Bottom Sheet. |
| **Hinter Markierung einfügen** | Fügt die Beschreibung direkt hinter dem markierten Text ein – am Zeilenende mit Zeilenumbruch, mitten im Satz mit passenden Leerzeichen. |
| **Ins Glossar & verlinken** | Speichert die Beschreibung direkt als Glossar-Eintrag (oder aktualisiert einen bestehenden Begriff/Alias) und ersetzt die Markierung im Tagebucheintrag durch den Glossar-Link `?Begriff` bzw. `?Mehrere_Wörter`. |

> **Tipp:** Direkt nach **„Hinter Markierung einfügen“** oder **„Hier einfügen“** erscheint unten eine Snackbar (*„Beschreibung eingefügt“*) mit **„Rückgängig“**-Aktion, mit der sich der vorherige Text- und Cursor-Zustand mit einem Tipp wiederherstellen lässt. Im Fehlerfall (z. B. fehlender API-Key, noch nicht geladenes Offline-Modell oder Netzwerkfehler) bietet das Bottom Sheet direkt **„Einstellungen öffnen“** und **„Neu generieren“** an.

---

### Verwendung im Glossar (Android & Web-Client)

Die konfigurierte Gemini-Anbindung wird an vier weiteren Stellen wiederverwendet:

- **Glossar-Verwaltung** (*Seitenmenü → Glossar*): Beim Anlegen oder Bearbeiten eines Begriffs schlägt **„Mit Gemini vorschlagen“** automatisch eine prägnante Erklärung vor.
- **Glossar-Verknüpfung im Editor**: Im Dialog *„Mit Glossar verlinken“* beim Anlegen eines neuen Begriffs – hier wird bei aktiver Kontext-Option auch der umgebende Eintragstext berücksichtigt.
- **Unbekannte `?Begriffe` in Hauptansicht & Suche**: Beim Antippen eines noch nicht im Glossar vorhandenen `?Begriffs` kann im Erstellungsdialog ebenfalls **„Mit Gemini vorschlagen“** genutzt werden.
- **Browser-Glossar im Web-Client (`web/`)**: Bei aktivem **Lokalen Webserver** steht im Glossar-Editor des Browsers ebenfalls der Button **„✨ Mit Gemini vorschlagen“** bereit (inkl. umgebendem Eintragskontext beim Klick auf einen `?Begriff` und Herkunfts-Badge **„Gemini Cloud“** / **„Gemini Nano (Offline)“**). Der Proxy lässt sich in den Android-Einstellungen unter **„Lokaler Webserver“ → „Gemini über Webserver erlauben“** jederzeit aktivieren oder deaktivieren.

---

### Datenschutz & Hinweise

- **Cloud-Modus / Auto mit API-Key:** Der markierte Text, dein konfigurierter System-Prompt und (falls aktiviert) der kurze Kontextausschnitt (±150 Zeichen) werden direkt per HTTPS an die Google Gemini API (`generativelanguage.googleapis.com`) gesendet. Es wird niemals der komplette Tagebucheintrag oder dein gesamtes Tagebuch übertragen.
- **On-Device-Modus:** Die Verarbeitung findet komplett lokal über Android AICore / Gemini Nano statt; es verlassen keine Inhalte das Gerät.
- **Sicherheit des API-Keys:** Der Gemini-API-Key wird verschlüsselt (AES-256-GCM über den Android Keystore) in einer separaten Preference-Datei gespeichert, die explizit vom Cloud-Backup und Geräte-Transfer ausgeschlossen ist. Auch bei Nutzung des Web-Clients bleibt der API-Key vollständig auf dem Smartphone – der Browser ruft lediglich den lokalen Proxy-Endpunkt `POST /gemini/describe` auf.

---

## Teil 2: Entwickler-Dokumentation

### Architektur & Datenfluss

```mermaid
flowchart TD
    UI["EditEntryActivity (TopAppBar ✨)"] -->|requestGeminiDescription| VM["EditEntryViewModel"]
    GL["Glossar-Dialoge (Glossary / Main / Search / EditEntry)"] -->|generateGlossarySuggestion| GEN["HybridGeminiDescriptionGenerator"]
    WEB["Web-Client (web/script.js)"] -->|"POST /gemini/describe"| WS["WebServer (Ktor :8080)"]
    WS -->|prüft Proxy-Toggle & Kontext-Flag| SR["SettingsRepository"]
    WS --> GEN
    VM -->|liest Provider, Key, Kontext-Flag, Prompt| SR
    SR -->|verschlüsselter API-Key| KS["SecureApiKeyStore (Android Keystore AES-256-GCM)"]
    VM -->|Kontext ±150 Zeichen + System-Prompt| PB["GeminiPromptBuilder"]
    VM --> GEN

    GEN -->|AUTO mit Key oder CLOUD| CLOUD["HttpGeminiDescriptionClient (gemini-2.5-flash REST)"]
    GEN -->|ON_DEVICE oder AUTO ohne Key / Cloud-Fallback| NANO["DefaultMlKitPromptClient (ML Kit GenAI Prompt API)"]

    CLOUD -->|sanitizeGeneratedDescription| RES["GeminiDescriptionResult"]
    NANO -->|sanitizeGeneratedDescription| RES
    RES --> STATE["GeminiDescriptionUiState (Idle / Loading / Editing / Placing / Error)"]
    STATE --> SHEET["GeminiDescriptionBottomSheet"]
    STATE --> BANNER["GeminiPlacementBanner"]
    SHEET -->|Ins Glossar & verlinken| REPO["JournalRepository (Room GlossaryDao)"]
```

---

### Beteiligte Dateien

| Bereich | Datei | Aufgabe |
| --- | --- | --- |
| Provider-Enum | [`GeminiProvider.kt`](../app/src/main/java/com/example/voicejournal/data/GeminiProvider.kt) | Definiert `AUTO`, `ON_DEVICE`, `CLOUD` inkl. `prefValue`, deutschem Label und `fromPrefValue(...)`. |
| KI-Clients & Prompt-Builder | [`GeminiDescriptionClient.kt`](../app/src/main/java/com/example/voicejournal/util/GeminiDescriptionClient.kt) | Enthält `GeminiPromptBuilder`, `MlKitPromptClient` / `DefaultMlKitPromptClient`, `CloudGeminiDescriptionClient` / `HttpGeminiDescriptionClient` sowie `HybridGeminiDescriptionGenerator`. |
| Editor-Logik & Zustand | [`EditEntryViewModel.kt`](../app/src/main/java/com/example/voicejournal/EditEntryViewModel.kt) | Verwaltet `GeminiDescriptionUiState`, Coroutine-Jobs, intelligentes Einfügen (`insertDescriptionAtSelection`, `insertDescriptionAfterRange`), `saveGeminiDescriptionToGlossaryAndLink()` und `onCleared()`-Cleanup. |
| Editor-UI | [`EditEntryActivity.kt`](../app/src/main/java/com/example/voicejournal/EditEntryActivity.kt) | Zeigt das ✨-Icon in der `TopAppBar`, bindet `GeminiDescriptionBottomSheet` und `GeminiPlacementBanner` sowie Clipboard/Toasts an. |
| UI-Komponenten | [`GeminiDescriptionComponents.kt`](../app/src/main/java/com/example/voicejournal/ui/components/GeminiDescriptionComponents.kt) | Implementiert `GeminiDescriptionBottomSheet`, `GeminiPlacementBanner` und das Fehler-Mapping (`geminiErrorMessage(...)`). |
| Einstellungen (Daten) | [`SettingsRepository.kt`](../app/src/main/java/com/example/voicejournal/data/SettingsRepository.kt) | Persistiert `gemini_provider`, `gemini_include_context`, `gemini_system_prompt` und `webserver_gemini_proxy_enabled` als `StateFlow`s und delegiert den API-Key an `SecureApiKeyStore`. |
| Verschlüsselung | [`SecureApiKeyStore.kt`](../app/src/main/java/com/example/voicejournal/util/SecureApiKeyStore.kt) | Verschlüsselt und liest `encrypted_gemini_api_key` per AES-256-GCM (`AndroidKeyStore`) in `voice_journal_secure_prefs`. |
| Backup-Ausschluss | [`backup_rules.xml`](../app/src/main/res/xml/backup_rules.xml) & [`data_extraction_rules.xml`](../app/src/main/res/xml/data_extraction_rules.xml) | Schließt `voice_journal_secure_prefs.xml` vom Android Auto-Backup und Device-Transfer aus. |
| Einstellungen (ViewModel & UI) | [`SettingsViewModel.kt`](../app/src/main/java/com/example/voicejournal/SettingsViewModel.kt), [`SettingsActivity.kt`](../app/src/main/java/com/example/voicejournal/SettingsActivity.kt), [`SettingsScreen.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/SettingsScreen.kt) | Steuert `MlKitModelStateController` für Gemini Nano, Modus-Segmente, API-Key-Eingabe, Kontext-Switch, `SystemPromptBottomSheet` sowie den Webserver-Proxy-Schalter. |
| Dependency Injection | [`Injector.kt`](../app/src/main/java/com/example/voicejournal/di/Injector.kt) | Stellt `provideGeminiDescriptionGenerator(): GeminiDescriptionGenerator` für alle ViewModels und `WebServerService` bereit. |
| Glossar-Integration | [`GlossaryViewModel.kt`](../app/src/main/java/com/example/voicejournal/GlossaryViewModel.kt), [`MainViewModel.kt`](../app/src/main/java/com/example/voicejournal/MainViewModel.kt), [`SearchViewModel.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/search/SearchViewModel.kt) | Nutzen `GeminiDescriptionGenerator` für die Aktion *„Mit Gemini vorschlagen“* in Glossar-Editoren und `?Begriff`-Sheets. |
| Lokaler Webserver & OpenAPI | [`WebServer.kt`](../app/src/main/java/com/example/voicejournal/WebServer.kt), [`WebServerService.kt`](../app/src/main/java/com/example/voicejournal/WebServerService.kt), [`JournalEntryDto.kt`](../app/src/main/java/com/example/voicejournal/data/JournalEntryDto.kt), [`openapi.yaml`](../api/openapi.yaml) | Stellt den optionalen Proxy-Endpunkt `POST /gemini/describe` inkl. `GeminiDescribeRequestDto`, `GeminiDescribeResponseDto`, `GeminiErrorResponseDto` und Ressourcen-Cleanup bei `stop()` bereit. |
| Web-Client | [`api-client.js`](../web/api-client.js), [`api-types.d.ts`](../web/api-types.d.ts), [`script.js`](../web/script.js), [`style.css`](../web/style.css) | Typisierte Methode `describeWithGemini(...)`, Kontext-Extraktion (`extractSurroundingContext`), Button **„✨ Mit Gemini vorschlagen“** im Glossar-Editor-Modal, Herkunfts-Badge, `AbortController`-Abbruch und Fehler-Mapping. |
| Ressourcen & Gradle | [`values-de/strings.xml`](../app/src/main/res/values-de/strings.xml), [`values/strings.xml`](../app/src/main/res/values/strings.xml), [`libs.versions.toml`](../gradle/libs.versions.toml), [`app/build.gradle.kts`](../app/build.gradle.kts) | Lokalisierte Texte (DE/EN) und Abhängigkeit `com.google.mlkit:genai-prompt:1.0.0-beta5`. |
| Unit-Tests | [`GeminiDescriptionTest.kt`](../app/src/test/java/com/example/voicejournal/GeminiDescriptionTest.kt), [`WebServerContractTest.kt`](../app/src/test/java/com/example/voicejournal/WebServerContractTest.kt) | JVM-Unit-Tests für Prompt-Bau, Sanitizer, HTTP-Parsing/Fehler-Mapping, Hybrid-Routing, Einfügelogik sowie den OpenAPI-/Ktor-Vertrag von `POST /gemini/describe`. |

---

### Hybrid-Routing (`HybridGeminiDescriptionGenerator`)

Die Routing-Strategie in [`GeminiDescriptionClient.kt`](../app/src/main/java/com/example/voicejournal/util/GeminiDescriptionClient.kt) ist bewusst ohne Android-Abhängigkeiten testbar über die Interfaces `MlKitPromptClient` und `CloudGeminiDescriptionClient` aufgebaut:

- **`GeminiProvider.ON_DEVICE`**: Ruft ausschließlich `onDeviceClient.generateDescription(...)` auf.
- **`GeminiProvider.CLOUD`**: Ruft ausschließlich `cloudClient.generateDescription(...)` auf (liefert `MISSING_API_KEY`, falls der Key leer ist).
- **`GeminiProvider.AUTO`** *(Cloud → On-Device)*:
  1. Ist `apiKey.trim().isNotEmpty()`, wird zuerst `cloudClient` angefragt.
  2. Schlägt die Cloud-Anfrage fehl (`GeminiDescriptionResult.Error`), erfolgt automatisch ein Fallback auf `onDeviceClient`.
  3. Schlägt auch `onDeviceClient` fehl, wird das ursprüngliche **Cloud-Fehlerergebnis** zurückgegeben (da im Key-Betrieb der Cloud-Fehler für die Nutzerin/den Nutzer meist aussagekräftiger ist, z. B. ungültiger Key oder fehlendes Netz).
  4. Ist kein API-Key hinterlegt, wird direkt `onDeviceClient` verwendet.

---

### Prompt-Aufbau, Kontext-Extraktion & Bereinigung (`GeminiPromptBuilder`)

- **Standard-System-Prompt (`DEFAULT_SYSTEM_INSTRUCTION`):**
  > „Erkläre oder beschreibe das markierte Wort, den Begriff oder den Satz kurz und sachlich in 1 bis 3 prägnanten Sätzen. Antworte immer auf Deutsch, auch wenn der markierte Text fremdsprachig ist. Gib ausschließlich reinen Fließtext ohne Markdown, Aufzählungen, Überschriften oder Einleitungsfloskeln aus.“
- **Auflösung benutzerdefinierter Prompts:** `resolveSystemInstruction(customPrompt)` trimmt den Text und fällt bei leerem String auf `DEFAULT_SYSTEM_INSTRUCTION` zurück.
- **Umgebender Kontext:** `extractSurroundingContext(...)` schneidet bis zu `DEFAULT_CONTEXT_RADIUS = 150` Zeichen vor und nach der Auswahl aus, richtet Start und Ende möglichst an Leerzeichen aus und gibt `null` zurück, wenn die Markierung ohnehin praktisch den gesamten Eintrag umfasst.
- **Format-Unterschied Cloud vs. On-Device:**
  - **Cloud (`HttpGeminiDescriptionClient`):** Sendet `system_instruction` und `contents` (`role = "user"`) als JSON per `HttpURLConnection` (`POST https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent`, Header `x-goog-api-key`, `temperature = 0.2`, `maxOutputTokens = 256`, Connect-Timeout 15 s, Read-Timeout 30 s).
  - **On-Device (`DefaultMlKitPromptClient`):** Nutzt `Generation.getClient()` (`com.google.mlkit:genai-prompt:1.0.0-beta5`) mit `##`-Delimitern (`## Anweisung`, `## Markierter Text`, optional `## Kontext`, `## Antwort`) für zuverlässige Prompt-Befolgung auf Gemini Nano (`temperature = 0.2f`, `topK = 16`, `candidateCount = 1`, `maxOutputTokens = 200`).
- **Nachbearbeitung (`sanitizeGeneratedDescription`):** Entfernt Markdown-Überschriften (`#`, `##`, `###`), Bullet-Präfixe (`- `, `* `, `• `), Fett-Marker (`**`, `__`), äußere Anführungszeichen (`"..."` / `„...“`) und normalisiert Mehrfach-Leerzeichen zu sauberem Fließtext.

---

### Editor-Zustandsmaschine & Einfügelogik

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Loading : TopAppBar ✨ (nicht-leere Auswahl)
    Loading --> Editing : GeminiDescriptionResult.Success
    Loading --> Error : GeminiDescriptionResult.Error
    Editing --> Loading : Neu generieren
    Error --> Loading : Neu generieren
    Editing --> Placing : "Stelle im Text wählen…"
    Placing --> Editing : "Bearbeiten"
    Editing --> Idle : "Hinter Markierung einfügen" / "Ins Glossar & verlinken" / Schließen
    Placing --> Idle : "Hier einfügen" / "Abbrechen"
    Error --> Idle : Schließen / "Einstellungen öffnen"
```

Wichtige Detailabsicherungen in [`EditEntryViewModel.kt`](../app/src/main/java/com/example/voicejournal/EditEntryViewModel.kt):

- **`insertDescriptionAfterRange(...)`:** Prüft, ob das Ende der ursprünglichen Auswahl am Text- oder Zeilenende liegt; dort wird die Erklärung mit `\n` in einer neuen Zeile angehängt. Mitten im Satz delegiert die Methode an `insertDescriptionAtSelection(...)`.
- **`insertDescriptionAtSelection(...)`:** Ergänzt automatisch führende/nachfolgende Leerzeichen, vermeidet aber überflüssige Leerzeichen nach öffnenden Zeichen (`(`, `[`, `„`, `-`, …) oder vor Satzzeichen (`.`, `,`, `;`, `:`, `!`, `?`, `)`, …) und unterstützt auch rückwärts gezogene Markierungen (`selection.min` / `selection.max`).
- **Rückgängig-Snackbar (`GeminiInsertionUndoBuffer`):** Vor dem Einfügen über *„Hinter Markierung einfügen“* oder *„Hier einfügen“* sichert `EditEntryViewModel` den exakten vorherigen `TextFieldValue` (inkl. Cursor/Auswahl) mit einem monotonen Token. `EditEntryActivity` zeigt eine Material-3-`Snackbar` (mit `imePadding()`) und Aktion **„Rückgängig“**; bei manuellen Textänderungen wird der Undo-Puffer geleert und die Snackbar automatisch ausgeblendet, während reine Cursor-/Auswahlwechsel sie bestehen lassen.
- **`saveGeminiDescriptionToGlossaryAndLink()`:** Bereinigt den markierten Begriff über `GlossaryUtils.displayTerm(...)`, prüft per `repository.resolveGlossaryEntry(...)` auf vorhandene Einträge oder Aliase, speichert den Eintrag und ersetzt die Auswahl über `replaceSelectionWithGlossaryMarkup(...)` durch `?Begriff` bzw. `?Mehrere_Wörter` (ohne doppeltes `?`).
- **Ressourcen-Lifecycle:** `EditEntryViewModel.onCleared()` (sowie `GlossaryViewModel`, `MainViewModel`, `SearchViewModel` und `SettingsViewModel`) bricht laufende Jobs ab und ruft `close()` auf dem `GeminiDescriptionGenerator` bzw. `MlKitPromptClient` auf, damit der zugrundeliegende AICore-`GenerativeModel`-Client sauber freigegeben wird.

---

### Webserver-Proxy (`POST /gemini/describe`) & Web-Client

Der lokale Ktor-Webserver ([`WebServer.kt`](../app/src/main/java/com/example/voicejournal/WebServer.kt)) stellt den Endpunkt `POST /gemini/describe` bereit, über den der Browser-Client (`web/`) Gemini-Erklärungen anfordern kann, ohne dass der API-Key jemals das Smartphone verlässt:

- **Opt-out-Steuerung:** Über `SettingsRepository.KEY_WEBSERVER_GEMINI_PROXY_ENABLED` (Standard `true`, umschaltbar im Bereich **„Lokaler Webserver“** in [`SettingsScreen.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/SettingsScreen.kt)) lässt sich der Proxy gezielt deaktivieren; in diesem Fall antwortet der Server mit `403 Forbidden` (`errorKind = "PROXY_DISABLED"`).
- **Datenschutz & Eingabegrenzen:** Der Endpunkt respektiert `SettingsRepository.geminiIncludeContext` – ist das Flag deaktiviert, wird ein vom Browser übermitteltes `surroundingContext`-Feld serverseitig verworfen (`null`). Zudem werden `text` (max. 500 Zeichen) und `surroundingContext` (max. 600 Zeichen) getrimmt und begrenzt.
- **DTOs & HTTP-Statuscodes (`api/openapi.yaml`):**
  - Request: `GeminiDescribeRequestDto(text, surroundingContext?)`
  - `200 OK`: `GeminiDescribeResponseDto(description, source)` mit `source` ∈ `{ "CLOUD", "ON_DEVICE" }`
  - `400 Bad Request`: `GeminiErrorResponseDto` (`INVALID_REQUEST`, `EMPTY_SELECTION`)
  - `403 Forbidden`: `GeminiErrorResponseDto` (`PROXY_DISABLED`)
  - `429 Too Many Requests`: `GeminiErrorResponseDto` (`RATE_LIMITED`, `ON_DEVICE_QUOTA_EXCEEDED`)
  - `502 Bad Gateway`: `GeminiErrorResponseDto` (`NETWORK_ERROR`, `EMPTY_RESPONSE`, `GENERIC`)
  - `503 Service Unavailable`: `GeminiErrorResponseDto` (`MISSING_API_KEY`, `INVALID_API_KEY`, `ON_DEVICE_UNAVAILABLE`, `ON_DEVICE_DOWNLOADABLE`, `ON_DEVICE_DOWNLOADING`)
- **Lifecycle & Abbruch:** `WebServer.stop()` ruft `descriptionGenerator?.close()` auf, damit AICore-Ressourcen sauber freigegeben werden. Im Browser verwaltet [`web/script.js`](../web/script.js) einen `AbortController`, sodass laufende Anfragen beim Schließen oder Wechseln des Glossar-Modals sofort abgebrochen werden.

---

### Tests ausführen

Die Kernlogik ist über Interfaces von Android/Room/AICore entkoppelt und lässt sich als schnelle lokale JVM-Unit-Tests ausführen:

```bash
./gradlew :app:testDebugUnitTest --tests "com.example.voicejournal.GeminiDescriptionTest"
./gradlew :app:testDebugUnitTest --tests "com.example.voicejournal.WebServerContractTest"
```

Abgedeckt sind u. a.:
- Kontext-Extraktion (`extractSurroundingContext`) & Markdown-Bereinigung (`sanitizeGeneratedDescription`)
- Auflösung benutzerdefinierter System-Prompts (`resolveSystemInstruction`) und Weitergabe an Cloud- & On-Device-Clients
- Cloud-Response-Parsing und HTTP-Fehler-Mapping (`400`/`403` → `INVALID_API_KEY`, `429` → `RATE_LIMITED`, `5xx` → `NETWORK_ERROR`)
- Alle Routing-Pfade von `HybridGeminiDescriptionGenerator` (`AUTO` Cloud-first + Fallback + Ohne Key, `ON_DEVICE`, `CLOUD`)
- Intelligentes Einfügen (`insertDescriptionAtSelection`, `insertDescriptionAfterRange`) inkl. Rückwärtsauswahl und Satzzeichen
- Parsing von `GeminiProvider.fromPrefValue(...)`
- OpenAPI-Schema-Parität (`GeminiDescribeRequestDto`, `GeminiDescribeResponseDto`, `GeminiErrorResponseDto`), Proxy-Toggle (`403`) sowie Erfolgs- und Fehler-Statuscodes von `POST /gemini/describe`

Für die gesamte Unit-Test-Suite des Projekts und die TypeScript-Prüfung im Web-Client:

```bash
./gradlew :app:testDebugUnitTest
cd web && npm run check
```

---

## Teil 3: Ideen für mögliche Erweiterungen

1. **System-Prompt-Vorlagen (Presets):** Neben dem freien Textfeld im `SystemPromptBottomSheet` vordefinierte Chips anbieten (z. B. *„Lexikon (1–2 Sätze)“*, *„Einfach erklärt“*, *„Stichpunkte“*, *„Übersetzen & erklären“*), sodass Nutzerinnen und Nutzer mit einem Tipp den Stil wechseln können.
2. **Streaming-Ausgabe im Bottom Sheet:** Sowohl die ML Kit GenAI Prompt API (`generateContentStream`) als auch die Gemini REST API (`streamGenerateContent`) unterstützen Token-Streaming. Damit erscheinen Antworten im `GeminiDescriptionBottomSheet` spürbar schneller statt erst nach vollständigem Abschluss.
3. **Konfigurierbares Cloud-Modell in den Einstellungen:** Aktuell ist `HttpGeminiDescriptionClient.DEFAULT_MODEL` fest auf `gemini-2.5-flash` gesetzt. Eine optionale Auswahl (z. B. `gemini-2.5-flash-lite` für besonders schnelle/günstige Antworten vs. `gemini-2.5-flash`) über `SettingsRepository` wäre minimalinvasiv ergänzbar.
4. **Vorwärmen von Gemini Nano (`warmup()`):** `DefaultMlKitPromptClient.warmup()` ist bereits implementiert. Bei aktiviertem `ON_DEVICE`-Modus ließe sich beim Öffnen von `EditEntryActivity` optional ein asynchrones Vorwärmen anstoßen, um die Latenz der ersten Offline-Anfrage zu reduzieren.
