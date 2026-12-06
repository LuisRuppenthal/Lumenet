import { ApiError, request } from "./api.js";
import { renderIncidentLogs, renderIncidents } from "./render.js";

const PAGE_SIZE = 20;
const LOGS_PAGE_SIZE = 20;

let startIncidentsPage;
let clearIncidentsPage;

function isTimestamp(value) {
    return typeof value === "string"
        && Number.isFinite(Date.parse(value));
}

function formatTimestamp(value) {
    return new Date(value).toISOString().replace("T", " ");
}

export function toIncidentRow(incident, device) {
    if (incident === null
            || typeof incident !== "object"
            || typeof incident.id !== "string"
            || typeof incident.deviceId !== "string"
            || !isTimestamp(incident.openedAtUtc)
            || !["OPEN", "CLOSED"].includes(incident.status)
            || (incident.closedAtUtc !== null
                && !isTimestamp(incident.closedAtUtc))
            || (incident.status === "OPEN" && incident.closedAtUtc !== null)
            || (incident.status === "CLOSED" && incident.closedAtUtc === null)) {
        throw new Error("A resposta da API contém um incidente inválido.");
    }
    if (device === null
            || typeof device !== "object"
            || typeof device.name !== "string") {
        throw new Error("A resposta da API contém um dispositivo inválido.");
    }

    return {
        id: incident.id,
        device: device.name,
        openedAt: formatTimestamp(incident.openedAtUtc),
        closedAt: incident.closedAtUtc === null
            ? "Em aberto"
            : formatTimestamp(incident.closedAtUtc)
    };
}

export function toIncidentLogRow(log) {
    if (log === null
            || typeof log !== "object"
            || !isTimestamp(log.eventTimeUtc)
            || typeof log.sourceHost !== "string"
            || !["ALLOW", "DENY", "DROP"].includes(log.action)
            || typeof log.srcIp !== "string"
            || typeof log.dstIp !== "string"
            || (log.dstPort !== null
                && (!Number.isInteger(log.dstPort)
                    || log.dstPort < 1
                    || log.dstPort > 65535))
            || !["TCP", "UDP", "ICMP"].includes(log.protocol)) {
        throw new Error("A resposta da API contém um log inválido.");
    }

    return {
        eventTime: formatTimestamp(log.eventTimeUtc),
        sourceHost: log.sourceHost,
        action: log.action,
        srcIp: log.srcIp,
        dstIp: log.dstIp,
        dstPort: log.dstPort === null ? "—" : String(log.dstPort),
        protocol: log.protocol
    };
}

export function isPagedResponse(response) {
    return response !== null
        && typeof response === "object"
        && Array.isArray(response.items)
        && Number.isSafeInteger(response.total)
        && response.total >= 0
        && (response.nextPage === undefined
            || response.nextPage === null
            || (Number.isInteger(response.nextPage) && response.nextPage >= 0));
}

export function incidentLogsPath(incidentId, windowValue, page) {
    return `/api/incidents/${encodeURIComponent(incidentId)}/logs`
        + `?window=${encodeURIComponent(windowValue)}`
        + `&page=${page}&size=${LOGS_PAGE_SIZE}`;
}

function requiredElement(selector, constructor) {
    const element = document.querySelector(selector);
    if (!(element instanceof constructor)) {
        throw new Error(`Elemento obrigatório não encontrado: ${selector}`);
    }
    return element;
}

