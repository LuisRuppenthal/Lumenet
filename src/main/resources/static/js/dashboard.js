import { ApiError, request } from "./api.js";
import {
    renderDashboardMetrics,
    renderIncidentDenials
} from "./render.js";

const DAY_IN_MILLISECONDS = 24 * 60 * 60 * 1000;
const DENIALS_PAGE_SIZE = 100;

let startDashboardPage;
let clearDashboardPage;

function isTimestamp(value) {
    return typeof value === "string"
        && Number.isFinite(Date.parse(value));
}

function formatTimestamp(value) {
    return new Date(value).toISOString().replace("T", " ");
}

function toLocalDateTimeValue(date) {
    const localDate = new Date(
        date.getTime() - date.getTimezoneOffset() * 60 * 1000
    );
    return localDate.toISOString().slice(0, 16);
}

export function defaultDashboardPeriod(now = new Date()) {
    if (!(now instanceof Date) || !Number.isFinite(now.getTime())) {
        throw new Error("A data do painel é inválida.");
    }
    return {
        from: toLocalDateTimeValue(new Date(now.getTime() - DAY_IN_MILLISECONDS)),
        to: toLocalDateTimeValue(now)
    };
}

export function selectedDashboardPeriod(fromValue, toValue) {
    const from = new Date(fromValue);
    const to = new Date(toValue);
    if (fromValue === ""
            || toValue === ""
            || !Number.isFinite(from.getTime())
            || !Number.isFinite(to.getTime())
            || from.getTime() > to.getTime()) {
        throw new Error("Informe um período válido, com início anterior ou igual ao fim.");
    }
    return {
        from: from.toISOString(),
        to: to.toISOString()
    };
}

export function dashboardMetricPath(metric, period, page = 0) {
    const query = new URLSearchParams({
        from: period.from,
        to: period.to
    });
    if (metric === "incident-denials") {
        query.set("page", String(page));
        query.set("size", String(DENIALS_PAGE_SIZE));
    } else if (metric !== "uptime" && metric !== "unstable") {
        throw new Error("Métrica do painel desconhecida.");
    }
    return `/api/dashboard/${metric}?${query}`;
}

export function toAvailabilityRow(device) {
    if (device === null
            || typeof device !== "object"
            || typeof device.deviceName !== "string"
            || (device.availabilityPercent !== null
                && (typeof device.availabilityPercent !== "number"
                    || !Number.isFinite(device.availabilityPercent)
                    || device.availabilityPercent < 0
                    || device.availabilityPercent > 100))) {
        throw new Error("A resposta da API contém uma disponibilidade inválida.");
    }
    return {
        deviceName: device.deviceName,
        availability: device.availabilityPercent === null
            ? "sem dados"
            : `${device.availabilityPercent.toLocaleString("pt-BR", {
                maximumFractionDigits: 2
            })}%`
    };
}

export function toUnstableRow(device) {
    if (device === null
            || typeof device !== "object"
            || typeof device.deviceName !== "string"
            || !Number.isSafeInteger(device.incidentCount)
            || device.incidentCount < 0) {
        throw new Error("A resposta da API contém uma instabilidade inválida.");
    }
    return {
        deviceName: device.deviceName,
        incidentCount: String(device.incidentCount)
    };
}

