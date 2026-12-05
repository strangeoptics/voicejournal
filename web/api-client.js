// @ts-check

/**
 * Central REST API client for the Voice Journal Android backend.
 * Types are generated from `../api/openapi.yaml` via `npm run sync-api`.
 *
 * @typedef {import('./api-types.d.ts').components['schemas']['CategoryDto']} CategoryDto
 * @typedef {import('./api-types.d.ts').components['schemas']['JournalEntryDto']} JournalEntryDto
 * @typedef {import('./api-types.d.ts').components['schemas']['CreateJournalEntryDto']} CreateJournalEntryDto
 * @typedef {import('./api-types.d.ts').components['schemas']['GlossaryEntryDto']} GlossaryEntryDto
 * @typedef {import('./api-types.d.ts').components['schemas']['UpsertGlossaryEntryDto']} UpsertGlossaryEntryDto
 * @typedef {import('./api-types.d.ts').components['schemas']['GeminiDescribeRequestDto']} GeminiDescribeRequestDto
 * @typedef {import('./api-types.d.ts').components['schemas']['GeminiDescribeResponseDto']} GeminiDescribeResponseDto
 * @typedef {import('./api-types.d.ts').components['schemas']['GeminiErrorResponseDto']} GeminiErrorResponseDto
 */

/** Matches `WebServer.DEFAULT_PAGE_SIZE` and `PageSizeParam.default` in `api/openapi.yaml`. */
const DEFAULT_PAGE_SIZE = 10;

/** Matches `WebServer.MAX_PAGE_SIZE` and `PageSizeParam.maximum` in `api/openapi.yaml`. */
const MAX_PAGE_SIZE = 500;

/** Matches `JournalConstants.CATEGORY_DELETED_ID` (virtual read-only recycle bin "Gelöscht"). */
const CATEGORY_DELETED_ID = -1;

/**
 * Clamps a requested page number to the server's valid range (>= 1).
 * @param {number} page
 * @returns {number}
 */
function clampPage(page) {
    if (!Number.isFinite(page)) return 1;
    return Math.max(1, Math.trunc(page));
}

/**
 * Clamps a requested pageSize to the server's valid range (1..MAX_PAGE_SIZE).
 * @param {number} pageSize
 * @returns {number}
 */
function clampPageSize(pageSize) {
    if (!Number.isFinite(pageSize)) return DEFAULT_PAGE_SIZE;
    return Math.min(Math.max(1, Math.trunc(pageSize)), MAX_PAGE_SIZE);
}

class ApiHttpError extends Error {
    /**
     * @param {number} status
     * @param {string} [detail]
     * @param {string | null} [errorKind]
     */
    constructor(status, detail, errorKind = null) {
        super(detail ? `HTTP error! status: ${status} (${detail})` : `HTTP error! status: ${status}`);
        this.name = 'ApiHttpError';
        /** @type {number} */
        this.status = status;
        /** @type {string} */
        this.detail = detail || '';
        /** @type {string | null} */
        this.errorKind = errorKind;
    }
}

/**
 * @param {Response} response
 * @returns {Promise<ApiHttpError>}
 */
async function createHttpError(response) {
    let detail = '';
    /** @type {string | null} */
    let errorKind = null;
    try {
        const rawText = (await response.text()).trim();
        detail = rawText;
        if (rawText.startsWith('{')) {
            const parsed = JSON.parse(rawText);
            if (parsed && typeof parsed === 'object') {
                if (typeof parsed.errorKind === 'string' && parsed.errorKind.trim()) {
                    errorKind = parsed.errorKind.trim();
                }
                if (typeof parsed.message === 'string' && parsed.message.trim()) {
                    detail = parsed.message.trim();
                }
            }
        }
    } catch {
        // Ignore body read or JSON parse failures
    }
    return new ApiHttpError(response.status, detail, errorKind);
}

class VoiceJournalApiClient {
    /**
     * @param {string} baseUrl Base URL without trailing slash (e.g. `http://localhost:8080`)
     */
    constructor(baseUrl) {
        /** @private @type {string} */
        this.baseUrl = baseUrl.replace(/\/+$/, '');
    }

    /**
     * @param {string} baseUrl
     */
    setBaseUrl(baseUrl) {
        this.baseUrl = baseUrl.replace(/\/+$/, '');
    }

    /**
     * @returns {string}
     */
    getBaseUrl() {
        return this.baseUrl;
    }

