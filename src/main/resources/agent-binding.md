# Vínculo seguro do agente: desenho da T-55

A T-55 não instalou agente, não abriu endpoints e não coletou dados. A T-56.3
acrescenta endpoints condicionais, comunicação HTTPS e pareamento local por
named pipe no agente, ainda sem validação ponta a ponta do serviço real.
Nenhum chamador
externo pode fornecer diretamente o papel ou o nome do ator. A separação real
de clientes e locais depende das tarefas T-60 a T-62.

## Transporte e pareamento

- Por padrão a aplicação escuta em `127.0.0.1` e o Compose publica a API apenas
  nesse endereço no host. Para acesso de outra máquina, o operador deve
  configurar explicitamente uma rede privada
  ou VPN e um proxy TLS; não publicar a API diretamente na internet. O proxy
  deve rejeitar conexões sem TLS, encaminhar somente para o servidor local e
  não registrar cabeçalhos de autorização nem corpos com credenciais.
- O agente deve verificar a cadeia e o nome do certificado do servidor, sem
  opção de ignorar erros; provisionar CA privada com segurança quando usada.
  O cliente HTTPS do agente valida ambos com a confiança padrão da JVM,
  recusa redirecionamentos e limita o prazo e o tamanho das respostas.
  O pacote usa a confiança da JVM incluída; uma CA privada deve estar presente
  nesse truststore antes da distribuição confiável do pacote.
  Não confiar em cabeçalhos de proxy enviados diretamente pelo cliente. A
  implementação do proxy, TLS e seus testes precedem qualquer endpoint remoto.
- O modelo `src/main/windows-agent/nginx-agent.conf` é para Nginx no mesmo
  host Windows do conector interno. Ele escuta somente em `127.0.0.1:8443`
  por padrão e encaminha apenas `/agent-channel/` para `127.0.0.1:8444`.
  O operador deve fornecer, no diretório de trabalho do Nginx, o certificado
  e a chave do servidor externo (`agent-server.crt` e `agent-server.key`),
  a CA que valida o certificado interno (`agent-backend-ca.crt`) e o
  certificado e a chave de cliente do proxy (`agent-proxy.crt` e
  `agent-proxy.key`). Proteja as chaves com ACL restrita à identidade do
  serviço Nginx e aos administradores responsáveis. O certificado interno
  deve ser válido para `localhost`; seu truststore deve aceitar o certificado
  do proxy e a impressão SHA-256 deste deve corresponder à configuração do
  conector. Configure a porta interna do servidor como 8444, valide a
  configuração com `nginx -t` e só depois inicie o proxy. Para outros hosts,
  altere o endereço de escuta explicitamente para uma interface de rede
  privada ou VPN; não publique diretamente na internet. Nunca registre
  cabeçalhos, códigos ou credenciais. O modelo não ativa endpoints de agente.
  Para executar o teste reproduzível no Windows, informe o executável confiável
  do Nginx pela variável temporária `LUMENET_NGINX_TEST_EXE` e execute
  `mvn -Dtest=AgentProxyTlsIntegrationTest test`. Sem essa variável, somente
  o teste específico do Nginx é ignorado. O teste usa portas locais e
  certificados sintéticos e encerra o processo ao terminar.
- Um ADMIN autenticado e autorizado no local inicia um pareamento explícito.
  O desenho exige um código aleatório de uso único, válido por cinco minutos,
  mostrado uma única vez por canal protegido e sem URL ou log. O agente o
  apresenta por TLS; o servidor consome o código atomicamente e emite uma
  credencial aleatória individual. O código não autoriza sondagens. O servidor
  consome o código atomicamente e guarda apenas seu hash. Um administrador
  local elevado fornece o código sem eco ao cliente local, que confirma o PID
  do serviço antes de enviá-lo pelo named pipe; o serviço verifica a identidade
  do cliente e encaminha a solicitação ao processo do agente.
- O segredo do agente deve ser armazenado no Windows usando DPAPI, protegido
  pela identidade de serviço e ACL restrita, nunca em texto puro, argumentos,
  variáveis de ambiente permanentes ou logs. O servidor guarda apenas SHA-256
  da credencial aleatória de 256 bits. O token de usuário não é compartilhado.
- A credencial expira em 30 dias. A renovação pelo canal protegido deve
  exigir ADMIN autenticado; o serviço invalida imediatamente a credencial
  anterior e seus comandos pendentes. A revogação é definitiva. Perda,
  comprometimento, restauração ou troca de máquina exigem
  revogar e parear novamente. Pareamento, renovação e revogação são auditados
  atomicamente, sem gravar segredos. O registro de auditoria é append-only.
