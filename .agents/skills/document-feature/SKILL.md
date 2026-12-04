---
name: document-feature
description: Erstellt oder aktualisiert eine vollständige deutschsprachige Feature-Dokumentation unter docs/ im einheitlichen Stil von Voice Journal (Überblick, Nutzer-Dokumentation, Entwickler-Dokumentation mit Mermaid-Diagramm und Dateitabelle sowie Erweiterungsideen). Verwenden, wenn ein neues oder geändertes Feature in docs/ dokumentiert werden soll.
---

# Feature-Dokumentation für Voice Journal erstellen

Dieser Skill beschreibt den verbindlichen Ablauf und das einheitliche Format für Feature-Dokumentationen im Ordner `docs/` von **Voice Journal** (orientiert an `docs/glossary.md` und `docs/quick-record-and-qs-tile.md`).

---

## 1. Vorbereitung & Code-Analyse (Pflicht)

Dokumentiere ausschließlich das **tatsächlich im aktuellen Code implementierte Verhalten** – verlasse dich nicht auf Vermutungen oder ältere Entwürfe.

1. **Bestehende Dokumentation sichten:** Prüfe die Dateien in `docs/`, um Stil, Tonalität und mögliche Querverweise (z. B. `docs/glossary.md`, `docs/quick-record-and-qs-tile.md`) abzustimmen.
2. **Beteiligte Code-Bereiche vollständig lesen:**
   - **UI & Strings:** Compose-Screens, Komponenten, Activities und die deutschen UI-Texte in `app/src/main/res/values-de/strings.xml` (verwende im Nutzerteil exakt die sichtbaren deutschen Labels).
   - **Logik & Zustand:** ViewModels, State-Klassen, Repositories, Services/Worker, Utilities und Dependency Injection (`app/src/main/java/com/example/voicejournal/di/Injector.kt`).
   - **Persistenz, Sicherheit & Querschnittsthemen:** Room-Entities/DAOs, `SettingsRepository`, `SecureApiKeyStore`, Backup-/Export-Regeln (`backup_rules.xml`, `data_extraction_rules.xml`, `JournalBackupManager`), Webserver/OpenAPI (`WebServer.kt`, `api/openapi.yaml`, `web/`), sofern das Feature diese Bereiche berührt.
   - **Abhängigkeiten & Tests:** `gradle/libs.versions.toml`, `app/build.gradle.kts` sowie zugehörige Unit- oder Instrumented-Tests unter `app/src/test/` bzw. `app/src/androidTest/`.

---

## 2. Dateiname & Ablageort

- Speicherort: `docs/<feature-slug>.md`
- Dateiname: kleingeschrieben, englischer oder etablierter `kebab-case`-Slug (z. B. `docs/gemini-descriptions.md`, `docs/glossary.md`, `docs/quick-record-and-qs-tile.md`).
- Existiert bereits eine passende Datei zum Feature, aktualisiere sie statt ein Duplikat anzulegen.

---

## 3. Verbindliche Dokumentstruktur

Jede Feature-Dokumentation folgt dieser dreiteiligen Grundstruktur (getrennt durch horizontale Linien `---`):

```markdown
# <Feature-Titel>

Dieses Dokument beschreibt das Feature **<Feature-Name>** in **Voice Journal** – sowohl aus Sicht von Nutzerinnen und Nutzern als auch auf technischer Ebene für Entwicklerinnen und Entwickler.

## Überblick

<Kurzer Einleitungsabsatz + prägnante Stichpunktliste der wichtigsten Fähigkeiten>

---

## Teil 1: Nutzer-Dokumentation

### Voraussetzungen & Einrichtung
### Verwendung Schritt für Schritt
### Optionen, Hinweise & Datenschutz

---

## Teil 2: Entwickler-Dokumentation

### Architektur & Datenfluss
```mermaid
flowchart TD
    ...
```

### Beteiligte Dateien

| Bereich | Datei | Aufgabe |
| --- | --- | --- |
| ... | [`Dateiname.kt`](../app/src/main/...) | ... |

### <Fachliche Detailabschnitte: Zustandsmaschine, Routing, Persistenz, Sicherheit, Integrationen>

### Tests ausführen

---

## Teil 3: Ideen für mögliche Erweiterungen

1. **<Idee 1>:** ...
2. **<Idee 2>:** ...
```

