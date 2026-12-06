import { ApiError, login, logout } from "./api.js";

const form = document.querySelector("#login-form");
const usernameInput = document.querySelector("#username");
const passwordInput = document.querySelector("#password");
const message = document.querySelector("#login-message");
const loginButton = document.querySelector("#login-button");
const authenticatedPanel = document.querySelector("#authenticated-panel");
const logoutButton = document.querySelector("#logout-button");

if (!(form instanceof HTMLFormElement)
        || !(usernameInput instanceof HTMLInputElement)
        || !(passwordInput instanceof HTMLInputElement)
        || !(message instanceof HTMLElement)
        || !(loginButton instanceof HTMLButtonElement)
        || !(authenticatedPanel instanceof HTMLElement)
        || !(logoutButton instanceof HTMLButtonElement)) {
    throw new Error("A página de login está incompleta.");
}

form.addEventListener("submit", async event => {
    event.preventDefault();
    message.textContent = "";
    loginButton.disabled = true;

    try {
        await login(usernameInput.value.trim(), passwordInput.value);
        passwordInput.value = "";
        form.hidden = true;
        authenticatedPanel.hidden = false;
        message.textContent = "";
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
    authenticatedPanel.hidden = true;
    form.hidden = false;
    message.textContent = "";
    usernameInput.focus();
});

window.addEventListener("auth-expired", () => {
    authenticatedPanel.hidden = true;
    form.hidden = false;
    passwordInput.value = "";
    message.textContent = "Sua sessão expirou. Entre novamente.";
    usernameInput.focus();
});
