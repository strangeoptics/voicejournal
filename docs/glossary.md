# Glossar & Inline-Begriffsverknüpfung (`?Wort` / `?Wort_Wort`)

Dieses Dokument beschreibt das **Glossar-Feature** in **Voice Journal** – sowohl aus Sicht von Nutzerinnen und Nutzern als auch auf technischer Ebene für Entwicklerinnen und Entwickler.

---

## Überblick

Mit dem Glossar lassen sich Fachbegriffe, medizinische Diagnosen, Namen, Abkürzungen oder persönliche Notizen einmal zentral erklären und direkt im Fließtext beliebiger Journaleinträge mit minimalem Tippaufwand verlinken.

- **Kompaktes Smartphone-Markup:** Ein einzelnes vorangestelltes `?` genügt (`?Kardiologen`, `?Beta-Blocker`), mehrere Wörter werden mit Unterstrich verbunden (`?Morbus_Crohn`).
- **Natürliche Darstellung:** In der Leseansicht und beim Teilen als Klartext werden das `?` ausgeblendet und `_` als Leerzeichen dargestellt – der Text bleibt wie normaler Fließtext lesbar.
- **Aliase für Beugungen & Synonyme:** Jeder Glossar-Eintrag unterstützt kommagetrennte Aliase (z. B. Begriff `Kardiologe`, Aliase `Kardiologen, Kardiologin`), sodass deklinierte Formen direkt im Satz verwendet werden können.
- **Nahtlose Gemini-Integration:** Erklärungen können direkt per On-Device- oder Cloud-Gemini erzeugt und mit einem Tipp im Glossar gespeichert und im Eintrag verlinkt werden.
- **Durchgängige Unterstützung:** Verknüpfungen, Lookup, Alias-Zuordnung und Verwaltung funktionieren in der Hauptansicht, der Suche, im Editor, im eigenen Glossar-Screen, beim Voll-Backup, beim `.vj`-Teilen/Import sowie über die lokale REST-API im Web-Client.

---

## Teil 1: Nutzer-Dokumentation

### Markup-Syntax im Eintragstext

| Eingabe im Eintrag | Anzeige im Journal | Hinweise |
| --- | --- | --- |
| `Termin beim ?Kardiologen.` | Termin beim **Kardiologen**. | Einzelwort, löst über Hauptbegriff oder Alias auf. |
| `Diagnose ?Morbus_Crohn` | Diagnose **Morbus Crohn** | Mehrere Wörter mit `_` verbinden; `_` wird als Leerzeichen angezeigt. |
| `Nehme ?Beta-Blocker ein.` | Nehme **Beta-Blocker** ein. | Bindestriche innerhalb des Begriffs werden unterstützt. |
| `Siehe (?Ärzte) und „?Maßnahme“` | Siehe (**Ärzte**) und „**Maßnahme**“ | Funktioniert auch nach Klammern und Anführungszeichen sowie mit Umlauten/`ß`. |
| `Warum? https://example.com/?id=1` | Warum? https://example.com/?id=1 | Normale Fragezeichen, URLs, Zahlen (`?123`) und `??` werden **nicht** als Glossar-Link interpretiert. |

> **Tipp:** Glossar-Verweise funktionieren auch innerhalb von Überschriften (`# ` / `## `), Aufzählungen (`- ` / `+ ` / `* `) sowie als **Querverweise innerhalb von Glossar-Erklärungen** selbst.

---

### Begriffe nachschlagen & unbekannte Begriffe anlegen

In der **Hauptansicht** und in der **Suche** werden verlinkte Begriffe optisch hervorgehoben:

- **Bekannter Begriff** (Primärfarbe, unterstrichen):
  Ein Tipp öffnet das Glossar-Bottom-Sheet mit Begriff, ggf. Hinweis *„Verknüpft über …“* bei Alias-Treffer, Alias-Liste und formatierter Erklärung (inkl. klickbarer Querverweise). Von dort aus stehen **Bearbeiten**, **Löschen** und **Einträge durchsuchen** (öffnet die Volltextsuche direkt mit dem Begriff) bereit.
