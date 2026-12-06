import { ApiError, request } from "./api.js";
import { renderIncidents } from "./render.js";

const PAGE_SIZE = 20;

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
        device: device.name,
        openedAt: formatTimestamp(incident.openedAtUtc),
        closedAt: incident.closedAtUtc === null
            ? "Em aberto"
            : formatTimestamp(incident.closedAtUtc)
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

    startIncidentsPage = () => loadPage(0);
    clearIncidentsPage = () => {
        requestGeneration += 1;
        currentStatus = "OPEN";
        currentPage = 0;
        nextPage = null;
        isLoading = false;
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
