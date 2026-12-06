import { ApiError, hasRole, request } from "./api.js";
import {
    renderTargetCidrs,
    renderTargetPolicyAudit
} from "./render.js";

const PAGE_SIZE = 20;

let startTargetPolicyPage;
let clearTargetPolicyPage;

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

    const groups = [
        ...left,
        ...Array(missingGroups).fill("0"),
        ...right
    ];
    let address = 0n;
    for (const group of groups) {
        address = (address << 16n) | BigInt(`0x${group}`);
    }
    return address;
}

function normalizedAddress(address, bits) {
    if (bits === 32) {
        return [24n, 16n, 8n, 0n]
            .map(shift => Number((address >> shift) & 0xffn))
            .join(".");
    }
    return Array.from({ length: 8 }, (_, index) =>
        ((address >> BigInt((7 - index) * 16)) & 0xffffn).toString(16)
    ).join(":");
}

export function previewAllowedCidr(value) {
    if (typeof value !== "string") {
        throw new Error("Informe um CIDR IPv4 ou IPv6 literal válido.");
    }
    const parts = value.trim().split("/");
    if (parts.length !== 2 || parts[0].trim() === ""
            || !/^[0-9]+$/.test(parts[1].trim())) {
        throw new Error("Informe um CIDR IPv4 ou IPv6 literal válido.");
    }

    const addressText = parts[0].trim();
    const ipv4 = !addressText.includes(":");
    const bits = ipv4 ? 32 : 128;
    const address = ipv4 ? parseIpv4(addressText) : parseIpv6(addressText);
    const prefix = Number(parts[1].trim());
    if (address === null || !Number.isInteger(prefix)
            || prefix < 0 || prefix > bits) {
        throw new Error("Informe um CIDR IPv4 ou IPv6 literal válido.");
    }

    const hostBits = bits - prefix;
    if (hostBits > 8) {
        throw new Error("O CIDR não pode conter mais de 256 endereços.");
    }

    const network = (address >> BigInt(hostBits)) << BigInt(hostBits);
    return {
        cidr: `${normalizedAddress(network, bits)}/${prefix}`,
        addressCount: 2 ** hostBits
    };
}

export async function confirmCidrAddition(value, confirmAction, addAction) {
    const preview = previewAllowedCidr(value);
    if (!confirmAction(
        `Adicionar ${preview.cidr}, com ${preview.addressCount} endereço(s), `
            + "à lista de redes autorizadas?"
    )) {
        return false;
    }
    await addAction(preview.cidr);
    return true;
}

export async function confirmCidrRemoval(cidr, confirmAction, removeAction) {
    if (!confirmAction(
        `Remover ${cidr} da lista de redes autorizadas? `
            + "Dispositivos fora das redes restantes podem deixar de ser verificados."
    )) {
        return false;
    }
    await removeAction();
    return true;
}

export function targetPolicyErrorMessage(error) {
    if (!(error instanceof ApiError)) {
        return "Não foi possível concluir a operação de CIDR. Tente novamente.";
    }
    if (error.status === 403) {
        return "Seu perfil não tem permissão para administrar CIDRs.";
    }
    return error.message || "Não foi possível concluir a operação de CIDR.";
}

export function toTargetCidrRow(cidr) {
    if (cidr === null
            || typeof cidr !== "object"
            || typeof cidr.id !== "string"
            || typeof cidr.cidr !== "string"
            || typeof cidr.actor !== "string") {
        throw new Error("A resposta da API contém um CIDR inválido.");
    }
    return {
        id: cidr.id,
        ...previewAllowedCidr(cidr.cidr),
        actor: cidr.actor
    };
}

export function toTargetPolicyAuditRow(audit) {
    if (audit === null
            || typeof audit !== "object"
            || typeof audit.cidr !== "string"
            || typeof audit.action !== "string"
            || !["ADD", "REMOVE", "BOOTSTRAP"].includes(audit.action)
            || typeof audit.actor !== "string"
            || typeof audit.changedAtUtc !== "string"
            || !Number.isFinite(Date.parse(audit.changedAtUtc))) {
        throw new Error("A resposta da API contém um evento de auditoria inválido.");
    }
    return {
        cidr: audit.cidr,
        action: audit.action,
        actor: audit.actor,
        changedAtUtc: audit.changedAtUtc
    };
}

