import assert from "node:assert/strict";
import { test } from "node:test";

import {
    dashboardMetricPath,
    defaultDashboardPeriod,
    isPagedResponse,
    selectedDashboardPeriod,
    toAvailabilityRow,
    toIncidentDenialRow,
    toUnstableRow
} from "../../main/resources/static/js/dashboard.js";

test("defaults the dashboard to the 24 hours ending at the current time", () => {
    const period = defaultDashboardPeriod(new Date("2026-12-06T14:00:00.000Z"));

    assert.deepEqual(
        selectedDashboardPeriod(period.from, period.to),
        {
            from: "2026-12-05T14:00:00.000Z",
            to: "2026-12-06T14:00:00.000Z"
        }
    );
});

test("converts a chosen local date-time range to the API's ISO timestamps", () => {
    const period = selectedDashboardPeriod(
        "2026-12-05T14:00",
        "2026-12-06T14:00"
    );

    assert.equal(new Date(period.to).getTime() - new Date(period.from).getTime(),
        24 * 60 * 60 * 1000);
});

test("rejects an empty or reversed dashboard period", () => {
    assert.throws(
        () => selectedDashboardPeriod("", "2026-12-06T14:00"),
        /período válido/
    );
    assert.throws(
        () => selectedDashboardPeriod(
            "2026-12-06T14:00",
            "2026-12-05T14:00"
        ),
        /período válido/
    );
});

test("builds API paths for selected periods and paged incident denials", () => {
    const period = {
        from: "2026-12-05T14:00:00.000Z",
        to: "2026-12-06T14:00:00.000Z"
    };

    assert.match(
        dashboardMetricPath("uptime", period),
        /^\/api\/dashboard\/uptime\?from=.*&to=/
    );
    assert.match(
        dashboardMetricPath("incident-denials", period, 2),
        /^\/api\/dashboard\/incident-denials\?from=.*&to=.*&page=2&size=100$/
    );
    assert.throws(
        () => dashboardMetricPath("unknown", period),
        /desconhecida/
    );
});

test("shows null availability as sem dados and formats numeric metrics", () => {
    assert.deepEqual(
        toAvailabilityRow({
            deviceId: "device-1",
            deviceName: "Roteador central",
            availabilityPercent: null
        }),
        { deviceName: "Roteador central", availability: "sem dados" }
    );
    assert.equal(
        toAvailabilityRow({
            deviceName: "Servidor",
            availabilityPercent: 99.5
        }).availability,
        "99,5%"
    );
    assert.deepEqual(
        toUnstableRow({ deviceName: "Servidor", incidentCount: 3 }),
        { deviceName: "Servidor", incidentCount: "3" }
    );
    assert.deepEqual(
        toIncidentDenialRow({
            deviceName: "Roteador",
            openedAtUtc: "2026-12-06T14:45:00Z",
            denialCount: 8
        }),
        {
            deviceName: "Roteador",
            openedAt: "2026-12-06 14:45:00.000Z",
            denialCount: "8"
        }
    );
});

test("rejects invalid metric values and accepts valid paged responses", () => {
    assert.throws(
        () => toAvailabilityRow({
            deviceName: "Servidor",
            availabilityPercent: 101
        }),
        /disponibilidade inválida/
    );
    assert.throws(
        () => toUnstableRow({ deviceName: "Servidor", incidentCount: -1 }),
        /instabilidade inválida/
    );
    assert.throws(
        () => toIncidentDenialRow({
            deviceName: "Roteador",
            openedAtUtc: "invalid",
            denialCount: 1
        }),
        /negação de incidente inválida/
    );
    assert.equal(
        isPagedResponse({ items: [], total: 0, nextPage: null }),
        true
    );
    assert.equal(isPagedResponse({ items: [], total: 0 }), true);
    assert.equal(
        isPagedResponse({ items: [], total: 0, nextPage: -1 }),
        false
    );
});
