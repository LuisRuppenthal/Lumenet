# Achados de segurança

Este documento define, antes de qualquer correção, quais são as cinco falhas
tratadas pelas tarefas T-26 e T-27.

## Referência
- Lista usada: OWASP Top 10:2025
- Na edição 2025, SSRF faz parte da categoria A01 (Broken Access Control)
- Confirmar os nomes e números das categorias em owasp.org/Top10 ao escrever o
  README, porque o texto oficial pode ser ajustado

## Como funciona um achado
1. Todo achado começa como **candidato**, derivado de um risco do desenho do
   Lumenet.
2. Escreve-se primeiro o teste do cenário de reprodução. Se o teste **falha**,
   o achado está **confirmado**: corrige-se o código até o teste passar.
3. Se o teste **já passa**, o código não tem essa falha. O achado fica como
   **não reproduzido**, mantém o teste como proteção contra regressão, não
   conta entre os cinco e é substituído por um da reserva.
4. A tarefa T-26 só fecha com cinco achados confirmados e corrigidos.

## Achados candidatos

### SF-01: Controle de acesso quebrado
- **Categoria:** A01:2025 Broken Access Control
- **CWE:** CWE-862 (autorização ausente)
- **Componente:** controllers e filtro de autorização de dispositivos e logs
- **Regras ligadas:** RF-12, RN-13
- **Cenário:** com o token de um LEITOR, chamar `POST /api/devices`,
  `PUT /api/devices/{id}`, `DELETE /api/devices/{id}` e `POST /api/logs`
- **Esperado:** 403 em todas, sem alterar nenhum dado
- **Teste:** `readerCannotChangeAnything` (um caso por rota de escrita)
- **Status:** candidato

### SF-02: SSRF na verificação de dispositivos
- **Categoria:** A01:2025 Broken Access Control (SSRF)
- **CWE:** CWE-918
- **Componente:** política de alvos permitidos, verificações TCP e HTTP
- **Regras ligadas:** RN-02, D-05
- **Cenário:** cadastrar um nome DNS que, em um resolvedor de teste, aponta
  primeiro para um IP permitido e depois passa a apontar para
  `169.254.169.254` ou `127.0.0.1` (DNS rebinding); cadastrar também um site
  que responde com redirecionamento para um endereço bloqueado
- **Esperado:** o IP é validado de novo no momento da conexão; a verificação
  é registrada como falha com o motivo "alvo não permitido"; o
  redirecionamento não é seguido
- **Teste:** `checkRevalidatesResolvedAddress` com um resolvedor falso
- **Status:** candidato

### SF-03: Injeção por filtros e conteúdo de log
- **Categoria:** A05:2025 Injection
- **CWE:** CWE-89 (SQL) e CWE-117 (neutralização de saída em logs)
- **Componente:** consulta de logs com filtros; registro das linhas rejeitadas
- **Regras ligadas:** RN-08, RN-09
- **Cenário:** `GET /api/logs?sourceHost=' OR '1'='1` e um objeto de log com
  `source_device` contendo quebras de linha e texto que imita outra linha de
  log da aplicação
- **Esperado:** o filtro é tratado como valor literal e devolve lista vazia;
  caracteres de controle nunca chegam aos logs da aplicação nem à resposta sem
  neutralização
- **Teste:** `logFilterTreatsInputAsLiteral` e
  `rejectedLineIsSanitizedBeforeLogging`
- **Status:** candidato

### SF-04: Falhas de autenticação
- **Categoria:** Authentication Failures (confirmar o número da categoria em
  owasp.org/Top10)
- **CWE:** CWE-204 (resposta que revela se o usuário existe) e CWE-347
  (verificação de assinatura inadequada)
- **Componente:** login e filtro de validação do token
- **Regras ligadas:** RF-11, RN-11, RN-12
- **Cenário:** comparar a resposta de login para usuário inexistente e para
  senha errada (corpo, status e tempo); enviar tokens expirado, com assinatura
  de outro segredo, com algoritmo `none` e com o perfil alterado no corpo
- **Esperado:** respostas de login idênticas nos dois casos; todos os tokens
  inválidos recebem 401
- **Teste:** `loginDoesNotRevealUserExistence` e `invalidTokensAreRejected`
- **Status:** candidato

### SF-05: Configuração insegura e erros que vazam detalhes
- **Categoria:** A02:2025 Security Misconfiguration e A10:2025 Mishandling of
  Exceptional Conditions
- **CWE:** CWE-209 (detalhes internos em mensagens de erro) e CWE-16
  (configuração)
- **Componente:** tratamento global de erros, configuração do Spring e do
  Actuator, segredos
- **Regras ligadas:** Constituição (Segurança), RN-12
- **Cenário:** enviar JSON malformado e tipo errado em parâmetro de rota;
  abrir `/actuator/env` e a documentação Swagger sem token no perfil de
  produção; subir a aplicação sem a variável do segredo do token
