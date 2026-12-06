let accessToken;

export class ApiError extends Error {
    constructor(status) {
        super("A solicitação à API não foi concluída.");
        this.status = status;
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
}

export function logout() {
    accessToken = undefined;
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
        throw new ApiError(response.status);
    }
    if (response.status === 204) {
        return undefined;
    }
    return response.json();
}
