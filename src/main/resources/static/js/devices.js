import { ApiError, hasRole, request } from "./api.js";
import { renderDevices } from "./render.js";

const PAGE_SIZE = 20;
const DAY_IN_MILLISECONDS = 24 * 60 * 60 * 1000;
const DEVICE_TYPE_LABELS = {
    ROUTER: "Roteador",
    SWITCH: "Switch",
    SERVER: "Servidor",
    SITE: "Site",
    COMPUTER: "Computador",
    TV: "TV",
    IP_CAMERA: "Câmera IP",
    MOBILE: "Celular",
    OTHER: "Outro dispositivo"
};

let startDevicesPage;
let clearDevicesPage;
let startDiscoveryStatus;

export function discoveryCandidateHosts(response) {
    if (response === null
            || typeof response !== "object"
            || !Array.isArray(response.candidates)) {
        throw new Error("A resposta da API contém uma descoberta inválida.");
    }

    return response.candidates.map(candidate => {
        if (candidate === null
                || typeof candidate !== "object"
                || typeof candidate.host !== "string"
                || candidate.host.length === 0) {
            throw new Error("A resposta da API contém um candidato inválido.");
        }
        return candidate.host;
    });
}

export function discoveryNetworks(response) {
    if (!isPagedResponse(response)
            || response.items.some(item => item === null
                || typeof item !== "object"
                || typeof item.cidr !== "string"
                || item.cidr.length === 0)) {
        throw new Error("A resposta da API contém redes autorizadas inválidas.");
    }

    return response.items.map(item => item.cidr);
}

export function defaultDiscoveryNetwork(networks) {
    if (!Array.isArray(networks)
            || networks.some(network => typeof network !== "string")) {
        throw new Error("A lista de redes autorizadas é inválida.");
    }
    return networks.length === 1 ? networks[0] : "";
}

export function selectDiscoveryCandidate(host, hostInput, createForm) {
    hostInput.value = host;
    createForm.hidden = false;
}

export function discoveryErrorMessage(error) {
    if (!(error instanceof ApiError)) {
        return "Não foi possível iniciar a descoberta. Tente novamente.";
    }
    if (error.status === 403) {
        return "Seu perfil não tem permissão para descobrir dispositivos.";
    }
    if (error.status === 409) {
        return "Outra descoberta está em andamento. Tente novamente em instantes.";
    }
    return error.message;
}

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
            type: DEVICE_TYPE_LABELS[device.type] ?? device.type,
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
        type: DEVICE_TYPE_LABELS[device.type] ?? device.type,
        status: latestCheck.success ? "Sucesso" : "Falha",
        latency: `${latestCheck.latencyMs} ms`
    };
}

