import assert from "node:assert/strict";
import { test } from "node:test";

import {
    isPagedResponse,
    toIncidentRow
} from "../../main/resources/static/js/incidents.js";

test("formats open incident with device name and opening time", () => {
    const row = toIncidentRow(
        {
            deviceId: "device-1",
            openedAtUtc: "2026-12-06T14:45:00.000Z",
            closedAtUtc: null,
            status: "OPEN"
        },
        { name: "Roteador central" }
    );

    assert.deepEqual(row, {
        device: "Roteador central",
        openedAt: "2026-12-06 14:45:00.000Z",
        closedAt: "Em aberto"
    });
});

test("formats the opening and closing times of a closed incident", () => {
    const row = toIncidentRow(
        {
            deviceId: "device-2",
            openedAtUtc: "2026-12-06T10:00:00Z",
            closedAtUtc: "2026-12-06T10:05:00Z",
            status: "CLOSED"
        },
        { name: "Servidor de aplicação" }
    );

    assert.equal(row.openedAt, "2026-12-06 10:00:00.000Z");
    assert.equal(row.closedAt, "2026-12-06 10:05:00.000Z");
});

test("rejects malformed incident and device data", () => {
    assert.throws(
        () => toIncidentRow(
            {
                deviceId: "device-1",
                openedAtUtc: "not-a-date",
                closedAtUtc: null,
                status: "OPEN"
            },
            { name: "Roteador" }
        ),
        /incidente inválido/
    );
    assert.throws(
        () => toIncidentRow(
            {
                deviceId: "device-1",
                openedAtUtc: "2026-12-06T10:00:00Z",
                closedAtUtc: null,
                status: "OPEN"
            },
            { name: 7 }
        ),
        /dispositivo inválido/
    );
});

test("accepts paginated responses with a null or omitted next page", () => {
    assert.equal(isPagedResponse({ items: [], total: 0, nextPage: null }), true);
    assert.equal(isPagedResponse({ items: [], total: 0 }), true);
    assert.equal(isPagedResponse({ items: [], total: -1, nextPage: null }), false);
    assert.equal(isPagedResponse({ items: [], total: 1, nextPage: -1 }), false);
});
