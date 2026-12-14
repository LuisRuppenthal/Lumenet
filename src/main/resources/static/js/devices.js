import { ApiError, hasRole, request } from "./api.js";
import { renderDeviceGroups } from "./render.js";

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
const LATENCY_STATUS_LABELS = {
    DARK_GREEN: "Verde-escuro",
    GREEN: "Verde",
    YELLOW: "Amarelo",
    ORANGE: "Laranja",
    RED: "Vermelho",
    GRAY: "Cinza"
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

export function discoveryCandidates(response) {
    if (response === null
            || typeof response !== "object"
            || !Array.isArray(response.candidates)) {
        throw new Error("A resposta da API contém uma descoberta inválida.");
    }
    return response.candidates.map(candidate => ({
        host: candidate.host,
        macAddress: typeof candidate.macAddress === "string"
            ? candidate.macAddress
            : ""
    }));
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

export function selectDiscoveryCandidate(
    host,
    hostInput,
    createForm,
    macInput = null,
    macAddress = ""
) {
    hostInput.value = host;
    if (macInput !== null) {
        macInput.value = macAddress;
    }
    createForm.hidden = false;
}

export function discoveryErrorMessage(error) {
    if (!(error instanceof ApiError)) {
        return "Não foi possível iniciar a descoberta. Tente novamente.";
    }
    if (error.status === 0) {
        return "Não foi possível conectar à API. Verifique se o Lumenet está disponível.";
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
            id: device.id,
            source: device,
            name: device.name,
            type: DEVICE_TYPE_LABELS[device.type] ?? device.type,
            host: typeof device.host === "string" ? device.host : "—",
            macAddress: deviceMacAddressLabel(device),
            status: "sem verificações recentes",
            latencyStatus: "GRAY",
            statusText: "Cinza: sem verificações recentes",
            latency: "—"
        };
    }
    if (!["CONFIRMED_SUCCESS", "CONFIRMED_FAILURE", "INDETERMINATE"]
            .includes(latestCheck.result)
            || !["SUCCESS", "FAILURE", "NOT_CHECKED", "UNKNOWN"]
                .includes(latestCheck.connectivity)
            || typeof latestCheck.reasonDescription !== "string"
            || typeof latestCheck.latencyStatusDescription !== "string"
            || !Object.hasOwn(LATENCY_STATUS_LABELS, latestCheck.latencyStatus)
            || typeof latestCheck.latencyMs !== "number"
            || !Number.isFinite(latestCheck.latencyMs)) {
        throw new Error("A resposta da API contém uma verificação inválida.");
    }

    const status = latestCheck.result === "INDETERMINATE"
        ? `Indeterminado: ${latestCheck.reasonDescription}`
        : latestCheck.result === "CONFIRMED_SUCCESS" ? "Sucesso" : "Falha";

    return {
        id: device.id,
        source: device,
        name: device.name,
        type: DEVICE_TYPE_LABELS[device.type] ?? device.type,
        host: typeof device.host === "string" ? device.host : "—",
        macAddress: deviceMacAddressLabel(device),
        status,
        latencyStatus: latestCheck.latencyStatus,
        statusText: `${LATENCY_STATUS_LABELS[latestCheck.latencyStatus]}: ${latestCheck.latencyStatusDescription}`,
        latency: latestCheck.connectivity === "NOT_CHECKED"
            ? "—"
            : `${latestCheck.latencyMs} ms`
    };
}

function deviceMacAddressLabel(device) {
    const addresses = Array.isArray(device.macAddresses)
        ? device.macAddresses.filter(address => typeof address === "string" && address !== "")
        : [];
    if (addresses.length > 0) {
        return addresses.join(", ");
    }
    return typeof device.macAddress === "string" && device.macAddress !== ""
        ? device.macAddress
        : "—";
}

export function toDeviceCreatePayload(values) {
    const checkType = values.get("checkType");
    const httpCheck = checkType === "HTTP";
    const icmpCheck = checkType === "ICMP";
    const expectedStatus = values.get("expectedStatus");
    const rawMacAddresses = values.get("macAddresses");
    const macText = typeof rawMacAddresses === "string"
        ? rawMacAddresses
        : values.get("macAddress") ?? "";
    const macAddresses = String(macText)
        .split(/[\s,;]+/)
        .map(address => address.trim())
        .filter(address => address !== "");
    const payload = {
        name: values.get("name").trim(),
        host: values.get("host").trim(),
        macAddress: macAddresses[0] ?? null,
        macAddresses,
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
    if (values.get("latencyDarkGreen") != null) {
        payload.latencyThresholds = {
            darkGreen: Number(values.get("latencyDarkGreen")),
            green: Number(values.get("latencyGreen")),
            yellow: Number(values.get("latencyYellow")),
            orange: Number(values.get("latencyOrange"))
        };
    }
    return payload;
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

export function deviceUpdateErrorMessage(error) {
    if (!(error instanceof ApiError)) {
        return "Não foi possível atualizar o dispositivo. Tente novamente.";
    }
    if (error.status === 403) {
        return "Seu perfil não tem permissão para editar dispositivos.";
    }
    return deviceCreationErrorMessage(error);
}

function parseIpv4(value) {
    const octets = value.split(".");
    if (octets.length !== 4) {
        return null;
    }
    let address = 0n;
    for (const octet of octets) {
        if (!/^(0|[1-9][0-9]{0,2})$/.test(octet)) {
            return null;
        }
        const number = Number(octet);
        if (number > 255) {
            return null;
        }
        address = (address << 8n) | BigInt(number);
    }
    return address;
}

function parseIpv6(value) {
    if (!value.includes(":") || value.includes(":::")) {
        return null;
    }
    let addressText = value;
    if (value.includes(".")) {
        const lastColon = value.lastIndexOf(":");
        if (lastColon < 0) {
            return null;
        }
        const ipv4 = parseIpv4(value.slice(lastColon + 1));
        if (ipv4 === null) {
            return null;
        }
        const high = Number((ipv4 >> 16n) & 0xffffn).toString(16);
        const low = Number(ipv4 & 0xffffn).toString(16);
        addressText = `${value.slice(0, lastColon + 1)}${high}:${low}`;
    }
    const sections = addressText.split("::");
    if (sections.length > 2) {
        return null;
    }
    const left = sections[0] === "" ? [] : sections[0].split(":");
    const right = sections.length === 1 || sections[1] === ""
        ? []
        : sections[1].split(":");
    if ([...left, ...right].some(group => !/^[0-9a-fA-F]{1,4}$/.test(group))) {
        return null;
    }
    const missingGroups = 8 - left.length - right.length;
    if ((sections.length === 1 && missingGroups !== 0)
            || (sections.length === 2 && missingGroups < 1)) {
        return null;
    }
    const groups = [...left, ...Array(missingGroups).fill("0"), ...right];
    let address = 0n;
    for (const group of groups) {
        address = (address << 16n) | BigInt(`0x${group}`);
    }
    return address;
}

export function hostInCidr(host, cidr) {
    if (typeof host !== "string" || typeof cidr !== "string") {
        return false;
    }
    const parts = cidr.trim().split("/");
    if (parts.length !== 2) {
        return false;
    }
    const ipv6 = host.includes(":") || parts[0].includes(":");
    const address = ipv6 ? parseIpv6(host.trim()) : parseIpv4(host.trim());
    const network = ipv6 ? parseIpv6(parts[0].trim()) : parseIpv4(parts[0].trim());
    const prefix = Number(parts[1].trim());
    const bits = ipv6 ? 128 : 32;
    if (address === null || network === null
            || !Number.isInteger(prefix) || prefix < 0 || prefix > bits) {
        return false;
    }
    const hostBits = BigInt(bits - prefix);
    return (address >> hostBits) === (network >> hostBits);
}

export function groupDevicesByCidr(devices, cidrs) {
    if (!Array.isArray(devices) || !Array.isArray(cidrs)) {
        throw new Error("Os dispositivos ou CIDRs são inválidos.");
    }
    const groups = cidrs.map(cidr => ({
        cidr,
        devices: []
    }));
    const unmatched = {
        cidr: "Outros / endereço não identificado",
        devices: []
    };

    for (const device of devices) {
        const group = groups.find(item => hostInCidr(device.host, item.cidr));
        if (group !== undefined) {
            group.devices.push(device);
        } else {
            unmatched.devices.push(device);
        }
    }
    if (unmatched.devices.length > 0) {
        groups.push(unmatched);
    }
    return groups;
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
    const deviceGroups = requiredElement(
        "#device-cidr-groups",
        HTMLElement
    );
    const emptyState = requiredElement("#devices-empty", HTMLElement);
    const deviceFormMessage = requiredElement(
        "#device-form-message",
        HTMLElement
    );
    const deviceFormTitle = requiredElement("#device-form-title", HTMLElement);
    const checkTypeInput = requiredElement(
        "#device-check-type",
        HTMLSelectElement
    );
    const typeInput = requiredElement("#device-type", HTMLSelectElement);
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
    const expectedStatusInput = requiredElement(
        "#device-expected-status",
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
    const discoveryCandidatesList = requiredElement(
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
    let editingDeviceId = null;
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
        devicePortInput.disabled = isIcmp;
        devicePortInput.required = !isIcmp;
        httpFields.hidden = !isHttp;
        httpPathInput.required = isHttp;
    }

    function setFormMode(isEditing) {
        deviceFormTitle.textContent = isEditing
            ? "Editar dispositivo"
            : "Cadastrar dispositivo";
        submitDeviceButton.textContent = isEditing
            ? "Salvar alterações"
            : "Salvar dispositivo";
    }

    function startEditingDevice(row) {
        const device = row.source;
        editingDeviceId = row.id;
        requiredElement("#device-name", HTMLInputElement).value = device.name;
        deviceHostInput.value = device.host;
        const macAddresses = Array.isArray(device.macAddresses)
            ? device.macAddresses
            : typeof device.macAddress === "string" && device.macAddress !== ""
                ? [device.macAddress]
                : [];
        requiredElement("#device-mac", HTMLTextAreaElement).value =
            macAddresses.join("\n");
        typeInput.value = device.type;
        checkTypeInput.value = device.checkType;
        devicePortInput.value = device.port === null ? "" : String(device.port);
        httpPathInput.value = device.httpPath ?? "";
        expectedStatusInput.value = device.expectedStatus === null
            ? ""
            : String(device.expectedStatus);
        requiredElement("#device-interval", HTMLInputElement).value =
            String(device.intervalSeconds);
        requiredElement("#device-timeout", HTMLInputElement).value =
            String(device.timeoutMs);
        for (const [id, value] of [
            ["#latency-dark-green", device.latencyThresholds.darkGreen],
            ["#latency-green", device.latencyThresholds.green],
            ["#latency-yellow", device.latencyThresholds.yellow],
            ["#latency-orange", device.latencyThresholds.orange]
        ]) {
            requiredElement(id, HTMLInputElement).value = String(value);
        }
        updateCheckFields();
        setFormMode(true);
        deviceFormMessage.textContent = "";
        deviceFormMessage.classList.remove("success-message");
        createForm.hidden = false;
        requiredElement("#device-name", HTMLInputElement).focus();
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

            const networks = hasRole("ADMIN")
                ? await loadAllowedDiscoveryNetworks()
                : [];
            if (generation !== requestGeneration) {
                return;
            }

            const period = recentChecksPeriod();
            const rows = await Promise.all(result.items.map(async device => {
                const query = new URLSearchParams({
                    from: period.from,
                    to: period.to,
                    size: "1"
                });
                const checks = await request(
                    `/api/v2/devices/${encodeURIComponent(device.id)}/checks?${query}`
                );
                if (!isPagedResponse(checks)) {
                    throw new Error("A resposta da API contém um histórico inválido.");
                }
                return toDeviceRow(device, checks.items);
            }));

            if (generation !== requestGeneration) {
                return;
            }
            const groups = groupDevicesByCidr(rows, networks);
            renderDeviceGroups(
                deviceGroups,
                emptyState,
                groups,
                hasRole("ADMIN"),
                startEditingDevice,
                async (deviceId, deviceName) => {
                    if (!window.confirm(
                            `Excluir o dispositivo "${deviceName}"? O histórico será preservado.`
                        )) {
                        return;
                    }
                    try {
                        await request(`/api/devices/${encodeURIComponent(deviceId)}`, {
                            method: "DELETE"
                        });
                        await loadPage(0);
                    } catch (error) {
                        if (error instanceof ApiError && error.status === 401) {
                            return;
                        }
                        message.textContent =
                            "Não foi possível excluir o dispositivo. Tente novamente.";
                    }
                }
            );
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

    function showDiscoveryCandidates(candidates) {
        discoveryCandidatesList.replaceChildren();
        for (const candidate of candidates) {
            const item = document.createElement("li");
            const button = document.createElement("button");
            button.type = "button";
            button.className = "secondary-button";
            button.dataset.discoveryHost = candidate.host;
            button.dataset.discoveryMac = candidate.macAddress;
            button.textContent = candidate.macAddress
                ? `Usar IP ${candidate.host} / MAC ${candidate.macAddress}`
                : `Usar IP ${candidate.host} no cadastro manual`;
            item.append(button);
            discoveryCandidatesList.append(item);
        }
        discoveryCandidatesList.hidden = candidates.length === 0;
    }

    refreshButton.addEventListener("click", () => loadPage(currentPage));
    previousButton.addEventListener("click", () => loadPage(currentPage - 1));
    nextButton.addEventListener("click", () => {
        if (nextPage !== null) {
            loadPage(nextPage);
        }
    });
    addDeviceButton.addEventListener("click", () => {
        editingDeviceId = null;
        createForm.reset();
        updateCheckFields();
        setFormMode(false);
        createForm.hidden = false;
        deviceFormMessage.textContent = "";
        deviceFormMessage.classList.remove("success-message");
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
    discoveryCandidatesList.addEventListener("click", event => {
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
        const macAddress = button.dataset.discoveryMac ?? "";
        selectDiscoveryCandidate(
            host,
            deviceHostInput,
            createForm,
            requiredElement("#device-mac", HTMLTextAreaElement),
            macAddress
        );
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
            const candidates = discoveryCandidates(result);
            showDiscoveryCandidates(candidates);
            discoveryMessage.textContent = candidates.length === 0
                ? "Nenhum IP respondeu à sonda de alcance nessa rede."
                : `${candidates.length} ${candidates.length === 1 ? "IP respondeu" : "IPs responderam"}. `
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
        editingDeviceId = null;
        createForm.reset();
        updateCheckFields();
        setFormMode(false);
        deviceFormMessage.textContent = "";
        deviceFormMessage.classList.remove("success-message");
        createForm.hidden = true;
    });
    createForm.addEventListener("submit", async event => {
        event.preventDefault();
        deviceFormMessage.textContent = "";
        deviceFormMessage.classList.remove("success-message");
        const wasEditing = editingDeviceId !== null;
        isCreating = true;
        updateControls();

        try {
            await request(
                wasEditing
                    ? `/api/devices/${encodeURIComponent(editingDeviceId)}`
                    : "/api/devices",
                {
                    method: wasEditing ? "PUT" : "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify(
                        toDeviceCreatePayload(new FormData(createForm))
                    )
                }
            );
            if (wasEditing) {
                editingDeviceId = null;
                createForm.reset();
                setFormMode(false);
                updateCheckFields();
                createForm.hidden = true;
                await loadPage(0);
                if (message.textContent === "") {
                    message.textContent = "Dispositivo atualizado com sucesso.";
                }
            } else {
                createForm.reset();
                updateCheckFields();
                deviceFormMessage.classList.add("success-message");
                deviceFormMessage.textContent =
                    "Dispositivo cadastrado com sucesso.";
                await loadPage(0);
            }
        } catch (error) {
            if (error instanceof ApiError && error.status === 401) {
                return;
            }
            deviceFormMessage.textContent = wasEditing
                ? deviceUpdateErrorMessage(error)
                : deviceCreationErrorMessage(error);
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
        editingDeviceId = null;
        isDiscovering = false;
        discoveryStatusLoading = false;
        isDiscoveryConfigured = false;
        message.textContent = "";
        pageLabel.textContent = "";
        deviceGroups.replaceChildren();
        emptyState.textContent = "";
        emptyState.hidden = true;
        createForm.reset();
        setFormMode(false);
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