### Anforderungen an die einzelnen Abschnitte

- **Überblick:** 1 kurzer Absatz und 4–6 präzise Bullet-Points, die den Kernnutzen sofort verständlich machen.
- **Teil 1 (Nutzer-Dokumentation):**
  - Verständliche, praxisnahe Sprache ohne unnötigen Code-Jargon.
  - Exakte UI-Bezeichnungen aus `values-de/strings.xml` in Anführungszeichen oder **Fettschrift** (z. B. **„Gemini KI-Assistent“**, **„Ins Glossar & verlinken“**).
  - Klare Tabellen oder nummerierte Schritt-für-Schritt-Anleitungen für Einrichtung und Bedienung.
  - Eigener Abschnitt zu Datenschutz, Offline-Verhalten, Einschränkungen oder typischen Fehlermeldungen, falls relevant.
- **Teil 2 (Entwickler-Dokumentation):**
  - **Mermaid-Diagramm:** Mindestens ein valides `flowchart TD` (und bei komplexen Zustandsautomaten optional ein `stateDiagram-v2`). Knotenbeschriftungen mit Sonderzeichen wie Klammern `()`, Pfeilen oder Doppelpunkten immer in Anführungszeichen setzen (z. B. `A["EditEntryActivity (TopAppBar)"]`) und keine HTML-Tags verwenden.
  - **Dateitabelle (`Beteiligte Dateien`):** 3 Spalten (`Bereich | Datei | Aufgabe`). Alle Dateipfade als funktionierende relative Links ausgehend von `docs/` (z. B. `../app/src/main/java/com/example/voicejournal/...`).
  - **Technische Tiefenabschnitte:** Erkläre Design-Entscheidungen, Datenmodelle, Zustandsübergänge, Edge-Cases, Ressourcen-Lifecycle (z. B. `close()` in `onCleared()`), Sicherheitsmaßnahmen und Schnittstellen zu anderen Features (mit Querverweis auf andere `docs/*.md`-Dateien, falls vorhanden).
  - **Tests ausführen:** Konkrete, direkt ausführbare Befehle (z. B. `./gradlew :app:testDebugUnitTest --tests "..."`) sowie eine kurze Übersicht, was getestet wird.
- **Teil 3 (Ideen für mögliche Erweiterungen):**
  - 4–6 realistische, zum Projekt passende Erweiterungsvorschläge mit kurzem Nutzen und konkretem technischem Ansatzpunkt im Codebase.

---

## 4. Stil- & Qualitätsregeln

- **Sprache:** Einheitlich Deutsch (Code-Bezeichner, Dateinamen, Gradle-Tasks und Fachbegriffe wie *System-Prompt*, *On-Device*, *ModalBottomSheet* bleiben im Original).
- **Formatierung:** Sauberes GitHub-Flavored Markdown; technische Symbole in Backticks; Links niemals in Backticks einwickeln (`[`Datei.kt`](../...)` ist erlaubt, `` `[Datei.kt](../...)` `` nicht).
- **Keine Code-Änderungen:** Dieser Skill erstellt bzw. pflegt ausschließlich Dokumentation. Ändere keinen Produktionscode, sofern nicht ausdrücklich gewünscht.

---

## 5. Abschluss-Checkliste

Prüfe vor der Übergabe an die Nutzerin / den Nutzer:

- [ ] Entsprechen alle beschriebenen Abläufe, Standardwerte, Modus-Prioritäten und UI-Texte exakt dem aktuellen Stand im Repository?
- [ ] Existiert jede verlinkte Datei unter dem angegebenen relativen Pfad (`../...`)?
- [ ] Ist das Mermaid-Diagramm syntaktisch sauber (keine ungeschützten Klammern/HTML-Tags)?
- [ ] Sind alle Test-Klassen und `./gradlew`-Befehle korrekt benannt?
- [ ] Frage die Nutzerin / den Nutzer zum Abschluss kurz, ob die neue Dokumentationsdatei zusätzlich in `README.md` oder `AGENTS.md` verlinkt werden soll (sofern nicht bereits beauftragt).
