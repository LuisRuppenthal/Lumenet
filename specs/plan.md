# Plano técnico

## Contexto
Implementa a especificação do Lumenet, respeitando a constituição do projeto.
O conteúdo histórico deste plano descreve a base existente; a seção
**Evolução da plataforma** define as mudanças futuras e prevalece onde houver
conflito. Nenhuma etapa futura é considerada implementada por estar neste plano.

## Arquitetura
- API HTTP com Spring Boot, um pacote por recurso: device, check, incident,
  log, auth e dashboard
- Camada de aplicação com serviços donos das regras: DeviceService (RN-01,
  RN-02, RN-06, RN-07), CheckService (RN-05), IncidentService (RN-03, RN-04),
  LogService (RN-08, RN-09, RN-10), AuthService (RN-11, RN-12, RN-14) e
  TargetPolicyService (RF-18, RN-23 a RN-26)
- Camada de dados com Spring Data JPA e um repositório por agregado
- A política de alvos é lida do banco pelo serviço de política; atualizações
  são aplicadas atomicamente e invalidadas para as operações subsequentes
- Verificação por estratégia: interface Checker com TcpChecker e HttpChecker
- Agendador que dispara as verificações em threads virtuais, cada uma com
  tempo limite rígido
- Controller só valida entrada, chama o serviço e traduz o resultado em
  resposta
- Interface web em arquivos estáticos (HTML, CSS e JavaScript puro) em
  src/main/resources/static, servida pelo próprio Spring Boot na mesma origem
  da API: index.html, css/app.css e js/ com api.js (único ponto que conhece o
  token e chama a API), render.js (única função que insere conteúdo na página)
  e módulos para login, dispositivos, incidentes, painel e administração de
  CIDRs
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
- D-05: política de alvos permitidos por CIDRs persistidos no banco; o nome
  do host é resolvido e cada IP resultante é validado no momento da conexão,
  para evitar que um nome aponte para um endereço bloqueado (RN-02, RN-26)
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
- D-18: CIDRs autorizados e auditoria são agregados persistidos via Flyway; a
  lista vazia nega todos os alvos, e só o serviço de política pode alterar a
  fonte de autorização (RF-18, RN-23 a RN-26)
- D-19: na primeira inicialização com banco ainda não inicializado para a
  política, os CIDRs de `LUMENET_ALLOWED_TARGET_CIDRS` podem ser importados
  uma única vez como compatibilidade; a marca de bootstrap e a importação são
  atômicas e auditadas como SYSTEM; depois disso, o banco prevalece e a
  variável não é fallback (RN-23)
- D-20: estabilidade de endereços DHCP é responsabilidade operacional da equipe
  da rede. A documentação oferece um procedimento manual independente de
  fabricante: confirmar MAC, verificar concessões/reservas/conflitos e associar
  o MAC a um IP disponível e autorizado. Quem não administra o roteador pode
  encaminhar esses dados ao responsável sem compartilhar credenciais. Um nome
  DNS local atualizado pelo roteador é alternativa. O nome no Lumenet é somente
  um rótulo; a reserva é vinculada ao MAC. Não há integração, coleta de
  credenciais nem alteração automática de reservas ou concessões. Após a
  manutenção, a pessoa atualiza o `Host` se necessário e verifica conectividade.

## Modelo de dados
Device
- Id, Name (único), Host, Type, Enabled, CheckType, Port, HttpPath,
  ExpectedStatus, IntervalSeconds, TimeoutMs, ConsecutiveFailures, MacAddress,
  CreatedAtUtc

CheckResult
- Id, DeviceId, CheckedAtUtc, Success, LatencyMs, ErrorMessage

Incident
- Id, DeviceId, OpenedAtUtc, ClosedAtUtc (nulo), Status

LogEvent
- Id, ReceivedAtUtc, EventTimeUtc, SourceHost, Action, SrcIp, DstIp, DstPort,
  Protocol, RawLine

AppUser
- Id, Username (único), PasswordHash, Role

