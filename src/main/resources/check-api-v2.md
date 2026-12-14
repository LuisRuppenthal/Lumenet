# Histórico de verificações: contrato v2

`GET /api/v2/devices/{deviceId}/checks?from=&to=&page=&size=` exige o mesmo
token e usa a mesma paginação do histórico anterior. Cada item contém:

- `connectivity`: `SUCCESS`, `FAILURE`, `NOT_CHECKED` ou `UNKNOWN`.
- `identity`: `CONFIRMED`, `MISMATCH` ou `UNKNOWN`.
- `result`: `CONFIRMED_SUCCESS`, `CONFIRMED_FAILURE` ou `INDETERMINATE`.
- `reason` e `reasonDescription`: código estável e explicação em português.
- `latencyMs` e `errorMessage`: medição e erro do protocolo, se disponíveis.
- `latencyStatus`: `DARK_GREEN`, `GREEN`, `YELLOW`, `ORANGE`, `RED` ou
  `GRAY`, calculado pelo servidor com os limites atuais do dispositivo.
  Resultados antigos, indeterminados ou sem identidade confirmada são cinza.
- `latencyStatusDescription`: motivo do status, inclusive ausência de
  verificação recente ou de latência disponível.
- `evidence`: MAC, IP, identificador da verificação, instante, idade medida
  pelo servidor, validade na avaliação, origem e interface; nulo quando não
  há evidência vinculada.
- `legacySuccess`: resultado booleano original apenas para dados anteriores;
  nesses dados `connectivity` é `UNKNOWN`, `identity` é `UNKNOWN`, `result` é
    `INDETERMINATE` e `reason` é `LEGACY`.

O cadastro e a edição de dispositivos aceitam `latencyThresholds` com quatro
inteiros positivos e estritamente crescentes: `darkGreen`, `green`, `yellow`
e `orange`. O padrão é 20, 50, 100 e 200 ms. Ao omitir o campo na edição,
os limites existentes são preservados. Os limites expressam somente o tempo
do protocolo configurado, não a qualidade geral da conexão.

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