- **Noch unbekannter `?Begriff`** (Tertiärfarbe mit dezenter Hinterlegung, unterstrichen):
  Ein Tipp öffnet ein Bottom-Sheet mit drei Optionen:
  1. **Neu anlegen:** Öffnet das Formular mit vorausgefülltem Begriff – inkl. Button **„Mit Gemini vorschlagen“**, der unter Einbeziehung des umliegenden Eintragskontexts automatisch eine Erklärung vorschlägt.
  2. **Als Alias verknüpfen:** Zeigt eine durchsuchbare Liste bestehender Glossar-Einträge und fügt das angetippte Wort mit einem Tipp als Alias hinzu.
  3. **Einträge durchsuchen:** Sucht alle Journaleinträge, in denen der Begriff vorkommt.

> Im **Mehrfachauswahl-Modus** (Langes Drücken auf Einträge) sind Glossar-Links bewusst deaktiviert, damit Antippen weiterhin zuverlässig Einträge aus- bzw. abwählt.

---

### Verknüpfen im Editor & mit Gemini

Im Eintragseditor ([`EditEntryActivity`](../app/src/main/java/com/example/voicejournal/EditEntryActivity.kt)) stehen zwei schnelle Wege zur Verfügung:

1. **Über das Glossar-Symbol (Buch-Icon in der oberen Leiste):**
   - **Mit markiertem Text:** Öffnet die Glossar-Auswahl vorgefiltert nach der Markierung.
     - Bei Auswahl eines bestehenden Begriffs wird die Markierung direkt in `?Markierung` (bzw. `?Wort_Wort`) umgewandelt. Weicht die markierte Schreibweise vom Hauptbegriff ab (z. B. *„Kardiologen“* → *„Kardiologe“*), wird die Markierung **automatisch als Alias** ergänzt.
     - Über **Neu anlegen** lässt sich sofort ein neuer Glossar-Eintrag (optional mit Gemini-Vorschlag) erstellen und im Text verknüpfen.
   - **Ohne Markierung:** Fügt den gewählten oder neu angelegten `?Begriff` mit sinnvollen Leerzeichen direkt an der Cursor-Position ein.
2. **Über „Mit Gemini beschreiben“ (Funkeln-Icon bei markiertem Text):**
   - Im Gemini-Bottom-Sheet gibt es neben dem direkten Einfügen in den Text den Button **„Im Glossar speichern & verknüpfen“**.
   - Dieser speichert den generierten (und optional nachbearbeiteten) Entwurf im Glossar und ersetzt die markierte Stelle im Eintrag automatisch durch `?Wort` bzw. `?Wort_Wort`.

---

### Glossar-Verwaltung

Über das Navigationsmenü (Drawer → **Glossar**) öffnet sich die zentrale Glossar-Übersicht ([`GlossaryActivity`](../app/src/main/java/com/example/voicejournal/GlossaryActivity.kt)):

- Volltextsuche über Begriffe, Aliase und Erklärungen.
- **+** (FAB) zum Anlegen neuer Einträge (inkl. **„Mit Gemini vorschlagen“**).
- Direktaktionen pro Karte: **Einträge durchsuchen**, **Bearbeiten**, **Löschen** (mit Sicherheitsabfrage; Verweise in Journaleinträgen bleiben unberührt) sowie Antippen der Karte für die Detailansicht mit Querverweisen.

---

### Backup, Teilen (`.vj`) & Web-Client

- **Klartext-Teilen / Zwischenablage:** Beim Teilen als Text oder Kopieren werden `?` entfernt und `_` durch Leerzeichen ersetzt, sodass Empfänger sauberen Text erhalten.
- **`.vj`-Export & Import:** Beim Teilen ausgewählter Einträge als `.vj`-Datei werden alle in diesen Einträgen referenzierten Glossar-Einträge automatisch mitverpackt. Beim Import (`ImportActivity`) zeigt ein Banner die enthaltenen Glossar-Begriffe an; werden Einträge vor dem Import weggewischt, werden nur noch die tatsächlich referenzierten Begriffe importiert.
- **Voll-Backup (JSON V3):** Exportiert alle Glossar-Einträge im Feld `glossary` und führt sie beim Wiederherstellen verlustfrei zusammen (Aliase werden vereinigt; ältere Backups ohne `glossary`-Feld bleiben vollständig kompatibel).
- **Web-Client (`web/`):**
  - Über das **Buch-Symbol** oben rechts lässt sich das komplette Glossar durchsuchen, anlegen, bearbeiten (inkl. **„✨ Mit Gemini vorschlagen“** über den lokalen Webserver-Proxy, ohne den API-Key an den Browser weiterzugeben) und löschen.
  - `?Begriffe` in Einträgen sind auch im Browser klickbar (bekannt blau unterstrichen, unbekannt orange gestrichelt) und unterstützen Nachschlagen, Querverweise, Neuanlage (mit umgebendem Eintragskontext für Gemini-Vorschläge), Alias-Verknüpfung sowie Sprung in die Web-Suche.

