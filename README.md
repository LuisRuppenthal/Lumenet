# Lumenet

O Lumenet é uma aplicação de monitoramento de rede baseada em Spring Boot.
Ela cadastra dispositivos, verifica conectividade por TCP, HTTP ou ICMP e
permite consultar incidentes e correlacioná-los com logs enviados por uma
integração.

A interface web usa HTML, CSS e JavaScript puros e é servida pela própria
aplicação. PostgreSQL guarda os dados e o Flyway aplica as migrações.

[![CI](https://github.com/LuisRuppenthal/Lumenet/actions/workflows/ci.yml/badge.svg)](https://github.com/LuisRuppenthal/Lumenet/actions/workflows/ci.yml)

## Funcionalidades

- Cadastro, edição, consulta e desativação de dispositivos.
- Verificações TCP, HTTP e ICMP com intervalo e tempo limite configuráveis.
- Incidentes e logs correlacionados podem ser consultados. Sem evidência atual
  de identidade, os resultados são indeterminados e não abrem nem fecham
  incidentes automaticamente.
- Interface web para dispositivos, incidentes, logs e métricas.
- Ingestão em lote de logs de rede com validação individual dos registros.
- Consulta paginada de dispositivos, verificações, incidentes e logs.
- Métricas de disponibilidade, instabilidade e negações por incidente.
- Autenticação JWT com perfis `ADMIN` e `READER`.
- Política persistida de CIDRs autorizados, com inclusão, remoção e auditoria.
- Descoberta opcional de candidatos em uma rede autorizada.
- Edição manual de endereço e uso de DNS local autorizado.

Para a versão 1.0, o agente Windows, a recuperação automática por MAC,
multicliente/locais e alertas estão adiados. A coleta experimental permanece
desabilitada: a conectividade observada não confirma a identidade do dispositivo.
Consequentemente, as verificações atuais não abrem nem fecham incidentes
automaticamente. A consulta de incidentes existentes continua disponível.
Esta decisão não declara que a versão 1.0 já está pronta para publicação.
O histórico versionado em `GET /api/v2/devices/{deviceId}/checks` distingue
conectividade, identidade e resultado; o histórico legado não representa um
resultado indeterminado como sucesso.

## Arquitetura

```text
Navegador
   |
   +--> Arquivos estáticos --> HTML / CSS / JavaScript
   |
   +--> API REST /api
          |
          +--> Controller
          +--> Service
          +--> Repository (Spring Data JPA)
                   |
                   +--> PostgreSQL
                          |
                          +--> Flyway
```

A aplicação está organizada em módulos por responsabilidade:

| Módulo | Responsabilidade |
|---|---|
| `auth` | Usuários iniciais, login, BCrypt e JWT |
| `device` | Dispositivos, validação e política de alvos |
| `check` | Verificações, histórico e agendamento |
| `incident` | Abertura e fechamento de incidentes |
| `log` | Ingestão, validação e consulta de eventos |
| `dashboard` | Disponibilidade e métricas operacionais |
| `web` | Interface estática e cabeçalhos HTTP de segurança |

## Tecnologias

| Categoria | Tecnologia |
|---|---|
| Plataforma | Java 25 e Spring Boot 3.5.7 |
| Dados | PostgreSQL 17, Spring Data JPA, Hibernate e Flyway |
| Segurança | Spring Security Crypto, BCrypt e JWT |
| Interface | HTML, CSS e JavaScript sem framework |
| Build | Maven |
| Containers | Docker e Docker Compose |
| Testes | JUnit 5, Spring Boot Test, Testcontainers e Node.js |

## Pré-requisitos

Escolha um dos modos abaixo.

### Docker

- Docker com Docker Compose.

### Execução local

- JDK 25.
- Maven.
- PostgreSQL acessível localmente ou iniciado pelo Compose.
- Node.js para os testes JavaScript.

## Configuração

Copie o modelo de ambiente:

```powershell
Copy-Item .env.example .env
```

Defina valores fortes para as senhas e gere uma chave JWT aleatória com pelo
menos 32 bytes:

```powershell
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 32
$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)
$rng.Dispose()
```

Use o resultado gerado em `JWT_SECRET`. Não reutilize o segredo entre ambientes.

| Variável | Docker Compose | Execução local |
|---|---|---|
| `POSTGRES_PASSWORD` | Obrigatória; senha do PostgreSQL | Não usada pelo Maven |
| `JWT_SECRET` | Obrigatória; chave de assinatura JWT | Obrigatória |
| `LUMENET_ADMIN_USERNAME` | Obrigatória no Compose | Opcional; padrão vazio |
| `LUMENET_ADMIN_PASSWORD` | Obrigatória no Compose | Obrigatória para criar o usuário inicial |
| `LUMENET_READER_USERNAME` | Obrigatória no Compose | Opcional; padrão vazio |
| `LUMENET_READER_PASSWORD` | Obrigatória no Compose | Obrigatória para criar o usuário leitor |
| `DB_URL` | Configurada pelo Compose | Padrão local: `jdbc:postgresql://localhost:5432/lumenet` |
| `DB_USERNAME` | Configurado pelo Compose | Padrão local: `lumenet` |
| `DB_PASSWORD` | Configurada com `POSTGRES_PASSWORD` | Obrigatória |
| `SERVER_PORT` | Não parametrizada pelo Compose | Padrão: `8080` |
| `SERVER_ADDRESS` | `0.0.0.0` no contêiner; porta publicada somente no host local | Padrão: `127.0.0.1` |

O Maven não carrega o `.env` automaticamente.

## Execução rápida com Docker

Na raiz do projeto:

```powershell
docker compose up -d --build
```

Serviços:

- Aplicação e interface: <http://localhost:8080/>
- PostgreSQL: `localhost:5432`

O Compose espera o banco ficar saudável. Depois, o Flyway aplica as migrações
automaticamente.

A API fica acessível apenas na própria máquina por padrão. O desenho do futuro
vínculo de agentes, inclusive os requisitos para acesso remoto seguro, está em
[vínculo seguro do agente](src/main/resources/agent-binding.md); o agente e seu
canal de comunicação ainda não estão disponíveis.

```powershell
docker compose logs -f lumenet
docker compose down
```

Os dados persistem no volume `lumenet-postgres`. Para remover também o banco:

```powershell
docker compose down -v
```

## Execução local

Inicie o PostgreSQL:

```powershell
docker compose up -d postgres
```

Carregue as variáveis no PowerShell e inicie a aplicação:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/lumenet"
$env:DB_USERNAME = "lumenet"
$env:DB_PASSWORD = "<senha do banco>"
$env:JWT_SECRET = "<chave aleatória com pelo menos 32 bytes>"
$env:LUMENET_ADMIN_USERNAME = "admin"
$env:LUMENET_ADMIN_PASSWORD = "<senha forte do administrador>"
$env:LUMENET_READER_USERNAME = "reader"
$env:LUMENET_READER_PASSWORD = "<senha forte do leitor>"

mvn spring-boot:run
```

Depois, abra <http://localhost:8080/>.

## Primeiro acesso

Os usuários iniciais são definidos pelas variáveis de ambiente. Faça login pela
interface ou pela API:

```powershell
$body = @{
    username = "admin"
    password = "<senha do administrador>"
} | ConvertTo-Json

$response = Invoke-RestMethod `
    -Uri "http://localhost:8080/api/auth/login" `
    -Method Post `
    -ContentType "application/json" `
    -Body $body

$token = $response.accessToken
$headers = @{ Authorization = "Bearer $token" }
```

Os tokens expiram em 15 minutos e são mantidos somente na memória da página.
Um recarregamento exige novo login.

- `ADMIN`: cadastra e altera dispositivos, envia logs e administra CIDRs.
- `READER`: consulta dispositivos, verificações, incidentes, logs e métricas.
- Um usuário sem token recebe `401`; um `READER` em uma operação de escrita
  recebe `403`.

## Interface web

Na primeira instalação não há CIDRs autorizados e nenhum alvo pode ser
verificado. Entre como `ADMIN`, abra **Administração de CIDRs** e confirme os
CIDRs da rede que a aplicação está autorizada a monitorar.

A interface contém:

- dispositivos, com última verificação e latência;
- cadastro manual de dispositivos, disponível para `ADMIN`;
- descoberta secundária de candidatos, disponível para `ADMIN`;
- incidentes abertos e fechados;
- logs ao redor de um incidente;
- métricas por período;
- administração e auditoria de CIDRs, disponíveis somente para `ADMIN`.

Ao cadastrar um dispositivo, informe nome, endereço, tipo, protocolo, porta ou
caminho HTTP, intervalo e tempo limite. Para HTTP, o caminho e o status
esperado são obrigatórios. Para ICMP, não há porta. Os tipos aceitos são
`ROUTER`, `SWITCH`, `SERVER`, `SITE`, `COMPUTER`, `TV`, `IP_CAMERA`, `MOBILE`
e `OTHER`.

Uma verificação HTTP não segue redirecionamentos. O ICMP depende de alcance do
sistema operacional e das permissões da JVM; em alguns ambientes pode usar o
TCP Echo na porta 7.

## Política de CIDRs

Somente CIDRs persistidos e autorizados podem ser usados em novos cadastros,
descobertas e verificações. A política começa negando todos os destinos.

Regras:

- cada entrada precisa ser um CIDR IPv4 ou IPv6 literal válido;
- um CIDR pode conter no máximo 256 endereços;
- duplicados são recusados;
- metadados de nuvem, link-local e loopback fora do desenvolvimento são
  bloqueados;
- alterações são auditadas como `ADD`, `REMOVE` ou `BOOTSTRAP`;
- remoções são persistidas junto com seu evento de auditoria;
- a auditoria é append-only e não possui endpoint de alteração ou exclusão.

Todas as rotas de `/api/admin/target-cidrs` exigem `ADMIN`. Alterações pela
interface exigem confirmação explícita.

### Migração de configuração legada

`LUMENET_ALLOWED_TARGET_CIDRS` é aceito somente como entrada de bootstrap em
instalações existentes. Os valores separados por vírgula são normalizados e
importados uma única vez para o banco, em uma transação.

Depois do bootstrap:

- os registros persistidos no banco são a única fonte da política;
- alterar ou remover a variável não altera o banco;
- uma lista vazia continua negando todos os destinos;
- remova a variável do ambiente após concluir a migração.

## API

| Recurso | Método e rota | Acesso |
|---|---|---|
| Login | `POST /api/auth/login` | Público |
| CIDRs | `GET, POST /api/admin/target-cidrs` | `ADMIN` |
| Remover CIDR | `DELETE /api/admin/target-cidrs/{id}` | `ADMIN` |
| Auditoria | `GET /api/admin/target-cidrs/audit` | `ADMIN` |
| Dispositivos | `GET, POST /api/devices` | `GET`: ambos; `POST`: `ADMIN` |
| Status da descoberta | `GET /api/devices/discovery/status` | Ambos |
| Descoberta | `POST /api/devices/discovery` | `ADMIN` |
| Dispositivo | `GET, PUT, DELETE /api/devices/{id}` | `GET`: ambos; escrita: `ADMIN` |
| Histórico | `GET /api/devices/{deviceId}/checks?from=&to=` | Ambos |
| Incidentes | `GET /api/incidents?status=OPEN\|CLOSED` | Ambos |
| Logs do incidente | `GET /api/incidents/{id}/logs?window=5` | Ambos |
| Ingestão de logs | `POST /api/logs` | `ADMIN` |
| Consulta de logs | `GET /api/logs` | Ambos |
| Disponibilidade | `GET /api/dashboard/uptime?from=&to=` | Ambos |
| Instabilidade | `GET /api/dashboard/unstable?from=&to=` | Ambos |
| Negações | `GET /api/dashboard/incident-denials?from=&to=` | Ambos |

Consultas paginadas usam `page=0&size=100`. O tamanho máximo é `1000`.
Datas e horários são enviados como instantes ISO-8601 em UTC, por exemplo
`2026-12-05T12:00:00Z`.

### Cadastro de dispositivo

```json
{
  "name": "router-01",
  "host": "192.168.1.1",
  "macAddresses": ["AA:BB:CC:DD:EE:FF"],
  "type": "ROUTER",
  "checkType": "TCP",
  "port": 443,
  "httpPath": null,
  "expectedStatus": null,
  "intervalSeconds": 60,
  "timeoutMs": 3000
}
```

- `intervalSeconds`: mínimo de 10.
- `timeoutMs`: entre 100 e 10000.
- `port`: entre 1 e 65535 para TCP/HTTP; `null` para ICMP.
- `httpPath`: obrigatório para HTTP e deve começar com `/`.
- `expectedStatus`: obrigatório para HTTP e deve estar entre 100 e 599.
- `macAddresses`: opcional; aceita também o formato `AA-BB-CC-DD-EE-FF`.
- `macAddress` permanece aceito como campo legado pela API.

O endereço do dispositivo é validado pelo DNS e pela política de CIDRs no
cadastro e antes da conexão. Alvos fora da política são recusados.

### Descoberta de dispositivos

A descoberta é secundária, explícita e limitada a uma rede autorizada.

```json
{"cidr":"192.168.1.0/24"}
```

Envie para `POST /api/devices/discovery` como `ADMIN`. Cada execução:

- aceita no máximo 256 endereços;
- dura no máximo 5 segundos;
- usa até 32 sondagens simultâneas;
- limita cada sonda a 250 ms;
- não escaneia portas;
- não cria nem verifica candidatos automaticamente.

O administrador seleciona um candidato e usa o cadastro manual normal para
criar o dispositivo. O endereço é validado novamente nessa operação.

### Manutenção de endereços DHCP

O nome do dispositivo no Lumenet é apenas um rótulo e não acompanha mudanças de
IP; a reserva DHCP é associada ao MAC. Para solicitar ou criar uma reserva sem presumir um modelo de roteador:

1. Selecione pelo nome cadastrado no Lumenet o dispositivo que
   será ajustado.
2. Confirme o MAC na lista de clientes DHCP ou no próprio dispositivo.
3. Confira as concessões DHCP existentes, as reservas atuais e possíveis
   conflitos de endereço.
4. Depois, associe o MAC confirmado a um IP disponível dentro de um CIDR autorizado.

Se você não administra o roteador, encaminhe ao responsável da rede os dados:
o rótulo do dispositivo, o endereço cadastrado, o MAC confirmado, o IP pretendido e o CIDR autorizado. Não inclua nem compartilhe credenciais. O Lumenet não integra com roteadores, não consulta concessões DHCP e não altera reservas ou concessões.

Depois da reserva, renove a concessão DHCP no próprio dispositivo. Confirme nas
informações de rede qual IP ele recebeu. Reiniciar toda a rede não é
necessário como procedimento padrão. Atualize o `Host` pela edição ou por
`PUT /api/devices/{id}` com um token `ADMIN` e o corpo completo do cadastro; se
for um dispositivo novo, use `POST /api/devices` depois da reserva. O Lumenet
valida o endereço pela política de CIDRs autorizados.

Como alternativa à reserva, use um DNS local atualizado pelo roteador e
confirme a resolução com `Resolve-DnsName -Name <nome>`. Confira todos os
endereços retornados. A política do Lumenet também valida a resolução. A
alteração do `Host` não inicia uma verificação; aguarde a próxima verificação agendada
e confirme que o resultado indica sucesso de conectividade. Este
resultado não confirma a identidade.

### Recuperação de endereço por MAC

É possível cadastrar MACs de interfaces, mas a recuperação automática de
endereço está adiada e não é executada. Use DNS local autorizado ou atualização
manual do `Host`. A investigação da coleta IPv4, seus resultados e limitações
estão em [ipv4-collection-assessment.md](src/main/windows-agent/ipv4-collection-assessment.md).

## Ingestão de logs

O monitoramento e a ingestão são independentes: a verificação registra
conectividade, enquanto um `ADMIN` ou integração envia eventos por
`POST /api/logs`. Sem evidência de identidade, verificações não abrem nem
fecham incidentes automaticamente.

Exemplo:

```json
{
  "lines": [
    {
      "timestamp": "2026-12-05T12:30:00Z",
      "source_device": "firewall-01",
      "action": "DENY",
      "source_address": "192.168.1.10",
      "destination_address": "203.0.113.20",
      "destination_port": 443,
      "protocol": "TCP"
    }
  ]
}
```

Campos obrigatórios:

| Campo | Conteúdo |
|---|---|
| `timestamp` | Data e hora ISO-8601 com fuso horário |
| `source_device` | Nome não vazio da origem |
| `action` | `ALLOW`, `DENY` ou `DROP` |
| `source_address` | Endereço IPv4 ou IPv6 |
| `destination_address` | Endereço IPv4 ou IPv6 |
| `destination_port` | Inteiro de 1 a 65535 |
| `protocol` | `TCP`, `UDP` ou `ICMP` |

Cada lote aceita até 500 linhas e 256 KB. Linhas inválidas são devolvidas
individualmente com número e motivo; registros válidos podem ser aceitos no
mesmo lote. Lotes acima de 256 KB são recusados com `413`.

Ao consultar os logs de um incidente, a janela aceita de 1 a 60 minutos e usa
5 como padrão. A janela é aplicada à abertura e ao fechamento:

- incidente aberto: da abertura menos a janela até a consulta mais a janela;
- incidente fechado: da abertura menos a janela até o fechamento mais a janela.

A consulta relaciona os registros pelo horário. Ela não comprova que um log
causou o incidente.

## Testes

```powershell
mvn test
mvn verify
```

Testes que usam Testcontainers exigem Docker disponível.

Testes JavaScript da interface:

```powershell
node --test src/test/js/*.test.mjs
```

O GitHub Actions executa `mvn --batch-mode --no-transfer-progress verify` com
Java 25 e valida o formato das mensagens de commit.

## Segurança

- Senhas iniciais são armazenadas com BCrypt.
- O JWT expira em 15 minutos.
- O login limita tentativas repetidas por usuário.
- O token não é armazenado em `localStorage`, `sessionStorage`, cookies ou URL.
- Dados de teste são sintéticos; logs de empregadores não entram no projeto.
- As respostas da interface incluem cabeçalhos de segurança e CSP.
- Nenhum dado da API é inserido em HTML por `innerHTML`, `outerHTML`,
  `insertAdjacentHTML`, `document.write` ou `eval`.
- DNS e destinos monitorados são validados novamente contra a política de
  alvos, inclusive antes de uma conexão.
- HTTP não segue redirecionamentos.
- A descoberta é explícita, exclusiva de `ADMIN`, limitada e não varre portas.
- Segredos são fornecidos por variáveis de ambiente e não ficam versionados.
- O arquivo `.env` e arquivos de IDE, builds e logs são ignorados pelo Git.

## Autor

**Luís Henrique De Oliveira Ruppenthal**

- [GitHub](https://github.com/LuisRuppenthal)
- [Repositório Lumenet](https://github.com/LuisRuppenthal/Lumenet)