- O serviço Windows deverá executar com conta dedicada de menor privilégio;
  atualização deve usar pacote assinado, origem verificada e procedimento de
  recuperação, preservando a proteção do segredo. Não conceder administração
  do roteador. Revogar o agente antes de reinstalação não confiável.

## Comandos e resultados

O vínculo atual usa exclusivamente o identificador do local padrão; ele não
representa isolamento multicliente. Não aceitar identificadores de outros
locais até haver autorização e persistência de locais reais. O servidor cria
comandos com identificador único, agente, local, CIDR autorizado e validade de
30 segundos e no máximo 256 endereços. A política persistida e os bloqueios
de destinos são consultados na emissão e na aceitação.
Agente desconhecido, credencial incorreta, expirada ou revogada, local ou
agente diferente, comando expirado ou repetido são recusados. O consumo e a
operação que utilizar o resultado devem ocorrer na mesma transação; bloqueios
serializam aceitação, renovação e revogação, inclusive entre instâncias.

O agente valida a origem autenticada, o vínculo e a validade, e persiste os
identificadores recebidos até a expiração antes de responder, inclusive após
reinício e renovação. Se o armazenamento falhar, o relógio retroceder ou
o limite de oito comandos ainda válidos for atingido, o comando é recusado.
Uma gravação inconclusiva também bloqueia novas operações de vínculo e comando
até a recuperação segura documentada.
O resultado deve repetir identificador, local e validade do comando;
o servidor os compara com o registro emitido, nunca confia apenas no relógio
do agente e não usa dados recebidos antes da validação. A futura implementação
deve testar concorrência, reinício, alteração de política e vínculo, além de
vincular IP, interface e evidência à verificação. A revalidação atômica da
política e do cadastro antes de alterar Host pertence à T-57.

Nenhuma operação de coleta ou alteração de Host está habilitada por este
desenho. A integração futura também deve impor limites de sondagem e privilégio
mínimo, rejeitar operações não previstas e não registrar credenciais.

## Endpoints em preparação

Os endpoints só são registrados quando `lumenet.agent.channel.enabled=true`;
o padrão é `false`. Não habilitá-los em produção antes de concluir e validar
o agente, o canal local e a operação ponta a ponta. O canal de agente continua
restrito ao conector mTLS e ao certificado fixado do proxy; sem a configuração
do conector, ele permanece inacessível mesmo com a opção ativada.

As operações administrativas exigem JWT de ADMIN e HTTPS direto até o
conector web do Spring Boot, com TLS configurado pelo operador em `server.ssl`.
Cabeçalhos encaminhados não são aceitos como prova de TLS. As respostas que
contêm códigos ou credenciais usam `Cache-Control: no-store`; não registrá-las
nem expô-las em URL:

- `POST /api/admin/agents/pairing-codes`: cria código de pareamento de uso
  único, com `code` e `expiresAt`; não cria o agente.
- `POST /agent-channel/pair`: recebe `{"code":"..."}` e responde `agentId`,
  `siteId`, `secret` e `expiresAt`.
- `POST /api/admin/agents/{agentId}/renewal-codes`: cria um código de
  renovação de uso único, ligado ao agente e à credencial atuais.
- `POST /agent-channel/renew`: recebe `agentId`, `siteId` e `code` em JSON,
  com a credencial anterior no cabeçalho `Authorization: Bearer ...`. Mesmo
  expirada, ela é necessária; o código também exige autorização de ADMIN. A
  credencial anterior e seus comandos pendentes são invalidados atomicamente.
  Se a resposta ou o armazenamento falhar, revogue e refaça o pareamento.
- `DELETE /api/admin/agents/{agentId}` revoga o agente;
  `GET /api/admin/agents/{agentId}/status` informa última comunicação e
  inventário atual apenas para ADMIN. O campo `reason` distingue disponibilidade,
  ausência de comunicação, expiração ou troca de credencial, revogação e
  relógio inválido. O inventário inclui limitações gerais e de cada interface;
  quando indisponível, `currentInventory` é nulo.
- `POST /agent-channel/status/challenge` recebe `agentId` e `siteId`;
  `POST /agent-channel/status/inventory` recebe os mesmos campos, `challengeId`
  e `report`. Ambos exigem a credencial individual no cabeçalho Bearer.
