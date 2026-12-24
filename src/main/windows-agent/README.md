# Agente Windows: instalação e recuperação

A comunicação HTTPS, o armazenamento DPAPI e o controle local por named pipe
estão integrados, mas ainda precisam de validação ponta a ponta com o serviço
real e uma sessão elevada antes do uso em produção. Não há sondagem ou coleta
de evidências. Um candidato
IPv4 não comprova conectividade, autorização ou identidade. O computador deve
permanecer ligado; em VLANs, redes roteadas, Wi-Fi isolado ou Docker Desktop,
não se deve presumir visibilidade de dispositivos. Sem evidência validada, a
identidade continua indeterminada. Se necessário, confirme o endereço por um
canal confiável e atualize-o manualmente. Não são necessárias credenciais nem
permissões administrativas do roteador.

## Pré-requisitos e confiança

- Windows x64, Windows PowerShell 5.1 e .NET Framework 4.8; o pacote inclui
  runtime Java. A criação do pacote requer JDK 25, Maven e compilador do .NET
  Framework. As bibliotecas Jackson já utilizadas pelo projeto são incluídas
  no pacote do agente.
- A instalação e a atualização exigem administrador local. O serviço executa
  sem privilégios administrativos como `NT SERVICE\LumenetAgent`, com acesso
  somente de leitura e execução aos arquivos do programa. O Windows gerencia
  essa conta virtual, sem senha configurada pelo operador.
- Obtenha estes scripts do repositório confiável, não do ZIP recebido.
  Confirme a origem do pacote e a impressão SHA-256 do certificado de
  publicação por outro canal confiável. Não aceite uma impressão fornecida
  apenas junto do pacote.
- O certificado do publicador deve permitir assinatura de código e possuir
  cadeia confiável no Windows, incluindo certificados intermediários. A
  validação exige verificação online de revogação. Assinaturas vencidas,
  revogadas, sem cadeia confiável ou com impressão diferente são recusadas.
  A assinatura não tem carimbo de tempo: após a expiração do certificado é
  necessário assinar novamente com certificado válido e distribuir sua nova
  impressão por canal confiável.
- O certificado de produção ainda deve ser providenciado pelo mantenedor.
  Pacotes não assinados não podem ser instalados. Nunca compartilhe ou inclua
  a chave privada no pacote, no repositório ou nos comandos.

## Criar e assinar uma versão

Em uma máquina de compilação Windows, na raiz do repositório:

```powershell
.\src\main\windows-agent\Build-Agent.ps1 -OutputDirectory .\target\release-agent
.\src\main\windows-agent\Sign-Agent.ps1 -Package .\target\release-agent\LumenetAgent.zip -CertificateThumbprint '<THUMBPRINT_DO_CERTIFICADO>'
```

O segundo comando usa o certificado com chave privada já disponível em
`Cert:\CurrentUser\My`. Seu parâmetro é o thumbprint habitual do Windows
(SHA-1, 40 caracteres); ele apenas seleciona o certificado. Para publicar a
impressão de confiança exigida pelo instalador, calcule o SHA-256 do
certificado público selecionado e confirme-o por canal independente:

```powershell
$cert = Get-Item 'Cert:\CurrentUser\My\<THUMBPRINT_DO_CERTIFICADO>'
$sha = [Security.Cryptography.SHA256]::Create()
try { [BitConverter]::ToString($sha.ComputeHash($cert.RawData)).Replace('-', '') }
finally { $sha.Dispose() }
```

Distribua `LumenetAgent.zip` e `LumenetAgent.zip.p7s` juntos. A verificação
confere a assinatura dos bytes efetivamente extraídos, o publicador e a cadeia;
não há opção de ignorar essas verificações.

## Instalar, iniciar e parar

Em PowerShell **como administrador**, usando os scripts confiáveis e os
arquivos recebidos, substitua os caminhos e a impressão confirmada:

```powershell
.\src\main\windows-agent\Install-Agent.ps1 -Package 'C:\pacotes\LumenetAgent.zip' -Signature 'C:\pacotes\LumenetAgent.zip.p7s' -PublisherSha256 '<SHA256_DO_CERTIFICADO>'
Get-Service LumenetAgent
Stop-Service LumenetAgent
Start-Service LumenetAgent
```