AllowedTargetCidr
- Id, Cidr (único e normalizado), CreatedAtUtc, CreatedBy

TargetPolicyAudit
- Id, Cidr, Action (ADD, REMOVE ou BOOTSTRAP), Actor, ChangedAtUtc

TargetPolicyBootstrap
- Id, CompletedAtUtc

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
- POST /api/devices entrada: name, host, macAddress, type, checkType, port,
  httpPath, expectedStatus, intervalSeconds, timeoutMs
- POST /api/devices saída: 201 com o dispositivo e seu id; 400 com
  ProblemDetails listando campos inválidos; 409 se o nome já existe
- POST /api/devices/discovery (ADMIN) entrada: cidr; retorna candidatos sem
  persistir dispositivos, em `candidates` com `host` e `macAddress` opcional;
  400 se a
  rede não estiver integralmente coberta pelos CIDRs permitidos ou exceder os
  limites fixos de endereços/duração, definidos e documentados na T-39; 401
  sem token e 403 para LEITOR
- GET /api/devices e GET /api/devices/{id}; GET /api/devices usa a paginação
  comum com `items`, `total` e `nextPage`
- PUT /api/devices/{id}
- ADMIN pode editar na interface usando o mesmo contrato de `PUT /api/devices/{id}`
- DELETE /api/devices/{id} desativa, responde 204
- GET /api/devices/{id}/checks?from=&to=&page=&size= histórico paginado com
  `items`, `total` e `nextPage`

Política de alvos (ADMIN gerencia; LEITOR não consulta nem altera)
- GET /api/admin/target-cidrs?page=&size= lista os CIDRs normalizados em
  `items`, `total` e `nextPage`
- POST /api/admin/target-cidrs entrada: `{"cidr":"192.168.20.0/24"}`;
  resposta 201 com id, CIDR normalizado, instante e ator; 400 para formato
  inválido, faixa acima de 256 endereços ou que inclua destino bloqueado por
  RN-02; 409 para CIDR duplicado
- DELETE /api/admin/target-cidrs/{id} remove a autorização; resposta 204;
  auditoria é gravada na mesma transação e não pode ser editada ou apagada
- GET /api/admin/target-cidrs/audit?page=&size= lista eventos de auditoria
  com id, CIDR, ação, ator e instante UTC em `items`, `total` e `nextPage`,
  ordenados do mais recente ao mais antigo
- Todas as rotas exigem ADMIN: 401 sem token, 403 para LEITOR; nenhuma
  mutação é permitida por requisições sem autorização
- A remoção passa a valer para as operações seguintes sem reinício; o cliente
  confirma a ação e avisa que dispositivos fora da política podem deixar de
  ser verificados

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
  nula para um dispositivo sem verificações iniciadas no período; cada item
  inclui somente o CIDR autorizado correspondente, ou nulo
- GET /api/dashboard/unstable?from=&to=; conta incidentes pela abertura no
  período, ordena pela quantidade, aplica desempate pelo nome e retorna até
  cinco dispositivos; cada item inclui somente o CIDR autorizado correspondente,
  ou nulo
- GET /api/dashboard/incident-denials?from=&to=; a partir de cada incidente
  aberto no período, conta somente logs DENY ou DROP na janela; cada item
  inclui somente o CIDR autorizado correspondente, ou nulo
- As três tabelas do Painel são agrupadas por CIDR em seções recolhíveis; esse
  dado de agrupamento é visível a qualquer perfil autenticado e não expõe a
  lista completa nem as operações administrativas de CIDRs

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
- Administração de CIDRs (somente ADMIN): lista os CIDRs e a auditoria,
  adiciona e remove pela API somente após confirmação explícita; antes de
  adicionar, exibe a rede normalizada e o número de endereços; apresenta
  validações devolvidas pela API sem perder o valor digitado e avisa sobre o
  efeito da remoção nos dispositivos cadastrados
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
- As chamadas de escrita da interface são POST /api/devices,
  POST /api/devices/discovery e POST/DELETE /api/admin/target-cidrs; as rotas
  de escrita exigem ADMIN e a API autoriza cada operação, limita a descoberta
  aos CIDRs persistidos e não cadastra candidatos sem confirmação
  O limite de endereços e duração é fixo, definido na T-39 e documentado, sem
  execução periódica ou automática.

