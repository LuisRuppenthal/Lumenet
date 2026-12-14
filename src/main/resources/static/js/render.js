export function renderDeviceGroups(
    container,
    emptyState,
    groups,
    canManage,
    onEdit,
    onDelete
) {
    container.replaceChildren();

    if (groups.length === 0) {
        emptyState.textContent = "Nenhum dispositivo cadastrado.";
        emptyState.hidden = false;
        return;
    }

    emptyState.textContent = "";
    emptyState.hidden = true;

    for (const group of groups) {
        const details = document.createElement("details");
        details.className = "device-cidr-group";
        details.open = true;

        const summary = document.createElement("summary");
        summary.textContent = `${group.cidr} · ${group.devices.length} dispositivo(s)`;
        details.append(summary);

        const wrapper = document.createElement("div");
        wrapper.className = "table-wrapper";
        const table = document.createElement("table");
        const head = document.createElement("thead");
        const headerRow = document.createElement("tr");
        for (const heading of [
            "Nome",
            "Tipo",
            "IP",
            "MAC",
            "Status",
            "Última verificação",
            "Latência",
            ...(canManage ? ["Ações"] : [])
        ]) {
            const cell = document.createElement("th");
            cell.scope = "col";
            cell.textContent = heading;
            headerRow.append(cell);
        }
        head.append(headerRow);
        const body = document.createElement("tbody");

        for (const device of group.devices) {
            const row = document.createElement("tr");
            for (const value of [
                device.name,
                device.type,
                device.host,
                device.macAddress
            ]) {
                const cell = document.createElement("td");
                cell.textContent = value;
                row.append(cell);
            }
            const statusCell = document.createElement("td");
            const dot = document.createElement("span");
            dot.className = `latency-dot latency-dot-${device.latencyStatus}`;
            dot.setAttribute("aria-hidden", "true");
            const statusText = document.createElement("span");
            statusText.textContent = device.statusText;
            statusCell.append(dot, statusText);
            row.append(statusCell);
            for (const value of [device.status, device.latency]) {
                const cell = document.createElement("td");
                cell.textContent = value;
                row.append(cell);
            }
            if (canManage) {
                const actionCell = document.createElement("td");
                actionCell.className = "device-row-actions";
                const editButton = document.createElement("button");
                editButton.type = "button";
                editButton.className = "secondary-button";
                editButton.textContent = "Editar";
                editButton.addEventListener("click", () => onEdit(device));
                actionCell.append(editButton);
                const deleteButton = document.createElement("button");
                deleteButton.type = "button";
                deleteButton.className = "secondary-button";
                deleteButton.dataset.action = "delete-device";
                deleteButton.dataset.deviceId = device.id;
                deleteButton.dataset.deviceName = device.name;
                deleteButton.textContent = "Excluir";
                deleteButton.addEventListener("click", () => {
                    void onDelete(device.id, device.name);
                });
                actionCell.append(deleteButton);
                row.append(actionCell);
            }
            body.append(row);
        }

        if (group.devices.length === 0) {
            const row = document.createElement("tr");
            const cell = document.createElement("td");
            cell.colSpan = canManage ? 8 : 7;
            cell.textContent = "Nenhum dispositivo neste CIDR.";
            row.append(cell);
            body.append(row);
        }

        table.append(head, body);
        wrapper.append(table);
        details.append(wrapper);
        container.append(details);
    }
}