export function toDeviceCreatePayload(values) {
    const checkType = values.get("checkType");
    const httpCheck = checkType === "HTTP";
    const icmpCheck = checkType === "ICMP";
    const expectedStatus = values.get("expectedStatus");
    return {
        name: values.get("name").trim(),
        host: values.get("host").trim(),
        type: values.get("type"),
        checkType,
        port: icmpCheck ? null : Number(values.get("port")),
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
    const discoverDevicesButton = requiredElement(
        "#discover-devices-button",
        HTMLButtonElement
    );
    const createForm = requiredElement("#device-create-form", HTMLFormElement);
    addDeviceButton.hidden = !hasRole("ADMIN");
    discoverDevicesButton.hidden = !hasRole("ADMIN");
    if (addDeviceButton.hidden) {
        createForm.hidden = true;
    }

    if (startDevicesPage !== undefined) {
        void startDevicesPage();
        void startDiscoveryStatus();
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
    const devicePortField = requiredElement(
        "#device-port-field",
        HTMLElement
    );
    const devicePortInput = requiredElement("#device-port", HTMLInputElement);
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
    const discoveryAvailability = requiredElement(
        "#device-discovery-availability",
        HTMLElement
    );
    const discoveryForm = requiredElement(
        "#device-discovery-form",
        HTMLFormElement
    );
    const discoveryCidrInput = requiredElement(
        "#device-discovery-cidr",
        HTMLSelectElement
    );
    const discoveryMessage = requiredElement(
        "#device-discovery-message",
        HTMLElement
    );
    const discoveryCandidates = requiredElement(
        "#device-discovery-candidates",
        HTMLUListElement
    );
    const submitDiscoveryButton = requiredElement(
        "#submit-device-discovery-button",
        HTMLButtonElement
    );
    const cancelDiscoveryButton = requiredElement(
        "#cancel-device-discovery-button",
        HTMLButtonElement
    );
    const deviceHostInput = requiredElement("#device-host", HTMLInputElement);

    let currentPage = 0;
    let nextPage = null;
    let isLoading = false;
    let isCreating = false;
    let requestGeneration = 0;
    let discoveryStatusLoading = false;
    let isDiscovering = false;
    let isDiscoveryConfigured = false;
    let discoveryGeneration = 0;
    let discoveryStatusGeneration = 0;

    function updateControls() {
        const isBusy = isLoading || isCreating || isDiscovering;
        refreshButton.disabled = isBusy;
        previousButton.disabled = isBusy || currentPage === 0;
        nextButton.disabled = isBusy || nextPage === null;
        addDeviceButton.disabled = isBusy;
        submitDeviceButton.disabled = isBusy;
        cancelDeviceButton.disabled = isBusy;
        discoverDevicesButton.disabled = isBusy
            || discoveryStatusLoading
            || !isDiscoveryConfigured;
        submitDiscoveryButton.disabled = isBusy
            || discoveryStatusLoading
            || !isDiscoveryConfigured
            || discoveryCidrInput.value === "";
        discoveryCidrInput.disabled = isBusy
            || discoveryStatusLoading
            || !isDiscoveryConfigured;
        cancelDiscoveryButton.disabled = isBusy;
    }

    function updateCheckFields() {
        const isHttp = checkTypeInput.value === "HTTP";
        const isIcmp = checkTypeInput.value === "ICMP";
        devicePortField.hidden = isIcmp;
        devicePortInput.required = !isIcmp;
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

    async function loadDiscoveryStatus() {
        if (!hasRole("ADMIN")) {
            discoveryAvailability.hidden = true;
            return;
        }

        const generation = ++discoveryStatusGeneration;
        discoveryStatusLoading = true;
        isDiscoveryConfigured = false;
        setDiscoveryNetworks([]);
        discoveryAvailability.hidden = false;
        discoveryAvailability.textContent = "Verificando redes autorizadas...";
        updateControls();

        try {
            const result = await request("/api/devices/discovery/status");
            if (generation !== discoveryStatusGeneration) {
                return;
            }
            if (result === null
                    || typeof result !== "object"
                    || typeof result.configured !== "boolean") {
                throw new Error("A resposta de disponibilidade da descoberta é inválida.");
            }
            const networks = result.configured
                ? await loadAllowedDiscoveryNetworks()
                : [];
            if (generation !== discoveryStatusGeneration) {
                return;
            }
            setDiscoveryNetworks(networks);
            isDiscoveryConfigured = networks.length > 0;
            discoveryAvailability.textContent = isDiscoveryConfigured
                ? ""
                : "A descoberta está indisponível: configure ao menos um CIDR autorizado.";
            discoveryAvailability.hidden = isDiscoveryConfigured;
        } catch (error) {
            if (generation !== discoveryStatusGeneration) {
                return;
            }
            if (error instanceof ApiError && error.status === 401) {
                return;
            }
            setDiscoveryNetworks([]);
            discoveryAvailability.hidden = false;
            discoveryAvailability.textContent =
                "Não foi possível verificar se há redes autorizadas para descoberta.";
        } finally {
            if (generation === discoveryStatusGeneration) {
                discoveryStatusLoading = false;
                updateControls();
            }
        }
    }
    startDiscoveryStatus = loadDiscoveryStatus;

    function setDiscoveryNetworks(networks) {
        discoveryCidrInput.replaceChildren();
        if (networks.length !== 1) {
            const placeholder = document.createElement("option");
            placeholder.value = "";
            placeholder.textContent = networks.length === 0
                ? "Nenhuma rede autorizada"
                : "Selecione uma rede autorizada";
            discoveryCidrInput.append(placeholder);
        }
        for (const network of networks) {
            const option = document.createElement("option");
            option.value = network;
            option.textContent = network;
            discoveryCidrInput.append(option);
        }
        discoveryCidrInput.value = defaultDiscoveryNetwork(networks);
    }

    async function loadAllowedDiscoveryNetworks() {
        const networks = [];
        let page = 0;
        while (true) {
            const result = await request(
                `/api/admin/target-cidrs?page=${page}&size=1000`
            );
            const pageNetworks = discoveryNetworks(result);
            networks.push(...pageNetworks);
            if (result.nextPage === null) {
                return networks;
            }
            if (result.nextPage <= page) {
                throw new Error("A paginação das redes autorizadas é inválida.");
            }
            page = result.nextPage;
        }
    }

    function showDiscoveryCandidates(hosts) {
        discoveryCandidates.replaceChildren();
        for (const host of hosts) {
            const item = document.createElement("li");
            const button = document.createElement("button");
            button.type = "button";
            button.className = "secondary-button";
            button.dataset.discoveryHost = host;
            button.textContent = `Usar IP ${host} no cadastro manual`;
            item.append(button);
            discoveryCandidates.append(item);
        }
        discoveryCandidates.hidden = hosts.length === 0;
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
    discoverDevicesButton.addEventListener("click", () => {
        discoveryForm.hidden = false;
        discoveryMessage.textContent = "";
        showDiscoveryCandidates([]);
        discoveryCidrInput.focus();
    });
    cancelDiscoveryButton.addEventListener("click", () => {
        discoveryForm.hidden = true;
        discoveryCidrInput.value = "";
        discoveryMessage.textContent = "";
        showDiscoveryCandidates([]);
    });
    discoveryCandidates.addEventListener("click", event => {
        const target = event.target;
        const button = target instanceof Element
            ? target.closest("button[data-discovery-host]")
            : null;
        if (!(button instanceof HTMLButtonElement)) {
            return;
        }
        const host = button.dataset.discoveryHost;
        if (host === undefined) {
            return;
        }
        selectDiscoveryCandidate(host, deviceHostInput, createForm);
        deviceFormMessage.classList.remove("success-message");
        deviceFormMessage.textContent =
            "Endereço preenchido. Complete os demais campos e confirme o cadastro.";
        requiredElement("#device-name", HTMLInputElement).focus();
    });
    discoveryForm.addEventListener("submit", async event => {
        event.preventDefault();
        if (!isDiscoveryConfigured
                || discoveryCidrInput.value === ""
                || isDiscovering) {
            return;
        }

        const generation = discoveryGeneration;
        isDiscovering = true;
        discoveryMessage.textContent = "Descobrindo dispositivos...";
        showDiscoveryCandidates([]);
        updateControls();

        try {
            const result = await request("/api/devices/discovery", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ cidr: discoveryCidrInput.value.trim() })
            });
            if (generation !== discoveryGeneration) {
                return;
            }
            const hosts = discoveryCandidateHosts(result);
            showDiscoveryCandidates(hosts);
            discoveryMessage.textContent = hosts.length === 0
                ? "Nenhum IP respondeu à sonda de alcance nessa rede."
                : `${hosts.length} ${hosts.length === 1 ? "IP respondeu" : "IPs responderam"}. `
                    + "Escolha um para preencher o cadastro manual.";
        } catch (error) {
            if (generation !== discoveryGeneration) {
                return;
            }
            if (error instanceof ApiError && error.status === 401) {
                return;
            }
            discoveryMessage.textContent = discoveryErrorMessage(error);
        } finally {
            if (generation === discoveryGeneration) {
                isDiscovering = false;
                updateControls();
            }
        }
    });
    checkTypeInput.addEventListener("change", updateCheckFields);
    cancelDeviceButton.addEventListener("click", () => {
        createForm.reset();
        updateCheckFields();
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
            updateCheckFields();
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
    updateCheckFields();

    startDevicesPage = () => loadPage(0);
    clearDevicesPage = () => {
        requestGeneration += 1;
        discoveryGeneration += 1;
        discoveryStatusGeneration += 1;
        currentPage = 0;
        nextPage = null;
        isLoading = false;
        isDiscovering = false;
        discoveryStatusLoading = false;
        isDiscoveryConfigured = false;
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
        updateCheckFields();
        discoveryForm.hidden = true;
        discoveryCidrInput.value = "";
        discoveryAvailability.hidden = true;
        discoveryAvailability.textContent = "";
        discoveryMessage.textContent = "";
        showDiscoveryCandidates([]);
        updateControls();
    };

    void startDevicesPage();
    void loadDiscoveryStatus();
}

export function resetDevicesPage() {
    if (clearDevicesPage !== undefined) {
        clearDevicesPage();
    }
}