Erros comuns: 400 validação, 401 sem token, 403 perfil insuficiente, 404
inexistente, 409 conflito, 413 corpo grande, 429 login bloqueado

## Riscos
- Tempo: o plano de carreira reserva cerca de 1h45 por semana para o projeto,
  o que dá cerca de 9 horas até 31/12 e cerca de 40 horas até o fim. São 44
  tarefas. Se o M1 apertar, adiar T-14 e T-16 para janeiro antes de cortar
  testes
- Corrida na abertura de incidente, mitigada por D-04
- Mudança de IP por DHCP pode fazer o dispositivo deixar de responder ou outro
  aparelho responder em seu lugar. A recuperação atual RF-24 é limitada à rede
  visível pelo processo; a evolução REQ-001 a REQ-018 trata identidade
  indeterminada e agente local, sem depender de reserva DHCP.
- Crescimento das tabelas check_result e log_event sem política de limpeza;
  proposta de retenção de 90 dias, fora de escopo por ora
- SSRF e DNS rebinding na verificação, mitigados por D-05; a política dinâmica
  exige revalidação em cada conexão e invalidação imediata após alteração
- Ampliação indevida da superfície de rede por gestão de CIDRs: mitigada por
  autorização ADMIN na API, default-deny, limite de 256 endereços por CIDR,
  bloqueios de RN-02, confirmação de remoção e auditoria append-only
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

## Evolução da plataforma

### Corte da versão 1.0
- Adiar agente Windows, recuperação automática por MAC, multicliente/locais e
  alertas, bem como recursos dependentes enquanto seus pré-requisitos não
  estiverem prontos. Não anunciar como disponível código parcial ou experimental.
- Preservar o monitoramento e a consulta existentes sem relaxar a identidade:
  a coleta permanece desabilitada, verificações sem evidência são
  indeterminadas e não abrem nem fecham incidentes automaticamente. Documentar
  essa limitação e usar edição manual de Host e DNS autorizado como alternativas.
- A investigação T-56.4 foi concluída com resultado inconclusivo; a
  comprovação da técnica e sua integração continuam separadamente pendentes.
  Essa decisão de escopo não declara a versão 1.0 pronta nem altera os
  requisitos de segurança da evolução futura.

### Princípios e implantação incremental
- Primeiro corrigir a representação de identidade e o falso sucesso, depois
  entregar o agente Windows opcional, antes de acrescentar funcionalidades
  invasivas que dele dependam.
- Na arquitetura atual, o servidor mantém API, persistência, política,
  auditoria, incidentes e autorização. O agente opcional é instalado na rede
  do local, faz somente operações autorizadas e reporta evidências; clientes
  web, desktop e mobile não fazem sondagens diretamente nem contêm regra de
  negócio. A arquitetura do futuro modo local deve ser decidida antes de sua
  implementação, sem presumir que o cliente substitua essas fronteiras.
- Preservar a interface web atual, responsiva e sem framework. PWA,
  empacotamento desktop, aplicativo mobile e bibliotecas novas são opções
  futuras sujeitas a decisão justificada; não alterar a stack da constituição
  sem decisão e mudança separada dela. O uso local é um objetivo futuro; não
  prometer operação offline ou persistência em cada plataforma sem validação.
- Cada marco deve poder ser entregue e validado separadamente; recursos ainda
  não entregues não aparecem como disponíveis. O atendimento multicliente
  depende de isolamento testado, não apenas de um filtro visual.

### Identidade e métricas
- Substituir o resultado binário por resultado de conectividade, estado de
  identidade, resultado final trivalorado e motivo. Manter evidência de
  origem, instante, interface e validade; não considerar uma entrada ARP
  sem idade verificável como confirmação. A coleta local deve verificar a
  interface e estar ligada à execução, não confiar apenas em relógio remoto:
  correlacionar solicitação, resposta e validade medida pelo servidor.
