import { ApiError, login, logout } from "./api.js";
import {
    initializeDevicesPage,
    resetDevicesPage
} from "./devices.js";
import {
    initializeIncidentsPage,
    resetIncidentsPage
} from "./incidents.js";
import {
    initializeDashboardPage,
    resetDashboardPage
} from "./dashboard.js";

const loginPanel = document.querySelector("#login-panel");
const form = document.querySelector("#login-form");
const usernameInput = document.querySelector("#username");
const passwordInput = document.querySelector("#password");
const message = document.querySelector("#login-message");
const loginButton = document.querySelector("#login-button");
const authenticatedPanel = document.querySelector("#authenticated-panel");
const logoutButton = document.querySelector("#logout-button");
const devicesView = document.querySelector("#devices-view");
const incidentsView = document.querySelector("#incidents-view");
const dashboardView = document.querySelector("#dashboard-view");
const devicesNavigation = document.querySelector("#devices-nav-button");
const incidentsNavigation = document.querySelector("#incidents-nav-button");
const dashboardNavigation = document.querySelector("#dashboard-nav-button");

if (!(loginPanel instanceof HTMLElement)
        || !(form instanceof HTMLFormElement)
        || !(usernameInput instanceof HTMLInputElement)
        || !(passwordInput instanceof HTMLInputElement)
        || !(message instanceof HTMLElement)
        || !(loginButton instanceof HTMLButtonElement)
        || !(authenticatedPanel instanceof HTMLElement)
        || !(logoutButton instanceof HTMLButtonElement)
        || !(devicesView instanceof HTMLElement)
        || !(incidentsView instanceof HTMLElement)
        || !(dashboardView instanceof HTMLElement)
        || !(devicesNavigation instanceof HTMLButtonElement)
        || !(incidentsNavigation instanceof HTMLButtonElement)
        || !(dashboardNavigation instanceof HTMLButtonElement)) {
    throw new Error("A página de login está incompleta.");
}

function showView(view) {
    const showDevices = view === "devices";
    const showIncidents = view === "incidents";
    devicesView.hidden = !showDevices;
    incidentsView.hidden = !showIncidents;
    dashboardView.hidden = showDevices || showIncidents;
    devicesNavigation.setAttribute("aria-pressed", String(showDevices));
    incidentsNavigation.setAttribute("aria-pressed", String(showIncidents));
    dashboardNavigation.setAttribute(
        "aria-pressed",
        String(!showDevices && !showIncidents)
    );

    if (showDevices) {
        initializeDevicesPage();
    } else if (showIncidents) {
        initializeIncidentsPage();
    } else {
        initializeDashboardPage();
    }
}

devicesNavigation.addEventListener("click", () => showView("devices"));
incidentsNavigation.addEventListener("click", () => showView("incidents"));
dashboardNavigation.addEventListener("click", () => showView("dashboard"));

form.addEventListener("submit", async event => {
    event.preventDefault();
    message.textContent = "";
    loginButton.disabled = true;

    try {
        await login(usernameInput.value.trim(), passwordInput.value);
        passwordInput.value = "";
        loginPanel.hidden = true;
        authenticatedPanel.hidden = false;
        message.textContent = "";
        showView("devices");
    } catch (error) {
        if (error instanceof ApiError && error.status === 401) {
            message.textContent = "Usuário ou senha inválidos.";
        } else if (error instanceof ApiError && error.status === 429) {
            message.textContent = "Muitas tentativas de login. Tente novamente em 15 minutos.";
        } else {
            message.textContent = "Não foi possível realizar o login. Tente novamente.";
        }
    } finally {
        loginButton.disabled = false;
    }
});

logoutButton.addEventListener("click", () => {
    logout();
    resetDevicesPage();
    resetIncidentsPage();
    resetDashboardPage();
    authenticatedPanel.hidden = true;
    loginPanel.hidden = false;
    message.textContent = "";
    usernameInput.focus();
});

window.addEventListener("auth-expired", () => {
    resetDevicesPage();
    resetIncidentsPage();
    resetDashboardPage();
    authenticatedPanel.hidden = true;
    loginPanel.hidden = false;
    passwordInput.value = "";
    message.textContent = "Sua sessão expirou. Entre novamente.";
    usernameInput.focus();
});
