# Plano técnico

## Contexto
Implementa a especificação do Lumenet, respeitando a constituição do projeto.

## Arquitetura
- API HTTP com Spring Boot, um pacote por recurso: device, check, incident,
  log, auth e dashboard
- Camada de aplicação com serviços donos das regras: DeviceService (RN-01,
  RN-02, RN-06, RN-07), CheckService (RN-05), IncidentService (RN-03, RN-04),
  LogService (RN-08, RN-09, RN-10) e AuthService (RN-11, RN-12, RN-14)
- Camada de dados com Spring Data JPA e um repositório por agregado
- Verificação por estratégia: interface Checker com TcpChecker e HttpChecker
- Agendador que dispara as verificações em threads virtuais, cada uma com
  tempo limite rígido
- Controller só valida entrada, chama o serviço e traduz o resultado em
  resposta
- Interface web em arquivos estáticos (HTML, CSS e JavaScript puro) em
  src/main/resources/static, servida pelo próprio Spring Boot na mesma origem
  da API: index.html, css/app.css e js/ com api.js (único ponto que conhece o
  token e chama a API), render.js (única função que insere conteúdo na página)
  e um módulo por tela: login.js, devices.js, incidents.js e dashboard.js
- A interface só consome as rotas da API; a regra de negócio continua nos
  serviços

## Decisões
- D-01: PostgreSQL como armazenamento, porque o RF-14 exige persistência entre
  reinícios e o RF-13 precisa de SQL com agregação por período
- D-02: verificações em threads virtuais com tempo limite por conexão, para
  que um dispositivo lento não atrase os demais (RF-05, RN-05)
- D-03: a contagem de falhas consecutivas fica no próprio dispositivo
  (consecutive_failures), em vez de ser recalculada pelo histórico, para
  atender o RN-03 sem consulta pesada e sobreviver a reinício
- D-04: unicidade do incidente aberto garantida por índice único parcial no
  banco (device_id onde status = OPEN), além da checagem no serviço, porque a
  checagem sozinha tem corrida (RN-04)
- D-05: política de alvos permitidos por lista de CIDRs em configuração; o
  nome do host é resolvido e o IP resultante é validado no momento da conexão,
  para evitar que um nome aponte para um endereço bloqueado (RN-02)
- D-06: parser JSON seguro, lendo cada elemento de uma lista como um objeto
  independente e validando seus campos sem interpretação como instrução
  (RF-08, RN-08, RN-09)
- D-07: senha com hash BCrypt; token JWT assinado com segredo vindo de variável
  de ambiente e expiração de 15 minutos (RN-11, RN-12)
- D-08: usuários iniciais criados na subida da aplicação a partir de
  variáveis de ambiente, porque o cadastro de usuários está fora de escopo
- D-09: índices em check_result (device_id, checked_at) e em log_event
  (event_time), porque as consultas de histórico e de janela filtram por tempo
- D-10: migrações Flyway versionadas; o banco nunca é alterado à mão
- D-11: limite de tentativas de login guardado em memória por usuário, com
  janela de 15 minutos; suficiente para uma instância (RN-14)
- D-12: padrão de mensagem de commit validado por um script de shell no hook
  commit-msg do Git (pasta .githooks, ativada com core.hooksPath) e repetido no
  pipeline, sem dependência nova; o script verifica só a forma (título, linha em
  branco, itens e Refs), porque o tempo verbal não se valida por regra simples
- D-13: interface em arquivos estáticos de HTML, CSS e JavaScript puro
  (módulos ES), sem build, sem framework e sem dependência nova, servida pelo
  Spring Boot na mesma origem da API, o que dispensa CORS (RF-16)
- D-14: token de acesso guardado apenas em uma variável de módulo, em
  memória, acessada somente por api.js; qualquer resposta 401 limpa o token e
  volta ao login; o custo é pedir novo login ao recarregar a página (RN-17,
  RN-18)
- D-15: conteúdo da API entra na página somente por textContent, por meio
  de render.js; innerHTML, outerHTML, insertAdjacentHTML, document.write e
  eval são proibidos, e um teste de integração varre os arquivos de static em
  busca desses termos e também de localStorage, sessionStorage e
  document.cookie (RN-16, RN-17)
