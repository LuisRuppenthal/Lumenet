# Histórico de verificações: contrato v2

`GET /api/v2/devices/{deviceId}/checks?from=&to=&page=&size=` exige o mesmo
token e usa a mesma paginação do histórico anterior. Cada item contém:

- `connectivity`: `SUCCESS`, `FAILURE`, `NOT_CHECKED` ou `UNKNOWN`.
- `identity`: `CONFIRMED`, `MISMATCH` ou `UNKNOWN`.
- `result`: `CONFIRMED_SUCCESS`, `CONFIRMED_FAILURE` ou `INDETERMINATE`.
- `reason` e `reasonDescription`: código estável e explicação em português.
- `latencyMs` e `errorMessage`: medição e erro do protocolo, se disponíveis.
- `evidence`: MAC, IP, identificador da verificação, instante, idade medida
  pelo servidor, validade na avaliação, origem e interface; nulo quando não
  há evidência vinculada.
- `legacySuccess`: resultado booleano original apenas para dados anteriores;
  nesses dados `connectivity` é `UNKNOWN`, `identity` é `UNKNOWN`, `result` é
    `INDETERMINATE` e `reason` é `LEGACY`.

A migração zera a sequência de falhas anteriores sem fechar incidentes abertos.

O histórico anterior, `/api/devices/{deviceId}/checks`, passa a retornar
`success: null` para resultados indeterminados, inclusive anteriores. Clientes
que exigem booleano precisam ser atualizados junto com o servidor para consumir
a v2; a interface incluída usa a v2. A métrica histórica existente continua
usando o resultado original e não é disponibilidade confirmada.

Até existir coleta local confiável ligada à mesma verificação e ao mesmo IP, o
cache ARP sem idade comprovável não confirma identidade. As verificações atuais
são, portanto, indeterminadas e não abrem nem fecham incidentes. A recuperação
automática de Host está suspensa; a consulta e a edição manual continuam
disponíveis. O vínculo e a coleta do agente serão tratados nas tarefas futuras.