- Revalidar a identidade no mesmo IP verificado; correspondência de MAC é
  evidência local sujeita a falsificação, não garantia de identidade. Um
  resultado indeterminado interrompe sequência de falhas e não abre nem fecha
  incidente. Falha confirmada requer MAC esperado e falha do protocolo.
- Migrar resultados anteriores com identidade desconhecida e resultado
  original preservado; não reclassificar como confirmados. Disponibilidade
  confirmada e métrica legada coexistem com nomes e denominadores explícitos.
- Definir contratos versionados para estado e motivo antes de implementá-los.
  Uma resposta legada que só permite booleano não deve representar
  indeterminado como sucesso; prever atualização coordenada de clientes e
  comunicação de eventual incompatibilidade, sem converter desconhecido em
  confirmação. O endpoint novo fornece também última evidência e status de
  latência calculado pelo servidor.
- Status segue REQ-006 a REQ-008, inclusive limites configuráveis e cinza para
  evidência indisponível. Texto acessível acompanha a bolinha; não tratar
  tempo de TCP, HTTP e ICMP como medições intercambiáveis de qualidade.

### Agente Windows
- O agente é opcional para o produto; quando instalado e utilizado, continua
  sujeito a vínculo, privilégios mínimos, distribuição e validação seguros.
  O monitoramento em segundo plano depende de componente habilitado e de
  computador ligado; a ausência do agente nunca comprova identidade ou queda.
- A validação completa T-56.7 fica adiada até a decisão arquitetural T-75 e
  a conclusão ponta a ponta da T-56.6. Na T-56.6 o servidor já possui caminho
  de aceitação de evidência, mas o agendador ainda não emite automaticamente
  os comandos e o processo do agente ainda os rejeita como indisponíveis.
  A observação controlada de um alvo não comprova o fluxo completo.
- T-56.2: o pacote independente usa JDK 25 (`jpackage` em modo app-image)
  e um pequeno serviço compilado com o .NET Framework do Windows, sem acesso
  administrativo em execução. O serviço usa conta virtual dedicada; instalar
  e atualizar exigem administrador local. O pacote ZIP é verificado por
  assinatura CMS, cadeia de certificado de assinatura de código e impressão
  digital previamente confirmada. A assinatura de distribuição depende de
  certificado fornecido pelo mantenedor; pacotes não assinados são recusados.
  Essas ferramentas são necessárias apenas à criação e operação do serviço
  Windows e não acrescentam bibliotecas ao servidor.
- Instalação e vínculo explícitos com o servidor, com credencial individual
  revogável, canal autenticado e criptografado, sem expor API à internet por
  padrão. Definir no desenho detalhado pareamento, armazenamento protegido,
  expiração, renovação, revogação, recuperação, privilégios e atualização antes
  da implementação; rejeitar comandos repetidos, expirados ou de outro local.
  O mTLS da implementação atual permanece obrigatório nela; uma alternativa
  só pode substituí-lo após decisão de segurança e validação equivalentes.
- Descoberta ativa IPv4 e resolução de vizinhos devem ser validadas no Windows
  com dispositivos reais e dados sintéticos, em diferentes interfaces. Medir
  idade e origem da evidência; não assumir que ICMP ou ARP respondem sempre.
  A implementação deve respeitar os limites de REQ-013 e informar resultado
  incompleto; nenhuma correspondência parcial pode atualizar Host.
- T-56.4 avaliou Npcap para captura e envio de quadros ARP sem depender de cache;
  a investigação não comprovou evidência atual nem aprovou a técnica. A
  comprovação fica na T-56.4a antes de qualquer integração de coleta.
  o driver e suas bibliotecas seriam uma dependência Windows externa, não uma
  biblioteca do servidor. Sua adoção depende de validar a licença aplicável,
  a distribuição, o acesso da conta de serviço e os riscos de acesso de outros
  usuários ao driver. Não instalar, redistribuir ou alterar permissões como
  parte da avaliação. A API não garante prazo para o envio: o orçamento de
  espera não comprova término nativo, e a reserva deve permanecer ocupada até
  a confirmação desse término, inclusive após cancelamento e reinício.