- **Esperado:** ProblemDetails genérico, sem nome de classe nem pilha de
  chamadas; apenas `/actuator/health`, sem detalhes, exposto; Swagger só no
  perfil de desenvolvimento; a aplicação se recusa a subir sem segredo
- **Teste:** `errorsDoNotLeakInternals`, `onlyHealthIsExposed`,
  `appFailsWithoutJwtSecret`
- **Status:** candidato

## Reserva (substitutos)

### SF-06: Atribuição em massa
- **CWE:** CWE-915
- **Cenário:** `PUT /api/devices/{id}` com `consecutiveFailures`, `enabled` ou
  `id` no corpo
- **Esperado:** campos que o cliente não controla são ignorados ou recusados

### SF-07: Consumo descontrolado de recursos
- **CWE:** CWE-770
- **Cenário:** lote de logs acima de 500 linhas ou 256 KB, `size` acima de 1000
  e linha de log gigante
- **Esperado:** 400 ou 413, sem estourar memória (RN-09)

## Achados da interface web (marco M6)

Estes dois achados pertencem à tarefa T-37 e não contam entre os cinco da T-26.

### SF-08: XSS na exibição de dados da API
- **Categoria:** A05:2025 Injection
- **CWE:** CWE-79
- **Componente:** render.js e as telas de dispositivos, incidentes e logs
- **Regras ligadas:** RN-08, RN-16, RN-19
- **Cenário:** cadastrar um dispositivo cujo nome é `<img src=x onerror=alert(1)>`
  e enviar um log com `source_device` igual a `<script>alert(1)</script>`;
  abrir as telas de dispositivos e de logs ao redor do incidente
- **Esperado:** o texto aparece literal e nada executa; a CSP bloqueia scripts
  inline mesmo que um deles chegue à página
- **Teste:** `render.security.test.mjs` verifica que nome de dispositivo e
  origem de log são atribuídos como texto; `StaticAssetsSecurityTest` varre os
  arquivos de `static`; roteiro manual documentado no README
- **Status:** não reproduzido; os testes confirmam renderização como texto e
  ausência dos padrões proibidos

### SF-09: Armazenamento inseguro do token
- **Categoria:** Authentication Failures (confirmar o número da categoria em
  owasp.org/Top10)
- **CWE:** CWE-922
- **Componente:** api.js e login.js
- **Regras ligadas:** RN-17, RN-18
- **Cenário:** após o login, inspecionar localStorage, sessionStorage, cookies
  e a URL; recarregar a página
- **Esperado:** nada é guardado em nenhum desses lugares e a página pede novo
  login ao recarregar
- **Teste:** `api.test.mjs` verifica que o token só é enviado pelo módulo em
  memória e deixa de ser enviado após logout; `StaticAssetsSecurityTest`
  verifica ausência de localStorage, sessionStorage e document.cookie; roteiro
  manual documentado no README
- **Status:** não reproduzido; os testes confirmam token em memória e ausência
  das APIs de armazenamento proibidas

## Controles de segurança para a política dinâmica de CIDRs

Esta funcionalidade ainda não é um achado confirmado e não altera a contagem
dos cinco achados da tarefa T-26. Ela introduz uma capacidade administrativa
sensível: ampliar ou reduzir os destinos aos quais a aplicação pode se
conectar.

- A autorização é aplicada no servidor; somente ADMIN pode consultar a lista
  e a auditoria, adicionar CIDRs ou removê-los. Ocultar controles na interface
  não substitui os testes de 401 e 403 na API.
- A lista vazia nega todos os alvos. Cada CIDR é validado e limitado a no
  máximo 256 endereços; as negações já definidas em RN-02 prevalecem sempre.
- Toda alteração é persistida junto com um evento de auditoria append-only,
  contendo ação, CIDR, ator e instante UTC. Não há endpoint para alterar ou
  apagar eventos de auditoria.
- Remover um CIDR requer confirmação explícita na interface e a política
  atualizada deve bloquear novas operações fora da allowlist, sem depender de
  reinício.
- Adicionar um CIDR requer confirmação explícita após mostrar a rede
  normalizada e o número de endereços que passarão a ser autorizados; cancelar
  não envia mutação à API.
- A importação da antiga variável de ambiente acontece no máximo uma vez,
  dentro de uma transação e com registro do sistema. Uma entrada inválida
  impede importação parcial; após o bootstrap, a variável nunca sobrescreve
  nem repovoa a lista do banco.
- Testes de segurança cobrem tentativa sem token, tentativa por READER,
  alteração sem sucesso em entradas inválidas, auditoria de inclusão/remoção,
  persistência após reinício, lista vazia e revogação efetiva nas operações
  seguintes.

## Modelo do registro no README (tarefa T-27)
Para cada achado confirmado: o que era, como reproduzir, o teste que prova e a
correção, citando o identificador (SF-xx).