---

## Teil 2: Entwickler-Dokumentation

### Architektur & Datenfluss

```mermaid
flowchart TD
    DB["AppDatabase (Room v20)\nMIGRATION_19_20"] --> GDAO["GlossaryDao\n(glossary_entries)"]
    GDAO --> REPO["JournalRepository\n(allGlossaryEntries, glossaryIndex,\nsave/alias/delete)"]
    GDAO --> BACKUP["JournalBackupManager\n(V3 JSON + .vj mergeGlossaryEntries)"]

    REPO --> MVM["MainViewModel\n(Home, Share .vj, Gemini)"]
    REPO --> SVM["SearchViewModel\n(SearchScreen)"]
    REPO --> EVM["EditEntryViewModel\n(Editor-Link & Gemini Save)"]
    REPO --> GVM["GlossaryViewModel\n(GlossaryActivity)"]
    REPO --> WS["WebServer (Ktor :8080)\n/glossary & /glossary/{id}"]

    EMF["EntryMarkupFormatter\n(GLOSSARY_TOKEN_REGEX,\nformatInlineText, truncatePreservingMarkup)"] --> EFC["EntryFormattedText\n(LinkAnnotation.Clickable)"]
    EFC --> UI["HomeScreen / SearchScreen /\nGlossaryActivity / GlossaryLookupBottomSheet"]

    WS <-->|"api/openapi.yaml\n(openapi-typescript)"| WEB["Web-Client (web/)\napi-client.js & script.js"]
```

### Beteiligte Dateien