- Docker não é pré-requisito universal do usuário final. Validar com o agente
  real a implantação Docker Desktop atualmente prevista enquanto suportada;
  não presumir que `network_mode: host` fornece acesso à camada 2 da rede física. O agente
  enxerga sua própria rede; o servidor aceita somente evidências vinculadas ao
  agente, local, comando e política atuais.
- Na mudança de faixa, propor CIDR ao ADMIN sem autorizar nem sondar. A
  confirmação altera a política por fluxo já auditado. Revalidar política e
  versão do cadastro antes da atualização automática; registrar mudança e
  repetir a verificação. Sem agente, manter funcionalidade de consulta e
  informar estado indeterminado.

### Clientes, locais e migração
- Introduzir cliente, local, associação de usuário, agente e escopo das
  entidades existentes; aplicar isolamento no serviço, persistência, consultas,
  eventos e exportação, inclusive por identificador e em tarefas de fundo.
  Usar chaves/índices compostos adequados por local; não confiar em IDs do
  cliente recebidos sem autorização.
- Migração transacional Flyway cria cliente e local padrão, associa registros,
  CIDRs, auditorias e usuários existentes e preserva IDs e histórico.
  Inicialização e reversão operacional devem ser testadas em cópia sintética;
  documentar backup, validação e recuperação antes da migração. Contas já
  existentes não ganham acesso a novos clientes por padrão.
- Antes da implantação multicliente, não oferecer separação comercial por
  cliente como se fosse uma fronteira de segurança. Integrações, alertas,
  credenciais e relatórios devem nascer escopados, não ser adaptados depois.

### Uso local, sincronização e planos
- O objetivo futuro é uso sem conta online, com dados persistidos no aparelho,
  e conta opcional para sincronizar somente aparelhos autorizados da mesma
  conta e identificar direitos da versão paga. A conta, o serviço de
  sincronização, os planos e os meios de cobrança ainda não estão definidos.
- T-75: preservar Spring Boot como fronteira de API, autorização, política,
  auditoria e regras de negócio, com PostgreSQL e migrações Flyway. O uso
  local básico não depende de conta online: autenticação e papéis locais
  continuam obrigatórios, e somente ADMIN altera CIDRs pela API auditada, com
  negação por padrão. O token permanece apenas na memória da página.
- No computador que hospeda o servidor, dados residem no PostgreSQL local,
  não no navegador. Manter a implantação Compose existente e planejar também
  execução local de servidor e PostgreSQL sem Docker, com instalação,
  inicialização, atualização e recuperação ainda sujeitas a implementação e
  validação na T-76. O acesso local deve restringir API e banco à máquina;
  qualquer acesso remoto precisa de configuração explícita e proteção de
  transporte. Não expor a API à internet por padrão.
- A interface web continua sendo cliente da API, sem regras de negócio ou
  persistência autoritativa. Um navegador em outro computador ou dispositivo
  móvel depende de conexão com o servidor configurado e não oferece operação
  local autônoma. Aplicativos desktop e mobile instaláveis, armazenamento no
  próprio dispositivo e suporte offline ficam sem decisão de implementação e
  não são anunciados até escolha e validação por plataforma.
- Preservar dados, IDs, histórico, política, auditoria e contratos existentes;
  mudanças de esquema passam por Flyway e mudanças incompatíveis de API exigem
  versionamento e migração de clientes. Antes de atualizar, gerar cópia
  consistente e protegida do banco e testar restauração em ambiente isolado;
  documentar procedimento e compatibilidade de versão na T-76. Restringir
  acesso aos dados, cópias e segredos por permissões do sistema operacional,
  manter segredos fora do repositório e proteger cópias em trânsito e repouso.
  Após restauração que possa reverter estado de comandos ou credenciais de
  agente, revogar os vínculos afetados e parear novamente antes de reativá-los.
