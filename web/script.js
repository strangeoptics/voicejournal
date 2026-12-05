// @ts-check
// Uses VoiceJournalApiClient, ApiHttpError, DEFAULT_PAGE_SIZE, CATEGORY_DELETED_ID, clampPageSize and OpenAPI DTO typedefs from api-client.js.

/**
 * @template {HTMLElement} T
 * @param {string} id
 * @returns {T}
 */
function requireElementById(id) {
    const el = document.getElementById(id);
    if (!el) {
        throw new Error(`Required element #${id} not found in DOM`);
    }
    return /** @type {T} */ (el);
}

/**
 * Returns the browser's IANA timezone ID (e.g. "Europe/Berlin") or null if unavailable.
 * @returns {string | null}
 */
function getBrowserZoneId() {
    try {
        return Intl.DateTimeFormat().resolvedOptions().timeZone || null;
    } catch {
        return null;
    }
}

/**
 * Validates an optional IANA timezone ID; returns undefined if invalid so Intl falls back to local.
 * @param {string | null | undefined} zoneId
 * @returns {string | undefined}
 */
function resolveValidZoneId(zoneId) {
    if (!zoneId) return undefined;
    try {
        Intl.DateTimeFormat('de-DE', { timeZone: zoneId });
        return zoneId;
    } catch {
        return undefined;
    }
}

/**
 * Formats an epoch millisecond timestamp as a German day header in the entry's timezone.
 * @param {number} epochMs
 * @param {string | null | undefined} zoneId
 * @returns {string}
 */
function formatDateHeader(epochMs, zoneId) {
    const timeZone = resolveValidZoneId(zoneId);
    return new Date(epochMs).toLocaleDateString('de-DE', {
        weekday: 'long',
        year: 'numeric',
        month: 'long',
        day: 'numeric',
        timeZone
    });
}

/**
 * Formats start and optional stop epoch milliseconds as `HH:mm` or `HH:mm - HH:mm` in the entry's timezone.
 * @param {number} startMs
 * @param {number | null | undefined} stopMs
 * @param {string | null | undefined} zoneId
 * @returns {string}
 */
function formatTimeRange(startMs, stopMs, zoneId) {
    const timeZone = resolveValidZoneId(zoneId);
    /** @type {Intl.DateTimeFormatOptions} */
    const timeOptions = { hour: '2-digit', minute: '2-digit', timeZone };
    let timeString = new Date(startMs).toLocaleTimeString('de-DE', timeOptions);
    if (stopMs != null) {
        const endTimeString = new Date(stopMs).toLocaleTimeString('de-DE', timeOptions);
        timeString += ` - ${endTimeString}`;
    }
    return timeString;
}

/**
 * Formats start and optional stop epoch milliseconds with date and time (`dd.MM.yyyy HH:mm`)
 * in the entry's timezone (used in the recycle bin where date headers are omitted).
 * @param {number} startMs
 * @param {number | null | undefined} stopMs
 * @param {string | null | undefined} zoneId
 * @returns {string}
 */
function formatDateTimeRange(startMs, stopMs, zoneId) {
    const timeZone = resolveValidZoneId(zoneId);
    const dateString = new Date(startMs).toLocaleDateString('de-DE', {
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        timeZone
    });
    return `${dateString} ${formatTimeRange(startMs, stopMs, zoneId)}`;
}

/**
 * Formats epoch milliseconds into `YYYY-MM-DDTHH:mm` for `<input type="datetime-local">`
 * in the entry's IANA timezone (or browser local timezone if null/invalid).
 * @param {number} epochMs
 * @param {string | null | undefined} zoneId
 * @returns {string}
 */
function formatDateTimeLocal(epochMs, zoneId) {
    const timeZone = resolveValidZoneId(zoneId);
    const parts = new Intl.DateTimeFormat('en-CA', {
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        hourCycle: 'h23',
        timeZone
    }).formatToParts(new Date(epochMs));

    /** @type {Record<string, string>} */
    const map = {};
    for (const part of parts) {
        if (part.type !== 'literal') {
            map[part.type] = part.value;
        }
    }
    return `${map.year}-${map.month}-${map.day}T${map.hour}:${map.minute}`;
}

/**
 * Computes timezone offset in milliseconds for a given UTC instant and IANA zone.
 * @param {number} utcMs
 * @param {string} timeZone
 * @returns {number}
 */
function getTimeZoneOffsetMs(utcMs, timeZone) {
    const parts = new Intl.DateTimeFormat('en-US', {
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        second: '2-digit',
        hourCycle: 'h23',
        timeZone
    }).formatToParts(new Date(utcMs));

    /** @type {Record<string, number>} */
    const map = {};
    for (const part of parts) {
        if (part.type !== 'literal') {
            map[part.type] = parseInt(part.value, 10);
        }
    }
    const asUtc = Date.UTC(
        map.year,
        map.month - 1,
        map.day,
        map.hour,
        map.minute,
        map.second
    );
    return asUtc - utcMs;
}

/**
 * Parses a `<input type="datetime-local">` string (`YYYY-MM-DDTHH:mm`) as wall-clock time
 * in the specified IANA timezone (falling back to browser local time if zoneId is absent/invalid).
 * @param {string} localStr
 * @param {string | null | undefined} zoneId
 * @returns {number}
 */
function parseDateTimeLocalInZone(localStr, zoneId) {
    const timeZone = resolveValidZoneId(zoneId);
    if (!timeZone) {
        return new Date(localStr).getTime();
    }
    const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/.exec(localStr);
    if (!match) {
        return new Date(localStr).getTime();
    }
    const year = parseInt(match[1], 10);
    const month = parseInt(match[2], 10);
    const day = parseInt(match[3], 10);
    const hour = parseInt(match[4], 10);
    const minute = parseInt(match[5], 10);

    const utcGuess = Date.UTC(year, month - 1, day, hour, minute);
    const offset1 = getTimeZoneOffsetMs(utcGuess, timeZone);
    const candidate = utcGuess - offset1;
    const offset2 = getTimeZoneOffsetMs(candidate, timeZone);
    return utcGuess - offset2;
}

/**
 * Parses a single line of entry content for `# ` (H1), `## ` (H2), or `+ ` / `- ` / `* ` bullet markup.
 * @param {string} rawLine
 * @returns {{ type: 'body' | 'h1' | 'h2' | 'bullet', text: string, indentLevel: number }}
 */
function parseEntryMarkupLine(rawLine) {
    const line = rawLine.endsWith('\r') ? rawLine.slice(0, -1) : rawLine;
    const h2Match = /^##[ \t]+(.*)$/.exec(line);
    if (h2Match && h2Match[1].trim().length > 0) {
        return { type: 'h2', text: h2Match[1], indentLevel: 0 };
    }
    const h1Match = /^#[ \t]+(.*)$/.exec(line);
    if (h1Match && h1Match[1].trim().length > 0) {
        return { type: 'h1', text: h1Match[1], indentLevel: 0 };
    }
    const bulletMatch = /^([ \t]*)[+\-*][ \t]+(.*)$/.exec(line);
    if (bulletMatch && bulletMatch[2].trim().length > 0) {
        let indentSpaces = 0;
        for (const ch of bulletMatch[1]) {
            indentSpaces += ch === '\t' ? 2 : 1;
        }
        const indentLevel = Math.min(2, Math.floor(indentSpaces / 2));
        return { type: 'bullet', text: bulletMatch[2], indentLevel };
    }
    return { type: 'body', text: line, indentLevel: 0 };
}

/**
 * Builds a global case-insensitive RegExp for a search query, handling German `ß`/`ẞ`
 * equivalence and escaping regex metacharacters.
 * @param {string} query
 * @returns {RegExp | null}
 */
function buildSearchHighlightRegex(query) {
    const trimmed = query.trim();
    if (!trimmed) return null;
    const escaped = trimmed.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const pattern = escaped.replace(/[ßẞ]/g, '[ßẞ]');
    return new RegExp(pattern, 'gi');
}

/**
 * Checks whether entry content matches a search query using case-insensitive substring rules.
 * @param {string} content
 * @param {string} query
 * @returns {boolean}
 */
function matchesSearchQuery(content, query) {
    const regex = buildSearchHighlightRegex(query);
    return regex ? regex.test(content) : true;
}

/**
 * Matches compact mobile-friendly glossary tokens (`?Wort`, `?Morbus_Crohn`, `?Beta-Blocker`)
 * matching `EntryMarkupFormatter.GLOSSARY_TOKEN_REGEX` in Android.
 */
