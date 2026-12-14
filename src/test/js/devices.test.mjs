import assert from "node:assert/strict";
import { test } from "node:test";

import {
    deviceCreationErrorMessage,
    discoveryCandidateHosts,
    discoveryErrorMessage,
    discoveryNetworks,
    defaultDiscoveryNetwork,
    initializeDevicesPage,
    recentChecksPeriod,
    selectDiscoveryCandidate,
    toDeviceCreatePayload,
    toDeviceRow
} from "../../main/resources/static/js/devices.js";
import { ApiError, login, logout } from "../../main/resources/static/js/api.js";
import { renderDeviceGroups } from "../../main/resources/static/js/render.js";

test("uses exactly the 24 hours ending at the request time", () => {
    const now = new Date("2026-12-06T14:00:00.000Z");

    assert.deepEqual(recentChecksPeriod(now), {
        from: "2026-12-05T14:00:00.000Z",
        to: "2026-12-06T14:00:00.000Z"
    });
});

test("shows the most recent check and its latency", () => {
    const row = toDeviceRow(
        { name: "Roteador central", type: "ROUTER" },
        [
            { result: "CONFIRMED_SUCCESS", connectivity: "SUCCESS", reasonDescription: "Identidade confirmada", latencyStatus: "DARK_GREEN", latencyStatusDescription: "Identidade confirmada", latencyMs: 18 },
            { result: "CONFIRMED_FAILURE", connectivity: "FAILURE", reasonDescription: "Falha", latencyStatus: "RED", latencyStatusDescription: "Falha", latencyMs: 40 }
        ]
    );

    assert.equal(row.name, "Roteador central");
    assert.equal(row.type, "Roteador");
    assert.equal(row.status, "Sucesso");
    assert.equal(row.latencyStatus, "DARK_GREEN");
    assert.equal(row.statusText, "Verde-escuro: Identidade confirmada");
    assert.equal(row.latency, "18 ms");
});

test("does not display indeterminate or legacy connectivity as a success", () => {
    const row = toDeviceRow(
        { name: "Servidor", type: "SERVER" },
        [{
            result: "INDETERMINATE",
            connectivity: "SUCCESS",
            reasonDescription: "Evidência atual de identidade indisponível",
            latencyStatus: "GRAY",
            latencyStatusDescription: "Evidência atual de identidade indisponível",
            latencyMs: 18
        }]
    );
    assert.equal(row.status, "Indeterminado: Evidência atual de identidade indisponível");
    assert.equal(row.statusText, "Cinza: Evidência atual de identidade indisponível");
    assert.throws(
        () => toDeviceRow(
            { name: "Servidor", type: "SERVER" },
            [{ success: true, latencyMs: 18 }]
        ),
        /verificação inválida/
    );
});
test("labels devices without recent checks", () => {
    const row = toDeviceRow(
        { name: "Servidor novo", type: "SERVER" },
        []
    );

    assert.equal(row.status, "sem verificações recentes");
    assert.equal(row.latencyStatus, "GRAY");
    assert.equal(row.latency, "—");
});

test("renders the status dot with accessible text and the result separately", () => {
    class Element {
        constructor() { this.children = []; this.attributes = {}; }
        append(...children) { this.children.push(...children); }
        replaceChildren() { this.children = []; }
        setAttribute(name, value) { this.attributes[name] = value; }
    }
    const previousDocument = globalThis.document;
    globalThis.document = { createElement: () => new Element() };
    try {
        const container = new Element();
        const row = toDeviceRow({ name: "Servidor", type: "SERVER" }, []);
        renderDeviceGroups(container, new Element(), [{ cidr: "Rede", devices: [row] }], false);
        const table = container.children[0].children[1].children[0];
        const cells = table.children[1].children[0].children;
        assert.equal(cells[4].children[0].className, "latency-dot latency-dot-GRAY");
        assert.equal(cells[4].children[0].attributes["aria-hidden"], "true");
        assert.equal(cells[4].children[1].textContent, "Cinza: sem verificações recentes");
        assert.equal(cells[5].textContent, "sem verificações recentes");
        assert.equal(cells[6].textContent, "—");
    } finally {
        globalThis.document = previousDocument;
    }
});

test("includes configured thresholds in the device payload", () => {
    const values = new Map([
        ["name", "Servidor"], ["host", "192.0.2.1"], ["type", "SERVER"],
        ["checkType", "TCP"], ["port", "443"], ["intervalSeconds", "60"],
        ["timeoutMs", "1000"], ["latencyDarkGreen", "10"], ["latencyGreen", "30"],
        ["latencyYellow", "60"], ["latencyOrange", "120"]
    ]);
    assert.deepEqual(toDeviceCreatePayload(values).latencyThresholds, {
        darkGreen: 10, green: 30, yellow: 60, orange: 120
    });
});

