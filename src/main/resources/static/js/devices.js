import { ApiError, request } from "./api.js";
import { renderDevices } from "./render.js";

const PAGE_SIZE = 20;
const DAY_IN_MILLISECONDS = 24 * 60 * 60 * 1000;

let startDevicesPage;
let clearDevicesPage;

export function recentChecksPeriod(now = new Date()) {
    return {
        from: new Date(now.getTime() - DAY_IN_MILLISECONDS).toISOString(),
        to: now.toISOString()
    };
}

export function toDeviceRow(device, checks) {
    if (device === null
            || typeof device !== "object"
            || typeof device.name !== "string"
            || typeof device.type !== "string"
            || !Array.isArray(checks)) {
        throw new Error("A resposta da API contém um dispositivo inválido.");
    }

    const latestCheck = checks[0];
    if (latestCheck === undefined) {
        return {
            name: device.name,
            type: device.type,
            status: "sem verificações recentes",
            latency: "—"
        };
    }
    if (typeof latestCheck.success !== "boolean"
            || typeof latestCheck.latencyMs !== "number"
            || !Number.isFinite(latestCheck.latencyMs)) {
        throw new Error("A resposta da API contém uma verificação inválida.");
    }

    return {
        name: device.name,
        type: device.type,
        status: latestCheck.success ? "Sucesso" : "Falha",
        latency: `${latestCheck.latencyMs} ms`
    };
}

function isPagedResponse(response) {
    return response !== null
        && typeof response === "object"
        && Array.isArray(response.items)
        && typeof response.total === "number"
        && (response.nextPage === null
            || (Number.isInteger(response.nextPage) && response.nextPage >= 0));
}

function requiredElement(selector, constructor) {
    const element = document.querySelector(selector);
    if (!(element instanceof constructor)) {
        throw new Error(`Elemento obrigatório não encontrado: ${selector}`);
    }
    return element;
}

export function initializeDevicesPage() {
    if (startDevicesPage !== undefined) {
        void startDevicesPage();
        return;
    }

    const refreshButton = requiredElement(
        "#refresh-devices-button",
        HTMLButtonElement
    );
    const previousButton = requiredElement(
        "#previous-devices-page",
        HTMLButtonElement
    );
    const nextButton = requiredElement(
        "#next-devices-page",
        HTMLButtonElement
    );
    const pageLabel = requiredElement("#devices-page-label", HTMLElement);
    const message = requiredElement("#devices-message", HTMLElement);
    const table = requiredElement("#devices-table", HTMLTableElement);
    const tableBody = requiredElement("#devices-table-body", HTMLTableSectionElement);
    const emptyState = requiredElement("#devices-empty", HTMLElement);

    let currentPage = 0;
    let nextPage = null;
    let isLoading = false;
    let requestGeneration = 0;

    function updateControls() {
        refreshButton.disabled = isLoading;
        previousButton.disabled = isLoading || currentPage === 0;
        nextButton.disabled = isLoading || nextPage === null;
    }

    async function loadPage(page) {
        if (isLoading || !Number.isInteger(page) || page < 0) {
            return;
        }

        const generation = requestGeneration;
        isLoading = true;
        message.textContent = "Carregando dispositivos...";
        updateControls();

        try {
            const result = await request(
                `/api/devices?page=${page}&size=${PAGE_SIZE}`
            );
            if (generation !== requestGeneration) {
                return;
            }
            if (!isPagedResponse(result)
                    || result.items.some(device => device === null
                        || typeof device !== "object"
                        || typeof device.id !== "string")) {
                throw new Error("A resposta da API contém uma página inválida.");
            }

            const period = recentChecksPeriod();
            const rows = await Promise.all(result.items.map(async device => {
                const query = new URLSearchParams({
                    from: period.from,
                    to: period.to,
                    size: "1"
                });
                const checks = await request(
                    `/api/devices/${encodeURIComponent(device.id)}/checks?${query}`
                );
                if (!isPagedResponse(checks)) {
                    throw new Error("A resposta da API contém um histórico inválido.");
                }
                return toDeviceRow(device, checks.items);
            }));

            if (generation !== requestGeneration) {
                return;
            }
            renderDevices(table, tableBody, emptyState, rows);
            currentPage = page;
            nextPage = result.nextPage;
            pageLabel.textContent = result.total === 0
                ? "Nenhum dispositivo"
                : `Página ${currentPage + 1}`;
            message.textContent = "";
        } catch (error) {
            if (generation !== requestGeneration) {
                return;
            }
            if (error instanceof ApiError && error.status === 401) {
                return;
            }
            message.textContent =
                "Não foi possível carregar os dispositivos. Tente novamente.";
        } finally {
            if (generation === requestGeneration) {
                isLoading = false;
                updateControls();
            }
        }
    }

    refreshButton.addEventListener("click", () => loadPage(currentPage));
    previousButton.addEventListener("click", () => loadPage(currentPage - 1));
    nextButton.addEventListener("click", () => {
        if (nextPage !== null) {
            loadPage(nextPage);
        }
    });

    startDevicesPage = () => loadPage(0);
    clearDevicesPage = () => {
        requestGeneration += 1;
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

    void startDevicesPage();
}

export function resetDevicesPage() {
    if (clearDevicesPage !== undefined) {
        clearDevicesPage();
    }
}
