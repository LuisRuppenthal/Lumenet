import assert from "node:assert/strict";
import { test } from "node:test";

import {
    incidentLogsPath,
    isPagedResponse,
    toIncidentLogRow,
    toIncidentRow
} from "../../main/resources/static/js/incidents.js";
import { renderIncidentLogs } from "../../main/resources/static/js/render.js";

test("formats open incident with device name and opening time", () => {
    const row = toIncidentRow(
        {
            id: "incident-1",
            deviceId: "device-1",
            openedAtUtc: "2026-12-06T14:45:00.000Z",
            closedAtUtc: null,
            status: "OPEN"
        },
        { name: "Roteador central" }
    );

    assert.deepEqual(row, {
        id: "incident-1",
        device: "Roteador central",
        openedAt: "2026-12-06 14:45:00.000Z",
        closedAt: "Em aberto"
    });
});

test("formats the opening and closing times of a closed incident", () => {
    const row = toIncidentRow(
        {
            id: "incident-2",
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
                id: "incident-1",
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
                id: "incident-1",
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

test("formats log fields without interpreting markup as HTML", () => {
    const row = toIncidentLogRow({
        eventTimeUtc: "2026-12-06T14:45:00Z",
        sourceHost: "<img src=x onerror=alert(1)>",
        action: "DENY",
        srcIp: "<script>alert(1)</script>",
        dstIp: "198.51.100.10",
        dstPort: null,
        protocol: "TCP"
    });

    assert.deepEqual(row, {
        eventTime: "2026-12-06 14:45:00.000Z",
        sourceHost: "<img src=x onerror=alert(1)>",
        action: "DENY",
        srcIp: "<script>alert(1)</script>",
        dstIp: "198.51.100.10",
        dstPort: "—",
        protocol: "TCP"
    });
});

test("rejects malformed log fields and builds paged requests for chosen windows", () => {
    assert.throws(
        () => toIncidentLogRow({
            eventTimeUtc: "not-a-date",
            sourceHost: "router",
            action: "EXEC",
            srcIp: "192.0.2.1",
            dstIp: "198.51.100.1",
            dstPort: 443,
            protocol: "TCP"
        }),
        /log inválido/
    );
    assert.equal(
        incidentLogsPath("incident/1", "5", 2),
        "/api/incidents/incident%2F1/logs?window=5&page=2&size=20"
    );
    assert.equal(
        incidentLogsPath("incident-1", "61", 0),
        "/api/incidents/incident-1/logs?window=61&page=0&size=20"
    );
});

test("accepts paginated responses with a null or omitted next page", () => {
    assert.equal(isPagedResponse({ items: [], total: 0, nextPage: null }), true);
    assert.equal(isPagedResponse({ items: [], total: 0 }), true);
    assert.equal(isPagedResponse({ items: [], total: -1, nextPage: null }), false);
    assert.equal(isPagedResponse({ items: [], total: 1, nextPage: -1 }), false);
});

test("explains an empty incident log result", () => {
    const table = {};
    const tableBody = { replaceChildren() {} };
    const emptyState = {};

    renderIncidentLogs(table, tableBody, emptyState, []);

    assert.equal(table.hidden, true);
    assert.equal(emptyState.hidden, false);
    assert.match(emptyState.textContent, /não geram logs automaticamente/);
    assert.match(emptyState.textContent, /enviados à API por um administrador/);
});
