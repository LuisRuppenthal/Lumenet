export function renderDevices(table, tableBody, emptyState, devices) {
    tableBody.replaceChildren();

    if (devices.length === 0) {
        table.hidden = true;
        emptyState.textContent = "Nenhum dispositivo cadastrado.";
        emptyState.hidden = false;
        return;
    }

    emptyState.textContent = "";
    emptyState.hidden = true;
    table.hidden = false;

    for (const device of devices) {
        const row = document.createElement("tr");
        for (const value of [
            device.name,
            device.type,
            device.status,
            device.latency
        ]) {
            const cell = document.createElement("td");
            cell.textContent = value;
            row.append(cell);
        }
        tableBody.append(row);
    }
}

export function renderIncidents(table, tableBody, emptyState, incidents) {
    tableBody.replaceChildren();

    if (incidents.length === 0) {
        table.hidden = true;
        emptyState.textContent = "Nenhum incidente nesta situação.";
        emptyState.hidden = false;
        return;
    }

    emptyState.textContent = "";
    emptyState.hidden = true;
    table.hidden = false;

    for (const incident of incidents) {
        const row = document.createElement("tr");
        for (const value of [
            incident.device,
            incident.openedAt,
            incident.closedAt
        ]) {
            const cell = document.createElement("td");
            cell.textContent = value;
            row.append(cell);
        }
        tableBody.append(row);
    }
}