export function renderGroupedMetric(
    container,
    emptyState,
    rows,
    columns,
    label
) {
    container.replaceChildren();

    if (rows.length === 0) {
        emptyState.textContent = `Nenhum resultado para ${label}.`;
        emptyState.hidden = false;
        return;
    }

    emptyState.textContent = "";
    emptyState.hidden = true;
    const groups = new Map();
    for (const row of rows) {
        const cidr = typeof row.cidr === "string" && row.cidr !== ""
            ? row.cidr
            : "Outros / CIDR não identificado";
        if (!groups.has(cidr)) {
            groups.set(cidr, []);
        }
        groups.get(cidr).push(row);
    }

    for (const [cidr, groupRows] of groups) {
        const details = document.createElement("details");
        details.className = "device-cidr-group";
        details.open = true;
        const summary = document.createElement("summary");
        summary.textContent = `${cidr} · ${groupRows.length} registro(s)`;
        details.append(summary);

        const wrapper = document.createElement("div");
        wrapper.className = "table-wrapper";
        const table = document.createElement("table");
        const head = document.createElement("thead");
        const headerRow = document.createElement("tr");
        for (const heading of columns.map(column => column.label)) {
            const cell = document.createElement("th");
            cell.scope = "col";
            cell.textContent = heading;
            headerRow.append(cell);
        }
        head.append(headerRow);
        const body = document.createElement("tbody");
        for (const rowData of groupRows) {
            const row = document.createElement("tr");
            for (const column of columns) {
                const cell = document.createElement("td");
                cell.textContent = rowData[column.key];
                row.append(cell);
            }
            body.append(row);
        }
        table.append(head, body);
        wrapper.append(table);
        details.append(wrapper);
        container.append(details);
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
        const logsCell = document.createElement("td");
        const logsButton = document.createElement("button");
        logsButton.className = "secondary-button";
        logsButton.type = "button";
        logsButton.dataset.action = "toggle-incident-logs";
        logsButton.dataset.incidentId = incident.id;
        logsButton.setAttribute("aria-expanded", "false");
        logsButton.textContent = "Ver logs";
        logsCell.append(logsButton);
        row.append(logsCell);
        tableBody.append(row);

        const detailsRow = document.createElement("tr");
        detailsRow.hidden = true;
        const detailsCell = document.createElement("td");
        detailsCell.colSpan = 4;
        const section = document.createElement("section");
        section.dataset.incidentLogs = "";
        section.dataset.incidentId = incident.id;

        const controls = document.createElement("div");
        controls.className = "incident-log-controls";
        const windowLabel = document.createElement("label");
        windowLabel.textContent = "Janela (minutos)";
        const windowInput = document.createElement("input");
        windowInput.type = "number";
        windowInput.min = "1";
        windowInput.max = "60";
        windowInput.step = "1";
        windowInput.value = "5";
        windowInput.dataset.logsWindow = "";
        windowLabel.append(windowInput);
        const loadButton = document.createElement("button");
        loadButton.className = "secondary-button";
        loadButton.type = "button";
        loadButton.dataset.action = "load-incident-logs";
        loadButton.textContent = "Carregar logs";
        controls.append(windowLabel, loadButton);
        section.append(controls);

        const message = document.createElement("p");
        message.className = "message";
        message.setAttribute("role", "status");
        message.setAttribute("aria-live", "polite");
        message.dataset.logsMessage = "";
        section.append(message);

        const logsTableWrapper = document.createElement("div");
        logsTableWrapper.className = "table-wrapper";
        const logsTable = document.createElement("table");
        logsTable.hidden = true;
        logsTable.dataset.logsTable = "";
        const logsHead = document.createElement("thead");
        const logsHeaderRow = document.createElement("tr");
        for (const heading of [
            "Data/hora (UTC)",
            "Origem",
            "Ação",
            "IP de origem",
            "IP de destino",
            "Porta",
            "Protocolo"
        ]) {
            const cell = document.createElement("th");
            cell.scope = "col";
            cell.textContent = heading;
            logsHeaderRow.append(cell);
        }
        logsHead.append(logsHeaderRow);
        const logsBody = document.createElement("tbody");
        logsBody.dataset.logsTableBody = "";
        logsTable.append(logsHead, logsBody);
        logsTableWrapper.append(logsTable);

        const logsEmpty = document.createElement("p");
        logsEmpty.className = "empty-state";
        logsEmpty.hidden = true;
        logsEmpty.dataset.logsEmpty = "";
        logsTableWrapper.append(logsEmpty);
        section.append(logsTableWrapper);

        const pagination = document.createElement("nav");
        pagination.className = "pagination";
        pagination.setAttribute("aria-label", "Paginação dos logs do incidente");
        const previousButton = document.createElement("button");
        previousButton.className = "secondary-button";
        previousButton.type = "button";
        previousButton.dataset.action = "previous-incident-logs";
        previousButton.textContent = "Anterior";
        previousButton.disabled = true;
        const pageLabel = document.createElement("span");
        pageLabel.dataset.logsPageLabel = "";
        pageLabel.setAttribute("aria-live", "polite");
        const nextButton = document.createElement("button");
        nextButton.className = "secondary-button";
        nextButton.type = "button";
        nextButton.dataset.action = "next-incident-logs";
        nextButton.textContent = "Próxima";
        nextButton.disabled = true;
        pagination.append(previousButton, pageLabel, nextButton);
        section.append(pagination);

        detailsCell.append(section);
        detailsRow.append(detailsCell);
        tableBody.append(detailsRow);
    }
}

