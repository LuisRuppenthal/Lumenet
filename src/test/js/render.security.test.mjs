import assert from "node:assert/strict";
import { test } from "node:test";

import {
    renderDevices,
    renderIncidentLogs,
    renderTargetCidrs,
    renderTargetPolicyAudit
} from "../../main/resources/static/js/render.js";

class ElementStub {
    constructor() {
        this.children = [];
        this.dataset = {};
        this.hidden = false;
        this.textContent = "";
    }

    append(...children) {
        this.children.push(...children);
    }

    replaceChildren(...children) {
        this.children = children;
    }
}

function withDocument(callback) {
    const previousDocument = globalThis.document;
    globalThis.document = {
        createElement: () => new ElementStub()
    };

    try {
        callback();
    } finally {
        if (previousDocument === undefined) {
            delete globalThis.document;
        } else {
            globalThis.document = previousDocument;
        }
    }
}

test("renders a hostile device name as text", () => {
    withDocument(() => {
        const table = new ElementStub();
        const tableBody = new ElementStub();
        const emptyState = new ElementStub();
        const hostileName = "<img src=x onerror=alert(1)>";

        renderDevices(table, tableBody, emptyState, [{
            name: hostileName,
            type: "ROUTER",
            status: "Sucesso",
            latency: "12 ms"
        }]);

        assert.equal(tableBody.children[0].children[0].textContent, hostileName);
    });
});

test("renders a hostile log source as text", () => {
    withDocument(() => {
        const table = new ElementStub();
        const tableBody = new ElementStub();
        const emptyState = new ElementStub();
        const hostileSource = "<script>alert(1)</script>";

        renderIncidentLogs(table, tableBody, emptyState, [{
            eventTime: "2026-12-06 14:45:00.000Z",
            sourceHost: hostileSource,
            action: "DENY",
            srcIp: "192.0.2.10",
            dstIp: "198.51.100.10",
            dstPort: "443",
            protocol: "TCP"
        }]);

        assert.equal(tableBody.children[0].children[1].textContent, hostileSource);
    });
});

test("renders CIDR and audit data from the API as text", () => {
    withDocument(() => {
        const cidrTable = new ElementStub();
        const cidrBody = new ElementStub();
        const cidrEmpty = new ElementStub();
        const hostileValue = "<img src=x onerror=alert(1)>";

        renderTargetCidrs(cidrTable, cidrBody, cidrEmpty, [{
            id: "cidr-1",
            cidr: hostileValue,
            addressCount: "256",
            actor: "admin"
        }]);
        assert.equal(cidrBody.children[0].children[0].textContent, hostileValue);

        const auditTable = new ElementStub();
        const auditBody = new ElementStub();
        const auditEmpty = new ElementStub();
        renderTargetPolicyAudit(auditTable, auditBody, auditEmpty, [{
            changedAtUtc: "2026-12-06T14:00:00Z",
            cidr: hostileValue,
            action: "ADD",
            actor: hostileValue
        }]);
        assert.equal(auditBody.children[0].children[1].textContent, hostileValue);
        assert.equal(auditBody.children[0].children[3].textContent, hostileValue);
    });
});
