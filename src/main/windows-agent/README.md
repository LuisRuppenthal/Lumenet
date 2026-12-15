# Agente Windows: instalação e recuperação

A T-56.2 entrega somente o processo e o serviço locais. Não há pareamento,
comunicação com o servidor, sondagem ou coleta de evidências. Um candidato
IPv4 não comprova conectividade, autorização ou identidade. O computador deve
permanecer ligado; em VLANs, redes roteadas, Wi-Fi isolado ou Docker Desktop,
não se deve presumir visibilidade de dispositivos. Sem evidência validada, a
identidade continua indeterminada. Se necessário, confirme o endereço por um
canal confiável e atualize-o manualmente. Não são necessárias credenciais nem
permissões administrativas do roteador.

## Pré-requisitos e confiança

- Windows x64, Windows PowerShell 5.1 e .NET Framework 4.8; o pacote inclui
  runtime Java. A criação do pacote requer JDK 25 e compilador do .NET Framework.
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

O pareamento e a comunicação segura pertencem à T-56.3; a validação real dos
estados de rede e de Docker Desktop pertence à T-56.7.
