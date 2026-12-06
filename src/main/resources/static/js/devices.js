import { ApiError, hasRole, request } from "./api.js";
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

export function toDeviceCreatePayload(values) {
    const checkType = values.get("checkType");
    const httpCheck = checkType === "HTTP";
    const expectedStatus = values.get("expectedStatus");
    return {
        name: values.get("name").trim(),
        host: values.get("host").trim(),
        type: values.get("type"),
        checkType,
        port: Number(values.get("port")),
        httpPath: httpCheck ? values.get("httpPath").trim() : null,
        expectedStatus: httpCheck && expectedStatus !== ""
            ? Number(expectedStatus)
            : null,
        intervalSeconds: Number(values.get("intervalSeconds")),
        timeoutMs: Number(values.get("timeoutMs"))
    };
}

export function deviceCreationErrorMessage(error) {
    if (!(error instanceof ApiError)) {
        return "Não foi possível cadastrar o dispositivo. Tente novamente.";
    }
    if (error.status === 403) {
        return "Seu perfil não tem permissão para cadastrar dispositivos.";
    }
    if (error.status === 409) {
        return error.message;
    }
    if (error.status === 400) {
        const fieldErrors = error.problem?.fieldErrors;
        if (fieldErrors !== null
                && typeof fieldErrors === "object"
                && !Array.isArray(fieldErrors)) {
            const messages = Object.values(fieldErrors)
                .filter(Array.isArray)
                .flat()
                .filter(message => typeof message === "string");
            if (messages.length > 0) {
                return [...new Set(messages)].join(". ");
            }
        }
    }
    return error.message;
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
    const addDeviceButton = requiredElement(
        "#add-device-button",
        HTMLButtonElement
    );
    const createForm = requiredElement("#device-create-form", HTMLFormElement);
    addDeviceButton.hidden = !hasRole("ADMIN");
    if (addDeviceButton.hidden) {
        createForm.hidden = true;
    }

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
    const deviceFormMessage = requiredElement(
        "#device-form-message",
        HTMLElement
    );
    const checkTypeInput = requiredElement(
        "#device-check-type",
        HTMLSelectElement
    );
    const httpFields = requiredElement("#device-http-fields", HTMLElement);
    const httpPathInput = requiredElement(
        "#device-http-path",
        HTMLInputElement
    );
    const submitDeviceButton = requiredElement(
        "#submit-device-button",
        HTMLButtonElement
    );
    const cancelDeviceButton = requiredElement(
        "#cancel-device-button",
        HTMLButtonElement
    );

    let currentPage = 0;
    let nextPage = null;
    let isLoading = false;
    let isCreating = false;
    let requestGeneration = 0;

    function updateControls() {
        const isBusy = isLoading || isCreating;
        refreshButton.disabled = isBusy;
        previousButton.disabled = isBusy || currentPage === 0;
        nextButton.disabled = isBusy || nextPage === null;
        addDeviceButton.disabled = isBusy;
        submitDeviceButton.disabled = isBusy;
        cancelDeviceButton.disabled = isBusy;
    }

    function updateHttpFields() {
        const isHttp = checkTypeInput.value === "HTTP";
        httpFields.hidden = !isHttp;
        httpPathInput.required = isHttp;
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
    addDeviceButton.addEventListener("click", () => {
        createForm.hidden = false;
        deviceFormMessage.textContent = "";
        requiredElement("#device-name", HTMLInputElement).focus();
    });
    checkTypeInput.addEventListener("change", updateHttpFields);
    cancelDeviceButton.addEventListener("click", () => {
        createForm.reset();
        updateHttpFields();
        deviceFormMessage.textContent = "";
        deviceFormMessage.classList.remove("success-message");
        createForm.hidden = true;
    });
    createForm.addEventListener("submit", async event => {
        event.preventDefault();
        deviceFormMessage.textContent = "";
        deviceFormMessage.classList.remove("success-message");
        isCreating = true;
        updateControls();

        try {
            await request("/api/devices", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify(toDeviceCreatePayload(new FormData(createForm)))
            });
            createForm.reset();
            updateHttpFields();
            deviceFormMessage.classList.add("success-message");
            deviceFormMessage.textContent = "Dispositivo cadastrado com sucesso.";
            await loadPage(0);
        } catch (error) {
            if (error instanceof ApiError && error.status === 401) {
                return;
            }
            deviceFormMessage.textContent = deviceCreationErrorMessage(error);
        } finally {
            isCreating = false;
            updateControls();
        }
    });
    updateHttpFields();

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
        createForm.reset();
        createForm.hidden = true;
        deviceFormMessage.textContent = "";
        deviceFormMessage.classList.remove("success-message");
        updateHttpFields();
        updateControls();
    };

    void startDevicesPage();
}

export function resetDevicesPage() {
    if (clearDevicesPage !== undefined) {
        clearDevicesPage();
    }
}
