import assert from "node:assert/strict";
import { test } from "node:test";

import {
    ApiError,
    login,
    logout,
    request
} from "../../main/resources/static/js/api.js";

test("preserves the API validation detail in request errors", async context => {
    context.mock.method(globalThis, "fetch", async () => new Response(
        JSON.stringify({
            title: "Dados inválidos",
            detail: "A janela deve estar entre 1 e 60 minutos"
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
