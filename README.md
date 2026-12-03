# Lumenet

## Correções de segurança da T-26

### SF-02 — Endereço IPv6 de metadados da AWS permitido

- **O que acontecia:** a política identificava endereços de metadados IPv4, mas
  não reconhecia o endereço IPv6 `fd00:ec2::254`. Com um CIDR amplo como `::/0`,
  esse alvo podia ser aceito.
- **Como reproduzir:** antes da correção, executar
  `new AllowedTargetPolicy(List.of("::/0"), false).isAllowed("fd00:ec2::254")`
  retornava `true`.
- **Teste:** `DeviceValidatorTest.rejectsAwsIpv6MetadataAddressEvenWhenAllIpv6TargetsAreConfigured`.
- **Correção:** a política também compara endereços IPv6 com o endereço de
  metadados da AWS e o recusa antes de aplicar a lista de CIDRs.

### SF-04 — Diferença de tempo no login revela usuário existente

- **O que acontecia:** para um usuário inexistente, o serviço retornava erro
  sem verificar uma senha. Para um usuário existente com senha errada,
  executava BCrypt. Embora ambos retornassem credenciais inválidas, a diferença
  de custo podia revelar a existência do usuário.
- **Como reproduzir:** comparar repetidamente, em ambiente de teste, o tempo de
  resposta de logins com senha inválida para um usuário existente e para um
  inexistente. Antes da correção, somente o primeiro executava BCrypt.
- **Teste:** `AuthServiceTest.rejectsUnknownUsernameWithoutIssuingToken`
  verifica que o caminho de usuário inexistente também compara a senha com um
  hash fictício.
- **Correção:** o serviço gera um hash fictício com o mesmo `PasswordEncoder` e
  executa a comparação antes de devolver a mesma falha de autenticação.

### SF-07 — Corpo de ingestão ilimitado em memória antes da validação

- **O que acontecia:** o controller recebia o corpo inteiro como `byte[]`; o
  limite de 256 KB só era verificado depois que o framework já havia
  materializado o conteúdo. Corpos grandes sem `Content-Length` conhecido
  podiam consumir memória sem limite proporcional ao tamanho permitido.
- **Como reproduzir:** enviar à ingestão um corpo maior que 256 KB com tamanho
  desconhecido, por exemplo usando transferência em streaming. Antes da
  correção, o corpo completo era lido antes da resposta 413.
- **Teste:** `LogIngestionServiceTest.readsAtMostOneByteBeyondTheBatchLimitForUnknownContentLength`
  confirma que, sem tamanho conhecido, são lidos no máximo 256 KB + 1 byte.
- **Correção:** a ingestão lê o stream de forma limitada, rejeita o corpo
  excedente com 413 e só então processa os bytes aceitos.

Validação executada: `mvn test` — 110 testes, sem falhas.
