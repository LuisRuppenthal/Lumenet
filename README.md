# Lumenet

API para monitoramento de dispositivos de rede e correlação de incidentes com
logs. O sistema verifica a disponibilidade de roteadores, switches, servidores
e sites, registra falhas e reúne os eventos de rede próximos a cada incidente
para ajudar a investigar o que aconteceu.

---

## Funcionalidades

- Cadastro, consulta, atualização e desativação de dispositivos
- Verificações periódicas de disponibilidade por TCP ou HTTP, com registro de
  resultado e latência
- Abertura de incidentes após três falhas consecutivas e fechamento quando o
  dispositivo volta a responder
- Recebimento de logs em lote, com validação independente de cada linha
- Consulta paginada de dispositivos, verificações, incidentes e logs
- Consulta dos logs próximos a um incidente
- Métricas de disponibilidade, dispositivos mais instáveis e negações próximas
  a incidentes
- Autenticação por token JWT e perfis **ADMIN** e **READER**
- Lista de CIDRs permitidos para controlar os alvos que podem ser monitorados

O projeto também inclui uma interface web para consultar dispositivos,
incidentes, logs próximos a incidentes e métricas.

---

## Tecnologias

- Java 25
- Spring Boot 3.5.7
- Spring Data JPA / Hibernate
- Spring Security Crypto e JWT
- PostgreSQL 17
- Flyway
- Maven
- Docker e Docker Compose
- JUnit, Spring Boot Test e Testcontainers

---

## Pré-requisitos

- Docker com Docker Compose
- Java 25 e Maven, para executar ou testar a aplicação fora do Docker

---

## Configuração obrigatória

O projeto não versiona credenciais. Antes de iniciar com Docker, crie o arquivo
`.env` a partir do exemplo:

```powershell
Copy-Item .env.example .env
```

Edite `.env` e defina senhas fortes para o banco e para os usuários iniciais,
além de uma chave JWT aleatória com pelo menos 32 bytes. Para gerar uma chave
em PowerShell:

```powershell
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 32
$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)
$rng.Dispose()
```

Copie o valor gerado para `JWT_SECRET`. Não reutilize essa chave em ambientes
compartilhados ou de produção.

### Variáveis de ambiente

| Variável | Descrição |
|---|---|
| `POSTGRES_PASSWORD` | Senha do usuário do PostgreSQL no Docker |
| `JWT_SECRET` | Chave usada para assinar tokens; deve ter pelo menos 32 bytes |
| `LUMENET_ADMIN_USERNAME` | Nome do usuário inicial com perfil ADMIN |
| `LUMENET_ADMIN_PASSWORD` | Senha do usuário inicial com perfil ADMIN |
| `LUMENET_READER_USERNAME` | Nome do usuário inicial com perfil READER |
| `LUMENET_READER_PASSWORD` | Senha do usuário inicial com perfil READER |
| `LUMENET_ALLOWED_TARGET_CIDRS` | CIDRs permitidos para os alvos monitorados, separados por vírgula |
| `DB_URL` | URL JDBC do banco; padrão local: `jdbc:postgresql://localhost:5432/lumenet` |
| `DB_USERNAME` | Usuário do banco; padrão local: `lumenet` |
| `DB_PASSWORD` | Senha do banco ao executar a aplicação fora do Docker |
| `SERVER_PORT` | Porta local da API; padrão: `8080` |

Uma lista vazia em `LUMENET_ALLOWED_TARGET_CIDRS` não permite nenhum alvo.
Configure apenas redes que você tem autorização para monitorar; endereços de
metadados de nuvem e link-local são sempre recusados.

---

## Como rodar com Docker

Depois de preencher o `.env`, execute na raiz do projeto:

```bash
docker compose up -d --build
```

A API ficará disponível em:

- **API:** http://localhost:8080
- **Interface web:** http://localhost:8080/

O Docker Compose inicia o PostgreSQL, aguarda o banco ficar saudável e então
inicia a aplicação. O Flyway aplica as migrations automaticamente na
inicialização. Para encerrar os containers:

```bash
docker compose down
```

Os dados do PostgreSQL ficam no volume `lumenet-postgres` e são mantidos ao
encerrar os containers.

---

## Primeiro acesso

Os usuários iniciais são configurados pelas variáveis
`LUMENET_ADMIN_USERNAME`, `LUMENET_ADMIN_PASSWORD`,
`LUMENET_READER_USERNAME` e `LUMENET_READER_PASSWORD`.

Faça login em `POST /api/auth/login` com o nome de usuário e a senha
configurados. Use o token recebido no cabeçalho `Authorization: Bearer <token>`
nas demais rotas da API. Os tokens expiram em 15 minutos.

- **ADMIN:** pode cadastrar, alterar e desativar dispositivos, além de enviar
  logs.
- **READER:** pode consultar dispositivos, verificações, incidentes, logs e
  métricas, sem alterar dados.

## Interface web

Abra http://localhost:8080/ e entre com um dos usuários iniciais configurados
no `.env`. A tela de dispositivos mostra a última verificação das últimas 24
horas; a tela de incidentes permite alternar entre abertos e fechados e
carregar os logs ao redor de cada incidente; o painel apresenta as métricas
para o período escolhido. Use **Atualizar** para buscar os dados novamente.

O token fica somente em memória na página. Ao recarregá-la, faça login
novamente. A imagem abaixo ilustra a tela com dados sintéticos:

![Interface Lumenet com dados sintéticos](src/main/resources/static/images/interface-sintetica.svg)

### Verificação manual dos achados da interface

