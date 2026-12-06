import assert from "node:assert/strict";
import { test } from "node:test";

import {
    deviceCreationErrorMessage,
    discoveryCandidateHosts,
    discoveryErrorMessage,
    discoveryNetworks,
    defaultDiscoveryNetwork,
    recentChecksPeriod,
    selectDiscoveryCandidate,
    toDeviceCreatePayload,
    toDeviceRow
} from "../../main/resources/static/js/devices.js";
import { ApiError } from "../../main/resources/static/js/api.js";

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
            { success: true, latencyMs: 18 },
            { success: false, latencyMs: 40 }
        ]
    );

    assert.deepEqual(row, {
        name: "Roteador central",
        type: "ROUTER",
        status: "Sucesso",
        latency: "18 ms"
    });
});

test("labels devices without recent checks", () => {
    const row = toDeviceRow(
        { name: "Servidor novo", type: "SERVER" },
        []
    );

    assert.equal(row.status, "sem verificações recentes");
    assert.equal(row.latency, "—");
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
        type: "ROUTER",
        checkType: "TCP",
        port: 443,
        httpPath: null,
        expectedStatus: null,
        intervalSeconds: 60,
        timeoutMs: 3000
    });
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