function isPagedResponse(response) {
    return response !== null
        && typeof response === "object"
        && Array.isArray(response.items)
        && Number.isSafeInteger(response.total)
        && response.total >= 0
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

export function initializeTargetPolicyPage() {
    const navigationButton = requiredElement(
        "#target-policy-nav-button",
        HTMLButtonElement
    );
    navigationButton.hidden = !hasRole("ADMIN");
    if (!hasRole("ADMIN")) {
        return;
    }
    if (startTargetPolicyPage !== undefined) {
        void startTargetPolicyPage();
        return;
    }

    const refreshButton = requiredElement(
        "#refresh-target-policy-button",
        HTMLButtonElement
    );
    const form = requiredElement("#target-cidr-form", HTMLFormElement);
    const cidrInput = requiredElement("#target-cidr-input", HTMLInputElement);
    const preview = requiredElement("#target-cidr-preview", HTMLElement);
    const formMessage = requiredElement(
        "#target-cidr-form-message",
        HTMLElement
    );
    const submitButton = requiredElement(
        "#submit-target-cidr-button",
        HTMLButtonElement
    );
    const cidrsMessage = requiredElement("#target-cidrs-message", HTMLElement);
    const cidrsTable = requiredElement("#target-cidrs-table", HTMLTableElement);
    const cidrsBody = requiredElement(
        "#target-cidrs-table-body",
        HTMLTableSectionElement
    );
    const cidrsEmpty = requiredElement("#target-cidrs-empty", HTMLElement);
    const cidrsPageLabel = requiredElement(
        "#target-cidrs-page-label",
        HTMLElement
    );
    const previousCidrsButton = requiredElement(
        "#previous-target-cidrs-page",
        HTMLButtonElement
    );
    const nextCidrsButton = requiredElement(
        "#next-target-cidrs-page",
        HTMLButtonElement
    );
    const auditMessage = requiredElement("#target-audit-message", HTMLElement);
    const auditTable = requiredElement("#target-audit-table", HTMLTableElement);
    const auditBody = requiredElement(
        "#target-audit-table-body",
        HTMLTableSectionElement
    );
    const auditEmpty = requiredElement("#target-audit-empty", HTMLElement);
    const auditPageLabel = requiredElement(
        "#target-audit-page-label",
        HTMLElement
    );
    const previousAuditButton = requiredElement(
        "#previous-target-audit-page",
        HTMLButtonElement
    );
    const nextAuditButton = requiredElement(
        "#next-target-audit-page",
        HTMLButtonElement
    );

    let cidrsPage = 0;
    let cidrsNextPage = null;
    let auditPage = 0;
    let auditNextPage = null;
    let isLoading = false;
    let isAdding = false;
    let generation = 0;

    function updateControls() {
        refreshButton.disabled = isLoading || isAdding;
        cidrInput.disabled = isAdding;
        submitButton.disabled = isLoading || isAdding;
        previousCidrsButton.disabled = isLoading || cidrsPage === 0;
        nextCidrsButton.disabled = isLoading || cidrsNextPage === null;
        previousAuditButton.disabled = isLoading || auditPage === 0;
        nextAuditButton.disabled = isLoading || auditNextPage === null;
        for (const button of cidrsBody.querySelectorAll("button")) {
            button.disabled = isLoading || isAdding;
        }
    }

    async function loadCidrs(page, requestGeneration) {
        const result = await request(
            `/api/admin/target-cidrs?page=${page}&size=${PAGE_SIZE}`
        );
        if (requestGeneration !== generation) {
            return;
        }
        if (!isPagedResponse(result)) {
            throw new Error("A resposta da API contém uma página de CIDRs inválida.");
        }
        const rows = result.items.map(toTargetCidrRow);
        renderTargetCidrs(cidrsTable, cidrsBody, cidrsEmpty, rows);
        cidrsPage = page;
        cidrsNextPage = result.nextPage;
        cidrsPageLabel.textContent = result.total === 0
            ? "Nenhum CIDR autorizado"
            : `Página ${page + 1} · ${result.total} CIDRs`;
        cidrsMessage.textContent = "";
    }

    async function loadAudit(page, requestGeneration) {
        const result = await request(
            `/api/admin/target-cidrs/audit?page=${page}&size=${PAGE_SIZE}`
        );
        if (requestGeneration !== generation) {
            return;
        }
        if (!isPagedResponse(result)) {
            throw new Error("A resposta da API contém uma página de auditoria inválida.");
        }
        const rows = result.items.map(toTargetPolicyAuditRow);
        renderTargetPolicyAudit(auditTable, auditBody, auditEmpty, rows);
        auditPage = page;
        auditNextPage = result.nextPage;
        auditPageLabel.textContent = result.total === 0
            ? "Nenhuma alteração"
            : `Página ${page + 1} · ${result.total} alterações`;
        auditMessage.textContent = "";
    }

    async function loadPage(cidrsRequestedPage = cidrsPage, auditRequestedPage = auditPage) {
        if (isLoading) {
            return;
        }
        const requestGeneration = ++generation;
        isLoading = true;
        cidrsMessage.textContent = "Carregando CIDRs...";
        auditMessage.textContent = "Carregando auditoria...";
        updateControls();

        const results = await Promise.allSettled([
            loadCidrs(cidrsRequestedPage, requestGeneration),
            loadAudit(auditRequestedPage, requestGeneration)
        ]);
        if (requestGeneration !== generation) {
            return;
        }
        for (const [index, result] of results.entries()) {
            if (result.status === "rejected") {
                if (result.reason instanceof ApiError
                        && result.reason.status === 401) {
                    continue;
                }
                const message = targetPolicyErrorMessage(result.reason);
                if (index === 0) {
                    cidrsMessage.textContent = message;
                } else {
                    auditMessage.textContent = message;
                }
            }
        }
        isLoading = false;
        updateControls();
    }

    function updatePreview() {
        if (cidrInput.value.trim() === "") {
            preview.textContent = "";
            formMessage.textContent = "";
            return;
        }
        try {
            const result = previewAllowedCidr(cidrInput.value);
            preview.textContent =
                `Prévia: ${result.cidr} · ${result.addressCount} endereço(s).`;
            formMessage.textContent = "";
        } catch (error) {
            preview.textContent = "";
            formMessage.textContent = error.message;
        }
    }

    refreshButton.addEventListener("click", () => {
        void loadPage();
    });
    previousCidrsButton.addEventListener("click", () => {
        if (cidrsPage > 0) {
            void loadPage(cidrsPage - 1, auditPage);
        }
    });
    nextCidrsButton.addEventListener("click", () => {
        if (cidrsNextPage !== null) {
            void loadPage(cidrsNextPage, auditPage);
        }
    });
    previousAuditButton.addEventListener("click", () => {
        if (auditPage > 0) {
            void loadPage(cidrsPage, auditPage - 1);
        }
    });
    nextAuditButton.addEventListener("click", () => {
        if (auditNextPage !== null) {
            void loadPage(cidrsPage, auditNextPage);
        }
    });
    cidrInput.addEventListener("input", updatePreview);
    cidrsBody.addEventListener("click", async event => {
        const target = event.target;
        const button = target instanceof Element
            ? target.closest("button[data-remove-cidr-id]")
            : null;
        if (!(button instanceof HTMLButtonElement)
                || typeof button.dataset.removeCidrId !== "string") {
            return;
        }
        const cidr = button.closest("tr")?.querySelector("td")?.textContent;
        if (typeof cidr !== "string") {
            throw new Error("Não foi possível identificar o CIDR selecionado.");
        }
        isAdding = true;
        cidrsMessage.textContent = "";
        updateControls();
        try {
            const removed = await confirmCidrRemoval(
                cidr,
                message => window.confirm(message),
                () => request(
                    `/api/admin/target-cidrs/${encodeURIComponent(button.dataset.removeCidrId)}`,
                    { method: "DELETE" }
                )
            );
            if (removed) {
                await loadPage(0, 0);
            }
        } catch (error) {
            if (!(error instanceof ApiError && error.status === 401)) {
                cidrsMessage.textContent = targetPolicyErrorMessage(error);
            }
        } finally {
            isAdding = false;
            updateControls();
        }
    });
    form.addEventListener("submit", async event => {
        event.preventDefault();
        formMessage.textContent = "";
        isAdding = true;
        updateControls();
        try {
            const added = await confirmCidrAddition(
                cidrInput.value,
                message => window.confirm(message),
                cidr => request("/api/admin/target-cidrs", {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify({ cidr })
                })
            );
            if (!added) {
                return;
            }
            cidrInput.value = "";
            preview.textContent = "";
            await loadPage(0, 0);
        } catch (error) {
            if (!(error instanceof ApiError && error.status === 401)) {
                formMessage.textContent = targetPolicyErrorMessage(error);
            }
        } finally {
            isAdding = false;
            updateControls();
        }
    });

    startTargetPolicyPage = () => loadPage(0, 0);
    clearTargetPolicyPage = () => {
        generation += 1;
        cidrsPage = 0;
        cidrsNextPage = null;
        auditPage = 0;
        auditNextPage = null;
        isLoading = false;
        isAdding = false;
        cidrsMessage.textContent = "";
        auditMessage.textContent = "";
        formMessage.textContent = "";
        cidrInput.value = "";
        preview.textContent = "";
        cidrsPageLabel.textContent = "";
        auditPageLabel.textContent = "";
        cidrsBody.replaceChildren();
        auditBody.replaceChildren();
        cidrsTable.hidden = true;
        auditTable.hidden = true;
        cidrsEmpty.textContent = "";
        cidrsEmpty.hidden = true;
        auditEmpty.textContent = "";
        auditEmpty.hidden = true;
        updateControls();
    };

    void startTargetPolicyPage();
}

export function resetTargetPolicyPage() {
    if (clearTargetPolicyPage !== undefined) {
        clearTargetPolicyPage();
    }
}