Os testes automatizados de SF-08 e SF-09 passaram e os achados ficaram
registrados como **não reproduzidos**. O roteiro abaixo permite conferi-los
manualmente em ambiente local isolado; os testes correspondentes são
`render.security.test.mjs`, `api.test.mjs` e `StaticAssetsSecurityTest`.

- **SF-08 — XSS na exibição de dados:** em um ambiente de teste com um alvo
  autorizado, crie um dispositivo de nome literal
  `<img src=x onerror=alert(1)>`. Gere um incidente de teste e envie um log
  sintético cuja origem seja `<script>alert(1)</script>`. Abra Dispositivos e,
  depois, Incidentes → **Ver logs** → **Carregar logs**. Os valores devem
  aparecer como texto, sem executar código ou abrir diálogo; confira também a
  CSP na resposta da página. Não use dados ou destinos reais.
- **SF-09 — armazenamento inseguro do token:** faça login e confira as abas
  Application/Storage e Network das ferramentas do navegador. O token não
  deve aparecer em localStorage, sessionStorage, cookies ou URL; a chamada
  autenticada o envia no cabeçalho Authorization. Recarregue a página: o
  formulário de login deve reaparecer, sem dados autenticados até novo login.

---

## API

As rotas principais são:

| Recurso | Rotas | Acesso |
|---|---|---|
| Autenticação | `POST /api/auth/login` | Público |
| Dispositivos | `/api/devices` e `/api/devices/{id}` | Consulta: ADMIN e READER; alterações: ADMIN |
| Histórico de verificações | `GET /api/devices/{deviceId}/checks` | ADMIN e READER |
| Incidentes | `GET /api/incidents` e `/api/incidents/{id}/logs` | ADMIN e READER |
| Logs | `POST /api/logs` para ingestão; `GET /api/logs` para consulta | Ingestão: ADMIN; consulta: ADMIN e READER |
| Métricas | `GET /api/dashboard/uptime`, `/api/dashboard/unstable` e `/api/dashboard/incident-denials` | ADMIN e READER |

Consultas paginadas usam `page` e `size`; o tamanho padrão é 100 e o máximo é
1000 registros. A lista de incidentes também exige o parâmetro `status`. As
três métricas recebem o período pelos parâmetros `from` e `to`.

### Formato para envio de logs

Envie para `POST /api/logs` um corpo UTF-8 com um objeto JSON por linha e o
cabeçalho `Content-Type: application/json`. Cada linha deve conter os campos
abaixo:

```json
{"timestamp":"2026-12-05T12:30:00Z","source_device":"firewall-01","action":"DENY","source_address":"192.168.1.10","destination_address":"203.0.113.20","destination_port":443,"protocol":"TCP"}
{"timestamp":"2026-12-05T12:31:00Z","source_device":"switch-01","action":"ALLOW","source_address":"192.168.1.11","destination_address":"203.0.113.21","destination_port":80,"protocol":"TCP"}
```

`action` aceita `ALLOW`, `DENY` ou `DROP`; `protocol` aceita `TCP`, `UDP` ou
`ICMP`. O timestamp deve incluir fuso horário, os endereços devem ser IPv4 ou
IPv6 e a porta deve estar entre 1 e 65535. Um lote pode conter até 500 linhas
e 256 KB; linhas inválidas são informadas individualmente.

---

## Como rodar em desenvolvimento local

Configure o `.env` e inicie somente o banco:

```bash
docker compose up -d postgres
```

O Maven não carrega o arquivo `.env` automaticamente. No PowerShell, defina as
variáveis necessárias na sessão (usando os mesmos valores do `.env`) e inicie a
aplicação:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/lumenet"
$env:DB_USERNAME = "lumenet"
$env:DB_PASSWORD = "<senha do banco>"
$env:JWT_SECRET = "<chave aleatória com pelo menos 32 bytes>"
$env:LUMENET_ADMIN_USERNAME = "admin"
$env:LUMENET_ADMIN_PASSWORD = "<senha forte do admin>"
$env:LUMENET_READER_USERNAME = "reader"
$env:LUMENET_READER_PASSWORD = "<senha forte do reader>"
$env:LUMENET_ALLOWED_TARGET_CIDRS = "<CIDRs autorizados separados por vírgula>"
mvn spring-boot:run
```

---

## Testes

Execute a suíte de testes com:

```bash
mvn test
```

Os testes de integração que usam Testcontainers precisam de um Docker
disponível.

---

## Correções de segurança da T-26

- **SF-02 — Endereço IPv6 de metadados da AWS:** a política de alvos também
  recusa `fd00:ec2::254`, mesmo quando a lista de CIDRs inclui `::/0`.
  Teste: `DeviceValidatorTest.rejectsAwsIpv6MetadataAddressEvenWhenAllIpv6TargetsAreConfigured`.
- **SF-04 — Diferença de tempo no login:** o caminho de usuário inexistente
  compara a senha com um hash fictício antes de retornar a mesma falha de
  autenticação. Teste:
  `AuthServiceTest.rejectsUnknownUsernameWithoutIssuingToken`.
- **SF-07 — Corpo de ingestão sem limite antes da validação:** a ingestão lê o
  stream com limite de 256 KB + 1 byte e rejeita lotes excedentes com HTTP 413.
  Teste:
  `LogIngestionServiceTest.readsAtMostOneByteBeyondTheBatchLimitForUnknownContentLength`.

---

## Autor

**Luís Henrique De Oliveira Ruppenthal**
[GitHub](https://github.com/LuisRuppenthal/Lumenet)
