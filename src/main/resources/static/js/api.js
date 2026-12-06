let accessToken;
let accessRole;

export class ApiError extends Error {
    constructor(
        status,
        message = "A solicitação à API não foi concluída.",
        problem = null
    ) {
        super(message);
        this.status = status;
        this.problem = problem;
    }
}

function roleFromToken(token) {
    const parts = token.split(".");
    if (parts.length !== 3) {
        return undefined;
    }

    const base64 = parts[1].replace(/-/g, "+").replace(/_/g, "/");
    const paddedBase64 = base64.padEnd(Math.ceil(base64.length / 4) * 4, "=");
    try {
        const claims = JSON.parse(atob(paddedBase64));
        return claims !== null
                && typeof claims === "object"
                && typeof claims.role === "string"
            ? claims.role
            : undefined;
    } catch (error) {
        if (error instanceof SyntaxError || error.name === "InvalidCharacterError") {
            return undefined;
        }
        throw error;
    }
}

export async function login(username, password) {
    let response;
    try {
        response = await fetch("/api/auth/login", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ username, password })
        });
    } catch (error) {
        if (error instanceof TypeError) {
            throw new ApiError(0);
        }
        throw error;
    }

    if (!response.ok) {
        throw new ApiError(response.status);
    }

    const result = await response.json();
    if (result === null
            || typeof result !== "object"
            || typeof result.accessToken !== "string"
            || result.accessToken.length === 0) {
        throw new ApiError(0);
    }

    accessToken = result.accessToken;
    accessRole = roleFromToken(result.accessToken);
}

export function hasRole(role) {
    return accessRole === role;
}

export function logout() {
    accessToken = undefined;
    accessRole = undefined;
}

export async function request(path, options = {}) {
    const headers = new Headers(options.headers);
    if (accessToken !== undefined) {
        headers.set("Authorization", `Bearer ${accessToken}`);
    }

    let response;
    try {
        response = await fetch(path, { ...options, headers });
    } catch (error) {
        if (error instanceof TypeError) {
            throw new ApiError(0);
        }
        throw error;
    }

    if (response.status === 401) {
        logout();
        window.dispatchEvent(new Event("auth-expired"));
    }
    if (!response.ok) {
        let problem = null;
        let message = "A solicitação à API não foi concluída.";
        try {
            const body = await response.json();
            if (body !== null && typeof body === "object" && !Array.isArray(body)) {
                problem = body;
            }
            if (problem !== null
                    && typeof problem.detail === "string"
                    && problem.detail.length > 0) {
                message = problem.detail;
            }
        } catch (error) {
            if (!(error instanceof SyntaxError)) {
                throw error;
            }
        }
        throw new ApiError(response.status, message, problem);
    }
    if (response.status === 204) {
        return undefined;
    }
    return response.json();
}