export function renderIncidentLogs(table, tableBody, emptyState, logs) {
    tableBody.replaceChildren();

    if (logs.length === 0) {
        table.hidden = true;
        emptyState.textContent = "Nenhum log encontrado nesta janela. "
            + "As verificações não geram logs automaticamente; "
            + "eles precisam ser enviados à API por um administrador.";
        emptyState.hidden = false;
        return;
    }

    emptyState.textContent = "";
    emptyState.hidden = true;
    table.hidden = false;

    for (const log of logs) {
        const row = document.createElement("tr");
        for (const value of [
            log.eventTime,
            log.sourceHost,
            log.action,
            log.srcIp,
            log.dstIp,
            log.dstPort,
            log.protocol
        ]) {
            const cell = document.createElement("td");
            cell.textContent = value;
            row.append(cell);
        }
        tableBody.append(row);
    }
}

export function renderTargetCidrs(table, tableBody, emptyState, cidrs) {
    tableBody.replaceChildren();

    if (cidrs.length === 0) {
        table.hidden = true;
        emptyState.textContent = "Nenhum CIDR autorizado.";
        emptyState.hidden = false;
        return;
    }

    emptyState.textContent = "";
    emptyState.hidden = true;
    table.hidden = false;

    for (const cidr of cidrs) {
        const row = document.createElement("tr");
        for (const value of [cidr.cidr, cidr.addressCount, cidr.actor]) {
            const cell = document.createElement("td");
            cell.textContent = value;
            row.append(cell);
        }
        const actionCell = document.createElement("td");
        const removeButton = document.createElement("button");
        removeButton.className = "secondary-button";
        removeButton.type = "button";
        removeButton.dataset.removeCidrId = cidr.id;
        removeButton.textContent = "Remover";
        actionCell.className = "target-cidr-row-actions";
        actionCell.append(removeButton);
        row.append(actionCell);
        tableBody.append(row);
    }
}

export function renderTargetPolicyAudit(table, tableBody, emptyState, audits) {
    tableBody.replaceChildren();

    if (audits.length === 0) {
        table.hidden = true;
        emptyState.textContent = "Nenhuma alteração registrada.";
        emptyState.hidden = false;
        return;
    }

    emptyState.textContent = "";
    emptyState.hidden = true;
    table.hidden = false;

    for (const audit of audits) {
        const row = document.createElement("tr");
        for (const value of [
            audit.changedAtUtc,
            audit.cidr,
            audit.action,
            audit.actor
        ]) {
            const cell = document.createElement("td");
            cell.textContent = value;
            row.append(cell);
        }
        tableBody.append(row);
    }
}

export function renderDashboardMetrics(
    availability,
    unstable,
    incidentDenials,
    elements
) {
    renderGroupedMetric(
        elements.availabilityGroups,
        elements.availabilityEmpty,
        availability,
        [
            { key: "deviceName", label: "Dispositivo" },
            { key: "availability", label: "Disponibilidade" }
        ],
        "disponibilidade"
    );
    renderGroupedMetric(
        elements.unstableGroups,
        elements.unstableEmpty,
        unstable,
        [
            { key: "deviceName", label: "Dispositivo" },
            { key: "incidentCount", label: "Incidentes" }
        ],
        "instabilidade"
    );
    renderGroupedMetric(
        elements.incidentDenialsGroups,
        elements.incidentDenialsEmpty,
        incidentDenials,
        [
            { key: "deviceName", label: "Dispositivo" },
            { key: "openedAt", label: "Abertura (UTC)" },
            { key: "denialCount", label: "Negações" }
        ],
        "negações de incidentes"
    );
}

export function renderIncidentDenials(rows, elements) {
    renderGroupedMetric(
        elements.incidentDenialsGroups,
        elements.incidentDenialsEmpty,
        rows,
        [
            { key: "deviceName", label: "Dispositivo" },
            { key: "openedAt", label: "Abertura (UTC)" },
            { key: "denialCount", label: "Negações" }
        ],
        "negações de incidentes"
    );
}
