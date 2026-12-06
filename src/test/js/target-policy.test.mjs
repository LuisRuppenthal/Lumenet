import assert from "node:assert/strict";
import { test } from "node:test";

import { ApiError } from "../../main/resources/static/js/api.js";
import {
    confirmCidrAddition,
    confirmCidrRemoval,
    previewAllowedCidr,
    targetPolicyErrorMessage,
    toTargetCidrRow,
    toTargetPolicyAuditRow
} from "../../main/resources/static/js/target-policy.js";

test("previews normalized IPv4 and IPv6 networks and their address counts", () => {
    assert.deepEqual(previewAllowedCidr("192.0.2.15/24"), {
        cidr: "192.0.2.0/24",
        addressCount: 256
    });
    assert.deepEqual(previewAllowedCidr("2001:db8:4::beef/120"), {
        cidr: "2001:db8:4:0:0:0:0:be00/120",
        addressCount: 256
    });
    assert.deepEqual(previewAllowedCidr("::ffff:192.0.2.1/128"), {
        cidr: "0:0:0:0:0:ffff:c000:201/128",
        addressCount: 1
    });
});

test("rejects malformed or oversized CIDRs before offering confirmation", () => {
    assert.throws(
        () => previewAllowedCidr("example.com/24"),
        /CIDR IPv4 ou IPv6 literal/
    );
    assert.throws(
        () => previewAllowedCidr("192.0.2.0/23"),
        /mais de 256 endereços/
    );
    assert.throws(
        () => previewAllowedCidr("2001:db8::/1200"),
        /CIDR IPv4 ou IPv6 literal/
    );
});

test("requires explicit addition confirmation and submits the normalized CIDR", async () => {
    const submitted = [];
    let confirmation = "";

    const cancelled = await confirmCidrAddition(
        "192.0.2.15/24",
        message => {
            confirmation = message;
            return false;
        },
        async cidr => submitted.push(cidr)
    );
    assert.equal(cancelled, false);
    assert.deepEqual(submitted, []);
    assert.match(confirmation, /192\.0\.2\.0\/24/);
    assert.match(confirmation, /256 endereço/);

    const added = await confirmCidrAddition(
        "192.0.2.15/24",
        () => true,
        async cidr => submitted.push(cidr)
    );
    assert.equal(added, true);
    assert.deepEqual(submitted, ["192.0.2.0/24"]);
});

test("requires removal confirmation and describes the verification impact", async () => {
    let removed = 0;
    let confirmation = "";
    const cancelled = await confirmCidrRemoval(
        "192.0.2.0/24",
        message => {
            confirmation = message;
            return false;
        },
        async () => {
            removed += 1;
        }
    );
    assert.equal(cancelled, false);
    assert.equal(removed, 0);
    assert.match(confirmation, /podem deixar de ser verificados/);

    const deleted = await confirmCidrRemoval(
        "192.0.2.0/24",
        () => true,
        async () => {
            removed += 1;
        }
    );
    assert.equal(deleted, true);
    assert.equal(removed, 1);
});

test("retains API validation details and maps authorization errors", () => {
    assert.equal(
        targetPolicyErrorMessage(new ApiError(400, "O CIDR inclui endereços bloqueados")),
        "O CIDR inclui endereços bloqueados"
    );
    assert.equal(
        targetPolicyErrorMessage(new ApiError(409, "O CIDR já está cadastrado")),
        "O CIDR já está cadastrado"
    );
    assert.match(
        targetPolicyErrorMessage(new ApiError(403, "Forbidden")),
        /não tem permissão/
    );
    assert.match(targetPolicyErrorMessage(new Error("network")), /Tente novamente/);
});

test("validates CIDR and audit responses from the API", () => {
    assert.deepEqual(
        toTargetCidrRow({
            id: "cidr-1",
            cidr: "192.0.2.15/24",
            actor: "admin"
        }),
        {
            id: "cidr-1",
            cidr: "192.0.2.0/24",
            addressCount: 256,
            actor: "admin"
        }
    );
    assert.throws(
        () => toTargetCidrRow({ id: "cidr-2", cidr: "invalid", actor: "admin" }),
        /CIDR IPv4 ou IPv6 literal/
    );
    assert.deepEqual(
        toTargetPolicyAuditRow({
            cidr: "192.0.2.0/24",
            action: "ADD",
            actor: "admin",
            changedAtUtc: "2026-12-06T14:00:00Z"
        }),
        {
            cidr: "192.0.2.0/24",
            action: "ADD",
            actor: "admin",
            changedAtUtc: "2026-12-06T14:00:00Z"
        }
    );
});