- O agente Windows continua opcional, separado do servidor, com pacote
  assinado e verificado, credencial individual protegida e mTLS. Sua
  instalação, atualização e comunicação reais ainda dependem da T-56.7;
  Docker Desktop deve ser validado enquanto suportado, sem presumir acesso
  do contêiner à rede física. A ausência do agente não confirma identidade
  nem queda. Esta decisão não altera a constituição nem aprova dependências
  adicionais, técnica de coleta ou plataformas ainda não validadas.
- Antes da sincronização, definir escopo, consentimento, autenticação,
  isolamento entre contas, conflitos, perda ou exclusão de dados, recuperação
  e funcionamento sem conexão. Assegurar proteção em trânsito e em repouso e
  testar falhas, desconexão e acessos cruzados. Não vincular a sincronização
  a um plano pago sem decisão explícita.
- Monitoramento em segundo plano é opcional e depende de suporte da plataforma
  e componente ativo. Navegador e sistemas móveis podem suspender o processo;
  exibir essas limitações e não substituir evidência ausente por sucesso.
  Definir validação de direitos pagos e seu comportamento sem conexão antes de
  implementar cobrança, sem tornar login requisito do modo local básico.

### Funcionalidades posteriores
- Alertas: modelar eventos e entrega desacoplados, idempotência, limite de
  repetição, recuperação e falha observável. Começar por e-mail/Telegram;
  WhatsApp somente após verificar integração oficial, custos e consentimento.
- Gráficos: reaproveitar dados de verificações com período, intervalos e
  estados desconhecidos explícitos. Uma política de retenção e agregação deve
  ser definida antes do crescimento de armazenamento.
- OUI: usar fonte licenciada e versionada com atualização controlada; lookup
  local, atribuições desconhecidas/aleatórias tratadas sem inferência indevida.
- Topologia: começar por edição manual; descoberta automática depende de
  fontes apropriadas e sempre sinaliza confiança e data da evidência.
- Backup/SNMP: criar suporte apenas por protocolos e equipamentos validados,
  sem comandos de escrita. Antes de armazenar credenciais ou configurações,
  definir armazenamento protegido, rotação de chave, retenção, mascaramento e
  testes de acesso cruzado; SNMPv3 é preferencial.
- Ferramentas: Wake-on-LAN e scanner por agente e sob confirmação, limites e
  auditoria; calculadora sem tráfego; WHOIS externo apenas com consentimento
  explícito sobre divulgação do endereço. Não habilitar alvos automaticamente.
- Ordem de serviço e PDF: escopar ao local, separar observação de evidência e
  incluir comparação antes/depois; gerar sem dados sensíveis desnecessários.
- Mobile: primeiro modo campo web responsivo; avaliar PWA e aplicações nativas
  depois de validar uso. O agente opcional permanece independente do aplicativo.

### Riscos e validação por marco
- MAC ausente, cache antigo, falsificação, rede isolada e scan parcial: estado
  indeterminado e motivo; nunca substituir identidade por um palpite.
- Indisponibilidade de agente ou servidor: sem conclusão de queda automática
  baseada em ausência de comunicação; sem alteração automática de Host.
- Alteração concorrente de Host, agente, permissão ou CIDR: descartar resposta
  obsoleta e revalidar de forma atômica antes da gravação.
- Multiusuário e clientes diferentes: testes de isolamento por ID, em consultas,
  eventos, execução, armazenamento e exportação; falha bloqueia a entrega.
- Privacidade: notificações, backup, PDF, dados OUI e WHOIS precisam de
  minimização, destino claro, controle de acesso e retenção.
- Cada marco exige testes unitários de regras, integração de endpoints e
  autorização, testes de migração quando aplicável, cenários de interface e
  documentação. Validação real do agente no Windows é requisito adicional,
  sem substituir testes reproduzíveis com rede sintética.