export function initializeIncidentsPage() {
    if (startIncidentsPage !== undefined) {
        void startIncidentsPage();
        return;
    }

    const refreshButton = requiredElement(
        "#refresh-incidents-button",
        HTMLButtonElement
    );
    const openButton = requiredElement("#open-incidents-tab", HTMLButtonElement);
    const closedButton = requiredElement(
        "#closed-incidents-tab",
        HTMLButtonElement
    );
    const previousButton = requiredElement(
        "#previous-incidents-page",
        HTMLButtonElement
    );
    const nextButton = requiredElement("#next-incidents-page", HTMLButtonElement);
    const pageLabel = requiredElement("#incidents-page-label", HTMLElement);
    const message = requiredElement("#incidents-message", HTMLElement);
    const table = requiredElement("#incidents-table", HTMLTableElement);
    const tableBody = requiredElement(
        "#incidents-table-body",
        HTMLTableSectionElement
    );
    const emptyState = requiredElement("#incidents-empty", HTMLElement);

    let currentStatus = "OPEN";
    let currentPage = 0;
    let nextPage = null;
    let isLoading = false;
    let requestGeneration = 0;
    let logStates = new Map();

    function updateControls() {
        refreshButton.disabled = isLoading;
        openButton.disabled = isLoading;
        closedButton.disabled = isLoading;
        previousButton.disabled = isLoading || currentPage === 0;
        nextButton.disabled = isLoading || nextPage === null;
        openButton.setAttribute("aria-pressed", String(currentStatus === "OPEN"));
        closedButton.setAttribute(
            "aria-pressed",
            String(currentStatus === "CLOSED")
        );
    }

    async function loadPage(page) {
        if (isLoading || !Number.isInteger(page) || page < 0) {
            return;
        }

        const generation = requestGeneration;
        isLoading = true;
        message.textContent = "Carregando incidentes...";
        pageLabel.textContent = "";
        tableBody.replaceChildren();
        table.hidden = true;
        emptyState.textContent = "";
        emptyState.hidden = true;
        updateControls();

        try {
            const result = await request(
                `/api/incidents?status=${currentStatus}&page=${page}&size=${PAGE_SIZE}`
            );
            if (generation !== requestGeneration) {
                return;
            }
            if (!isPagedResponse(result)
                    || result.items.some(incident => incident === null
                        || typeof incident !== "object"
                        || typeof incident.deviceId !== "string")) {
                throw new Error("A resposta da API contém uma página inválida.");
            }

            const rows = await Promise.all(result.items.map(async incident => {
                const device = await request(
                    `/api/devices/${encodeURIComponent(incident.deviceId)}`
                );
                return toIncidentRow(incident, device);
            }));

            if (generation !== requestGeneration) {
                return;
            }
            renderIncidents(table, tableBody, emptyState, rows);
            logStates = new Map(rows.map(incident => [
                incident.id,
                { page: 0, nextPage: null, requestGeneration: 0, isLoading: false }
            ]));
            currentPage = page;
            nextPage = result.nextPage ?? null;
            pageLabel.textContent = result.total === 0
                ? "Nenhum incidente"
                : `Página ${currentPage + 1} · ${result.total} incidentes`;
            message.textContent = "";
        } catch (error) {
            if (generation !== requestGeneration) {
                return;
            }
            if (error instanceof ApiError && error.status === 401) {
                return;
            }
            message.textContent =
                "Não foi possível carregar os incidentes. Tente novamente.";
        } finally {
            if (generation === requestGeneration) {
                isLoading = false;
                updateControls();
            }
        }
    }

    function updateLogControls(section, state) {
        const windowInput = section.querySelector("[data-logs-window]");
        const loadButton = section.querySelector(
            '[data-action="load-incident-logs"]'
        );
        const previousButton = section.querySelector(
            '[data-action="previous-incident-logs"]'
        );
        const nextButton = section.querySelector(
            '[data-action="next-incident-logs"]'
        );
        if (!(windowInput instanceof HTMLInputElement)
                || !(loadButton instanceof HTMLButtonElement)
                || !(previousButton instanceof HTMLButtonElement)
                || !(nextButton instanceof HTMLButtonElement)) {
            throw new Error("Os controles de logs do incidente estão incompletos.");
        }
        windowInput.disabled = state.isLoading;
        loadButton.disabled = state.isLoading;
        previousButton.disabled = state.isLoading || state.page === 0;
        nextButton.disabled = state.isLoading || state.nextPage === null;
    }

    async function loadLogs(section, page) {
        const incidentId = section.dataset.incidentId;
        const state = logStates.get(incidentId);
        const windowInput = section.querySelector("[data-logs-window]");
        const message = section.querySelector("[data-logs-message]");
        const table = section.querySelector("[data-logs-table]");
        const tableBody = section.querySelector("[data-logs-table-body]");
        const emptyState = section.querySelector("[data-logs-empty]");
        const pageLabel = section.querySelector("[data-logs-page-label]");
        if (state === undefined
                || !(windowInput instanceof HTMLInputElement)
                || !(message instanceof HTMLElement)
                || !(table instanceof HTMLTableElement)
                || !(tableBody instanceof HTMLTableSectionElement)
                || !(emptyState instanceof HTMLElement)
                || !(pageLabel instanceof HTMLElement)
                || !Number.isInteger(page)
                || page < 0
                || state.isLoading) {
            return;
        }

        const generation = ++state.requestGeneration;
        state.isLoading = true;
        if (page === 0) {
            state.nextPage = null;
        }
        message.textContent = "Carregando logs...";
        pageLabel.textContent = "";
        tableBody.replaceChildren();
        table.hidden = true;
        emptyState.textContent = "";
        emptyState.hidden = true;
        updateLogControls(section, state);

        try {
            const result = await request(incidentLogsPath(
                incidentId,
                windowInput.value,
                page
            ));
            if (logStates.get(incidentId) !== state
                    || generation !== state.requestGeneration) {
                return;
            }
            if (!isPagedResponse(result)
                    || result.items.some(log => log === null
                        || typeof log !== "object")) {
                throw new Error("A resposta da API contém uma página de logs inválida.");
            }
            const logs = result.items.map(toIncidentLogRow);
            renderIncidentLogs(table, tableBody, emptyState, logs);
            state.page = page;
            state.nextPage = result.nextPage ?? null;
            pageLabel.textContent = result.total === 0
                ? "Nenhum log"
                : `Página ${state.page + 1} · ${result.total} logs`;
            message.textContent = "";
        } catch (error) {
            if (logStates.get(incidentId) !== state
                    || generation !== state.requestGeneration) {
                return;
            }
            if (error instanceof ApiError && error.status === 401) {
                return;
            }
            message.textContent = error instanceof ApiError
                    && error.status === 400
                    && error.message !== ""
                ? error.message
                : "Não foi possível carregar os logs. Tente novamente.";
        } finally {
            if (logStates.get(incidentId) === state
                    && generation === state.requestGeneration) {
                state.isLoading = false;
                updateLogControls(section, state);
            }
        }
    }

    function selectStatus(status) {
        if (isLoading || status === currentStatus) {
            return;
        }
        currentStatus = status;
        currentPage = 0;
        nextPage = null;
        updateControls();
        void loadPage(0);
    }

    refreshButton.addEventListener("click", () => loadPage(currentPage));
    openButton.addEventListener("click", () => selectStatus("OPEN"));
    closedButton.addEventListener("click", () => selectStatus("CLOSED"));
    previousButton.addEventListener("click", () => loadPage(currentPage - 1));
    nextButton.addEventListener("click", () => {
        if (nextPage !== null) {
            loadPage(nextPage);
        }
    });
    tableBody.addEventListener("click", event => {
        if (!(event.target instanceof Element)) {
            return;
        }
        const button = event.target.closest("button[data-action]");
        if (!(button instanceof HTMLButtonElement)) {
            return;
        }
        const incidentId = button.dataset.incidentId
            ?? button.closest("[data-incident-logs]")?.dataset.incidentId;
        const section = incidentId === undefined
            ? null
            : Array.from(tableBody.querySelectorAll("[data-incident-logs]"))
                .find(item => item.dataset.incidentId === incidentId);
        if (!(section instanceof HTMLElement)) {
            return;
        }

        if (button.dataset.action === "toggle-incident-logs") {
            const detailsRow = section.closest("tr");
            if (!(detailsRow instanceof HTMLTableRowElement)) {
                return;
            }
            detailsRow.hidden = !detailsRow.hidden;
            button.setAttribute("aria-expanded", String(!detailsRow.hidden));
            button.textContent = detailsRow.hidden ? "Ver logs" : "Ocultar logs";
            const state = logStates.get(incidentId);
            if (!detailsRow.hidden && state !== undefined) {
                void loadLogs(section, state.page);
            }
        } else if (button.dataset.action === "load-incident-logs") {
            void loadLogs(section, 0);
        } else if (button.dataset.action === "previous-incident-logs") {
            const state = logStates.get(incidentId);
            if (state !== undefined && state.page > 0) {
                void loadLogs(section, state.page - 1);
            }
        } else if (button.dataset.action === "next-incident-logs") {
            const state = logStates.get(incidentId);
            if (state !== undefined && state.nextPage !== null) {
                void loadLogs(section, state.nextPage);
            }
        }
    });

    startIncidentsPage = () => loadPage(0);
    clearIncidentsPage = () => {
        requestGeneration += 1;
        currentStatus = "OPEN";
        currentPage = 0;
        nextPage = null;
        isLoading = false;
        logStates = new Map();
        message.textContent = "";
        pageLabel.textContent = "";
        tableBody.replaceChildren();
        table.hidden = true;
        emptyState.textContent = "";
        emptyState.hidden = true;
        updateControls();
    };

    void startIncidentsPage();
}

export function resetIncidentsPage() {
    if (clearIncidentsPage !== undefined) {
        clearIncidentsPage();
    }
}