test("does not present a latency when policy prevented the check", () => {
    const row = toDeviceRow(
        { name: "Servidor", type: "SERVER" },
        [{
            result: "INDETERMINATE",
            connectivity: "NOT_CHECKED",
            reasonDescription: "O alvo não pôde ser verificado",
            latencyStatus: "GRAY",
            latencyStatusDescription: "O alvo não pôde ser verificado",
            latencyMs: 0
        }]
    );
    assert.equal(row.latency, "—");
});

test("shows every registered interface MAC in the device row", () => {
    const row = toDeviceRow(
        {
            name: "Workstation",
            type: "COMPUTER",
            macAddress: "AA:BB:CC:DD:EE:01",
            macAddresses: ["AA:BB:CC:DD:EE:01", "11:22:33:44:55:66"]
        },
        []
    );

    assert.equal(row.macAddress, "AA:BB:CC:DD:EE:01, 11:22:33:44:55:66");
});

test("rejects malformed device and check data", () => {
    assert.throws(() => toDeviceRow(null, []), /dispositivo inválido/);
    assert.throws(
        () => toDeviceRow(
            { name: "Roteador", type: "ROUTER" },
            [{ success: true, latencyMs: Number.NaN }]
        ),
        /verificação inválida/
    );
});

test("sends null HTTP-only fields for a TCP device", () => {
    const values = new Map([
        ["name", " Core router "],
        ["host", " 192.0.2.10 "],
        ["macAddresses", ""],
        ["type", "ROUTER"],
        ["checkType", "TCP"],
        ["port", "443"],
        ["httpPath", ""],
        ["expectedStatus", ""],
        ["intervalSeconds", "60"],
        ["timeoutMs", "3000"]
    ]);

    assert.deepEqual(toDeviceCreatePayload(values), {
        name: "Core router",
        host: "192.0.2.10",
        macAddress: null,
        macAddresses: [],
        type: "ROUTER",
        checkType: "TCP",
        port: 443,
        httpPath: null,
        expectedStatus: null,
        intervalSeconds: 60,
        timeoutMs: 3000
    });
});

test("sends multiple interface MAC addresses while preserving the legacy primary field", () => {
    const values = new Map([
        ["name", "Workstation"],
        ["host", "192.0.2.10"],
        ["macAddresses", "AA:BB:CC:DD:EE:01\n11:22:33:44:55:66"],
        ["type", "COMPUTER"],
        ["checkType", "TCP"],
        ["port", "443"],
        ["httpPath", ""],
        ["expectedStatus", ""],
        ["intervalSeconds", "60"],
        ["timeoutMs", "3000"]
    ]);

    const payload = toDeviceCreatePayload(values);

    assert.equal(payload.macAddress, "AA:BB:CC:DD:EE:01");
    assert.deepEqual(payload.macAddresses, [
        "AA:BB:CC:DD:EE:01",
        "11:22:33:44:55:66"
    ]);
});

test("includes HTTP path and optional expected status for an HTTP device", () => {
    const values = new Map([
        ["name", "Public site"],
        ["host", "192.0.2.20"],
        ["type", "SITE"],
        ["checkType", "HTTP"],
        ["port", "443"],
        ["httpPath", "/health"],
        ["expectedStatus", ""],
        ["intervalSeconds", "30"],
        ["timeoutMs", "1000"]
    ]);

    const payload = toDeviceCreatePayload(values);

    assert.equal(payload.httpPath, "/health");
    assert.equal(payload.expectedStatus, null);
});

test("shows validation and allowed-network reasons without discarding the form", () => {
    const error = new ApiError(400, "Um ou mais campos do dispositivo são inválidos", {
        fieldErrors: {
            host: ["O endereço não está na lista de CIDRs permitidos"],
            name: ["O nome não pode estar vazio"]
        }
    });

    assert.equal(
        deviceCreationErrorMessage(error),
        "O endereço não está na lista de CIDRs permitidos. O nome não pode estar vazio"
    );
});

test("shows the API conflict message for a duplicate device name", () => {
    const error = new ApiError(409, "Já existe um dispositivo com esse nome");

    assert.equal(
        deviceCreationErrorMessage(error),
        "Já existe um dispositivo com esse nome"
    );
});