O instalador valida antes de alterar o sistema, recusa instalação preexistente,
cria a origem `LumenetAgent` no log Application, restringe os arquivos em
`%ProgramFiles%\LumenetAgent` a SYSTEM, administradores locais e leitura da
conta do serviço, e configura início automático. Erros de inicialização e
inventário aparecem no Visualizador de Eventos, em **Logs do Windows >
Aplicativo**, origem `LumenetAgent`. Verifique também `Get-Service`:
o serviço estar em execução não significa conexão com o servidor.

## Configuração e pareamento em desenvolvimento

Sem configuração, o agente preserva o inventário local e não se comunica.
Quando disponível, a configuração fica em
`%ProgramFiles%\LumenetAgent\agent.properties`, fora de `current`, em local
gravável somente por administradores. As chaves são `server` (origem HTTPS
sem caminho), `credentialDirectory` (diretório absoluto), `commandPolling` e
`scanPolling` (ambas `false` por padrão). Caminhos nesse formato de arquivo devem duplicar cada
barra invertida. O diretório de credenciais deve existir, ser privado e ter
como proprietário a identidade do serviço; o conteúdo é protegido com DPAPI
CurrentUser. Não grave segredos no arquivo de configuração.

O instalador prepara `%ProgramFiles%\LumenetAgent\agent-data`, e o serviço
cria e verifica o subdiretório privado `credential` na inicialização. Por
exemplo, se o Windows estiver instalado em `C:`, um administrador pode criar
`agent.properties` com o conteúdo abaixo, substituindo a origem HTTPS e
ajustando o caminho caso `%ProgramFiles%` seja outro:

```properties
server=https://agente.exemplo.local:8443
credentialDirectory=C:\\Program Files\\LumenetAgent\\agent-data\\credential
commandPolling=false
scanPolling=false
```

Garanta que somente administradores possam alterar o arquivo e reinicie o
serviço para carregar a configuração. A CA privada, quando usada, precisa
ser confiável pelo runtime Java incluído no pacote; não há opção para ignorar
certificados ou nomes.

Com o canal habilitado no servidor de testes, um ADMIN autorizado solicita
um código de pareamento ou renovação. Em um console local elevado, execute
uma das operações:

```powershell
& "$env:ProgramFiles\LumenetAgent\current\AgentControl.exe" pair
& "$env:ProgramFiles\LumenetAgent\current\AgentControl.exe" renew
```

Informe o código somente quando solicitado; a entrada é oculta e não aceita
redirecionamento. Não coloque códigos ou credenciais em arquivos, argumentos,
variáveis de ambiente ou logs. O pipe rejeita conexões remotas e o serviço
autoriza somente administradores locais elevados. Antes de enviar o código,
o cliente verifica se o processo dono do pipe é o serviço registrado no Windows.

Confira o estado no servidor após a operação. Uma falha ou timeout pode
ocorrer depois do consumo do código: não repita automaticamente. Investigue
o vínculo e a auditoria; se a credencial tiver sido emitida ou renovada, mas
não tiver sido salva, revogue o vínculo e faça novo pareamento. Os testes
sintéticos não substituem a validação com o serviço real sob
`NT SERVICE\LumenetAgent`, DPAPI e uma sessão elevada. Não habilite o canal
em produção antes dessa validação e da conclusão dos controles pendentes.

Uma vez pareado e configurado, o agente envia inventário autenticado a cada
60 segundos e tenta novamente após falhas. A opção `commandPolling=true`
destina-se somente a testes sintéticos com o endpoint de comandos habilitado:
reduz o intervalo de consulta e envio do inventário para 10 segundos; o agente
informa indisponibilidade e nunca executa coleta. Antes de responder,
ele registra o identificador do comando junto à credencial protegida por DPAPI.
Repetições são recusadas mesmo após reinício ou renovação; falha na gravação
impede o processamento. São mantidos até oito comandos ainda válidos;
ao atingir esse limite, novos comandos são recusados até haver espaço.
Se o relógio retroceder, comandos são suspensos até alcançar o último horário
registrado. Não restaure uma versão antiga da credencial, pois isso também
restauraria o histórico de comandos; em recuperação não confiável, revogue
o vínculo e faça novo pareamento. Uma gravação inconclusiva deixa
`credential.pending` e bloqueia novas operações de vínculo e comandos.
Nesse caso, pare o serviço, confirme o encerramento dos processos de
armazenamento, revogue o vínculo no servidor e faça uma recuperação segura da
instalação antes de parear novamente; não apague a marca enquanto uma gravação
puder estar em andamento.

