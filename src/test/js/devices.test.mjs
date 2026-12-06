import assert from "node:assert/strict";
import { test } from "node:test";

import {
    recentChecksPeriod,
    toDeviceRow
} from "../../main/resources/static/js/devices.js";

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