test("validates candidate responses and selects a candidate for manual registration", () => {
    const hosts = discoveryCandidateHosts({
        candidates: [{ host: "192.0.2.10" }, { host: "192.0.2.11" }]
    });
    const hostInput = { value: "" };
    const createForm = { hidden: true };

    selectDiscoveryCandidate(hosts[1], hostInput, createForm);

    assert.equal(hostInput.value, "192.0.2.11");
    assert.equal(createForm.hidden, false);
    assert.throws(
        () => discoveryCandidateHosts({ candidates: [{ host: 10 }] }),
        /candidato inválido/
    );
});

test("loads authorized discovery networks and only defaults a single network", () => {
    const networks = discoveryNetworks({
        items: [{ cidr: "192.168.20.0/24" }],
        total: 1,
        nextPage: null
    });

    assert.deepEqual(networks, ["192.168.20.0/24"]);
    assert.equal(defaultDiscoveryNetwork(networks), "192.168.20.0/24");
    assert.equal(defaultDiscoveryNetwork([]), "");
    assert.equal(
        defaultDiscoveryNetwork(["192.168.20.0/24", "10.0.0.0/24"]),
        ""
    );
    assert.throws(
        () => discoveryNetworks({ items: [{ cidr: 12 }], total: 1, nextPage: null }),
        /redes autorizadas inválidas/
    );
});

test("shows the API reason when discovery is rejected", () => {
    const error = new ApiError(
        400,
        "A rede informada não está integralmente contida em um CIDR autorizado"
    );

    assert.equal(
        discoveryErrorMessage(error),
        "A rede informada não está integralmente contida em um CIDR autorizado"
    );
});

test("renders discovery results and selects a candidate for registration", async context => {
    class ElementStub {
        constructor() {
            this.children = [];
            this.listeners = {};
            this.dataset = {};
            this.classList = { add() {}, remove() {} };
            this.value = "";
        }
        addEventListener(name, listener) { this.listeners[name] = listener; }
        replaceChildren() { this.children = []; }
        append(child) { this.children.push(child); }
        focus() {}
        closest() { return this; }
    }

    const elements = new Map();
    const document = {
        querySelector(selector) {
            if (!elements.has(selector)) {
                elements.set(selector, new ElementStub());
            }
            return elements.get(selector);
        },
        createElement() { return new ElementStub(); }
    };
    const globals = [
        "Element", "HTMLElement", "HTMLButtonElement", "HTMLFormElement",
        "HTMLInputElement", "HTMLSelectElement", "HTMLTextAreaElement",
        "HTMLUListElement"
    ];
    const previousGlobals = new Map(
        [...globals, "document"].map(name => [name, globalThis[name]])
    );
    context.after(() => {
        for (const [name, value] of previousGlobals) {
            if (value === undefined) {
                delete globalThis[name];
            } else {
                globalThis[name] = value;
            }
        }
    });
    for (const name of globals) {
        globalThis[name] = ElementStub;
    }
    globalThis.document = document;
    const token = `header.${Buffer.from(JSON.stringify({ role: "ADMIN" }))
        .toString("base64url")}.signature`;
    let candidates = [{ host: "192.0.2.10", macAddress: "AA:BB:CC:DD:EE:FF" }];
    context.mock.method(globalThis, "fetch", async path => {
        let body;
        if (path === "/api/auth/login") {
            body = { accessToken: token };
        } else if (path === "/api/devices/discovery/status") {
            body = { configured: true };
        } else if (path.startsWith("/api/admin/target-cidrs")) {
            body = { items: [{ cidr: "192.0.2.0/24" }], total: 1, nextPage: null };
        } else if (path.startsWith("/api/devices?")) {
            body = { items: [], total: 0, nextPage: null };
        } else if (path === "/api/devices/discovery") {
            body = { candidates };
        } else {
            throw new Error(`Unexpected request: ${path}`);
        }
        return new Response(JSON.stringify(body));
    });

    try {
        await login("admin", "test");
        initializeDevicesPage();
        await new Promise(resolve => setImmediate(resolve));
        const form = elements.get("#device-discovery-form");
        const list = elements.get("#device-discovery-candidates");
        const message = elements.get("#device-discovery-message");
        await form.listeners.submit({ preventDefault() {} });

        assert.match(message.textContent, /^1 IP respondeu/);
        assert.equal(list.hidden, false);
        const button = list.children[0].children[0];
        assert.match(button.textContent, /192\.0\.2\.10/);
        list.listeners.click({ target: button });
        assert.equal(elements.get("#device-host").value, "192.0.2.10");
        assert.equal(elements.get("#device-mac").value, "AA:BB:CC:DD:EE:FF");
        assert.equal(elements.get("#device-create-form").hidden, false);

        candidates = [];
        await form.listeners.submit({ preventDefault() {} });
        assert.equal(list.hidden, true);
        assert.match(message.textContent, /Nenhum IP respondeu/);
    } finally {
        logout();
    }
});