### Busca IPv4 experimental

A coleta continua desligada por padrão e não está aprovada para produção.
Para testes autorizados, `scanPolling=true` habilita a busca no agente e reduz
o intervalo de consulta para 10 segundos; o servidor também exige
`lumenet.agent.channel.enabled`, `lumenet.agent.commands.enabled` e
`lumenet.agent.scans.enabled` como `true`. A emissão é por ADMIN e HTTPS em
`POST /api/admin/agents/{agentId}/scans`, com `{"targetCidr":"..."}`.
O estado e o resultado resumido podem ser consultados em
`GET /api/admin/agents/{agentId}/scans/{commandId}`; candidatos não confirmam
identidade. A busca usa apenas a interseção autorizada e diretamente conectada,
até 256 endereços, 32 sondas, 5 segundos de espera por busca e 250 ms por
sonda. Testes ativos exigem confirmação prévia do procedimento e dos alvos.

Uma reserva ativa impede outras buscas no local e bloqueia a remoção de
qualquer CIDR. A remoção recebe conflito até que o encerramento efetivo das
sondas seja confirmado; timeout, reinício ou perda de comunicação não provam
esse encerramento. Em estado ambíguo a reserva pode permanecer ocupada
indefinidamente: investigue as operações nativas e não libere a reserva
manualmente por mera passagem de tempo. O agente repete o envio de resultado e
finalização durante a mesma execução após falhas de comunicação; após
reinício, uma entrega ou operação ambígua continua bloqueada.

## Atualizar e recuperar

Valide a origem e a impressão do novo publicador antes de atualizar. Com os
mesmos scripts confiáveis e em sessão elevada:

```powershell
.\src\main\windows-agent\Install-Agent.ps1 -Update -Package 'C:\pacotes\LumenetAgent.zip' -Signature 'C:\pacotes\LumenetAgent.zip.p7s' -PublisherSha256 '<SHA256_DO_CERTIFICADO>'
```

A atualização verifica e extrai antes de parar o serviço, preserva se ele
estava parado e guarda a versão anterior em `backup`. Se a troca ou a
inicialização falhar, tenta restaurar a versão anterior e informa qualquer
falha da recuperação. Não desligue a máquina durante a troca. Após confirmar
o funcionamento, um administrador pode remover **somente** a pasta
`%ProgramFiles%\LumenetAgent\backup`. Enquanto houver `backup`, `staging` ou
`failed`, novas atualizações são recusadas para evitar perda de recuperação.

Se necessário, com o serviço parado e após inspecionar os diretórios, renomeie
`current` para `failed` e `backup` para `current`; não sobrescreva uma pasta
`failed` existente. Inicie o serviço e confira o log. Se houver apenas
`staging`, uma falha ocorreu antes da troca: confira o log e a pasta `current`
antes de remover apenas `staging` e repetir o procedimento. Uma falha na
primeira instalação pode deixar serviço ou diretório parcialmente criados:
investigue-os antes de tentar novamente. Para recuperar essa primeira
instalação, pare o serviço caso exista, execute `sc.exe delete LumenetAgent`
como administrador e confirme que ele desapareceu de `Get-Service`.
Renomeie `%ProgramFiles%\LumenetAgent` para outro nome exclusivo, sem apagar
seu conteúdo, e repita a instalação. Se o Windows informar que o serviço está
marcado para exclusão, feche consoles de gerenciamento e aguarde a remoção
antes de prosseguir. Preserve dados de credenciais futuras; se houver
reinstalação não confiável, revogue o vínculo antes de parear novamente.

O pareamento local e a comunicação segura pertencem à T-56.3; a validação real dos
estados de rede e de Docker Desktop pertence à T-56.7.