- `POST /agent-channel/evidence` recebe `commandId`, `checkId`, `agentId`,
  `siteId`, `address`, `macAddress`, `interfaceIndex`, `localAddress`,
  `networkInterface` e `commandExpiresAt`. O servidor confere o comando de uso
  único, a credencial, o local, a política vigente, o IP da verificação e a
  interface IPv4 diretamente conectada no inventário autenticado. A idade é
  medida pelo servidor desde a emissão do comando e deve ser inferior a
  30 segundos; o horário informado pelo agente não é usado para torná-la atual.
  Só então a identidade e o resultado trivalorado da verificação são
  atualizados atomicamente. MAC divergente permanece indeterminado.

Os endpoints de comando também exigem `lumenet.agent.commands.enabled=true`,
separadamente do canal; essa opção é `false` por padrão e destina-se somente
a testes sintéticos até a conclusão da integração e comprovação da técnica
de coleta. Ambos exigem a credencial individual no cabeçalho Bearer e usam
`Cache-Control: no-store`:

- `POST /agent-channel/commands/next` recebe `agentId` e `siteId`. Retorna
  204 se não houver comando elegível ou 200 com `type=IDENTITY_EVIDENCE`,
  `commandId`, `checkId`, `agentId`, `siteId`, `targetCidr`, `address`,
  `issuedAt` e `expiresAt`. Só entrega comandos correlacionados existentes;
  não há endpoint público para criar ou iniciar uma busca.
- `POST /agent-channel/commands/failure` recebe `agentId`, `siteId`,
  `commandId`, `commandExpiresAt` e `outcome`, que pode ser `UNAVAILABLE`
  ou `REJECTED`. Registra apenas a não execução, nunca uma coleta bem-sucedida
  ou evidência. Retorna 204 após o registro; repetições são recusadas.

O servidor bloqueia e valida vínculo, comando e política atual antes da
entrega e da resposta. O despacho é persistido antes da resposta HTTP e não
é repetido, inclusive após reinício. Se a resposta se perder, o comando
pode não chegar ao agente e não é reenviado automaticamente. Renovação,
revogação, expiração ou retirada da autorização impedem o uso posterior.
Comandos antigos sem correlação completa não são entregues. A ausência de
comando, uma falha ou uma resposta perdida não comprovam que houve coleta.

Nenhum endpoint executa sondagem ou altera Host. O cliente valida agente,
local e validade e registra o identificador protegido antes de responder
`UNAVAILABLE`, sem executar o comando. A execução de coleta continua
desabilitada e depende das etapas posteriores e de validação real.

## Situação da implementação

O inventário de interfaces e o planejamento da interseção com a política não
enviam tráfego e não confirmam identidade. A coleta permanece desabilitada:
`ResolveIpNetEntry2` não documenta prazo ou cancelamento nativo, e a técnica
de coleta e os controles de operações pendentes ainda não foram comprovados.
O orçamento de espera não garante o término da chamada nativa. O pacote da
T-56.2 fornece um processo e serviço Windows independentes; sua
instalação e recuperação estão em `src/main/windows-agent/README.md`. O código
de vínculo, o cliente HTTPS, o controle local e o armazenamento DPAPI estão
conectados ao processo do agente. O serviço prepara o diretório protegido,
mas o fluxo ainda precisa ser validado com a conta real do serviço, uma sessão
elevada e o servidor. A indisponibilidade de evidência não deve ser interpretada
como dispositivo desligado.

Com configuração e vínculo protegido já disponíveis, o processo solicita
desafio, captura inventário e envia o resultado a cada ciclo de 60 segundos.
Falhas de rede ou armazenamento são registradas sem segredos e o processo
tenta novamente no ciclo seguinte. Opcionalmente, e apenas para testes
sintéticos, ele pode consultar comandos e informar que não foram executados;
a consulta fica desativada por padrão. O servidor continua responsável por
expirar o inventário e recusar credenciais ou comandos inválidos.

O serviço de estado autentica o vínculo, emite desafio de uso único válido
por 30 segundos e aceita inventário somente para o mesmo agente, local e
credencial. A validade do estado é medida a partir da emissão pelo servidor:
após 120 segundos, ou quando a credencial é renovada, expira ou é revogada,
as interfaces deixam de ser apresentadas como atuais. O horário da última
comunicação permanece disponível. Esse inventário não comprova conectividade
dos dispositivos nem identidade.