| Bereich | Datei | Aufgabe |
| --- | --- | --- |
| **Daten & Room** | [`GlossaryEntry.kt`](../app/src/main/java/com/example/voicejournal/data/GlossaryEntry.kt) | Room-Entity `GlossaryEntry`, `GlossaryUtils` (Normalisierung, Markup-Formatierung, Alias-Parsing/-Merge) und unveränderlicher `GlossaryIndex`. |
| **Daten & Room** | [`GlossaryDao.kt`](../app/src/main/java/com/example/voicejournal/data/GlossaryDao.kt) | Room-DAO für reaktive Streams (`Flow`), Einzel-Lookups per UUID/`normalizedTerm`, Upsert und Löschung. |
| **Daten & Room** | [`AppDatabase.kt`](../app/src/main/java/com/example/voicejournal/data/AppDatabase.kt) | Schema-Version `19` → `20`, `MIGRATION_19_20` (Tabelle `glossary_entries` + Unique-Index `index_glossary_entries_normalizedTerm`), exportiertes Schema [`20.json`](../app/schemas/com.example.voicejournal.data.AppDatabase/20.json). |
| **Repository & DI** | [`JournalRepository.kt`](../app/src/main/java/com/example/voicejournal/data/JournalRepository.kt) & [`Injector.kt`](../app/src/main/java/com/example/voicejournal/di/Injector.kt) | Zentrale CRUD-/Alias-Operationen, reaktiver `glossaryIndex`-Flow und manuelle DI-Verdrahtung. |
| **Markup-Parser** | [`EntryMarkupFormatter.kt`](../app/src/main/java/com/example/voicejournal/util/EntryMarkupFormatter.kt) | Regex-Erkennung (`GLOSSARY_TOKEN_REGEX`), `findGlossaryMatches`, `extractGlossaryKeys`, `stripGlossaryMarkup`, `visibleTextLength`, `truncatePreservingMarkup` und `formatInlineText`. |
| **UI-Komponenten** | [`EntryFormattedContent.kt`](../app/src/main/java/com/example/voicejournal/ui/components/EntryFormattedContent.kt) & [`JournalEntryItem.kt`](../app/src/main/java/com/example/voicejournal/ui/components/JournalEntryItem.kt) | `EntryGlossaryStyles`, klickbare `LinkAnnotation.Clickable`-Spans für bekannte/unbekannte Begriffe, sichtbare Vorschau-Kürzung und Multi-Select-Schutz. |
| **UI-Komponenten** | [`GlossaryComponents.kt`](../app/src/main/java/com/example/voicejournal/ui/components/GlossaryComponents.kt) | Wiederverwendbare Material-3-Bottom-Sheets: `GlossaryLookupBottomSheet`, `GlossaryEditBottomSheet`, `GlossaryEditFormContent` (inkl. Gemini-Vorschlag) und `GlossaryEditorLinkBottomSheet`. |
| **Home & Suche** | [`MainActivity.kt`](../app/src/main/java/com/example/voicejournal/MainActivity.kt), [`MainViewModel.kt`](../app/src/main/java/com/example/voicejournal/MainViewModel.kt), [`HomeScreen.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/HomeScreen.kt), [`SearchActivity.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/search/SearchActivity.kt), [`SearchViewModel.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/search/SearchViewModel.kt), [`SearchScreen.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/search/SearchScreen.kt) | Anbindung von `glossaryIndex`, Lookup-Sheet, Plaintext-/`.vj`-Export und Sprung zur Suche via `SearchActivity.newIntent(context, query)`. |
| **Editor & Gemini** | [`EditEntryActivity.kt`](../app/src/main/java/com/example/voicejournal/EditEntryActivity.kt), [`EditEntryViewModel.kt`](../app/src/main/java/com/example/voicejournal/EditEntryViewModel.kt), [`GeminiDescriptionComponents.kt`](../app/src/main/java/com/example/voicejournal/ui/components/GeminiDescriptionComponents.kt) | `replaceSelectionWithGlossaryMarkup`, automatische Alias-Ergänzung beim Verknüpfen, TopAppBar-Glossar-Button und „Im Glossar speichern & verknüpfen“ im Gemini-Sheet. |
| **Glossar-Screen** | [`GlossaryActivity.kt`](../app/src/main/java/com/example/voicejournal/GlossaryActivity.kt), [`GlossaryViewModel.kt`](../app/src/main/java/com/example/voicejournal/GlossaryViewModel.kt), [`AppDrawer.kt`](../app/src/main/java/com/example/voicejournal/ui/components/AppDrawer.kt), [`AndroidManifest.xml`](../app/src/main/AndroidManifest.xml) | Eigene Verwaltungs-Activity inkl. Suche, CRUD, Querverweisen und Drawer-Eintrag. |
| **Backup & Import** | [`JournalExport.kt`](../app/src/main/java/com/example/voicejournal/data/JournalExport.kt), [`JournalBackupManager.kt`](../app/src/main/java/com/example/voicejournal/data/JournalBackupManager.kt), [`ImportViewModel.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/importexport/ImportViewModel.kt), [`ImportActivity.kt`](../app/src/main/java/com/example/voicejournal/ui/screens/importexport/ImportActivity.kt) | `JournalExportV3.glossary`, `SharedEntriesExport`, abwärtskompatibler `.vj`-Decoder und konfliktbewusster `mergeGlossaryEntries`-Algorithmus. |
| **REST-API & OpenAPI** | [`JournalEntryDto.kt`](../app/src/main/java/com/example/voicejournal/data/JournalEntryDto.kt), [`WebServer.kt`](../app/src/main/java/com/example/voicejournal/WebServer.kt), [`openapi.yaml`](../api/openapi.yaml) | `GlossaryEntryDto`, `UpsertGlossaryEntryDto`, Ktor-Routen unter `/glossary` und `/glossary/{id}` sowie OpenAPI-3.0.3-Vertrag. |
| **Web-Client** | [`api-client.js`](../web/api-client.js), [`api-types.d.ts`](../web/api-types.d.ts), [`index.html`](../web/index.html), [`script.js`](../web/script.js), [`style.css`](../web/style.css), [`settings.css`](../web/settings.css) | Typisierter API-Client, synchroner `GLOSSARY_TOKEN_REGEX`, Inline-Buttons, Glossar-Modal (Liste, Lookup, Unbekannt, Alias-Picker, Editor) und Live-Re-Rendering. |
| **Lokalisierung** | [`strings.xml`](../app/src/main/res/values/strings.xml) & [`values-de/strings.xml`](../app/src/main/res/values-de/strings.xml) | Vollständige englische und deutsche UI-Strings (`glossary_*`, `drawer_glossary`, `title_activity_glossary`). |
| **Tests** | [`GlossaryFeatureTest.kt`](../app/src/test/java/com/example/voicejournal/GlossaryFeatureTest.kt), [`JournalBackupStreamingTest.kt`](../app/src/test/java/com/example/voicejournal/JournalBackupStreamingTest.kt), [`WebServerContractTest.kt`](../app/src/test/java/com/example/voicejournal/WebServerContractTest.kt) | JVM-Unit-Tests für Markup, Index, Editor-Ersetzung, `.vj`/V3-Backup-Merge, `MIGRATION_19_20` und OpenAPI-/Ktor-Vertrag. |

---

### Markup-Regeln & Plattform-Parität (Kotlin & JavaScript)

Sowohl [`EntryMarkupFormatter.kt`](../app/src/main/java/com/example/voicejournal/util/EntryMarkupFormatter.kt) (Android) als auch [`web/script.js`](../web/script.js) (Web-Client) verwenden denselben Unicode-Regex:

```regex
(?<=^|[\s(\[{"„‚'«»“])\?([\p{L}](?:[\p{L}\p{N}]|[_-][\p{L}\p{N}])*)
```

Dadurch gelten plattformübergreifend identische Regeln:
- Vor `?` darf nur der Zeilenanfang, ein Leerzeichen oder öffnende Interpunktion (`( [ { " „ ‚ ' « » “`) stehen → schließt URLs (`https://host/?id=1`), Pfade (`a?b=1`), `??` und normale Fragezeichen am Wortende (`Warum?`) zuverlässig aus.
- Nach `?` muss ein Unicode-Buchstabe (`\p{L}`) folgen → schließt reine Zahlen (`?123`) aus.
- `_` und `-` sind nur als Verbinder zwischen Wortzeichen erlaubt → schließt abschließende Unterstriche (`?Wort_`) aus.
- **Normalisierung (`GlossaryUtils.normalizeKey`):** Entfernt führendes `?`, wandelt `_` in Leerzeichen um, fasst mehrfache Leerzeichen zusammen und konvertiert in Kleinschreibung (`Locale.ROOT` / `de-DE`).
- **Vorschau-Kürzung (`truncatePreservingMarkup`):** Zählt nur sichtbare Zeichen (ohne `?`, mit `_` als Leerzeichen). Würde das Limit mitten in ein `?Wort_Wort`-Token fallen, wird sauber vor dem Token gekürzt, statt defektes Markup zu erzeugen.

---

### Datenbankschema & Migration (`19 → 20`)

`MIGRATION_19_20` in [`AppDatabase.kt`](../app/src/main/java/com/example/voicejournal/data/AppDatabase.kt) legt die Tabelle additiv an (keine Änderungen an bestehenden Tabellen):

```sql
CREATE TABLE IF NOT EXISTS `glossary_entries` (
    `id` TEXT NOT NULL,
    `term` TEXT NOT NULL,
    `normalizedTerm` TEXT NOT NULL,
    `aliases` TEXT NOT NULL,
    `description` TEXT NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL,
    PRIMARY KEY(`id`)
);
CREATE UNIQUE INDEX IF NOT EXISTS `index_glossary_entries_normalizedTerm`
    ON `glossary_entries` (`normalizedTerm`);
```

**Auflösung & Konfliktbehandlung:**
- `GlossaryIndex.fromEntries(...)` indiziert zuerst alle Aliase und danach alle `normalizedTerm`-Hauptbegriffe, sodass ein exakter Hauptbegriff stets Vorrang vor einem gleichlautenden Alias eines anderen Eintrags hat.
- Beim Speichern oder Importieren (`mergeGlossaryEntries`) wird auf Kollisionen sowohl nach `normalizedTerm` als auch nach `id` geprüft: Aliase werden dedupliziert zusammengeführt (`GlossaryUtils.mergeAliases`), und die Beschreibung wird nur überschrieben, wenn der importierte Datensatz neuer oder gleich alt ist (`raw.updatedAt >= existing.updatedAt`).

---

### Backup- & `.vj`-Dateiformat

1. **Voll-Backup (`JournalExportV3`):**
   Erweitert das V3-JSON um ein optionales Feld `glossary: List<GlossaryEntry> = emptyList()`. Bestehende Backups ohne dieses Feld werden weiterhin problemlos eingelesen.
2. **Geteilte Einträge (`.vj` / `SharedEntriesExport`):**
   - Neu erzeugte `.vj`-Dateien nutzen das Objektformat:
     ```json
     {
       "version": 1,
       "entries": [ ... ],
       "glossary": [ ... ]
     }
     ```
   - `MainViewModel.getEntriesForSharingAsJson` sammelt alle per `?Term` referenzierten Glossar-Einträge (inkl. direkter Querverweise) und bettet sie ein.
   - `ImportViewModel.decodeSharedPayloadStream` unterstützt weiterhin sowohl das alte Top-Level-Array (`[...]`) als auch das neue `SharedEntriesExport`-Objekt.

---

### REST-API & OpenAPI-Vertrag

In [`WebServer.kt`](../app/src/main/java/com/example/voicejournal/WebServer.kt) und [`api/openapi.yaml`](../api/openapi.yaml) stehen folgende Endpunkte bereit:

| Methode & Pfad | Beschreibung | Statuscodes |
| --- | --- | --- |
| `GET /glossary?q=...` | Liefert alle Glossar-Einträge alphabetisch nach `normalizedTerm` (optional gefiltert nach Begriff, Alias oder Erklärung). | `200` |
| `GET /glossary/{id}` | Liefert einen einzelnen Glossar-Eintrag per UUID. | `200`, `400`, `404` |
| `POST /glossary` | Legt einen neuen Glossar-Eintrag an (oder führt bei identischem `normalizedTerm` ein Upsert durch). | `201`, `400` |
| `PUT /glossary/{id}` | Aktualisiert Begriff, Aliase und Erklärung eines bestehenden Eintrags. | `200`, `400`, `404` |
| `DELETE /glossary/{id}` | Löscht einen Glossar-Eintrag dauerhaft (Eintragstexte bleiben unverändert). | `204`, `400`, `404` |
| `POST /gemini/describe` | Optionaler Proxy-Endpunkt für Gemini-Erklärungsvorschläge im Browser-Glossar (nutzt die Gemini-Einstellungen der Android-App ohne API-Key-Weitergabe). | `200`, `400`, `403`, `429`, `502`, `503` |

Nach Änderungen an `WebServer.kt`, `JournalEntryDto.kt` oder `api/openapi.yaml` müssen stets beide Vertragstests grün sein (Android-Vertragstest + TypeScript-Sync im Web-Client).

---

### Tests & Verifikation ausführen

Android-Unit-Tests (inkl. Markup-, Backup-, Migrations- und OpenAPI-Vertragstests):

```bash
./gradlew :app:testDebugUnitTest --tests "com.example.voicejournal.GlossaryFeatureTest"
./gradlew :app:testDebugUnitTest --tests "com.example.voicejournal.WebServerContractTest"
./gradlew :app:testDebugUnitTest
```

Web-Client-Typgenerierung & TypeScript-Prüfung (aus dem Ordner `web/`):

```bash
npm run check
```

---

## Teil 3: Ideen für mögliche Erweiterungen

1. **Inline-Autocomplete im Editor bei Eingabe von `?`:**
   Sobald im Textfeld ein `?` gefolgt von mindestens einem Buchstaben getippt wird, zeigt eine kompakte Vorschlagsleiste über der Tastatur passende bestehende Glossar-Begriffe und Aliase zum direkten Einsetzen als `?Wort_Wort`.
2. **Rückverweise („Verwendet in X Einträgen“):**
   In der Detailansicht eines Glossar-Eintrags direkt die Anzahl der verlinkten Journaleinträge anzeigen und beim Tippen gezielt nach `?Begriff` sowie allen Aliasen suchen.
3. **Verwaiste / offene `?Begriffe` sammeln:**
   Ein Filter im Glossar-Screen („Noch nicht definierte Begriffe“), der alle Einträge nach unbekannten `?Tokens` durchsucht, damit unterwegs schnell markierte Wörter später gesammelt (ggf. per Gemini) erklärt werden können.
4. **Kategorien / Tags für Glossar-Einträge:**
   Optionale Gruppierung großer Glossare (z. B. *Medizin*, *Arbeit*, *Personen*, *Reisen*).