export function toIncidentDenialRow(incident) {
    if (incident === null
            || typeof incident !== "object"
            || typeof incident.deviceName !== "string"
            || !isTimestamp(incident.openedAtUtc)
            || !Number.isSafeInteger(incident.denialCount)
            || incident.denialCount < 0) {
        throw new Error("A resposta da API contém uma negação de incidente inválida.");
    }
    return {
        deviceName: incident.deviceName,
        openedAt: formatTimestamp(incident.openedAtUtc),
        denialCount: String(incident.denialCount)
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

export function initializeDashboardPage() {
    if (startDashboardPage !== undefined) {
        void startDashboardPage();
        return;
    }

    const fromInput = requiredElement("#dashboard-from", HTMLInputElement);
    const toInput = requiredElement("#dashboard-to", HTMLInputElement);
    const refreshButton = requiredElement(
        "#refresh-dashboard-button",
        HTMLButtonElement
    );
    const previousButton = requiredElement(
        "#previous-denials-page",
        HTMLButtonElement
    );
    const nextButton = requiredElement("#next-denials-page", HTMLButtonElement);
    const pageLabel = requiredElement("#denials-page-label", HTMLElement);
    const message = requiredElement("#dashboard-message", HTMLElement);
    const elements = {
        availabilityTable: requiredElement(
            "#availability-table",
            HTMLTableElement
        ),
        availabilityBody: requiredElement(
            "#availability-table-body",
            HTMLTableSectionElement
        ),
        availabilityEmpty: requiredElement("#availability-empty", HTMLElement),
        unstableTable: requiredElement("#unstable-table", HTMLTableElement),
        unstableBody: requiredElement(
            "#unstable-table-body",
            HTMLTableSectionElement
        ),
        unstableEmpty: requiredElement("#unstable-empty", HTMLElement),
        incidentDenialsTable: requiredElement(
            "#incident-denials-table",
            HTMLTableElement
        ),
        incidentDenialsBody: requiredElement(
            "#incident-denials-table-body",
            HTMLTableSectionElement
        ),
        incidentDenialsEmpty: requiredElement(
            "#incident-denials-empty",
            HTMLElement
        )
    };

    const defaultPeriod = defaultDashboardPeriod();
    if (fromInput.value === "" || toInput.value === "") {
        fromInput.value = defaultPeriod.from;
        toInput.value = defaultPeriod.to;
    }

    let period;
    let currentDenialsPage = 0;
    let nextDenialsPage = null;
    let isLoading = false;
    let requestGeneration = 0;

    function updateControls() {
        fromInput.disabled = isLoading;
        toInput.disabled = isLoading;
        refreshButton.disabled = isLoading;
        previousButton.disabled = isLoading || currentDenialsPage === 0;
        nextButton.disabled = isLoading || nextDenialsPage === null;
    }

    function clearMetricTables() {
        for (const [table, body, empty] of [
            [
                elements.availabilityTable,
                elements.availabilityBody,
                elements.availabilityEmpty
            ],
            [elements.unstableTable, elements.unstableBody, elements.unstableEmpty],
            [
                elements.incidentDenialsTable,
                elements.incidentDenialsBody,
                elements.incidentDenialsEmpty
            ]
        ]) {
            body.replaceChildren();
            table.hidden = true;
            empty.textContent = "";
            empty.hidden = true;
        }
        pageLabel.textContent = "";
    }

    async function loadDenials(page, generation = requestGeneration) {
        const result = await request(
            dashboardMetricPath("incident-denials", period, page)
        );
        if (generation !== requestGeneration) {
            return;
        }
        if (!isPagedResponse(result)
                || result.items.some(incident => incident === null
                    || typeof incident !== "object")) {
            throw new Error("A resposta da API contém uma página de negações inválida.");
        }

        const rows = result.items.map(toIncidentDenialRow);
        currentDenialsPage = page;
        nextDenialsPage = result.nextPage;
        renderIncidentDenials(rows, elements);
        pageLabel.textContent = result.total === 0
            ? "Nenhuma negação"
            : `Página ${currentDenialsPage + 1} · ${result.total} incidentes`;
    }

    async function loadPage(page) {
        if (isLoading || !Number.isInteger(page) || page < 0) {
            return;
        }

        const generation = ++requestGeneration;
        isLoading = true;
        currentDenialsPage = 0;
        nextDenialsPage = null;
        message.textContent = "Carregando métricas...";
        clearMetricTables();
        updateControls();

        try {
            period = selectedDashboardPeriod(fromInput.value, toInput.value);
            const [availability, unstable] = await Promise.all([
                request(dashboardMetricPath("uptime", period)),
                request(dashboardMetricPath("unstable", period))
            ]);
            if (generation !== requestGeneration) {
                return;
            }
            if (!Array.isArray(availability)
                    || !Array.isArray(unstable)) {
                throw new Error("A resposta da API contém métricas inválidas.");
            }
            const availabilityRows = availability.map(toAvailabilityRow);
            const unstableRows = unstable.map(toUnstableRow);
            renderDashboardMetrics(
                availabilityRows,
                unstableRows,
                [],
                elements
            );
            currentDenialsPage = 0;
            nextDenialsPage = null;
            await loadDenials(page, generation);
            if (generation === requestGeneration) {
                message.textContent = "";
            }
        } catch (error) {
            if (generation !== requestGeneration) {
                return;
            }
            if (error instanceof ApiError && error.status === 401) {
                return;
            }
            clearMetricTables();
            message.textContent = error instanceof Error
                    && error.message.startsWith("Informe um período")
                ? error.message
                : "Não foi possível carregar as métricas. Tente novamente.";
        } finally {
            if (generation === requestGeneration) {
                isLoading = false;
                updateControls();
            }
        }
    }

    async function loadDenialsPage(page) {
        if (isLoading || period === undefined
                || !Number.isInteger(page) || page < 0) {
            return;
        }
        const generation = ++requestGeneration;
        isLoading = true;
        message.textContent = "Carregando negações...";
        updateControls();
        try {
            await loadDenials(page, generation);
            if (generation === requestGeneration) {
                message.textContent = "";
            }
        } catch (error) {
            if (generation !== requestGeneration) {
                return;
            }
            if (error instanceof ApiError && error.status === 401) {
                return;
            }
            message.textContent =
                "Não foi possível carregar as negações. Tente novamente.";
        } finally {
            if (generation === requestGeneration) {
                isLoading = false;
                updateControls();
            }
        }
    }

    refreshButton.addEventListener("click", () => loadPage(0));
    previousButton.addEventListener("click", () => {
        if (currentDenialsPage > 0) {
            void loadDenialsPage(currentDenialsPage - 1);
        }
    });
    nextButton.addEventListener("click", () => {
        if (nextDenialsPage !== null) {
            void loadDenialsPage(nextDenialsPage);
        }
    });

    startDashboardPage = () => loadPage(0);
    clearDashboardPage = () => {
        requestGeneration += 1;
        period = undefined;
        currentDenialsPage = 0;
        nextDenialsPage = null;
        isLoading = false;
        message.textContent = "";
        clearMetricTables();
        updateControls();
    };

    void startDashboardPage();
}

export function resetDashboardPage() {
    if (clearDashboardPage !== undefined) {
        clearDashboardPage();
    }
}
