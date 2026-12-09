# Lumenet

Lumenet é uma API Spring Boot para monitoramento de dispositivos de rede e
correlação de incidentes com logs. Ela verifica disponibilidade por TCP, HTTP
ou ICMP, abre incidentes após falhas consecutivas e mantém uma interface web
para consulta de dispositivos, incidentes e métricas.

[![CI](https://github.com/LuisRuppenthal/Lumenet/actions/workflows/ci.yml/badge.svg)](https://github.com/LuisRuppenthal/Lumenet/actions/workflows/ci.yml)

## Conteúdo

- [Funcionalidades](#funcionalidades)
- [Arquitetura](#arquitetura)
- [Tecnologias](#tecnologias)
- [Pré-requisitos](#pré-requisitos)
- [Configuração](#configuração)
- [Execução com Docker](#execução-com-docker)
- [Execução local](#execução-local)
- [Primeiro acesso](#primeiro-acesso)
- [Interface web](#interface-web)
- [Gestão de CIDRs autorizados](#gestão-de-cidrs-autorizados)
- [Manutenção de endereços DHCP](#manutenção-de-endereços-dhcp)
- [API](#api)
- [Ingestão e consulta de logs](#ingestão-e-consulta-de-logs)
- [Testes](#testes)
- [Segurança](#segurança)

## Funcionalidades

- Cadastro, consulta, atualização e desativação de dispositivos.
- Verificações TCP, HTTP e ICMP com intervalo, timeout e registro de latência.
- Incidente aberto após três falhas consecutivas e fechado na primeira
  recuperação ou desativação do dispositivo.
- Ingestão em lote de até 500 linhas ou 256 KB, com rejeição individual de
  registros inválidos.
- Paginação de dispositivos, verificações, incidentes e logs.
- Consulta dos logs registrados antes e depois da abertura de um incidente.
- Métricas de disponibilidade, instabilidade e negações por incidente.
- Autenticação JWT com perfis `ADMIN` e `READER`.
- Política de rede persistida e auditada, administrada por usuários `ADMIN`;
  somente CIDRs explicitamente aprovados podem ser monitorados.
- Descoberta opcional de dispositivos por sonda de alcance em uma única rede autorizada.
- Recuperação de IP por MACs de interfaces cadastradas, restrita aos CIDRs
  autorizados e aos limites de sondagem documentados abaixo.

## Arquitetura

O projeto segue uma separação `Controller -> Service -> Repository`, usa JPA
para persistência e Flyway para versionar o banco:

- `device`: cadastro e validação dos alvos monitorados.
- `check`: execuções TCP/HTTP/ICMP, histórico e agendamento paralelo.
- `incident`: abertura e fechamento de incidentes.
- `log`: ingestão, validação e consulta de eventos.
- `dashboard`: disponibilidade e indicadores operacionais.
- `auth`: usuários iniciais, login, BCrypt e autorização JWT.
- `web`: interface estática e cabeçalhos HTTP de segurança.

## Tecnologias

| Categoria | Tecnologias |
|---|---|
| Plataforma | Java 25, Spring Boot 3.5.7 |
| Dados | PostgreSQL 17, Spring Data JPA, Hibernate, Flyway |
| Segurança | Spring Security Crypto, BCrypt, JWT |
| Interface | HTML, CSS e JavaScript |
| Build | Maven |
| Containers | Docker e Docker Compose |
| Testes | JUnit, Spring Boot Test, Testcontainers, Node.js |

## Pré-requisitos

- Docker com Docker Compose.
- Java 25 e Maven para executar ou testar fora do Docker.
- Node.js para executar os testes JavaScript da interface.

## Configuração

Crie o arquivo `.env` a partir do exemplo:

```powershell
Copy-Item .env.example .env
```

Defina senha forte para o banco e para os usuários iniciais. Gere uma chave JWT
com pelo menos 32 bytes no PowerShell:

```powershell
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 32
$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)
$rng.Dispose()
```

Use o valor gerado em `JWT_SECRET`. Não reutilize esse segredo em ambientes
compartilhados ou de produção.

| Variável | Descrição |
|---|---|
| `POSTGRES_PASSWORD` | Senha do usuário PostgreSQL no Docker |
| `JWT_SECRET` | Chave usada para assinar JWTs; mínimo de 32 bytes |
| `LUMENET_ADMIN_USERNAME` | Usuário inicial com perfil `ADMIN` |
| `LUMENET_ADMIN_PASSWORD` | Senha do usuário `ADMIN` |
| `LUMENET_READER_USERNAME` | Usuário inicial com perfil `READER` |
| `LUMENET_READER_PASSWORD` | Senha do usuário `READER` |
| `DB_URL` | URL JDBC; padrão local: `jdbc:postgresql://localhost:5432/lumenet` |
| `DB_USERNAME` | Usuário do banco; padrão local: `lumenet` |
| `DB_PASSWORD` | Senha do banco fora do Docker |
| `SERVER_PORT` | Porta da aplicação; padrão: `8080` |

Novas instalações começam sem CIDRs autorizados, portanto nenhum alvo pode
ser verificado até que um usuário `ADMIN` configure a política pela interface.
Consulte [Gestão de CIDRs autorizados](#gestão-de-cidrs-autorizados).

## Execução com Docker

Na raiz do projeto:

```powershell
docker compose up -d --build
```

Serviços disponíveis:

- Interface e API: <http://localhost:8080/>
- PostgreSQL: `localhost:5432`

O Compose espera o PostgreSQL ficar saudável antes de iniciar a aplicação.
O Flyway aplica as migrações automaticamente.

```powershell
docker compose logs -f lumenet
docker compose down
```

Os dados ficam no volume `lumenet-postgres`. Para remover também o volume:

```powershell
docker compose down -v
```

## Execução local

Inicie apenas o PostgreSQL:

```powershell
docker compose up -d postgres
```

No PowerShell, carregue os valores necessários na sessão:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/lumenet"
$env:DB_USERNAME = "lumenet"
$env:DB_PASSWORD = "<senha do banco>"
$env:JWT_SECRET = "<chave aleatória com pelo menos 32 bytes>"
$env:LUMENET_ADMIN_USERNAME = "admin"
$env:LUMENET_ADMIN_PASSWORD = "<senha forte do admin>"
$env:LUMENET_READER_USERNAME = "reader"
$env:LUMENET_READER_PASSWORD = "<senha forte do reader>"

mvn spring-boot:run
```

O Maven não lê o `.env` automaticamente.

## Primeiro acesso

Faça login em `POST /api/auth/login`:

```powershell
$body = @{
    username = "admin"
    password = "<senha do admin>"
} | ConvertTo-Json

$response = Invoke-RestMethod `
    -Uri "http://localhost:8080/api/auth/login" `
    -Method Post `
    -ContentType "application/json" `
    -Body $body

$token = $response.accessToken
```

Envie o token em cada rota protegida:

```powershell
$headers = @{ Authorization = "Bearer $token" }
Invoke-RestMethod -Uri "http://localhost:8080/api/devices" -Headers $headers
```

Os tokens expiram em 15 minutos.

- `ADMIN`: cadastra, altera e desativa dispositivos; envia logs.
- `READER`: consulta dispositivos, verificações, incidentes, logs e métricas.
- A gestão de CIDRs, inclusive leitura e auditoria, é exclusiva de `ADMIN`.

## Interface web

A interface pode ser aberta em <http://localhost:8080/>. Ela permite:

- consultar e atualizar dispositivos;
- cadastrar dispositivos manualmente com perfil `ADMIN`;
- listar incidentes abertos ou fechados;
- carregar logs próximos à abertura e ao fechamento de um incidente;
- selecionar um período e visualizar as métricas do painel.

Na tela de incidentes, **Carregar logs** consulta registros já enviados à API;
as verificações de disponibilidade não geram esses logs. Para entender a
janela, testar o envio e integrar uma fonte real, veja
[Ingestão e consulta de logs](#ingestão-e-consulta-de-logs).

Para cadastrar, entre com um usuário `ADMIN`, abra **Dispositivos** e selecione
**Cadastrar dispositivo**. Informe nome, endereço, tipo, verificação, intervalo
e tempo limite. Os tipos incluem roteador, switch, servidor, site, computador,
TV, câmera IP, celular e outro dispositivo. TCP e HTTP exigem uma porta; para
ICMP (ping), a porta não se aplica. O dispositivo e a rede precisam permitir
respostas ICMP; alguns bloqueiam ping, então use TCP/HTTP se houver um serviço
acessível. A verificação ICMP usa a API de alcance da JVM, cujo comportamento
depende do sistema e das permissões: ela pode recorrer ao TCP Echo na porta 7.
Para uma verificação HTTP, informe também o caminho; o status esperado é
opcional. O formulário mostra erros de validação, nome
duplicado e endereço fora dos CIDRs permitidos sem apagar os dados informados.
Após o cadastro, a lista é atualizada. Usuários `READER` não veem a ação, e a
API também impede o cadastro para esse perfil.

O campo **MACs das interfaces** aceita um MAC por linha. Cadastre os endereços
de cada interface que possa ser usada pelo mesmo aparelho (por exemplo,
Wi-Fi de 2,4 GHz, Wi-Fi de 5 GHz e Ethernet). Quando uma verificação falha, o
Lumenet pode procurar esses aliases nas redes IPv4 autorizadas e diretamente
conectadas ao servidor e atualizar `Host` automaticamente se encontrar
exatamente um endereço correspondente. A busca usa a sonda de alcance da JVM;
se o aparelho ou a rede bloquear esse mecanismo, a recuperação pode não
encontrá-lo mesmo que TCP ou HTTP funcione.

Para limitar o tráfego, a recuperação só começa quando o espaço de endereços
que é simultaneamente autorizado e diretamente conectado não excede 256. Cada
tentativa dura no máximo 5 segundos, usa até 32 sondagens simultâneas e limita
cada sonda a 250 ms. O `Host` só é alterado quando há uma correspondência única
e permitida; em seguida, a verificação normal é repetida. Sem MAC cadastrado,
sem resposta, com mais de uma correspondência, durante outra descoberta ou
acima do limite, o endereço não muda e a verificação registra o motivo da
falha. Uma rede roteada ou VLAN, mesmo autorizada, não é varrida: nela o MAC
visível ao Lumenet pode ser o do gateway, não o do dispositivo. Use DNS local
ou atualize o `Host` manualmente nesses casos.

A descoberta é uma ação secundária disponível apenas para `ADMIN` e nunca é
executada ao abrir a tela. A interface oferece as redes CIDR já cadastradas em
**Administração de CIDRs**; se houver somente uma, ela é selecionada
automaticamente. A descoberta testa alcance sem varredura de portas. Cada
execução aceita no máximo 256 endereços, dura no máximo 5 segundos, usa até 32
sondagens simultâneas e limita cada sondagem a 250 ms. Redes fora da política
ou acima desses limites são recusadas. Os dispositivos encontrados são
identificados pelo IP que respondeu, mas não são salvos nem verificados
periodicamente. O administrador ainda precisa escolher um resultado, informar
um nome e confirmar o cadastro manual. O cadastro valida novamente o endereço.
Sem CIDRs autorizados cadastrados, a ação fica indisponível e a interface
informa o motivo.

O token é mantido somente na memória da página. Ao recarregar, um novo login é
necessário.

![Interface Lumenet com dados sintéticos](src/main/resources/static/images/interface-sintetica.svg)

## Gestão de CIDRs autorizados

Em uma instalação nova, entre na interface com um usuário `ADMIN`, abra
**Administração de CIDRs** e adicione as redes que a instalação está
autorizada a monitorar. A interface mostra o CIDR normalizado e a quantidade
de endereços antes de pedir confirmação. Sem CIDRs cadastrados, a política
nega todos os alvos.

Cada entrada deve ser um CIDR IPv4 ou IPv6 literal válido e pode conter no
máximo 256 endereços. São recusadas redes que incluam destinos bloqueados
pela política de segurança, como endereços de metadados de nuvem e link-local;
loopback também é bloqueado fora do perfil de desenvolvimento. Cadastre
somente redes cuja operação você tenha autorização para monitorar. Todas as
rotas de administração exigem `ADMIN`: requisições sem token recebem `401` e
usuários `READER` recebem `403`.

As alterações são persistidas no banco e passam a valer para operações
seguintes sem reiniciar a aplicação. A interface pede confirmação ao remover
um CIDR e avisa que dispositivos fora da política podem deixar de ser
verificados. Inclusões, remoções e importações iniciais ficam na auditoria;
os registros de auditoria são append-only e não podem ser alterados ou
removidos pela API.

### Migração de instalações existentes

Ao atualizar uma instalação existente, `LUMENET_ALLOWED_TARGET_CIDRS` é
reconhecida somente como configuração legada de bootstrap. Se a marca de
bootstrap ainda não foi concluída, os CIDRs separados por vírgula são
normalizados e importados uma única vez para o banco, com ator `SYSTEM` e
eventos `BOOTSTRAP` na auditoria. A importação e a marca são transacionais:
se qualquer valor for inválido, a inicialização falha e a importação não é
concluída parcialmente. Depois do bootstrap, a política persistida no banco é
a única fonte de autorização; a variável de ambiente não é fallback e
alterações nela não atualizam os CIDRs. Remova a variável do ambiente depois
da migração e administre as redes pela interface.

## API

| Recurso | Método e rota | Acesso |
|---|---|---|
| Login | `POST /api/auth/login` | Público |
| CIDRs autorizados | `GET /api/admin/target-cidrs` | `ADMIN` |
| Adicionar CIDR | `POST /api/admin/target-cidrs` | `ADMIN` |
| Remover CIDR | `DELETE /api/admin/target-cidrs/{id}` | `ADMIN` |
| Auditoria de CIDRs | `GET /api/admin/target-cidrs/audit` | `ADMIN` |
| Dispositivos | `GET, POST /api/devices` | `GET`: ambos; `POST`: `ADMIN` |
| Disponibilidade da descoberta | `GET /api/devices/discovery/status` | Ambos |
| Descoberta de dispositivos | `POST /api/devices/discovery` | `ADMIN` |
| Dispositivo | `GET, PUT, DELETE /api/devices/{id}` | `GET`: ambos; `PUT/DELETE`: `ADMIN` |
| Histórico | `GET /api/devices/{deviceId}/checks?from=&to=` | Ambos |
| Incidentes | `GET /api/incidents?status=OPEN|CLOSED` | Ambos |
| Logs do incidente | `GET /api/incidents/{id}/logs?window=5` | Ambos |
| Ingestão de logs | `POST /api/logs` | `ADMIN` |
| Consulta de logs | `GET /api/logs` | Ambos |
| Disponibilidade | `GET /api/dashboard/uptime?from=&to=` | Ambos |
| Instabilidade | `GET /api/dashboard/unstable?from=&to=` | Ambos |
| Negações | `GET /api/dashboard/incident-denials?from=&to=` | Ambos |

`from` e `to` são instantes ISO-8601, por exemplo
`2026-12-05T12:00:00Z`. Consultas paginadas usam `page` e `size`; o padrão é
`page=0&size=100` e o tamanho máximo é 1000.

### Política de CIDRs (somente `ADMIN`)

Todas as rotas abaixo exigem um token `ADMIN`, inclusive as consultas. Sem
token, a API responde `401`; com perfil `READER`, responde `403`.

- `GET /api/admin/target-cidrs?page=0&size=100` lista CIDRs normalizados em
  ordem crescente.
- `POST /api/admin/target-cidrs` adiciona um CIDR. O corpo contém
  `{"cidr":"192.168.20.0/24"}`. A resposta é `201` com `id`, `cidr`
  normalizado, `createdAtUtc` e `actor`.
- `DELETE /api/admin/target-cidrs/{id}` remove a autorização e responde
  `204`. A remoção e seu evento de auditoria são persistidos na mesma
  transação.
- `GET /api/admin/target-cidrs/audit?page=0&size=100` lista a auditoria do
  evento mais recente ao mais antigo. Cada item contém `id`, `cidr`, `action`,
  `actor` e `changedAtUtc`; ações incluem `ADD`, `REMOVE` e `BOOTSTRAP`.

As duas consultas retornam `items`, `total` e `nextPage`, com tamanho padrão
100 e máximo 1000. O cadastro aceita somente IPv4/IPv6 literal, normaliza a
rede e rejeita CIDRs com mais de 256 endereços, duplicados ou que incluam
endereços bloqueados pela política de segurança (`400` para valor inválido e
`409` para duplicado). Não há endpoint para editar ou apagar eventos de
auditoria. A política atualizada é usada sem reinício.

### Cadastro de dispositivo

```json
{
  "name": "router-01",
  "host": "192.168.1.1",
  "macAddresses": ["AA:BB:CC:DD:EE:FF", "11:22:33:44:55:66"],
  "type": "ROUTER",
  "checkType": "TCP",
  "port": 443,
  "httpPath": null,
  "expectedStatus": null,
  "intervalSeconds": 60,
  "timeoutMs": 3000
}
```

Valores aceitos:

- `macAddresses`: opcional; lista de MACs das interfaces do mesmo dispositivo,
  em formato `AA:BB:CC:DD:EE:FF` ou `AA-BB-CC-DD-EE-FF`. O campo singular
  `macAddress` continua aceito e é retornado para compatibilidade; a API também
  retorna a lista `macAddresses`.
- `type`: `ROUTER`, `SWITCH`, `SERVER`, `SITE`, `COMPUTER`, `TV`,
  `IP_CAMERA`, `MOBILE`, `OTHER`.
- `checkType`: `TCP`, `HTTP`, `ICMP`.
- `intervalSeconds`: mínimo de 10.
- `timeoutMs`: entre 100 e 10000.
- `port`: entre 1 e 65535 para TCP/HTTP; `null` para ICMP.

Para HTTP, informe `httpPath` e, opcionalmente, `expectedStatus` entre 100 e
599. O ICMP não usa porta no cadastro, mas a resposta pode ser bloqueada pelo
dispositivo, firewall ou ambiente onde o Lumenet está sendo executado. A JVM
pode recorrer ao TCP Echo na porta 7, conforme o sistema e as permissões. O host
também precisa ser aprovado pela política de CIDRs.

### Descoberta de dispositivos

Consulte `GET /api/devices/discovery/status` para saber se há CIDRs
autorizados configurados (`configured`). Na interface, escolha uma das redes
autorizadas; com apenas uma rede, a seleção é automática. Para iniciar uma
execução explícita pela API, envie um CIDR para `POST /api/devices/discovery`:

```json
{"cidr":"192.168.1.0/24"}
```

A resposta contém `candidates`, uma lista de objetos com `host` (o IP
encontrado). A descoberta não identifica o nome nem o tipo do dispositivo.
Somente endereços que responderem à sonda de alcance e passarem novamente
pela política de alvos são incluídos. A execução é limitada a 256 endereços e 5 segundos, com
até 32 sondagens concorrentes e timeout de 250 ms por sonda. CIDRs fora de
uma única rede autorizada ou acima dos limites são recusados. A resposta não
cria dispositivos; escolha um IP para preencher o endereço do formulário manual e confirme o cadastro para que `POST /api/devices` aplique
novamente a política de alvos.

### Manutenção de endereços DHCP

O campo **Nome** do Lumenet é apenas um rótulo: não identifica o aparelho na
rede nem acompanha sozinho uma mudança de IP. Uma reserva DHCP é associada ao MAC
de uma interface do aparelho, não ao nome cadastrado. Para recuperação
automática de endereço, cadastre os aliases de todas as interfaces (Wi-Fi e
cabeada) conforme a seção de cadastro; isso não substitui uma reserva DHCP.

Como o procedimento e os nomes das opções variam entre fabricantes, use este
fluxo manual sem presumir um modelo de roteador ou nomes de dispositivos com
antecedência:

1. No momento da manutenção, selecione pelo nome cadastrado no Lumenet o
   dispositivo cujo endereço precisa ser mantido estável.
2. Confirme o MAC na lista de clientes DHCP do roteador ou diretamente no
   próprio aparelho; não deduza o MAC pelo nome cadastrado.
3. Antes de solicitar ou criar a reserva, confira as concessões DHCP existentes,
   as reservas atuais e possíveis conflitos de endereço.
4. Solicite ao responsável pela rede que associe o MAC confirmado a um IP
   disponível dentro de um CIDR autorizado no Lumenet. Para manter estáveis
   várias interfaces, solicite uma reserva separada para cada MAC.

Se você não administra o roteador, encaminhe a solicitação ao responsável pela
rede com o rótulo do dispositivo, o endereço cadastrado, o MAC confirmado, o
IP pretendido e o CIDR autorizado. Não inclua nem compartilhe credenciais.

Como alternativa à reserva, use um nome DNS local se a rede o mantiver
atualizado conforme as concessões DHCP; esse nome precisa resolver para um
endereço dentro de um CIDR autorizado. O Lumenet não integra com roteadores,
não consulta concessões DHCP e não cria reservas. A recuperação por MAC é
limitada aos CIDRs autorizados diretamente conectados, às sondagens de alcance
permitidas e ao limite de 256 endereços; ela não é uma integração com DHCP e
não cobre redes roteadas ou fora da política.

Depois que a reserva for criada:

5. Renove a concessão DHCP no próprio dispositivo, pelas configurações de rede
   do sistema operacional ou reconectando sua interface de rede. Confirme nas
   configurações do dispositivo qual IP ele recebeu. Reiniciar toda a rede não
   é o procedimento padrão; se a concessão não atualizar, peça ajuda ao
   responsável pela rede.
6. Se o IP recebido for diferente do campo `Host`, aguarde uma verificação
   agendada. O Lumenet atualiza o endereço e repete a verificação se encontrar
   um único MAC cadastrado dentro dos limites descritos acima. Caso contrário,
   atualize manualmente o dispositivo com `PUT /api/devices/{id}` usando um
   token `ADMIN`. Envie o corpo completo do cadastro (`name`, `host`,
   `macAddresses`, `type`, `checkType`, `port`, `httpPath`, `expectedStatus`,
   `intervalSeconds` e `timeoutMs`), preservando os valores atuais dos campos
   que não mudaram. O campo legado `macAddress` também é aceito. Se o dispositivo
   ainda não estiver cadastrado, use `POST /api/devices` depois da reserva. A
   API valida o novo endereço pela política de CIDRs autorizados.
7. Se usar DNS local, confirme que o nome configurado em `Host` resolve para
   endereço autorizado; por exemplo, no PowerShell, consulte
   `Resolve-DnsName -Name "<nome-dns-local>"` e compare os endereços retornados
   com os CIDRs autorizados. A política do Lumenet também valida a resolução ao
   salvar o cadastro e ao conectar.
8. Aguarde a próxima verificação agendada do dispositivo e atualize a lista de
   dispositivos no Lumenet para consultar o resultado mais recente. O intervalo
   configurado determina o tempo mínimo entre verificações; atualizar a lista
   apenas consulta os resultados, não inicia uma verificação. Confirme que a
   verificação ocorreu depois da manutenção e que o resultado indica sucesso.

### Ingestão e consulta de logs

#### Como funciona

O monitoramento e a ingestão de logs são processos diferentes:

1. O Lumenet verifica a disponibilidade dos dispositivos e abre ou fecha
   incidentes conforme os resultados.
2. Separadamente, um administrador ou uma integração envia eventos de rede
   para `POST /api/logs`. O Lumenet valida e armazena os registros aceitos.
3. Na aba **Incidentes**, selecione **Ver logs**. A lista mostra os eventos
   armazenados no intervalo do incidente. **Carregar logs** consulta novamente
   esse intervalo, usando a janela informada.

O Lumenet não coleta logs automaticamente do dispositivo monitorado, de
firewalls ou de switches. A fonte precisa enviar os eventos à API ou usar um
coletor/script que faça isso. Um incidente pode existir sem nenhum log.

A janela é de **1 a 60 minutos**, com padrão de 5, e é aplicada aos dois
extremos do intervalo:

- **Incidente aberto:** da abertura menos a janela até o momento da consulta
  mais a janela.
- **Incidente fechado:** da abertura menos a janela até o fechamento mais a
  janela.

Os limites são inclusivos e as datas da tela estão em UTC. A consulta relaciona
logs ao incidente **somente pelo horário**: ela pode mostrar eventos de outras
origens e não comprova que um evento causou o incidente. A janela não significa
apenas os últimos cinco minutos.

#### Teste rápido pelo PowerShell

Com o Lumenet em execução e um incidente **aberto**, o exemplo abaixo envia um
evento fictício com o horário atual. Ele fica salvo no banco e, por ser uma
negação (`DENY`), pode aparecer também nas métricas. Use um ambiente de teste
se não quiser misturar esse registro com dados reais.

1. Abra o PowerShell. Se a aplicação não estiver em `localhost:8080`, ajuste o
   endereço nos comandos.
2. Faça login com uma conta **ADMIN** do Lumenet:

   ```powershell
   $cred = Get-Credential -Message "Entre com o administrador do Lumenet"
   $login = @{
       username = $cred.UserName
       password = $cred.GetNetworkCredential().Password
   } | ConvertTo-Json

   $auth = Invoke-RestMethod -Uri "http://localhost:8080/api/auth/login" `
       -Method Post -ContentType "application/json" -Body $login
   $headers = @{ Authorization = "Bearer $($auth.accessToken)" }
   ```

   A janela de credenciais é do Windows, mas recebe o usuário e a senha do
   **Lumenet**, não necessariamente os do Windows. Não compartilhe a senha ou o
   token. Se o login falhar, corrija as credenciais antes de continuar.

3. Envie o evento de teste:

   ```powershell
   $log = @{
       lines = @(@{
           timestamp = (Get-Date).ToUniversalTime().ToString("o")
           source_device = "teste"
           action = "DENY"
           source_address = "192.0.2.10"
           destination_address = "192.0.2.20"
           destination_port = 443
           protocol = "TCP"
       })
   } | ConvertTo-Json -Depth 4

   Invoke-RestMethod -Uri "http://localhost:8080/api/logs" `
       -Method Post -Headers $headers -ContentType "application/json" -Body $log
   ```

4. Confira se a resposta mostra `accepted` igual a `1` e `rejected` vazio. Na
   interface, abra o incidente e clique em **Carregar logs**: deve aparecer
   uma linha com origem `teste`. Ela é fictícia e não representa tráfego real
   nem necessariamente pertence ao dispositivo do incidente.

#### Envio de eventos reais

Configure o equipamento, coletor ou script responsável pelos eventos para
autenticar-se em `POST /api/auth/login` com uma conta `ADMIN` e enviar lotes
para `POST /api/logs`, com o token no cabeçalho
`Authorization: Bearer <token>` e `Content-Type: application/json`. Tokens
expiram em 15 minutos; a integração precisa obter outro quando necessário.
Proteja as credenciais e o token, e use uma conexão segura em produção.

O Lumenet recebe o formato abaixo; ele não interpreta diretamente formatos
específicos de fabricantes. Quando necessário, o coletor deve convertê-los para
esses campos antes do envio:

```json
{
  "lines": [
    {"timestamp":"2026-12-05T12:30:00Z","source_device":"firewall-01","action":"DENY","source_address":"192.168.1.10","destination_address":"203.0.113.20","destination_port":443,"protocol":"TCP"},
    {"timestamp":"2026-12-05T12:31:00Z","source_device":"switch-01","action":"ALLOW","source_address":"192.168.1.11","destination_address":"203.0.113.21","destination_port":80,"protocol":"TCP"}
  ]
}
```

Todos os campos são obrigatórios:

| Campo | Conteúdo |
|---|---|
| `timestamp` | Data e hora do evento em ISO 8601 com fuso, por exemplo `2026-12-05T12:30:00Z` |
| `source_device` | Nome não vazio da origem que registrou o evento |
| `action` | `ALLOW`, `DENY` ou `DROP` |
| `source_address`, `destination_address` | Endereços IPv4 ou IPv6 |
| `destination_port` | Número inteiro de 1 a 65535, inclusive para `ICMP` |
| `protocol` | `TCP`, `UDP` ou `ICMP` |

Cada lote aceita até 500 objetos e 256 KB. A resposta informa `accepted` e uma
lista `rejected`, cujos itens incluem `lineNumber` e `reason`; os demais
registros válidos do lote podem ser aceitos. A integração deve verificar essa
resposta e tratar registros rejeitados, em vez de assumir que todos foram
armazenados.

#### Se nenhum log aparecer

- Confirme que a fonte enviou eventos e que a resposta indicou registros
  aceitos; verifique os motivos em `rejected`.
- Confira o horário e fuso do evento, a abertura e o fechamento do incidente e
  a janela selecionada. Para um incidente fechado, um teste enviado muito depois
  do fechamento não aparecerá nessa consulta.
- Uma resposta HTTP `401` indica autenticação necessária ou token expirado;
  faça login novamente. Uma resposta `403` indica que a conta não tem permissão
  de `ADMIN` para enviar logs.
- Confira o endereço e a porta da API. Se necessário, use a consulta
  `GET /api/logs` com um token válido para verificar os eventos armazenados
  independentemente do incidente.

## Testes

Suíte Java e testes de integração com Maven:

```powershell
mvn test
mvn verify
```

Testes que usam Testcontainers exigem Docker disponível.

Testes JavaScript da interface:

```powershell
node --test src/test/js/*.test.mjs
```

A pipeline do GitHub Actions executa `mvn verify` com Java 25 e valida o padrão
das mensagens de commit.

## Segurança

- Senhas dos usuários iniciais são armazenadas com BCrypt.
- A API usa JWT com expiração de 15 minutos.
- O login limita tentativas repetidas por usuário.
- A interface não usa `localStorage`, `sessionStorage` ou cookies para o token.
- Respostas da interface incluem cabeçalhos de segurança, incluindo CSP.
- A política de alvos começa negando tudo e valida os destinos contra CIDRs
  persistidos, administrados por `ADMIN` e auditados; recusa endereços de
  metadados e redes link-local.
- A descoberta de rede é explícita, exclusiva de `ADMIN` e limitada a uma
  sonda de alcance, 256 endereços e 5 segundos por execução; não varre portas nem cadastra
  candidatos automaticamente.
- Uma linha excedente de ingestão é rejeitada com HTTP 413 antes da validação.

## Autor

**Luís Henrique De Oliveira Ruppenthal**
[GitHub](https://github.com/LuisRuppenthal/Lumenet)