const GLOSSARY_TOKEN_REGEX = /(?<=^|[\s(\[{"„‚'«»“])\?([\p{L}](?:[\p{L}\p{N}]|[_-][\p{L}\p{N}])*)/gu;

/**
 * Normalizes a glossary term or alias for lookup.
 * @param {string} raw
 * @returns {string}
 */
function normalizeGlossaryKey(raw) {
    return raw
        .trim()
        .replace(/^\?+/, '')
        .replace(/_/g, ' ')
        .replace(/\s+/g, ' ')
        .toLocaleLowerCase('de-DE');
}

/**
 * Formats a raw glossary term or markup token for display (strips leading `?`, converts `_` to space).
 * @param {string} raw
 * @returns {string}
 */
function displayGlossaryTerm(raw) {
    return raw
        .trim()
        .replace(/^\?+/, '')
        .replace(/_/g, ' ')
        .replace(/\s+/g, ' ');
}

/**
 * Parses comma-/semicolon-/newline-separated aliases into deduplicated display strings.
 * @param {string | null | undefined} raw
 * @returns {string[]}
 */
function parseGlossaryAliases(raw) {
    if (!raw) return [];
    /** @type {string[]} */
    const result = [];
    /** @type {Set<string>} */
    const seen = new Set();
    for (const part of raw.split(/[,;\n]/)) {
        const display = displayGlossaryTerm(part);
        const norm = normalizeGlossaryKey(display);
        if (norm && !seen.has(norm)) {
            seen.add(norm);
            result.push(display);
        }
    }
    return result;
}

/**
 * Merges a new alias into an existing comma-separated alias string without duplicates.
 * @param {string | null | undefined} existingRaw
 * @param {string} newAlias
 * @returns {string}
 */
function mergeGlossaryAliases(existingRaw, newAlias) {
    const existing = parseGlossaryAliases(existingRaw);
    const cleanNew = displayGlossaryTerm(newAlias);
    const normNew = normalizeGlossaryKey(cleanNew);
    if (!normNew) return existing.join(', ');
    if (existing.some((a) => normalizeGlossaryKey(a) === normNew)) {
        return existing.join(', ');
    }
    return [...existing, cleanNew].join(', ');
}

/**
 * Builds a normalized lookup map from glossary entries (primary terms take precedence over aliases).
 * @param {GlossaryEntryDto[]} entries
 * @returns {Map<string, GlossaryEntryDto>}
 */
function buildGlossaryIndex(entries) {
    /** @type {Map<string, GlossaryEntryDto>} */
    const map = new Map();
    for (const entry of entries) {
        for (const alias of parseGlossaryAliases(entry.aliases)) {
            const key = normalizeGlossaryKey(alias);
            if (key && !map.has(key)) {
                map.set(key, entry);
            }
        }
    }
    for (const entry of entries) {
        const key = normalizeGlossaryKey(entry.term);
        if (key) {
            map.set(key, entry);
        }
    }
    return map;
}

/**
 * Extracts a compact surrounding snippet around [selectionStart, selectionEnd)
 * for Gemini disambiguation, mirroring GeminiPromptBuilder.extractSurroundingContext.
 * @param {string} fullText
 * @param {number} selectionStart
 * @param {number} selectionEnd
 * @param {number} [maxRadius=150]
 * @returns {string | null}
 */
function extractSurroundingContext(fullText, selectionStart, selectionEnd, maxRadius = 150) {
    if (!fullText || !fullText.trim()) return null;
    const start = Math.max(0, Math.min(selectionStart, fullText.length));
    const end = Math.max(start, Math.min(selectionEnd, fullText.length));
    if (start === end) return null;

    const selectedTrimmed = fullText.slice(start, end).trim();
    const fullTrimmed = fullText.trim();
    if (!selectedTrimmed || selectedTrimmed === fullTrimmed) {
        return null;
    }

    const windowStart = Math.max(0, start - maxRadius);
    const windowEnd = Math.min(fullText.length, end + maxRadius);

    let adjustedStart = 0;
    if (windowStart > 0) {
        const boundary = fullText.indexOf(' ', windowStart);
        adjustedStart = boundary >= windowStart && boundary < start ? boundary + 1 : windowStart;
    }

    let adjustedEnd = fullText.length;
    if (windowEnd < fullText.length) {
        const boundary = fullText.lastIndexOf(' ', windowEnd);
        adjustedEnd = boundary >= end && boundary <= windowEnd ? boundary : windowEnd;
    }

    const snippet = fullText.slice(adjustedStart, adjustedEnd).trim();
    return snippet && snippet !== selectedTrimmed ? snippet : null;
}

/**
 * Maps a Gemini proxy error into a user-friendly German error message.
 * @param {unknown} error
 * @returns {string}
 */
function formatGeminiProxyError(error) {
    if (error instanceof ApiHttpError) {
        if (error.status === 404) {
            return 'Der verbundene Webserver unterstützt noch keine Gemini-Vorschläge. Bitte die Voice-Journal-App aktualisieren.';
        }
        switch (error.errorKind) {
            case 'PROXY_DISABLED':
                return 'Der Gemini-Proxy ist in den Webserver-Einstellungen der Android-App deaktiviert.';
            case 'EMPTY_SELECTION':
                return 'Bitte zuerst einen Begriff eingeben.';
            case 'MISSING_API_KEY':
                return 'Gemini-API-Key fehlt in den Einstellungen der Android-App.';
            case 'INVALID_API_KEY':
                return 'Ungültiger Gemini-API-Key. Bitte in den Einstellungen der Android-App prüfen.';
            case 'ON_DEVICE_UNAVAILABLE':
                return 'Gemini Nano ist auf dem Smartphone nicht verfügbar. Bitte in den App-Einstellungen Cloud-Modus oder einen API-Key konfigurieren.';
            case 'ON_DEVICE_DOWNLOADABLE':
                return 'Das Gemini-Nano-Modell wurde auf dem Smartphone noch nicht heruntergeladen.';
            case 'ON_DEVICE_DOWNLOADING':
                return 'Das Gemini-Nano-Modell wird auf dem Smartphone gerade heruntergeladen. Bitte kurz warten.';
            case 'ON_DEVICE_QUOTA_EXCEEDED':
                return 'Das On-Device-KI-Kontingent wurde vorübergehend erreicht. Bitte später erneut versuchen.';
            case 'RATE_LIMITED':
                return 'Gemini-API-Limit erreicht. Bitte kurz warten und erneut versuchen.';
            case 'NETWORK_ERROR':
                return 'Netzwerkfehler bei Gemini. Bitte Verbindung des Smartphones prüfen.';
            case 'EMPTY_RESPONSE':
                return 'Gemini hat keine Antwort geliefert. Bitte erneut versuchen.';
            default:
                return error.detail || 'Beschreibung konnte nicht erstellt werden.';
        }
    }
    return 'Verbindung zum lokalen Webserver fehlgeschlagen. Läuft der Server auf dem Smartphone?';
}

/**
 * @typedef {{
 *   index: Map<string, GlossaryEntryDto>,
 *   onTermClick: (match: { displayText: string, normalizedKey: string, surroundingContext: string | null }) => void
 * }} GlossaryRenderContext
 */

/**
 * Appends text into `parent`, wrapping search matches in `<mark class="search-highlight">`
 * using DOM text nodes only (XSS-safe).
 * @param {HTMLElement} parent
 * @param {string} text
 * @param {RegExp | null} highlightRegex
 */
function appendHighlightedText(parent, text, highlightRegex) {
    if (!text) return;
    if (!highlightRegex) {
        parent.appendChild(document.createTextNode(text));
        return;
    }
    highlightRegex.lastIndex = 0;
    let lastIndex = 0;
    /** @type {RegExpExecArray | null} */
    let match;
    while ((match = highlightRegex.exec(text)) !== null) {
        if (match[0].length === 0) {
            highlightRegex.lastIndex++;
            continue;
        }
        if (match.index > lastIndex) {
            parent.appendChild(document.createTextNode(text.slice(lastIndex, match.index)));
        }
        const mark = document.createElement('mark');
        mark.classList.add('search-highlight');
        mark.textContent = match[0];
        parent.appendChild(mark);
        lastIndex = match.index + match[0].length;
    }
    if (lastIndex < text.length) {
        parent.appendChild(document.createTextNode(text.slice(lastIndex)));
    }
}

/**
 * Appends inline text into `parent`, converting `?Term` / `?Term_Word` glossary tokens into
 * clickable buttons while preserving search highlighting and XSS safety.
 * @param {HTMLElement} parent
 * @param {string} text
 * @param {RegExp | null} highlightRegex
 * @param {GlossaryRenderContext | null} glossaryContext
 */
function appendInlineMarkupText(parent, text, highlightRegex, glossaryContext) {
    if (!glossaryContext || !text.includes('?')) {
        appendHighlightedText(parent, text, highlightRegex);
        return;
    }

    GLOSSARY_TOKEN_REGEX.lastIndex = 0;
    let lastIndex = 0;
    /** @type {RegExpExecArray | null} */
    let match;
    while ((match = GLOSSARY_TOKEN_REGEX.exec(text)) !== null) {
        if (match.index > lastIndex) {
            appendHighlightedText(parent, text.slice(lastIndex, match.index), highlightRegex);
        }
        const rawTerm = match[1];
        const displayText = displayGlossaryTerm(rawTerm);
        const normalizedKey = normalizeGlossaryKey(rawTerm);
        const resolved = glossaryContext.index.get(normalizedKey) || null;

        const btn = document.createElement('button');
        btn.type = 'button';
        btn.classList.add('glossary-link');
        if (!resolved) {
            btn.classList.add('glossary-link-unknown');
            btn.title = 'Noch nicht im Glossar – klicken zum Anlegen oder Verknüpfen';
        } else {
            btn.title = resolved.term;
        }
        appendHighlightedText(btn, displayText, highlightRegex);

        const surroundingContext = extractSurroundingContext(
            text,
            match.index,
            match.index + match[0].length
        );
        btn.addEventListener('mousedown', (e) => e.stopPropagation());
        btn.addEventListener('touchstart', (e) => e.stopPropagation(), { passive: true });
        btn.addEventListener('click', (e) => {
            e.stopPropagation();
            glossaryContext.onTermClick({ displayText, normalizedKey, surroundingContext });
        });

        parent.appendChild(btn);
        lastIndex = match.index + match[0].length;
    }

    if (lastIndex < text.length) {
        appendHighlightedText(parent, text.slice(lastIndex), highlightRegex);
    }
}

/**
 * Renders entry content into a container element, converting `# ` / `## ` headings,
 * `+ ` / `- ` / `* ` lists, and `?Term` glossary references into semantic elements
 * while keeping all text safely escaped via textContent/TextNodes.
 * @param {HTMLElement} container
 * @param {string} rawContent
 * @param {string} [searchQuery='']
 * @param {GlossaryRenderContext | null} [glossaryContext=null]
 */
function renderEntryContent(container, rawContent, searchQuery = '', glossaryContext = null) {
    container.dataset.rawContent = rawContent;
    container.textContent = '';
    const highlightRegex = buildSearchHighlightRegex(searchQuery);
    const lines = rawContent.split('\n');
    /** @type {string[]} */
    let bodyBuffer = [];
    /** @type {Array<{ text: string, indentLevel: number }>} */
    let bulletBuffer = [];
    let hasRenderedBlock = false;
    let lastBodyEndedWithBlankLine = false;

    const flushBody = () => {
        if (bodyBuffer.length === 0) return;
        let trailingBlankLines = 0;
        while (
            bodyBuffer.length > 0 &&
            bodyBuffer[bodyBuffer.length - 1].trim().length === 0
        ) {
            bodyBuffer.pop();
            trailingBlankLines++;
        }
        if (bodyBuffer.length > 0) {
            const p = document.createElement('div');
            p.classList.add('entry-paragraph');
            appendInlineMarkupText(p, bodyBuffer.join('\n'), highlightRegex, glossaryContext);
            container.appendChild(p);
        }
        for (let i = 0; i < trailingBlankLines; i++) {
            const blank = document.createElement('div');
            blank.classList.add('entry-blank-line');
            blank.setAttribute('aria-hidden', 'true');
            blank.appendChild(document.createElement('br'));
            container.appendChild(blank);
        }
        lastBodyEndedWithBlankLine = trailingBlankLines > 0;
        hasRenderedBlock = true;
        bodyBuffer = [];
    };

    const flushBullets = () => {
        if (bulletBuffer.length === 0) return;
        const ul = document.createElement('ul');
        ul.classList.add('entry-list');
        for (const item of bulletBuffer) {
            const li = document.createElement('li');
            li.classList.add('entry-list-item', `entry-list-indent-${item.indentLevel}`);
            appendInlineMarkupText(li, item.text, highlightRegex, glossaryContext);
            ul.appendChild(li);
        }
        container.appendChild(ul);
        hasRenderedBlock = true;
        lastBodyEndedWithBlankLine = false;
        bulletBuffer = [];
    };

    for (const rawLine of lines) {
        const parsed = parseEntryMarkupLine(rawLine);
        if (parsed.type === 'h1' || parsed.type === 'h2') {
            flushBody();
            flushBullets();
            const level = parsed.type === 'h1' ? 1 : 2;
            const headingEl = document.createElement('div');
            headingEl.classList.add('entry-heading', `entry-heading-${level}`);
            headingEl.setAttribute('role', 'heading');
            headingEl.setAttribute('aria-level', String(level));
            if (hasRenderedBlock && !lastBodyEndedWithBlankLine) {
                headingEl.classList.add('entry-heading-spaced');
            }
            appendInlineMarkupText(headingEl, parsed.text, highlightRegex, glossaryContext);
            container.appendChild(headingEl);
            hasRenderedBlock = true;
            lastBodyEndedWithBlankLine = false;
        } else if (parsed.type === 'bullet') {
            flushBody();
            bulletBuffer.push({ text: parsed.text, indentLevel: parsed.indentLevel });
        } else {
            flushBullets();
            bodyBuffer.push(parsed.text);
        }
    }
    flushBody();
    flushBullets();
}

function initVoiceJournalApp() {
    /** @type {HTMLSelectElement} */
    const categorySelect = requireElementById('category-select');
    /** @type {HTMLDivElement} */
    const journalEntriesContainer = requireElementById('journal-entries');

    // Create Sentinel dynamically
    const scrollSentinel = document.createElement('div');
    scrollSentinel.id = 'scroll-sentinel';
    scrollSentinel.style.height = '20px';
    scrollSentinel.style.textAlign = 'center';
    scrollSentinel.style.color = '#888';
    scrollSentinel.style.width = '100%';

    /** @type {HTMLInputElement} */
    const apiUrlInput = requireElementById('api-url');
    /** @type {HTMLButtonElement} */
    const refreshApiButton = requireElementById('refresh-api');
    /** @type {HTMLButtonElement} */
    const glossaryToggle = requireElementById('glossary-toggle');
    /** @type {HTMLDivElement} */
    const glossaryModal = requireElementById('glossary-modal');
    /** @type {HTMLElement} */
    const glossaryCloseButton = requireElementById('glossary-close-button');
    /** @type {HTMLHeadingElement} */
    const glossaryModalTitle = requireElementById('glossary-modal-title');
    /** @type {HTMLDivElement} */
    const glossaryModalError = requireElementById('glossary-modal-error');
    /** @type {HTMLDivElement} */
    const glossaryModalBody = requireElementById('glossary-modal-body');
    /** @type {HTMLButtonElement} */
    const settingsToggle = requireElementById('settings-toggle');
    /** @type {HTMLDivElement} */
    const settingsPanel = requireElementById('settings-panel');
    /** @type {HTMLButtonElement} */
    const searchToggle = requireElementById('search-toggle');
    /** @type {HTMLDivElement} */
    const searchPanel = requireElementById('search-panel');
    /** @type {HTMLInputElement} */
    const searchInput = requireElementById('search-input');
    /** @type {HTMLButtonElement} */
    const searchClearButton = requireElementById('search-clear');
    /** @type {HTMLInputElement} */
    const pageSizeInput = requireElementById('page-size');

    const STORAGE_KEY_API_HOST = 'voicejournal_api_host';
    const STORAGE_KEY_PAGE_SIZE = 'voicejournal_page_size';
    const STORAGE_KEY_SELECTED_CATEGORY = 'voicejournal_selected_category';
    const SESSION_KEY_SEARCH_QUERY = 'voicejournal_search_query';
    const SESSION_KEY_SEARCH_OPEN = 'voicejournal_search_open';

    /**
     * @param {Storage} storage
     * @param {string} key
     * @returns {string | null}
     */
    function safeStorageGet(storage, key) {
        try {
            return storage.getItem(key);
        } catch {
            return null;
        }
    }

    /**
     * @param {Storage} storage
     * @param {string} key
     * @param {string | null} value
     */
    function safeStorageSet(storage, key, value) {
        try {
            if (value === null) {
                storage.removeItem(key);
            } else {
                storage.setItem(key, value);
            }
        } catch {
            // Speicherfehler (z. B. privater Modus oder Quota) ignorieren
        }
    }

    // API Host aus LocalStorage laden oder Standardwert setzen
    let apiHost = safeStorageGet(localStorage, STORAGE_KEY_API_HOST) || 'localhost';
    const apiClient = new VoiceJournalApiClient(`http://${apiHost}:8080`);
    apiUrlInput.value = apiHost;

    // Paginierung Status
    let currentPage = 1;
    const storedPageSize = parseInt(safeStorageGet(localStorage, STORAGE_KEY_PAGE_SIZE) || '', 10);
    let pageSize = Number.isNaN(storedPageSize) ? DEFAULT_PAGE_SIZE : clampPageSize(storedPageSize);
    pageSizeInput.value = String(pageSize);

    const CATEGORY_ALL_FILTER = 'all';
    const SEARCH_DEBOUNCE_MS = 280;

    /** @typedef {number | 'all' | null} CategoryFilter */

    /**
     * Parses the category `<select>` value into a typed `CategoryFilter`.
     * @param {string} raw
     * @returns {CategoryFilter}
     */
    function parseCategoryFilterValue(raw) {
        if (!raw) return null;
        if (raw === CATEGORY_ALL_FILTER) return CATEGORY_ALL_FILTER;
        const parsed = parseInt(raw, 10);
        return Number.isNaN(parsed) ? null : parsed;
    }

    /**
     * Persists the selected category filter (`'all'`, category ID, or clears it when `null`).
     * @param {CategoryFilter} filter
     */
    function persistCategoryFilter(filter) {
        safeStorageSet(
            localStorage,
            STORAGE_KEY_SELECTED_CATEGORY,
            filter === null ? null : String(filter)
        );
    }

    /**
     * Checks whether a category filter is valid for the currently loaded categories.
     * @param {CategoryFilter} filter
     * @param {CategoryDto[]} categories
     * @returns {filter is number | 'all'}
     */
    function isValidCategoryFilter(filter, categories) {
        if (filter === null) return false;
        if (filter === CATEGORY_ALL_FILTER) return true;
        return categories.some(category => category.id === filter);
    }

    /** @type {CategoryFilter} */
    let currentCategoryFilter = null;
    let currentSearchQuery = '';
    /** @type {ReturnType<typeof setTimeout> | null} */
    let searchDebounceTimer = null;
    /** @type {string | null} */
    let lastRenderedDate = null;
    let isLoading = false;
    let hasMore = true;
    let entriesRequestSeq = 0;
    /** @type {AbortController | null} */
    let activeEntriesAbortController = null;
    let categoriesRequestSeq = 0;
    /** @type {AbortController | null} */
    let activeCategoriesAbortController = null;

    /**
     * Checks whether the scroll sentinel is currently visible inside the scroll container
     * (handles cases where the rendered page is shorter than the viewport and IntersectionObserver
     * does not fire a state transition).
     * @returns {boolean}
     */
    function isSentinelVisibleInContainer() {
        if (!scrollSentinel.isConnected) return false;
        const containerRect = journalEntriesContainer.getBoundingClientRect();
        if (containerRect.height <= 0) return false;
        const sentinelRect = scrollSentinel.getBoundingClientRect();
        return sentinelRect.top <= containerRect.bottom + 20;
    }

    /**
     * Triggers loading the next page if the sentinel is still visible after layout settles.
     */
    function scheduleLoadMoreIfSentinelVisible() {
        const expectedFilter = currentCategoryFilter;
        const expectedSeq = entriesRequestSeq;
        requestAnimationFrame(() => {
            if (
                expectedSeq === entriesRequestSeq &&
                expectedFilter !== null &&
                expectedFilter === currentCategoryFilter &&
                !isLoading &&
                hasMore &&
                isSentinelVisibleInContainer()
            ) {
                fetchJournalEntries(currentCategoryFilter, true);
            }
        });
    }

    /**
     * Aborts any in-flight entry list request and invalidates its response token.
     */
    function cancelActiveEntriesRequest() {
        entriesRequestSeq++;
        if (activeEntriesAbortController) {
            activeEntriesAbortController.abort();
            activeEntriesAbortController = null;
        }
        isLoading = false;
    }

    // Intersection Observer für Infinite Scroll
    const observer = new IntersectionObserver((entries) => {
        if (entries[0].isIntersecting && !isLoading && hasMore && currentCategoryFilter !== null) {
            fetchJournalEntries(currentCategoryFilter, true);
        }
    }, {
        root: journalEntriesContainer,
        threshold: 0.1
    });

    observer.observe(scrollSentinel);

    // Modal Elemente
    /** @type {HTMLDivElement} */
    const modal = requireElementById('edit-modal');
    const closeButton = /** @type {HTMLElement | null} */ (document.querySelector('.close-button'));
    /** @type {HTMLButtonElement} */
    const saveButton = requireElementById('save-button');
    /** @type {HTMLButtonElement} */
    const cancelButton = requireElementById('cancel-button');
    /** @type {HTMLButtonElement} */
    const deleteButton = requireElementById('delete-button');
    /** @type {HTMLTextAreaElement} */
    const editContentTextarea = requireElementById('edit-content');
    /** @type {HTMLInputElement} */
    const editDateInput = requireElementById('edit-date');
    /** @type {HTMLInputElement} */
    const editEndDateInput = requireElementById('edit-end-date');
    /** @type {HTMLDivElement} */
    const editCategoriesContainer = requireElementById('edit-categories');
    /** @type {HTMLButtonElement} */
    const newEntryButton = requireElementById('new-entry-button');
    /** @type {HTMLHeadingElement} */
    const modalTitle = requireElementById('modal-title');
    /** @type {HTMLDivElement} */
    const modalError = requireElementById('modal-error');

    /**
     * @param {string} message
     */
    function showModalError(message) {
        modalError.textContent = message;
        modalError.hidden = false;
    }

    function clearModalError() {
        modalError.textContent = '';
        modalError.hidden = true;
    }

    /**
     * @param {CategoryFilter} filter
     * @returns {boolean}
     */
    function isRecycleBinCategory(filter) {
        return filter === CATEGORY_DELETED_ID;
    }

    /**
     * @param {CategoryDto} category
     * @returns {boolean}
     */
    function isRealCategory(category) {
        return category.id !== CATEGORY_DELETED_ID;
    }

    /**
     * @param {number[] | null | undefined} categoryIds
     * @returns {boolean}
     */
    function isEntryCheckable(categoryIds) {
        if (!categoryIds || categoryIds.length === 0) return false;
        return categoryIds.some(catId => {
            const cat = allCategories.find(c => c.id === catId);
            return Boolean(cat && cat.checkable);
        });
    }

    /**
     * Renders category tags for all categories other than the currently selected one,
     * keeping the `.entry-categories` container in place so `.timestamp` stays right-aligned.
     * @param {HTMLElement} categoriesDiv
     * @param {number[] | null | undefined} categoryIds
     */
    function renderOtherCategoryTags(categoriesDiv, categoryIds) {
        categoriesDiv.textContent = '';
        if (!categoryIds || categoryIds.length === 0) return;

        const otherCategories = categoryIds
            .filter(id => id !== currentCategoryFilter && id !== CATEGORY_DELETED_ID)
            .map(id => {
                const cat = allCategories.find(c => c.id === id);
                return cat ? cat.category : '';
            })
            .filter(name => name !== '');

        otherCategories.forEach(catName => {
            const tag = document.createElement('span');
            tag.classList.add('entry-category-tag');
            tag.textContent = catName;
            categoriesDiv.appendChild(tag);
        });
    }

    /**
     * Removes any `.date-header` elements that no longer have a following `.journal-entry`,
     * and shows the empty-state message when no entries remain.
     */
    function cleanupAfterEntryRemoval() {
        const dateHeaders = Array.from(journalEntriesContainer.querySelectorAll('.date-header'));
        for (const header of dateHeaders) {
            let next = header.nextElementSibling;
            let hasEntry = false;
            while (next && !next.classList.contains('date-header')) {
                if (next.classList.contains('journal-entry')) {
                    hasEntry = true;
                    break;
                }
                next = next.nextElementSibling;
            }
            if (!hasEntry) {
                header.remove();
            }
        }

        const remainingHeaders = journalEntriesContainer.querySelectorAll('.date-header');
        const lastHeader = remainingHeaders.length > 0
            ? remainingHeaders[remainingHeaders.length - 1]
            : null;
        lastRenderedDate = lastHeader ? lastHeader.textContent : null;

        if (!journalEntriesContainer.querySelector('.journal-entry') && !hasMore) {
            const existingEmpty = journalEntriesContainer.querySelector('.empty-state-message');
            if (!existingEmpty) {
                const emptyMessage = document.createElement('p');
                emptyMessage.classList.add('empty-state-message');
                emptyMessage.textContent = currentSearchQuery
                    ? `Keine Treffer für „${currentSearchQuery}“ gefunden.`
                    : isRecycleBinCategory(currentCategoryFilter)
                        ? 'Der Papierkorb ist leer.'
                        : currentCategoryFilter === CATEGORY_ALL_FILTER
                            ? 'Keine Einträge gefunden.'
                            : 'Keine Einträge für diese Kategorie gefunden.';
                journalEntriesContainer.insertBefore(emptyMessage, scrollSentinel);
            }
        } else if (hasMore && currentCategoryFilter !== null) {
            scheduleLoadMoreIfSentinelVisible();
        }
    }

    /**
     * Updates search clear button visibility and active-search indicator on the search toggle.
     */
    function updateSearchControlsUi() {
        searchClearButton.hidden = searchInput.value.length === 0;
        searchToggle.classList.toggle('has-active-search', currentSearchQuery.length > 0);
    }

    /**
     * Updates the active search query and persists it for page refreshes within the session.
     * @param {string} query
     */
    function setCurrentSearchQuery(query) {
        currentSearchQuery = query;
        safeStorageSet(sessionStorage, SESSION_KEY_SEARCH_QUERY, query.length > 0 ? query : null);
    }

    /**
     * @param {boolean} open
     * @param {{ focusInput?: boolean }} [options]
     */
    function setSearchPanelOpen(open, { focusInput = true } = {}) {
        searchPanel.classList.toggle('open', open);
        searchToggle.setAttribute('aria-expanded', String(open));
        safeStorageSet(sessionStorage, SESSION_KEY_SEARCH_OPEN, open ? 'true' : null);
        if (open) {
            settingsPanel.classList.remove('open');
            settingsToggle.setAttribute('aria-expanded', 'false');
            if (focusInput) {
                searchInput.focus();
                searchInput.select();
            }
        }
    }

    /**
     * @param {boolean} open
     */
    function setSettingsPanelOpen(open) {
        settingsPanel.classList.toggle('open', open);
        settingsToggle.setAttribute('aria-expanded', String(open));
        if (open) {
            searchPanel.classList.remove('open');
            searchToggle.setAttribute('aria-expanded', 'false');
            safeStorageSet(sessionStorage, SESSION_KEY_SEARCH_OPEN, null);
        }
    }

    /**
     * @param {CategoryFilter} filter
     * @returns {string}
     */
    function getFilterDisplayName(filter) {
        if (filter === CATEGORY_ALL_FILTER || filter === null) {
            return 'Alle Einträge';
        }
        const category = allCategories.find(c => c.id === filter);
        return category ? category.category : 'Kategorie';
    }

    /**
     * Applies a search query against the backend, auto-selecting "Alle Einträge" if no category is selected yet.
     * @param {string} rawQuery
     */
    function applySearchQuery(rawQuery) {
        if (searchDebounceTimer !== null) {
            clearTimeout(searchDebounceTimer);
            searchDebounceTimer = null;
        }
        const nextQuery = rawQuery.trim();
        if (nextQuery === currentSearchQuery && (nextQuery === '' || currentCategoryFilter !== null)) {
            updateSearchControlsUi();
            return;
        }
        setCurrentSearchQuery(nextQuery);
        updateSearchControlsUi();

        if (currentSearchQuery.length > 0 && currentCategoryFilter === null) {
            categorySelect.value = CATEGORY_ALL_FILTER;
            fetchJournalEntries(CATEGORY_ALL_FILTER, false);
        } else if (currentCategoryFilter !== null) {
            fetchJournalEntries(currentCategoryFilter, false);
        }
    }

    /**
     * Clears the active search query and reloads the current category view if selected.
     * @param {{ focusInput?: boolean }} [options]
     */
    function clearSearch({ focusInput = false } = {}) {
        if (searchDebounceTimer !== null) {
            clearTimeout(searchDebounceTimer);
            searchDebounceTimer = null;
        }
        searchInput.value = '';
        applySearchQuery('');
        if (focusInput) {
            searchInput.focus();
        }
    }

    /** @type {JournalEntryDto | null} */
    let currentEditingEntry = null;
    let modalRequestToken = 0;
    /** @type {CategoryDto[]} */
    let allCategories = [];
    /** @type {GlossaryEntryDto[]} */
    let allGlossaryEntries = [];
    /** @type {Map<string, GlossaryEntryDto>} */
    let glossaryIndex = new Map();
    /** @type {AbortController | null} */
    let activeGlossaryAbortController = null;
    /** @type {AbortController | null} */
    let activeGeminiAbortController = null;

    function cancelActiveGeminiRequest() {
        if (activeGeminiAbortController) {
            activeGeminiAbortController.abort();
            activeGeminiAbortController = null;
        }
    }

    /**
     * @returns {GlossaryRenderContext}
     */
    function getGlossaryRenderContext() {
        return {
            index: glossaryIndex,
            onTermClick: (match) => {
                openGlossaryLookupModal(match.displayText, match.normalizedKey, match.surroundingContext);
            }
        };
    }

    function rerenderVisibleEntryContents() {
        const ctx = getGlossaryRenderContext();
        const nodes = journalEntriesContainer.querySelectorAll('.entry-content');
        nodes.forEach((node) => {
            if (node instanceof HTMLElement && typeof node.dataset.rawContent === 'string') {
                renderEntryContent(node, node.dataset.rawContent, currentSearchQuery, ctx);
            }
        });
    }

    /**
     * Updates local glossary state and refreshes inline links on visible entries.
     * @param {GlossaryEntryDto[]} entries
     */
    function setGlossaryEntries(entries) {
        allGlossaryEntries = [...entries].sort((a, b) =>
            normalizeGlossaryKey(a.term).localeCompare(normalizeGlossaryKey(b.term), 'de')
        );
        glossaryIndex = buildGlossaryIndex(allGlossaryEntries);
        rerenderVisibleEntryContents();
    }

    async function fetchGlossary() {
        if (activeGlossaryAbortController) {
            activeGlossaryAbortController.abort();
        }
        const controller = new AbortController();
        activeGlossaryAbortController = controller;
        try {
            const entries = await apiClient.getGlossary('', controller.signal);
            setGlossaryEntries(entries);
        } catch (error) {
            if (error instanceof DOMException && error.name === 'AbortError') {
                return;
            }
            console.warn('Glossar konnte nicht geladen werden:', error);
        }
    }

    /**
     * @param {string} message
     */
    function showGlossaryError(message) {
        glossaryModalError.textContent = message;
        glossaryModalError.hidden = false;
    }

    function clearGlossaryError() {
        glossaryModalError.textContent = '';
        glossaryModalError.hidden = true;
    }

    function closeGlossaryModal() {
        cancelActiveGeminiRequest();
        glossaryModal.style.display = 'none';
        clearGlossaryError();
    }

    /**
     * Triggers the web client's main entry search for a glossary term.
     * @param {string} term
     */
    function searchJournalEntriesForTerm(term) {
        closeGlossaryModal();
        setSearchPanelOpen(true, { focusInput: false });
        searchInput.value = term;
        setCurrentSearchQuery(term);
        updateSearchControlsUi();
        if (currentCategoryFilter !== null) {
            fetchJournalEntries(currentCategoryFilter, false);
        } else {
            categorySelect.value = CATEGORY_ALL_FILTER;
            fetchJournalEntries(CATEGORY_ALL_FILTER, false);
        }
    }

    /**
     * Opens the glossary browser/management view.
     * @param {string} [initialFilter='']
     */
    function openGlossaryListModal(initialFilter = '') {
        cancelActiveGeminiRequest();
        clearGlossaryError();
        glossaryModalTitle.textContent = 'Glossar';
        glossaryModalBody.textContent = '';

        const toolbar = document.createElement('div');
        toolbar.classList.add('glossary-toolbar');

        const filterInput = document.createElement('input');
        filterInput.type = 'search';
        filterInput.placeholder = 'Glossar durchsuchen...';
        filterInput.value = initialFilter;

        const addButton = document.createElement('button');
        addButton.type = 'button';
        addButton.classList.add('glossary-btn', 'glossary-btn-primary');
        addButton.textContent = '+ Neu';
        addButton.addEventListener('click', () => {
            openGlossaryEditorModal({ initialTerm: filterInput.value.trim(), returnToLookup: false });
        });

        toolbar.appendChild(filterInput);
        toolbar.appendChild(addButton);
        glossaryModalBody.appendChild(toolbar);

        const listContainer = document.createElement('div');
        listContainer.classList.add('glossary-list');
        glossaryModalBody.appendChild(listContainer);

        const renderList = () => {
            listContainer.textContent = '';
            const query = filterInput.value.trim();
            const normQuery = normalizeGlossaryKey(query);
            const lowerQuery = query.toLocaleLowerCase('de-DE');

            const filtered = normQuery
                ? allGlossaryEntries.filter((entry) =>
                    normalizeGlossaryKey(entry.term).includes(normQuery) ||
                    normalizeGlossaryKey(entry.aliases || '').includes(normQuery) ||
                    entry.description.toLocaleLowerCase('de-DE').includes(lowerQuery)
                )
                : allGlossaryEntries;

            if (allGlossaryEntries.length === 0) {
                const empty = document.createElement('div');
                empty.classList.add('glossary-empty');
                empty.textContent = 'Noch keine Glossar-Einträge vorhanden. Schreibe ?Wort oder ?Zwei_Worte in einen Eintrag oder lege hier einen Begriff an.';
                listContainer.appendChild(empty);
                return;
            }
            if (filtered.length === 0) {
                const empty = document.createElement('div');
                empty.classList.add('glossary-empty');
                empty.textContent = 'Keine passenden Glossar-Einträge gefunden.';
                listContainer.appendChild(empty);
                return;
            }

            const ctx = getGlossaryRenderContext();
            for (const entry of filtered) {
                const card = document.createElement('div');
                card.classList.add('glossary-card');

                const header = document.createElement('div');
                header.classList.add('glossary-card-header');

                const titleBlock = document.createElement('div');
                const termEl = document.createElement('div');
                termEl.classList.add('glossary-card-term');
                termEl.textContent = entry.term;
                titleBlock.appendChild(termEl);

                const aliases = parseGlossaryAliases(entry.aliases);
                if (aliases.length > 0) {
                    const aliasEl = document.createElement('div');
                    aliasEl.classList.add('glossary-card-aliases');
                    aliasEl.textContent = `Aliase: ${aliases.join(', ')}`;
                    titleBlock.appendChild(aliasEl);
                }

                const actions = document.createElement('div');
                actions.classList.add('glossary-card-actions');

                const searchBtn = document.createElement('button');
                searchBtn.type = 'button';
                searchBtn.classList.add('glossary-btn', 'glossary-btn-small');
                searchBtn.textContent = 'Suchen';
                searchBtn.addEventListener('click', () => searchJournalEntriesForTerm(entry.term));

                const editBtn = document.createElement('button');
                editBtn.type = 'button';
                editBtn.classList.add('glossary-btn', 'glossary-btn-small');
                editBtn.textContent = 'Bearbeiten';
                editBtn.addEventListener('click', () => {
                    openGlossaryEditorModal({ entry, returnToLookup: false });
                });

                const delBtn = document.createElement('button');
                delBtn.type = 'button';
                delBtn.classList.add('glossary-btn', 'glossary-btn-danger', 'glossary-btn-small');
                delBtn.textContent = 'Löschen';
                delBtn.addEventListener('click', async () => {
                    if (!confirm(`"${entry.term}" wirklich aus dem Glossar löschen?`)) return;
                    clearGlossaryError();
                    try {
                        await apiClient.deleteGlossaryEntry(entry.id);
                        setGlossaryEntries(allGlossaryEntries.filter((e) => e.id !== entry.id));
                        renderList();
                    } catch (err) {
                        console.error('Glossar-Löschfehler:', err);
                        showGlossaryError('Fehler beim Löschen des Glossar-Eintrags.');
                    }
                });

                actions.appendChild(searchBtn);
                actions.appendChild(editBtn);
                actions.appendChild(delBtn);

                header.appendChild(titleBlock);
                header.appendChild(actions);
                card.appendChild(header);

                const descEl = document.createElement('div');
                descEl.classList.add('glossary-card-description');
                renderEntryContent(descEl, entry.description, '', ctx);
                card.appendChild(descEl);

                listContainer.appendChild(card);
            }
        };

        filterInput.addEventListener('input', renderList);
        renderList();
        glossaryModal.style.display = 'block';
    }

    /**
     * Opens the lookup modal for a clicked `?Term` token (resolved or unknown).
     * @param {string} displayText
     * @param {string} normalizedKey
     * @param {string | null} [surroundingContext=null]
     */
    function openGlossaryLookupModal(displayText, normalizedKey, surroundingContext = null) {
        cancelActiveGeminiRequest();
        clearGlossaryError();
        glossaryModalBody.textContent = '';

        const resolved = glossaryIndex.get(normalizedKey) || null;
        if (resolved) {
            glossaryModalTitle.textContent = resolved.term;

            if (normalizeGlossaryKey(resolved.term) !== normalizedKey) {
                const matchedNote = document.createElement('div');
                matchedNote.style.fontSize = '0.85em';
                matchedNote.style.color = '#6b7280';
                matchedNote.style.marginBottom = '6px';
                matchedNote.textContent = `Verknüpft über „${displayText}“`;
                glossaryModalBody.appendChild(matchedNote);
            }

            const aliases = parseGlossaryAliases(resolved.aliases);
            if (aliases.length > 0) {
                const aliasEl = document.createElement('div');
                aliasEl.classList.add('glossary-card-aliases');
                aliasEl.style.marginBottom = '10px';
                aliasEl.textContent = `Aliase: ${aliases.join(', ')}`;
                glossaryModalBody.appendChild(aliasEl);
            }

            const descEl = document.createElement('div');
            descEl.classList.add('glossary-card-description');
            renderEntryContent(descEl, resolved.description, '', getGlossaryRenderContext());
            glossaryModalBody.appendChild(descEl);

            const actions = document.createElement('div');
            actions.classList.add('glossary-actions-row');

            const editBtn = document.createElement('button');
            editBtn.type = 'button';
            editBtn.classList.add('glossary-btn', 'glossary-btn-primary');
            editBtn.textContent = 'Bearbeiten';
            editBtn.addEventListener('click', () => {
                openGlossaryEditorModal({
                    entry: resolved,
                    surroundingContext,
                    returnToLookup: true
                });
            });

            const searchBtn = document.createElement('button');
            searchBtn.type = 'button';
            searchBtn.classList.add('glossary-btn');
            searchBtn.textContent = 'Einträge durchsuchen';
            searchBtn.addEventListener('click', () => searchJournalEntriesForTerm(resolved.term));

            const allBtn = document.createElement('button');
            allBtn.type = 'button';
            allBtn.classList.add('glossary-btn');
            allBtn.textContent = 'Alle Begriffe';
            allBtn.addEventListener('click', () => openGlossaryListModal());

            const delBtn = document.createElement('button');
            delBtn.type = 'button';
            delBtn.classList.add('glossary-btn', 'glossary-btn-danger');
            delBtn.textContent = 'Löschen';
            delBtn.addEventListener('click', async () => {
                if (!confirm(`"${resolved.term}" wirklich aus dem Glossar löschen?`)) return;
                clearGlossaryError();
                try {
                    await apiClient.deleteGlossaryEntry(resolved.id);
                    setGlossaryEntries(allGlossaryEntries.filter((e) => e.id !== resolved.id));
                    closeGlossaryModal();
                } catch (err) {
                    console.error('Glossar-Löschfehler:', err);
                    showGlossaryError('Fehler beim Löschen des Glossar-Eintrags.');
                }
            });

            actions.appendChild(editBtn);
            actions.appendChild(searchBtn);
            actions.appendChild(allBtn);
            actions.appendChild(delBtn);
            glossaryModalBody.appendChild(actions);
        } else {
            glossaryModalTitle.textContent = displayText;

            const badge = document.createElement('div');
            badge.classList.add('glossary-badge-unknown');
            badge.textContent = 'Noch nicht im Glossar';
            glossaryModalBody.appendChild(badge);

            const info = document.createElement('p');
            info.style.margin = '0 0 12px 0';
            info.style.color = '#4b5563';
            info.textContent = `Lege einen neuen Glossar-Eintrag für „${displayText}“ an oder verknüpfe es als Alias mit einem bestehenden Begriff.`;
            glossaryModalBody.appendChild(info);

            const actions = document.createElement('div');
            actions.classList.add('glossary-actions-row');

            const createBtn = document.createElement('button');
            createBtn.type = 'button';
            createBtn.classList.add('glossary-btn', 'glossary-btn-primary');
            createBtn.textContent = 'Neu anlegen';
            createBtn.addEventListener('click', () => {
                openGlossaryEditorModal({
                    initialTerm: displayText,
                    surroundingContext,
                    returnToLookup: true
                });
            });
            actions.appendChild(createBtn);

            if (allGlossaryEntries.length > 0) {
                const aliasBtn = document.createElement('button');
                aliasBtn.type = 'button';
                aliasBtn.classList.add('glossary-btn');
                aliasBtn.textContent = 'Als Alias verknüpfen';
                aliasBtn.addEventListener('click', () => openGlossaryLinkAliasModal(displayText));
                actions.appendChild(aliasBtn);
            }

            const searchBtn = document.createElement('button');
            searchBtn.type = 'button';
            searchBtn.classList.add('glossary-btn');
            searchBtn.textContent = 'Einträge durchsuchen';
            searchBtn.addEventListener('click', () => searchJournalEntriesForTerm(displayText));
            actions.appendChild(searchBtn);

            glossaryModalBody.appendChild(actions);
        }

        glossaryModal.style.display = 'block';
    }

    /**
     * Opens the picker to link an unknown term as an alias to an existing glossary entry.
     * @param {string} aliasToLink
     */
    function openGlossaryLinkAliasModal(aliasToLink) {
        cancelActiveGeminiRequest();
        clearGlossaryError();
        glossaryModalTitle.textContent = `Alias verknüpfen: ${aliasToLink}`;
        glossaryModalBody.textContent = '';

        const toolbar = document.createElement('div');
        toolbar.classList.add('glossary-toolbar');
        const filterInput = document.createElement('input');
        filterInput.type = 'search';
        filterInput.placeholder = 'Bestehenden Begriff wählen...';
        toolbar.appendChild(filterInput);
        glossaryModalBody.appendChild(toolbar);

        const listContainer = document.createElement('div');
        listContainer.classList.add('glossary-list');
        glossaryModalBody.appendChild(listContainer);

        const renderTargets = () => {
            listContainer.textContent = '';
            const norm = normalizeGlossaryKey(filterInput.value);
            const matches = norm
                ? allGlossaryEntries.filter((e) =>
                    normalizeGlossaryKey(e.term).includes(norm) ||
                    normalizeGlossaryKey(e.aliases || '').includes(norm)
                )
                : allGlossaryEntries;

            if (matches.length === 0) {
                const empty = document.createElement('div');
                empty.classList.add('glossary-empty');
                empty.textContent = 'Keine passenden Begriffe gefunden.';
                listContainer.appendChild(empty);
                return;
            }

            for (const target of matches) {
                const card = document.createElement('div');
                card.classList.add('glossary-card');
                card.style.cursor = 'pointer';

                const termEl = document.createElement('div');
                termEl.classList.add('glossary-card-term');
                termEl.textContent = target.term;
                card.appendChild(termEl);

                const descEl = document.createElement('div');
                descEl.classList.add('glossary-card-description');
                descEl.textContent = target.description.length > 140
                    ? `${target.description.slice(0, 140)}…`
                    : target.description;
                card.appendChild(descEl);

                card.addEventListener('click', async () => {
                    clearGlossaryError();
                    try {
                        const updatedAliases = mergeGlossaryAliases(target.aliases, aliasToLink);
                        const saved = await apiClient.updateGlossaryEntry(target.id, {
                            term: target.term,
                            aliases: updatedAliases,
                            description: target.description
                        });
                        setGlossaryEntries(
                            allGlossaryEntries.map((e) => (e.id === saved.id ? saved : e))
                        );
                        openGlossaryLookupModal(aliasToLink, normalizeGlossaryKey(aliasToLink));
                    } catch (err) {
                        console.error('Alias-Verknüpfung fehlgeschlagen:', err);
                        showGlossaryError('Fehler beim Verknüpfen des Alias.');
                    }
                });

                listContainer.appendChild(card);
            }
        };

        filterInput.addEventListener('input', renderTargets);
        renderTargets();

        const actions = document.createElement('div');
        actions.classList.add('glossary-actions-row');
        const backBtn = document.createElement('button');
        backBtn.type = 'button';
        backBtn.classList.add('glossary-btn');
        backBtn.textContent = 'Zurück';
        backBtn.addEventListener('click', () => {
            openGlossaryLookupModal(aliasToLink, normalizeGlossaryKey(aliasToLink));
        });
        actions.appendChild(backBtn);
        glossaryModalBody.appendChild(actions);

        glossaryModal.style.display = 'block';
    }

    /**
     * Opens the create/edit form inside the glossary modal.
     * @param {{ entry?: GlossaryEntryDto | null, initialTerm?: string, surroundingContext?: string | null, returnToLookup?: boolean }} options
     */
    function openGlossaryEditorModal(options) {
        cancelActiveGeminiRequest();
        const editing = options.entry || null;
        clearGlossaryError();
        glossaryModalTitle.textContent = editing ? 'Glossar-Eintrag bearbeiten' : 'Neuer Glossar-Eintrag';
        glossaryModalBody.textContent = '';

        const form = document.createElement('form');
        form.classList.add('glossary-form');

        const termLabel = document.createElement('label');
        termLabel.textContent = 'Begriff';
        const termInput = document.createElement('input');
        termInput.type = 'text';
        termInput.required = true;
        termInput.value = editing ? editing.term : (options.initialTerm || '');
        termLabel.appendChild(termInput);

        const aliasesLabel = document.createElement('label');
        aliasesLabel.textContent = 'Aliase (kommagetrennt, z. B. Beugungen)';
        const aliasesInput = document.createElement('input');
        aliasesInput.type = 'text';
        aliasesInput.placeholder = 'z. B. Kardiologen, Kardiologin';
        aliasesInput.value = editing ? (editing.aliases || '') : '';
        aliasesLabel.appendChild(aliasesInput);

        const descLabel = document.createElement('label');
        descLabel.textContent = 'Erklärung';
        const descInput = document.createElement('textarea');
        descInput.rows = 5;
        descInput.required = true;
        descInput.value = editing ? editing.description : '';
        descLabel.appendChild(descInput);

        const geminiRow = document.createElement('div');
        geminiRow.classList.add('glossary-gemini-row');

        const geminiBtn = document.createElement('button');
        geminiBtn.type = 'button';
        geminiBtn.classList.add('glossary-btn', 'glossary-btn-gemini');
        geminiBtn.textContent = '✨ Mit Gemini vorschlagen';

        const geminiSourceBadge = document.createElement('span');
        geminiSourceBadge.classList.add('glossary-gemini-source');
        geminiSourceBadge.hidden = true;

        geminiRow.appendChild(geminiBtn);
        geminiRow.appendChild(geminiSourceBadge);

        let isGeneratingGemini = false;
        const updateGeminiButtonState = () => {
            const hasTerm = displayGlossaryTerm(termInput.value).length > 0;
            geminiBtn.disabled = isGeneratingGemini || !hasTerm;
        };
        updateGeminiButtonState();
        termInput.addEventListener('input', updateGeminiButtonState);

        geminiBtn.addEventListener('click', async () => {
            const cleanTerm = displayGlossaryTerm(termInput.value);
            if (!cleanTerm || isGeneratingGemini) return;

            clearGlossaryError();
            geminiSourceBadge.hidden = true;
            cancelActiveGeminiRequest();

            const controller = new AbortController();
            activeGeminiAbortController = controller;
            isGeneratingGemini = true;
            geminiBtn.disabled = true;
            geminiBtn.textContent = '⏳ Vorschlag wird erstellt…';

            try {
                const response = await apiClient.describeWithGemini(
                    {
                        text: cleanTerm,
                        surroundingContext: options.surroundingContext || null
                    },
                    controller.signal
                );
                if (controller.signal.aborted) return;
                descInput.value = response.description;
                geminiSourceBadge.textContent = response.source === 'ON_DEVICE'
                    ? 'Gemini Nano (Offline)'
                    : 'Gemini Cloud';
                geminiSourceBadge.hidden = false;
                descInput.focus();
            } catch (err) {
                if (err instanceof DOMException && err.name === 'AbortError') {
                    return;
                }
                console.error('Gemini-Vorschlag fehlgeschlagen:', err);
                showGlossaryError(formatGeminiProxyError(err));
            } finally {
                if (activeGeminiAbortController === controller) {
                    activeGeminiAbortController = null;
                }
                isGeneratingGemini = false;
                geminiBtn.textContent = '✨ Mit Gemini vorschlagen';
                updateGeminiButtonState();
            }
        });

        const actions = document.createElement('div');
        actions.classList.add('glossary-actions-row');

        const saveBtn = document.createElement('button');
        saveBtn.type = 'submit';
        saveBtn.classList.add('glossary-btn', 'glossary-btn-primary');
        saveBtn.textContent = 'Speichern';

        const cancelBtn = document.createElement('button');
        cancelBtn.type = 'button';
        cancelBtn.classList.add('glossary-btn');
        cancelBtn.textContent = 'Abbrechen';
        cancelBtn.addEventListener('click', () => {
            cancelActiveGeminiRequest();
            if (options.returnToLookup && editing) {
                openGlossaryLookupModal(editing.term, normalizeGlossaryKey(editing.term), options.surroundingContext || null);
            } else if (options.returnToLookup && options.initialTerm) {
                openGlossaryLookupModal(options.initialTerm, normalizeGlossaryKey(options.initialTerm), options.surroundingContext || null);
            } else {
                openGlossaryListModal();
            }
        });

        actions.appendChild(saveBtn);
        actions.appendChild(cancelBtn);

        form.appendChild(termLabel);
        form.appendChild(aliasesLabel);
        form.appendChild(descLabel);
        form.appendChild(geminiRow);
        form.appendChild(actions);

        form.addEventListener('submit', async (e) => {
            e.preventDefault();
            cancelActiveGeminiRequest();
            clearGlossaryError();
            const term = displayGlossaryTerm(termInput.value);
            const aliases = aliasesInput.value.trim();
            const description = descInput.value.trim();
            if (!term || !description) {
                showGlossaryError('Bitte Begriff und Erklärung eingeben.');
                return;
            }
            saveBtn.disabled = true;
            try {
                /** @type {GlossaryEntryDto} */
                let saved;
                if (editing) {
                    saved = await apiClient.updateGlossaryEntry(editing.id, {
                        term,
                        aliases,
                        description
                    });
                    setGlossaryEntries(
                        allGlossaryEntries.map((item) => (item.id === saved.id ? saved : item))
                    );
                } else {
                    saved = await apiClient.createGlossaryEntry({
                        term,
                        aliases,
                        description
                    });
                    const exists = allGlossaryEntries.some((item) => item.id === saved.id);
                    setGlossaryEntries(
                        exists
                            ? allGlossaryEntries.map((item) => (item.id === saved.id ? saved : item))
                            : [...allGlossaryEntries, saved]
                    );
                }
                if (options.returnToLookup) {
                    openGlossaryLookupModal(saved.term, normalizeGlossaryKey(saved.term), options.surroundingContext || null);
                } else {
                    openGlossaryListModal();
                }
            } catch (err) {
                console.error('Glossar-Speicherfehler:', err);
                showGlossaryError('Fehler beim Speichern des Glossar-Eintrags.');
                saveBtn.disabled = false;
            }
        });

        glossaryModalBody.appendChild(form);
        glossaryModal.style.display = 'block';
        if (termInput.value) {
            descInput.focus();
        } else {
            termInput.focus();
        }
    }

    // Kategorien laden und Dropdown füllen
    async function fetchCategories() {
        const requestSeq = ++categoriesRequestSeq;
        if (activeCategoriesAbortController) {
            activeCategoriesAbortController.abort();
        }
        const controller = new AbortController();
        activeCategoriesAbortController = controller;

        try {
            const categories = await apiClient.getCategories(controller.signal);
            if (requestSeq !== categoriesRequestSeq) return;
            allCategories = categories; // Speichern für späteren Zugriff
            populateCategoryDropdown(categories);

            // Gespeicherte Kategorie (oder aktuell gewählte Kategorie) nach dem Laden wiederherstellen
            const targetFilter = currentCategoryFilter !== null
                ? currentCategoryFilter
                : parseCategoryFilterValue(
                    safeStorageGet(localStorage, STORAGE_KEY_SELECTED_CATEGORY) || ''
                );

            if (isValidCategoryFilter(targetFilter, categories)) {
                categorySelect.value = String(targetFilter);
                fetchJournalEntries(targetFilter, false);
            } else {
                if (targetFilter !== null) {
                    persistCategoryFilter(null);
                }
                if (currentSearchQuery.length > 0) {
                    categorySelect.value = CATEGORY_ALL_FILTER;
                    fetchJournalEntries(CATEGORY_ALL_FILTER, false);
                } else {
                    categorySelect.value = '';
                    currentCategoryFilter = null;
                }
            }
        } catch (error) {
            if (requestSeq !== categoriesRequestSeq) return;
            if (error instanceof DOMException && error.name === 'AbortError') return;
            const message = error instanceof Error ? error.message : String(error);
            console.error('Fehler beim Laden der Kategorien:', error);
            journalEntriesContainer.innerHTML = `<p style="color: red; padding: 20px;">Fehler beim Laden der Kategorien.<br>
            API URL: ${apiClient.getBaseUrl()}/categories<br>
            Fehler: ${message}<br>
            Ist das Backend gestartet?</p>`;
        } finally {
            if (activeCategoriesAbortController === controller) {
                activeCategoriesAbortController = null;
            }
        }
    }

    /**
     * @param {CategoryDto[]} categories
     */
    function populateCategoryDropdown(categories) {
        categorySelect.textContent = '';

        const placeholderOption = document.createElement('option');
        placeholderOption.value = '';
        placeholderOption.textContent = '--Kategorie auswählen--';
        categorySelect.appendChild(placeholderOption);

        const allOption = document.createElement('option');
        allOption.value = CATEGORY_ALL_FILTER;
        allOption.textContent = 'Alle Einträge';
        categorySelect.appendChild(allOption);

        [...categories]
            .sort((a, b) => a.orderIndex - b.orderIndex)
            .forEach(category => {
                const option = document.createElement('option');
                option.value = String(category.id);
                option.textContent = category.category;
                categorySelect.appendChild(option);
            });

        if (currentCategoryFilter !== null) {
            categorySelect.value = String(currentCategoryFilter);
        }
    }

    /**
     * Journal-Einträge für eine Kategorie oder alle aktiven Einträge (`'all'`) laden
     * @param {CategoryFilter} filter
     * @param {boolean} [append=false]
     */
    async function fetchJournalEntries(filter, append = false) {
        if (filter === null || (typeof filter === 'number' && Number.isNaN(filter))) {
            cancelActiveEntriesRequest();
            journalEntriesContainer.innerHTML = '';
            scrollSentinel.textContent = '';
            currentCategoryFilter = null;
            persistCategoryFilter(null);
            hasMore = false;
            return;
        }

        if (append) {
            if (isLoading || !hasMore || filter !== currentCategoryFilter) return;
        } else {
            cancelActiveEntriesRequest();
        }

        const requestSeq = ++entriesRequestSeq;
        const controller = new AbortController();
        activeEntriesAbortController = controller;
        isLoading = true;

        const isAllEntries = filter === CATEGORY_ALL_FILTER;
        const isRecycleBin = isRecycleBinCategory(filter);
        const activeSearchQuery = currentSearchQuery;

        if (!append) {
            currentPage = 1;
            currentCategoryFilter = filter;
            persistCategoryFilter(filter);
            lastRenderedDate = null;
            hasMore = true;
            journalEntriesContainer.innerHTML = '';
            if (isRecycleBin) {
                const banner = document.createElement('div');
                banner.classList.add('recycle-bin-banner');
                banner.textContent = 'Papierkorb (schreibgeschützt) – Gelöschte Einträge können hier wiederhergestellt werden.';
                journalEntriesContainer.appendChild(banner);
            }
            if (activeSearchQuery.length > 0) {
                const searchBanner = document.createElement('div');
                searchBanner.classList.add('search-banner');

                const bannerText = document.createElement('span');
                bannerText.textContent = `Suche nach „${activeSearchQuery}“ in ${getFilterDisplayName(filter)}`;
                searchBanner.appendChild(bannerText);

                const bannerActions = document.createElement('div');
                bannerActions.classList.add('search-banner-actions');

                if (typeof filter === 'number') {
                    const searchAllButton = document.createElement('button');
                    searchAllButton.type = 'button';
                    searchAllButton.classList.add('search-banner-button');
                    searchAllButton.textContent = 'In allen Einträgen suchen';
                    searchAllButton.addEventListener('click', () => {
                        categorySelect.value = CATEGORY_ALL_FILTER;
                        fetchJournalEntries(CATEGORY_ALL_FILTER, false);
                    });
                    bannerActions.appendChild(searchAllButton);
                }

                const resetSearchButton = document.createElement('button');
                resetSearchButton.type = 'button';
                resetSearchButton.classList.add('search-banner-button');
                resetSearchButton.textContent = 'Zurücksetzen';
                resetSearchButton.addEventListener('click', () => clearSearch());
                bannerActions.appendChild(resetSearchButton);

                searchBanner.appendChild(bannerActions);
                journalEntriesContainer.appendChild(searchBanner);
            }
            journalEntriesContainer.appendChild(scrollSentinel);
            scrollSentinel.textContent = activeSearchQuery.length > 0
                ? 'Suche Einträge...'
                : 'Lade Einträge...';
        } else {
            scrollSentinel.textContent = 'Lade mehr...';
        }

        let shouldCheckSentinelAfterFinish = false;

        try {
            const selectedCategory = typeof filter === 'number'
                ? (allCategories.find(c => c.id === filter) || null)
                : null;
            const effectivePageSize = clampPageSize(pageSize);
            const showDateHeaders = isRecycleBin
                ? false
                : isAllEntries
                    ? true
                    : (selectedCategory ? selectedCategory.showDate : true);

            const entries = isAllEntries
                ? await apiClient.getJournalEntries(
                    currentPage,
                    effectivePageSize,
                    controller.signal,
                    activeSearchQuery
                )
                : await apiClient.getJournalEntriesByCategory(
                    filter,
                    currentPage,
                    effectivePageSize,
                    controller.signal,
                    activeSearchQuery
                );

            if (requestSeq !== entriesRequestSeq) return;

            displayJournalEntries(entries, {
                append,
                showDateHeaders,
                isRecycleBin,
                isAllEntries,
                searchQuery: activeSearchQuery
            });

            // Check if we reached the end using the same clamped limit as the server (1..500)
            if (entries.length < effectivePageSize) {
                hasMore = false;
                scrollSentinel.textContent = '';
            } else {
                scrollSentinel.textContent = ''; // Clear text, sentinel remains for observer
                shouldCheckSentinelAfterFinish = true;
            }

            // Ensure sentinel is at the bottom
            journalEntriesContainer.appendChild(scrollSentinel);

            currentPage++;
        } catch (error) {
            if (requestSeq !== entriesRequestSeq) return;
            if (error instanceof DOMException && error.name === 'AbortError') return;
            console.error(`Fehler beim Laden der Journal-Einträge (${String(filter)}):`, error);
            if (!append) {
                journalEntriesContainer.innerHTML = '<p>Fehler beim Laden der Einträge.</p>';
            }
            scrollSentinel.textContent = 'Fehler beim Laden';
            journalEntriesContainer.appendChild(scrollSentinel);
        } finally {
            if (requestSeq === entriesRequestSeq) {
                isLoading = false;
                if (activeEntriesAbortController === controller) {
                    activeEntriesAbortController = null;
                }
                if (shouldCheckSentinelAfterFinish) {
                    scheduleLoadMoreIfSentinelVisible();
                }
            }
        }
    }

    /**
     * Journal-Einträge als Chat-Liste anzeigen (behält deterministische Server-Sortierung bei)
     * @param {JournalEntryDto[]} entries
     * @param {{ append: boolean, showDateHeaders: boolean, isRecycleBin: boolean, isAllEntries: boolean, searchQuery: string }} options
     */
    function displayJournalEntries(entries, { append, showDateHeaders, isRecycleBin, isAllEntries, searchQuery }) {
        if (entries.length === 0 && !append) {
            const emptyMessage = document.createElement('p');
            emptyMessage.classList.add('empty-state-message');
            emptyMessage.textContent = searchQuery
                ? `Keine Treffer für „${searchQuery}“ gefunden.`
                : isRecycleBin
                    ? 'Der Papierkorb ist leer.'
                    : isAllEntries
                        ? 'Keine Einträge gefunden.'
                        : 'Keine Einträge für diese Kategorie gefunden.';
            journalEntriesContainer.appendChild(emptyMessage);
            return;
        }

        entries.forEach(entry => {
            if (showDateHeaders) {
                const dateString = formatDateHeader(entry.start_datetime, entry.zoneId);
                if (dateString !== lastRenderedDate) {
                    const dateHeader = document.createElement('div');
                    dateHeader.classList.add('date-header');
                    dateHeader.textContent = dateString;
                    journalEntriesContainer.appendChild(dateHeader);
                    lastRenderedDate = dateString;
                }
            }

            const bubble = document.createElement('div');
            bubble.classList.add('journal-entry');
            if (isRecycleBin) {
                bubble.classList.add('deleted-entry');
            }
            bubble.dataset.id = entry.id;

            if (!isRecycleBin) {
                // Long Click Logic für das Öffnen des Modals (nur für aktive Einträge)
                /** @type {ReturnType<typeof setTimeout> | null} */
                let pressTimer = null;
                let startX = 0;
                let startY = 0;

                /** @param {MouseEvent | TouchEvent} e */
                const startPress = (e) => {
                    // Ignore checkbox clicks
                    if (e.target instanceof HTMLInputElement && e.target.type === 'checkbox') return;

                    if (e instanceof MouseEvent && e.button !== 0) return;

                    // Koordinaten speichern
                    if ('touches' in e && e.touches.length > 0) {
                        startX = e.touches[0].clientX;
                        startY = e.touches[0].clientY;
                    } else if (e instanceof MouseEvent) {
                        startX = e.clientX;
                        startY = e.clientY;
                    }

                    if (pressTimer === null) {
                        pressTimer = setTimeout(() => {
                            openEditModal(entry);
                            pressTimer = null;
                        }, 600); // 600ms für Long Click
                    }
                };

                const cancelPress = () => {
                    if (pressTimer !== null) {
                        clearTimeout(pressTimer);
                        pressTimer = null;
                    }
                };

                /**
                 * Überprüfen, ob die Maus/Finger bewegt wurde um Long Press abzubrechen (z.B. beim Text markieren)
                 * @param {MouseEvent | TouchEvent} e
                 */
                const checkMove = (e) => {
                    if (pressTimer === null) return;

                    let currentX = startX;
                    let currentY = startY;
                    if ('touches' in e && e.touches.length > 0) {
                        currentX = e.touches[0].clientX;
                        currentY = e.touches[0].clientY;
                    } else if (e instanceof MouseEvent) {
                        currentX = e.clientX;
                        currentY = e.clientY;
                    }

                    // Wenn Bewegung > 10 Pixel, dann abbrechen
                    if (Math.abs(currentX - startX) > 10 || Math.abs(currentY - startY) > 10) {
                        cancelPress();
                    }
                };

                bubble.addEventListener('mousedown', startPress);
                bubble.addEventListener('touchstart', startPress, { passive: true });

                bubble.addEventListener('mouseup', cancelPress);
                bubble.addEventListener('mouseleave', cancelPress);
                bubble.addEventListener('touchend', cancelPress);

                // Bei Bewegung prüfen (statt direkt abzubrechen bei touchmove)
                bubble.addEventListener('touchmove', checkMove, { passive: true });
                bubble.addEventListener('mousemove', checkMove);

                // Prevent context menu on long press
                bubble.addEventListener('contextmenu', (e) => {
                    e.preventDefault();
                    return false;
                });
            }

            // Checkbox Logic (deaktiviert im Papierkorb)
            const isCheckable = !isRecycleBin && isEntryCheckable(entry.categoryIds);

            const content = document.createElement('div');
            content.classList.add('entry-content');
            renderEntryContent(content, entry.content, searchQuery, getGlossaryRenderContext());

            if (isCheckable) {
                // Wrapper für Checkbox und Content
                const contentWrapper = document.createElement('div');
                contentWrapper.style.display = 'flex';
                contentWrapper.style.alignItems = 'flex-start';
                contentWrapper.style.gap = '10px';

                const checkbox = document.createElement('input');
                checkbox.type = 'checkbox';
                checkbox.checked = entry.checked || false;
                checkbox.style.marginTop = '4px'; // Better alignment with text
                checkbox.style.cursor = 'pointer';

                checkbox.addEventListener('change', async (e) => {
                    e.stopPropagation(); // Stop bubbling
                    const target = /** @type {HTMLInputElement} */ (e.target);
                    const isChecked = target.checked;
                    const originalState = entry.checked;

                    entry.checked = isChecked;

                    try {
                        const savedEntry = await apiClient.updateJournalEntry(entry.id, entry);
                        Object.assign(entry, savedEntry);
                    } catch (error) {
                        console.error('Update failed', error);
                        entry.checked = originalState;
                        target.checked = originalState;
                        alert('Fehler beim Speichern des Status.');
                    }
                });

                contentWrapper.appendChild(checkbox);
                contentWrapper.appendChild(content);
                bubble.appendChild(contentWrapper);
            } else {
                bubble.appendChild(content);
            }

            const timestamp = document.createElement('span');
            timestamp.classList.add('timestamp');
            timestamp.textContent = isRecycleBin
                ? formatDateTimeRange(entry.start_datetime, entry.stop_datetime, entry.zoneId)
                : formatTimeRange(entry.start_datetime, entry.stop_datetime, entry.zoneId);

            const footer = document.createElement('div');
            footer.classList.add('entry-footer');

            const categoriesDiv = document.createElement('div');
            categoriesDiv.classList.add('entry-categories');
            renderOtherCategoryTags(categoriesDiv, entry.categoryIds);

            footer.appendChild(categoriesDiv);
            if (isRecycleBin) {
                const metaDiv = document.createElement('div');
                metaDiv.classList.add('entry-footer-meta');

                const restoreButton = document.createElement('button');
                restoreButton.type = 'button';
                restoreButton.classList.add('restore-entry-button');
                restoreButton.textContent = 'Wiederherstellen';
                restoreButton.addEventListener('click', async () => {
                    restoreButton.disabled = true;
                    restoreButton.textContent = 'Stelle wieder her...';
                    try {
                        await apiClient.restoreJournalEntry(entry.id);
                        bubble.remove();
                        cleanupAfterEntryRemoval();
                    } catch (error) {
                        console.error('Fehler beim Wiederherstellen des Eintrags:', error);
                        restoreButton.disabled = false;
                        restoreButton.textContent = 'Wiederherstellen';
                        alert('Fehler beim Wiederherstellen des Eintrags.');
                    }
                });

                metaDiv.appendChild(restoreButton);
                metaDiv.appendChild(timestamp);
                footer.appendChild(metaDiv);
            } else {
                footer.appendChild(timestamp);
            }

            bubble.appendChild(footer);

            journalEntriesContainer.appendChild(bubble);
        });
    }

    // Event Listener für das Dropdown
    categorySelect.addEventListener('change', () => {
        fetchJournalEntries(parseCategoryFilterValue(categorySelect.value));
    });

    // Event Listener für Neuer Eintrag Button
    newEntryButton.addEventListener('click', () => openEditModal(null));

    // Event Listener für Search Toggle & Suchfeld
    searchToggle.addEventListener('click', () => {
        setSearchPanelOpen(!searchPanel.classList.contains('open'));
    });

    searchInput.addEventListener('input', () => {
        updateSearchControlsUi();
        if (searchDebounceTimer !== null) {
            clearTimeout(searchDebounceTimer);
        }
        searchDebounceTimer = setTimeout(() => {
            applySearchQuery(searchInput.value);
        }, SEARCH_DEBOUNCE_MS);
    });

    searchInput.addEventListener('keydown', (event) => {
        if (event.key === 'Enter') {
            event.preventDefault();
            applySearchQuery(searchInput.value);
        } else if (event.key === 'Escape') {
            event.preventDefault();
            if (searchInput.value.length > 0 || currentSearchQuery.length > 0) {
                clearSearch({ focusInput: true });
            } else {
                setSearchPanelOpen(false);
                searchToggle.focus();
            }
        }
    });

    searchClearButton.addEventListener('click', () => {
        clearSearch({ focusInput: true });
    });

    // Tastenkürzel: Strg+K / Cmd+K oder '/' öffnet die Suche
    document.addEventListener('keydown', (event) => {
        if (modal.style.display === 'block') return;
        const isCmdOrCtrlK = (event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k';
        if (isCmdOrCtrlK) {
            event.preventDefault();
            setSearchPanelOpen(true);
            return;
        }
        if (event.key === '/' && !event.ctrlKey && !event.metaKey && !event.altKey) {
            const active = document.activeElement;
            const isEditableTarget = active instanceof HTMLInputElement
                || active instanceof HTMLTextAreaElement
                || active instanceof HTMLSelectElement
                || (active instanceof HTMLElement && active.isContentEditable);
            if (!isEditableTarget) {
                event.preventDefault();
                setSearchPanelOpen(true);
            }
        }
    });

    // Event Listener für Settings Toggle
    settingsToggle.addEventListener('click', () => {
        setSettingsPanelOpen(!settingsPanel.classList.contains('open'));
    });

    // Event Listener für API Host Änderung
    refreshApiButton.addEventListener('click', () => {
        const newHost = apiUrlInput.value.trim();
        const parsedPageSize = parseInt(pageSizeInput.value, 10);

        if (newHost && !Number.isNaN(parsedPageSize) && parsedPageSize > 0) {
            apiHost = newHost;
            apiClient.setBaseUrl(`http://${apiHost}:8080`);
            pageSize = clampPageSize(parsedPageSize);
            pageSizeInput.value = String(pageSize);

            safeStorageSet(localStorage, STORAGE_KEY_API_HOST, apiHost);
            safeStorageSet(localStorage, STORAGE_KEY_PAGE_SIZE, String(pageSize));

            // Laufende Requests abbrechen, UI zurücksetzen und neu laden
            if (searchDebounceTimer !== null) {
                clearTimeout(searchDebounceTimer);
                searchDebounceTimer = null;
            }
            searchInput.value = '';
            setCurrentSearchQuery('');
            updateSearchControlsUi();
            cancelActiveEntriesRequest();
            journalEntriesContainer.innerHTML = '';
            journalEntriesContainer.appendChild(scrollSentinel);
            scrollSentinel.textContent = '';
            categorySelect.innerHTML = '<option value="">--Kategorie auswählen--</option>';
            currentCategoryFilter = null;
            hasMore = false;

            fetchCategories();
            fetchGlossary();
        }
    });

    /**
     * Modal Funktionen
     * Lädt beim Bearbeiten den aktuellen Stand via GET /journalentries/{id}, um Lost Updates
     * bei parallelen Änderungen in der Android-App zu vermeiden.
     * @param {JournalEntryDto | null} entry
     */
    async function openEditModal(entry) {
        const requestToken = ++modalRequestToken;
        clearModalError();

        /** @type {JournalEntryDto | null} */
        let entryToEdit = entry;

        if (entry) {
            try {
                const freshEntry = await apiClient.getJournalEntryById(entry.id);
                if (requestToken !== modalRequestToken) return;
                Object.assign(entry, freshEntry);
                entryToEdit = entry;
            } catch (error) {
                if (requestToken !== modalRequestToken) return;
                console.error('Fehler beim Laden des aktuellen Eintrags:', error);
                if (error instanceof ApiHttpError && error.status === 404) {
                    const staleElement = document.querySelector(`.journal-entry[data-id="${entry.id}"]`);
                    if (staleElement) {
                        staleElement.remove();
                        cleanupAfterEntryRemoval();
                    }
                    alert('Dieser Eintrag wurde inzwischen gelöscht oder nicht mehr gefunden.');
                } else {
                    alert('Fehler beim Laden der aktuellen Eintragsdaten.');
                }
                return;
            }
        }

        currentEditingEntry = entryToEdit;

        if (entryToEdit) {
            modalTitle.textContent = 'Eintrag bearbeiten';
            deleteButton.style.display = 'block';
            editContentTextarea.value = entryToEdit.content;

            // Datum im gespeicherten zoneId des Eintrags formatieren (YYYY-MM-DDTHH:mm)
            editDateInput.value = formatDateTimeLocal(entryToEdit.start_datetime, entryToEdit.zoneId);

            // Enddatum formatieren
            if (entryToEdit.stop_datetime != null) {
                editEndDateInput.value = formatDateTimeLocal(entryToEdit.stop_datetime, entryToEdit.zoneId);
            } else {
                editEndDateInput.value = '';
            }
        } else {
            modalTitle.textContent = 'Neuer Eintrag';
            deleteButton.style.display = 'none';
            editContentTextarea.value = '';

            // Aktuelles Datum setzen
            editDateInput.value = formatDateTimeLocal(Date.now(), getBrowserZoneId());
            editEndDateInput.value = '';
        }

        // Kategorien Checkboxen generieren (virtuelle Kategorie "Gelöscht" ausblenden)
        editCategoriesContainer.innerHTML = '';
        const currentSelectedFilter = parseCategoryFilterValue(categorySelect.value);

        allCategories
            .filter(isRealCategory)
            .sort((a, b) => a.orderIndex - b.orderIndex)
            .forEach(category => {
                const label = document.createElement('label');
                label.classList.add('category-checkbox');

                const checkbox = document.createElement('input');
                checkbox.type = 'checkbox';
                checkbox.value = String(category.id);

                if (entryToEdit) {
                    // Bearbeiten: Prüfen ob die Kategorie dem Eintrag zugeordnet ist
                    if (entryToEdit.categoryIds && entryToEdit.categoryIds.includes(category.id)) {
                        checkbox.checked = true;
                    }
                } else {
                    // Neu: Aktuell ausgewählte echte Kategorie vorselektieren
                    if (typeof currentSelectedFilter === 'number'
                        && currentSelectedFilter !== CATEGORY_DELETED_ID
                        && category.id === currentSelectedFilter) {
                        checkbox.checked = true;
                    }
                }

                label.appendChild(checkbox);
                label.appendChild(document.createTextNode(' ' + category.category));
                editCategoriesContainer.appendChild(label);
            });

        modal.style.display = 'block';
    }

    function closeEditModal() {
        modalRequestToken++;
        clearModalError();
        modal.style.display = 'none';
        currentEditingEntry = null;
    }

    async function deleteEntry() {
        if (!currentEditingEntry) return;

        const entryId = currentEditingEntry.id;
        saveButton.disabled = true;
        deleteButton.disabled = true;

        try {
            await apiClient.deleteJournalEntry(entryId);

            // Remove entry from DOM and clean up any orphaned date header
            const entryElement = document.querySelector(`.journal-entry[data-id="${entryId}"]`);
            if (entryElement) {
                entryElement.remove();
                cleanupAfterEntryRemoval();
            }

            closeEditModal();
        } catch (error) {
            console.error('Fehler beim Löschen des Eintrags:', error);
            alert('Fehler beim Löschen des Eintrags.');
        } finally {
            saveButton.disabled = false;
            deleteButton.disabled = false;
        }
    }

    async function saveEntry() {
        clearModalError();

        const newContent = editContentTextarea.value;
        const targetZoneId = currentEditingEntry
            ? (currentEditingEntry.zoneId ?? null)
            : getBrowserZoneId();

        const startDateString = editDateInput.value.trim();
        if (!startDateString) {
            showModalError('Bitte eine gültige Startzeit angeben.');
            editDateInput.focus();
            return;
        }

        const newStartDatetime = parseDateTimeLocalInZone(startDateString, targetZoneId);
        if (!Number.isFinite(newStartDatetime)) {
            showModalError('Bitte eine gültige Startzeit angeben.');
            editDateInput.focus();
            return;
        }

        const newEndDateString = editEndDateInput.value.trim();
        /** @type {number | null} */
        let newStopDatetime = null;
        if (newEndDateString) {
            newStopDatetime = parseDateTimeLocalInZone(newEndDateString, targetZoneId);
            if (!Number.isFinite(newStopDatetime)) {
                showModalError('Bitte eine gültige Endzeit angeben.');
                editEndDateInput.focus();
                return;
            }
            if (newStopDatetime < newStartDatetime) {
                showModalError('Die Endzeit darf nicht vor der Startzeit liegen.');
                editEndDateInput.focus();
                return;
            }
        }

        // Ausgewählte echte Kategorien sammeln
        const selectedCategoryIds = Array.from(
            editCategoriesContainer.querySelectorAll('input[type="checkbox"]:checked')
        )
            .map(cb => parseInt(/** @type {HTMLInputElement} */ (cb).value, 10))
            .filter(id => !Number.isNaN(id) && id !== CATEGORY_DELETED_ID);

        saveButton.disabled = true;
        deleteButton.disabled = true;

        try {
            if (currentEditingEntry) {
                const previousStartDatetime = currentEditingEntry.start_datetime;
                const previousCategoryIds = currentEditingEntry.categoryIds;

                /** @type {JournalEntryDto} */
                const updatedEntry = {
                    ...currentEditingEntry,
                    content: newContent,
                    start_datetime: newStartDatetime,
                    stop_datetime: newStopDatetime,
                    categoryIds: selectedCategoryIds,
                    zoneId: targetZoneId
                };

                const savedEntry = await apiClient.updateJournalEntry(
                    currentEditingEntry.id,
                    updatedEntry
                );

                const matchesActiveSearch = !currentSearchQuery
                    || matchesSearchQuery(savedEntry.content, currentSearchQuery);
                const stillInCurrentView = (currentCategoryFilter === null
                    || currentCategoryFilter === CATEGORY_ALL_FILTER
                    || savedEntry.categoryIds.includes(currentCategoryFilter))
                    && matchesActiveSearch;
                const startDateChanged = savedEntry.start_datetime !== previousStartDatetime;
                const checkableChanged = isEntryCheckable(previousCategoryIds)
                    !== isEntryCheckable(savedEntry.categoryIds);

                const entryElement = document.querySelector(`.journal-entry[data-id="${currentEditingEntry.id}"]`);

                if (!stillInCurrentView) {
                    // Eintrag gehört nicht mehr zur angezeigten Kategorie oder Suche -> aus Liste entfernen
                    if (entryElement) {
                        entryElement.remove();
                        cleanupAfterEntryRemoval();
                    }
                } else if (startDateChanged || checkableChanged) {
                    // Reihenfolge, Datums-Header oder Checkbox-Modus geändert -> Liste neu laden
                    Object.assign(currentEditingEntry, savedEntry);
                    closeEditModal();
                    fetchJournalEntries(currentCategoryFilter, false);
                    return;
                } else if (entryElement) {
                    // In-Place-Update mit dem vom Server zurückgelieferten kanonischen DTO
                    const contentElement = entryElement.querySelector('.entry-content');
                    const timestampElement = entryElement.querySelector('.timestamp');

                    if (contentElement instanceof HTMLElement) {
                        renderEntryContent(
                            contentElement,
                            savedEntry.content,
                            currentSearchQuery,
                            getGlossaryRenderContext()
                        );
                    }
                    if (timestampElement) {
                        timestampElement.textContent = formatTimeRange(
                            savedEntry.start_datetime,
                            savedEntry.stop_datetime,
                            savedEntry.zoneId
                        );
                    }

                    // Kategorien-Container erhalten, damit .timestamp rechtsbündig bleibt
                    let categoriesDiv = /** @type {HTMLElement | null} */ (
                        entryElement.querySelector('.entry-categories')
                    );
                    if (!categoriesDiv) {
                        categoriesDiv = document.createElement('div');
                        categoriesDiv.classList.add('entry-categories');
                        const footer = entryElement.querySelector('.entry-footer');
                        if (footer) {
                            const timestampEl = footer.querySelector('.timestamp');
                            if (timestampEl) {
                                footer.insertBefore(categoriesDiv, timestampEl);
                            } else {
                                footer.appendChild(categoriesDiv);
                            }
                        } else {
                            entryElement.appendChild(categoriesDiv);
                        }
                    }
                    renderOtherCategoryTags(categoriesDiv, savedEntry.categoryIds);

                    // Lokales Objekt synchronisieren
                    Object.assign(currentEditingEntry, savedEntry);
                }
            } else {
                /** @type {CreateJournalEntryDto} */
                const newEntryPayload = {
                    content: newContent,
                    start_datetime: newStartDatetime,
                    stop_datetime: newStopDatetime,
                    hasImage: false,
                    checked: false,
                    categoryIds: selectedCategoryIds,
                    zoneId: targetZoneId
                };

                const createdEntry = await apiClient.createJournalEntry(newEntryPayload);

                // Wenn ein aktiver Suchfilter den neu erstellten Eintrag ausblenden würde, Suche zurücksetzen
                if (currentSearchQuery && !matchesSearchQuery(createdEntry.content, currentSearchQuery)) {
                    if (searchDebounceTimer !== null) {
                        clearTimeout(searchDebounceTimer);
                        searchDebounceTimer = null;
                    }
                    searchInput.value = '';
                    setCurrentSearchQuery('');
                    updateSearchControlsUi();
                }

                // Passende Ansicht anzeigen ("Alle Einträge" behalten; sonst ggf. zur Kategorie des Eintrags wechseln)
                const currentSelectedFilter = parseCategoryFilterValue(categorySelect.value);
                const createdCategoryIds = createdEntry.categoryIds && createdEntry.categoryIds.length > 0
                    ? createdEntry.categoryIds
                    : selectedCategoryIds;

                /** @type {CategoryFilter} */
                let targetFilter = currentSelectedFilter;
                if (currentSelectedFilter !== CATEGORY_ALL_FILTER) {
                    if (createdCategoryIds.length > 0
                        && (currentSelectedFilter === null
                            || currentSelectedFilter === CATEGORY_DELETED_ID
                            || !createdCategoryIds.includes(currentSelectedFilter))) {
                        targetFilter = createdCategoryIds[0];
                        categorySelect.value = String(targetFilter);
                    } else if (currentSelectedFilter === null) {
                        targetFilter = CATEGORY_ALL_FILTER;
                        categorySelect.value = CATEGORY_ALL_FILTER;
                    }
                }

                closeEditModal();
                if (targetFilter !== null) {
                    fetchJournalEntries(targetFilter, false);
                }
                return;
            }

            closeEditModal();
        } catch (error) {
            console.error('Fehler beim Speichern des Eintrags:', error);
            alert('Fehler beim Speichern des Eintrags.');
        } finally {
            saveButton.disabled = false;
            deleteButton.disabled = false;
        }
    }

    // Event Listener für Modal
    if (closeButton) {
        closeButton.addEventListener('click', closeEditModal);
    }
    cancelButton.addEventListener('click', closeEditModal);
    saveButton.addEventListener('click', saveEntry);
    deleteButton.addEventListener('click', deleteEntry);
    editDateInput.addEventListener('input', clearModalError);
    editEndDateInput.addEventListener('input', clearModalError);
    window.addEventListener('click', (event) => {
        if (event.target === modal) {
            closeEditModal();
        }
        if (event.target === glossaryModal) {
            closeGlossaryModal();
        }
    });

    glossaryToggle.addEventListener('click', () => openGlossaryListModal());
    glossaryCloseButton.addEventListener('click', closeGlossaryModal);
    window.addEventListener('keydown', (event) => {
        if (event.key === 'Escape' && glossaryModal.style.display === 'block') {
            closeGlossaryModal();
        }
    });

    // Suchzustand aus SessionStorage wiederherstellen (bleibt bei Refresh erhalten)
    const restoredSearchQuery = (safeStorageGet(sessionStorage, SESSION_KEY_SEARCH_QUERY) || '').trim();
    if (restoredSearchQuery.length > 0) {
        currentSearchQuery = restoredSearchQuery;
        searchInput.value = restoredSearchQuery;
    }
    updateSearchControlsUi();
    if (safeStorageGet(sessionStorage, SESSION_KEY_SEARCH_OPEN) === 'true') {
        setSearchPanelOpen(true, { focusInput: false });
    }

    // Initiales Laden der Kategorien und des Glossars
    fetchCategories();
    fetchGlossary();
}

if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', initVoiceJournalApp);
} else {
    initVoiceJournalApp();
}
