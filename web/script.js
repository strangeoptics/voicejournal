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
 * Renders entry content into a container element, converting `# ` / `## ` headings
 * and `+ ` / `- ` / `* ` lists into semantic elements while keeping all text safely escaped via textContent.
 * @param {HTMLElement} container
 * @param {string} rawContent
 */
function renderEntryContent(container, rawContent) {
    container.textContent = '';
    const lines = rawContent.split('\n');
    /** @type {string[]} */
    let bodyBuffer = [];
    /** @type {Array<{ text: string, indentLevel: number }>} */
    let bulletBuffer = [];
    let hasRenderedBlock = false;
    let lastBodyEndedWithBlankLine = false;

    const flushBody = () => {
        if (bodyBuffer.length === 0) return;
        const text = bodyBuffer.join('\n');
        const p = document.createElement('div');
        p.classList.add('entry-paragraph');
        p.textContent = text;
        container.appendChild(p);
        lastBodyEndedWithBlankLine = text.length === 0 || text.endsWith('\n');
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
            li.textContent = item.text;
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
            headingEl.textContent = parsed.text;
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
    const settingsToggle = requireElementById('settings-toggle');
    /** @type {HTMLDivElement} */
    const settingsPanel = requireElementById('settings-panel');
    /** @type {HTMLInputElement} */
    const pageSizeInput = requireElementById('page-size');

    // API Host aus LocalStorage laden oder Standardwert setzen
    let apiHost = localStorage.getItem('voicejournal_api_host') || 'localhost';
    const apiClient = new VoiceJournalApiClient(`http://${apiHost}:8080`);
    apiUrlInput.value = apiHost;

    // Paginierung Status
    let currentPage = 1;
    const storedPageSize = parseInt(localStorage.getItem('voicejournal_page_size') || '', 10);
    let pageSize = Number.isNaN(storedPageSize) ? DEFAULT_PAGE_SIZE : clampPageSize(storedPageSize);
    pageSizeInput.value = String(pageSize);

    const CATEGORY_ALL_FILTER = 'all';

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

    /** @type {CategoryFilter} */
    let currentCategoryFilter = null;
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
                emptyMessage.textContent = isRecycleBinCategory(currentCategoryFilter)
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

    /** @type {JournalEntryDto | null} */
    let currentEditingEntry = null;
    let modalRequestToken = 0;
    /** @type {CategoryDto[]} */
    let allCategories = [];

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

        if (!append) {
            currentPage = 1;
            currentCategoryFilter = filter;
            lastRenderedDate = null;
            hasMore = true;
            journalEntriesContainer.innerHTML = '';
            if (isRecycleBin) {
                const banner = document.createElement('div');
                banner.classList.add('recycle-bin-banner');
                banner.textContent = 'Papierkorb (schreibgeschützt) – Gelöschte Einträge können hier wiederhergestellt werden.';
                journalEntriesContainer.appendChild(banner);
            }
            journalEntriesContainer.appendChild(scrollSentinel);
            scrollSentinel.textContent = 'Lade Einträge...';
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
                    controller.signal
                )
                : await apiClient.getJournalEntriesByCategory(
                    filter,
                    currentPage,
                    effectivePageSize,
                    controller.signal
                );

            if (requestSeq !== entriesRequestSeq) return;

            displayJournalEntries(entries, { append, showDateHeaders, isRecycleBin, isAllEntries });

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
     * @param {{ append: boolean, showDateHeaders: boolean, isRecycleBin: boolean, isAllEntries: boolean }} options
     */
    function displayJournalEntries(entries, { append, showDateHeaders, isRecycleBin, isAllEntries }) {
        if (entries.length === 0 && !append) {
            const emptyMessage = document.createElement('p');
            emptyMessage.classList.add('empty-state-message');
            emptyMessage.textContent = isRecycleBin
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
            renderEntryContent(content, entry.content);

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

    // Event Listener für Settings Toggle
    settingsToggle.addEventListener('click', () => {
        settingsPanel.classList.toggle('open');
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

            localStorage.setItem('voicejournal_api_host', apiHost);
            localStorage.setItem('voicejournal_page_size', String(pageSize));

            // Laufende Requests abbrechen, UI zurücksetzen und neu laden
            cancelActiveEntriesRequest();
            journalEntriesContainer.innerHTML = '';
            journalEntriesContainer.appendChild(scrollSentinel);
            scrollSentinel.textContent = '';
            categorySelect.innerHTML = '<option value="">--Bitte eine Kategorie auswählen--</option>';
            currentCategoryFilter = null;
            hasMore = false;

            fetchCategories();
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

                const stillInCurrentView = currentCategoryFilter === null
                    || currentCategoryFilter === CATEGORY_ALL_FILTER
                    || savedEntry.categoryIds.includes(currentCategoryFilter);
                const startDateChanged = savedEntry.start_datetime !== previousStartDatetime;
                const checkableChanged = isEntryCheckable(previousCategoryIds)
                    !== isEntryCheckable(savedEntry.categoryIds);

                const entryElement = document.querySelector(`.journal-entry[data-id="${currentEditingEntry.id}"]`);

                if (!stillInCurrentView) {
                    // Eintrag gehört nicht mehr zur angezeigten Kategorie -> aus Liste entfernen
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
                        renderEntryContent(contentElement, savedEntry.content);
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
    });

    // Initiales Laden der Kategorien
    fetchCategories();
}

if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', initVoiceJournalApp);
} else {
    initVoiceJournalApp();
}
