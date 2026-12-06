import assert from "node:assert/strict";
import { test } from "node:test";

import {
    ApiError,
    hasRole,
    login,
    logout,
    request
} from "../../main/resources/static/js/api.js";

test("preserves the API validation detail in request errors", async context => {
    context.mock.method(globalThis, "fetch", async () => new Response(
        JSON.stringify({
            title: "Dados inválidos",
            detail: "A janela deve estar entre 1 e 60 minutos",
            fieldErrors: {
                host: ["O endereço não está na lista de CIDRs permitidos"]
            }
        }),
        {
            status: 400,
            headers: { "Content-Type": "application/problem+json" }
        }
    ));

    await assert.rejects(
        request("/api/incidents/incident-1/logs?window=61"),
        error => error instanceof ApiError
            && error.status === 400
            && error.message === "A janela deve estar entre 1 e 60 minutos"
            && error.problem.fieldErrors.host[0]
                === "O endereço não está na lista de CIDRs permitidos"
    );
});

test("keeps the access token in memory and clears it on logout", async context => {
    const requests = [];
    logout();
    context.mock.method(globalThis, "fetch", async (path, options = {}) => {
        requests.push({
            path,
            authorization: new Headers(options.headers).get("Authorization")
        });
        return new Response(JSON.stringify({ accessToken: "synthetic-token" }), {
            headers: { "Content-Type": "application/json" }
        });
    });

    try {
        await login("synthetic-user", "synthetic-password");
        await request("/api/devices");
        logout();
        await request("/api/incidents");

        assert.deepEqual(requests, [
            { path: "/api/auth/login", authorization: null },
            { path: "/api/devices", authorization: "Bearer synthetic-token" },
            { path: "/api/incidents", authorization: null }
        ]);
    } finally {
        logout();
    }
});

test("exposes the token role for presentation and clears it on logout", async context => {
    const token = `header.${Buffer.from(JSON.stringify({ role: "ADMIN" }))
        .toString("base64url")}.signature`;
    context.mock.method(globalThis, "fetch", async () => new Response(
        JSON.stringify({ accessToken: token }),
        { headers: { "Content-Type": "application/json" } }
    ));

    logout();
    await login("synthetic-admin", "synthetic-password");
    assert.equal(hasRole("ADMIN"), true);
    assert.equal(hasRole("READER"), false);

    logout();
    assert.equal(hasRole("ADMIN"), false);
});