    /**
     * GET /categories
     * @param {AbortSignal} [signal]
     * @returns {Promise<CategoryDto[]>}
     */
    async getCategories(signal) {
        const response = await fetch(`${this.baseUrl}/categories`, { signal });
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<CategoryDto[]>} */ (response.json());
    }

    /**
     * GET /journalentries?page={page}&pageSize={pageSize}&q={query}
     * @param {number} [page=1]
     * @param {number} [pageSize=DEFAULT_PAGE_SIZE]
     * @param {AbortSignal} [signal]
     * @param {string} [query='']
     * @returns {Promise<JournalEntryDto[]>}
     */
    async getJournalEntries(page = 1, pageSize = DEFAULT_PAGE_SIZE, signal, query = '') {
        const safePage = clampPage(page);
        const safeSize = clampPageSize(pageSize);
        const params = new URLSearchParams({
            page: String(safePage),
            pageSize: String(safeSize)
        });
        const trimmedQuery = typeof query === 'string' ? query.trim() : '';
        if (trimmedQuery) {
            params.set('q', trimmedQuery);
        }
        const response = await fetch(
            `${this.baseUrl}/journalentries?${params.toString()}`,
            { signal }
        );
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<JournalEntryDto[]>} */ (response.json());
    }

    /**
     * GET /journalentries/category/{id}?page={page}&pageSize={pageSize}&q={query}
     * @param {number} categoryId
     * @param {number} [page=1]
     * @param {number} [pageSize=DEFAULT_PAGE_SIZE]
     * @param {AbortSignal} [signal]
     * @param {string} [query='']
     * @returns {Promise<JournalEntryDto[]>}
     */
    async getJournalEntriesByCategory(categoryId, page = 1, pageSize = DEFAULT_PAGE_SIZE, signal, query = '') {
        const safePage = clampPage(page);
        const safeSize = clampPageSize(pageSize);
        const params = new URLSearchParams({
            page: String(safePage),
            pageSize: String(safeSize)
        });
        const trimmedQuery = typeof query === 'string' ? query.trim() : '';
        if (trimmedQuery) {
            params.set('q', trimmedQuery);
        }
        const response = await fetch(
            `${this.baseUrl}/journalentries/category/${encodeURIComponent(String(categoryId))}?${params.toString()}`,
            { signal }
        );
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<JournalEntryDto[]>} */ (response.json());
    }

    /**
     * GET /journalentries/{id}
     * @param {string} id Entry UUID
     * @param {AbortSignal} [signal]
     * @returns {Promise<JournalEntryDto>}
     */
    async getJournalEntryById(id, signal) {
        const response = await fetch(
            `${this.baseUrl}/journalentries/${encodeURIComponent(id)}`,
            { signal }
        );
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<JournalEntryDto>} */ (response.json());
    }

    /**
     * POST /journalentries
     * @param {CreateJournalEntryDto} payload
     * @returns {Promise<JournalEntryDto>}
     */
    async createJournalEntry(payload) {
        const response = await fetch(`${this.baseUrl}/journalentries`, {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json'
            },
            body: JSON.stringify(payload)
        });
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<JournalEntryDto>} */ (response.json());
    }

    /**
     * PUT /journalentries/{id}
     * @param {string} id Entry UUID
     * @param {JournalEntryDto} payload
     * @returns {Promise<JournalEntryDto>}
     */
    async updateJournalEntry(id, payload) {
        const response = await fetch(
            `${this.baseUrl}/journalentries/${encodeURIComponent(id)}`,
            {
                method: 'PUT',
                headers: {
                    'Content-Type': 'application/json'
                },
                body: JSON.stringify(payload)
            }
        );
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<JournalEntryDto>} */ (response.json());
    }

    /**
     * DELETE /journalentries/{id}
     * @param {string} id Entry UUID
     * @returns {Promise<void>}
     */
    async deleteJournalEntry(id) {
        const response = await fetch(
            `${this.baseUrl}/journalentries/${encodeURIComponent(id)}`,
            {
                method: 'DELETE'
            }
        );
        if (!response.ok) {
            throw await createHttpError(response);
        }
    }

    /**
     * POST /journalentries/{id}/restore
     * @param {string} id Entry UUID
     * @returns {Promise<JournalEntryDto>}
     */
    async restoreJournalEntry(id) {
        const response = await fetch(
            `${this.baseUrl}/journalentries/${encodeURIComponent(id)}/restore`,
            {
                method: 'POST'
            }
        );
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<JournalEntryDto>} */ (response.json());
    }

    /**
     * GET /glossary?q={query}
     * @param {string} [query='']
     * @param {AbortSignal} [signal]
     * @returns {Promise<GlossaryEntryDto[]>}
     */
    async getGlossary(query = '', signal) {
        const trimmed = typeof query === 'string' ? query.trim() : '';
        const url = trimmed
            ? `${this.baseUrl}/glossary?${new URLSearchParams({ q: trimmed }).toString()}`
            : `${this.baseUrl}/glossary`;
        const response = await fetch(url, { signal });
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<GlossaryEntryDto[]>} */ (response.json());
    }

    /**
     * POST /glossary
     * @param {UpsertGlossaryEntryDto} payload
     * @returns {Promise<GlossaryEntryDto>}
     */
    async createGlossaryEntry(payload) {
        const response = await fetch(`${this.baseUrl}/glossary`, {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json'
            },
            body: JSON.stringify(payload)
        });
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<GlossaryEntryDto>} */ (response.json());
    }

    /**
     * PUT /glossary/{id}
     * @param {string} id Glossary entry UUID
     * @param {UpsertGlossaryEntryDto} payload
     * @returns {Promise<GlossaryEntryDto>}
     */
    async updateGlossaryEntry(id, payload) {
        const response = await fetch(
            `${this.baseUrl}/glossary/${encodeURIComponent(id)}`,
            {
                method: 'PUT',
                headers: {
                    'Content-Type': 'application/json'
                },
                body: JSON.stringify(payload)
            }
        );
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<GlossaryEntryDto>} */ (response.json());
    }

    /**
     * DELETE /glossary/{id}
     * @param {string} id Glossary entry UUID
     * @returns {Promise<void>}
     */
    async deleteGlossaryEntry(id) {
        const response = await fetch(
            `${this.baseUrl}/glossary/${encodeURIComponent(id)}`,
            {
                method: 'DELETE'
            }
        );
        if (!response.ok) {
            throw await createHttpError(response);
        }
    }

    /**
     * POST /gemini/describe
     * @param {GeminiDescribeRequestDto} payload
     * @param {AbortSignal} [signal]
     * @returns {Promise<GeminiDescribeResponseDto>}
     */
    async describeWithGemini(payload, signal) {
        const response = await fetch(`${this.baseUrl}/gemini/describe`, {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json'
            },
            body: JSON.stringify(payload),
            signal
        });
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<GeminiDescribeResponseDto>} */ (response.json());
    }
}