- D-16: Content-Security-Policy e cabeçalhos configurados no Spring
  Security: default-src, script-src, style-src, img-src e connect-src
  restritos a 'self'; frame-ancestors 'none', base-uri 'none' e form-action
  'self'; X-Content-Type-Options nosniff e Referrer-Policy no-referrer; sem
  script nem estilo inline (RN-19)
- D-17: rotas dos arquivos estáticos (/, /index.html, /css/**, /js/** e o
  ícone) liberadas sem token; todo o resto continua exigindo token (RN-20)

## Modelo de dados
Device
- Id, Name (único), Host, Type, Enabled, CheckType, Port, HttpPath,
  ExpectedStatus, IntervalSeconds, TimeoutMs, ConsecutiveFailures, CreatedAtUtc

CheckResult
- Id, DeviceId, CheckedAtUtc, Success, LatencyMs, ErrorMessage

Incident
- Id, DeviceId, OpenedAtUtc, ClosedAtUtc (nulo), Status

LogEvent
- Id, ReceivedAtUtc, EventTimeUtc, SourceHost, Action, SrcIp, DstIp, DstPort,
  Protocol, RawLine

AppUser
- Id, Username (único), PasswordHash, Role

## Contratos

Formato de log aceito:
- entrada em JSON UTF-8 com uma lista de objetos no campo `lines`
- cada objeto representa um evento independente e usa os campos definidos em
  RF-08: `timestamp`, `source_device`, `action`, `source_address`,
  `destination_address`, `destination_port` e `protocol`
- `timestamp` usa uma data e hora ISO 8601 com fuso horário
- `action` aceita ALLOW, DENY ou DROP
- `protocol` aceita TCP, UDP ou ICMP

Paginação
- todas as consultas que podem devolver múltiplos registros recebem `page` e
  `size`, com tamanho padrão 100 e máximo 1000
- a resposta usa `items`, `total` e `nextPage`
- `nextPage` é o índice da próxima página ou nulo quando não houver próxima

Autenticação
- POST /api/auth/login entrada: username, password
- POST /api/auth/login saída: accessToken, expiresInSeconds; 401 se
  credenciais erradas; 429 se bloqueado pela RN-14

Dispositivos (ADMIN cadastra e descobre; LEITOR consulta)
- POST /api/devices entrada: name, host, type, checkType, port, httpPath,
  expectedStatus, intervalSeconds, timeoutMs
- POST /api/devices saída: 201 com o dispositivo e seu id; 400 com
  ProblemDetails listando campos inválidos; 409 se o nome já existe
- POST /api/devices/discovery (ADMIN) entrada: cidr; retorna candidatos sem
  persistir dispositivos, em `candidates` com o endereço `host`; 400 se a
  rede não estiver integralmente coberta pelos CIDRs permitidos ou exceder os
  limites fixos de endereços/duração, definidos e documentados na T-39; 401
  sem token e 403 para LEITOR
- GET /api/devices e GET /api/devices/{id}; GET /api/devices usa a paginação
  comum com `items`, `total` e `nextPage`
- PUT /api/devices/{id}
- DELETE /api/devices/{id} desativa, responde 204
- GET /api/devices/{id}/checks?from=&to=&page=&size= histórico paginado com
  `items`, `total` e `nextPage`

Incidentes
- GET /api/incidents?status=OPEN|CLOSED&page=&size=
- a resposta usa `items`, `total` e `nextPage`
- GET /api/incidents/{id}
- GET /api/incidents/{id}/logs?window=5&page=&size= janela em minutos,
  máximo 60; a resposta usa `items`, `total` e `nextPage`

Logs
- POST /api/logs (ADMIN) entrada: lines (lista de objetos JSON)
- POST /api/logs saída: accepted (quantidade) e rejected (lista com número da
  linha e motivo); 400 se passar de 500 linhas; 413 se passar de 256 KB
- GET /api/logs?sourceHost=&action=&dstPort=&from=&to=&page=&size=
- a resposta usa `items`, `total` e `nextPage`

Painel
- GET /api/dashboard/uptime?from=&to=; a resposta pode conter disponibilidade
  nula para um dispositivo sem verificações iniciadas no período
- GET /api/dashboard/unstable?from=&to=; conta incidentes pela abertura no
  período, ordena pela quantidade, aplica desempate pelo nome e retorna até
  cinco dispositivos
- GET /api/dashboard/incident-denials?from=&to=; a partir de cada incidente
  aberto no período, conta somente logs DENY ou DROP na janela

Interface web (arquivos públicos; dados só pela API, com token)
- GET / entrega index.html; /css/** e /js/** entregam os demais arquivos
- Login: POST /api/auth/login
- Cadastro de dispositivo (somente ADMIN): POST /api/devices com os campos
  do contrato existente; erros de validação, conflito e política de alvos são
  apresentados na tela, e a lista é recarregada após sucesso
- Descoberta opcional (somente ADMIN): POST /api/devices/discovery recebe um
  CIDR integralmente contido em uma rede permitida e dentro dos limites fixos
  de endereços e duração definidos na T-39; retorna candidatos com o endereço
  para preencher o cadastro, sem persistir dispositivos; o cadastro confirmado
  usa POST /api/devices e passa novamente pela política de alvos
- Após o login, a tela de dispositivos é aberta; cadastro manual é a ação
  principal e a descoberta é secundária, nunca iniciada automaticamente
- Dispositivos: GET /api/devices?page=&size= (tamanho de página da tela:
  20) e, para cada dispositivo da página, GET
  /api/devices/{id}/checks?from=&to=&size=1 com o período das últimas 24
  horas; o primeiro item é a verificação mais recente (RF-15)
- Incidentes: GET /api/incidents?status=OPEN e GET
  /api/incidents?status=CLOSED, com paginação
- Logs ao redor: GET /api/incidents/{id}/logs?window=&page=&size=
- Painel: GET /api/dashboard/uptime, /unstable e /incident-denials com
  from e to
- As únicas chamadas de escrita da interface são POST /api/devices e
  POST /api/devices/discovery; ambas exigem ADMIN e a API autoriza cada
  operação, limita a descoberta aos CIDRs configurados e não cadastra
  candidatos sem confirmação
  O limite de endereços e duração é fixo, definido na T-39 e documentado, sem
  execução periódica ou automática.

Erros comuns: 400 validação, 401 sem token, 403 perfil insuficiente, 404
inexistente, 409 conflito, 413 corpo grande, 429 login bloqueado

## Riscos
- Tempo: o plano de carreira reserva cerca de 1h45 por semana para o projeto,
  o que dá cerca de 9 horas até 31/12 e cerca de 40 horas até o fim. São 30
  tarefas. Se o M1 apertar, adiar T-14 e T-16 para janeiro antes de cortar
  testes
- Corrida na abertura de incidente, mitigada por D-04
- Crescimento das tabelas check_result e log_event sem política de limpeza;
  proposta de retenção de 90 dias, fora de escopo por ora
- SSRF e DNS rebinding na verificação, mitigados por D-05 e documentados no M4
- Parser de log com entrada hostil (linha gigante, caracteres de controle),
  mitigado por RN-09 e D-06
- Dados de teste: usar apenas logs sintéticos ou públicos
- Interface: a lista de dispositivos faz uma chamada por dispositivo para
  a última verificação (até 21 chamadas por página de 20); aceitável para
  demonstração, e se ficar lento a solução é uma nova decisão que acrescente
  o último resultado na resposta de dispositivos
- Interface: XSS por conteúdo de log ou nome de dispositivo, mitigado por
  D-15 e D-16 e tratado no achado SF-08
- Interface: token só em memória, então recarregar a página exige novo
  login; custo aceito para não deixar o token em armazenamento do navegador
- Interface: a descoberta é opcional; se o tempo do M6 apertar, adiar T-39
  antes de reduzir o fluxo principal de cadastro manual. Se ainda for
  necessário, cortar a tela do painel (T-36).