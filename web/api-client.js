// @ts-check

/**
 * Central REST API client for the Voice Journal Android backend.
 * Types are generated from `../api/openapi.yaml` via `npm run sync-api`.
 *
 * @typedef {import('./api-types.d.ts').components['schemas']['CategoryDto']} CategoryDto
 * @typedef {import('./api-types.d.ts').components['schemas']['JournalEntryDto']} JournalEntryDto
 * @typedef {import('./api-types.d.ts').components['schemas']['CreateJournalEntryDto']} CreateJournalEntryDto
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
     */
    constructor(status, detail) {
        super(detail ? `HTTP error! status: ${status} (${detail})` : `HTTP error! status: ${status}`);
        this.name = 'ApiHttpError';
        /** @type {number} */
        this.status = status;
    }
}

/**
 * @param {Response} response
 * @returns {Promise<ApiHttpError>}
 */
async function createHttpError(response) {
    let detail = '';
    try {
        detail = (await response.text()).trim();
    } catch {
        // Ignore body read failures
    }
    return new ApiHttpError(response.status, detail);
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
     * GET /journalentries?page={page}&pageSize={pageSize}
     * @param {number} [page=1]
     * @param {number} [pageSize=DEFAULT_PAGE_SIZE]
     * @param {AbortSignal} [signal]
     * @returns {Promise<JournalEntryDto[]>}
     */
    async getJournalEntries(page = 1, pageSize = DEFAULT_PAGE_SIZE, signal) {
        const safePage = clampPage(page);
        const safeSize = clampPageSize(pageSize);
        const response = await fetch(
            `${this.baseUrl}/journalentries?page=${safePage}&pageSize=${safeSize}`,
            { signal }
        );
        if (!response.ok) {
            throw await createHttpError(response);
        }
        return /** @type {Promise<JournalEntryDto[]>} */ (response.json());
    }

    /**
     * GET /journalentries/category/{id}?page={page}&pageSize={pageSize}
     * @param {number} categoryId
     * @param {number} [page=1]
     * @param {number} [pageSize=DEFAULT_PAGE_SIZE]
     * @param {AbortSignal} [signal]
     * @returns {Promise<JournalEntryDto[]>}
     */
    async getJournalEntriesByCategory(categoryId, page = 1, pageSize = DEFAULT_PAGE_SIZE, signal) {
        const safePage = clampPage(page);
        const safeSize = clampPageSize(pageSize);
        const response = await fetch(
            `${this.baseUrl}/journalentries/category/${encodeURIComponent(String(categoryId))}?page=${safePage}&pageSize=${safeSize}`,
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
}
