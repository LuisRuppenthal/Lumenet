# Vínculo seguro do agente: desenho da T-55

Esta etapa não instala agente, não abre endpoints de agente e não coleta dados.
O serviço interno de vínculo não é uma API nem uma fronteira de autenticação:
nenhum chamador externo pode fornecer diretamente o papel ou o nome do ator.
Até a implementação e validação do canal descrito abaixo, não conectar esse
serviço a uma rota ou a um coletor. A T-56 implementará o agente; a separação
real de clientes e locais depende das tarefas T-60 a T-62.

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
  recusa redirecionamentos e limita o prazo e o tamanho das respostas. Ele
  ainda não está integrado a endpoints ou a um agente instalado.
  Não confiar em cabeçalhos de proxy enviados diretamente pelo cliente. A
  implementação do proxy, TLS e seus testes precedem qualquer endpoint remoto.
- Um ADMIN autenticado e autorizado no local inicia um pareamento explícito.
  O desenho exige um código aleatório de uso único, válido por cinco minutos,
  mostrado uma única vez por canal protegido e sem URL ou log. O agente o
  apresenta por TLS; o servidor consome o código atomicamente e emite uma
  credencial aleatória individual. O código não autoriza sondagens. Esses
  O serviço interno já emite e consome o código atomicamente, guardando apenas
  seu hash; o transporte e a confirmação ainda não estão implementados.
- O segredo do agente deve ser armazenado no Windows usando DPAPI, protegido
  pela identidade de serviço e ACL restrita, nunca em texto puro, argumentos,
  variáveis de ambiente permanentes ou logs. O servidor guarda apenas SHA-256
  da credencial aleatória de 256 bits. O token de usuário não é compartilhado.
- A credencial expira em 30 dias. A renovação pelo futuro canal protegido deve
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

Antes de executar, o futuro agente também deve recusar comandos não emitidos
pelo servidor autenticado, de outro local, expirados ou já recebidos; deve
persistir os identificadores consumidos até sua expiração, inclusive após
reinício. O resultado deve repetir identificador, local e validade do comando;
o servidor os compara com o registro emitido, nunca confia apenas no relógio
do agente e não usa dados recebidos antes da validação. A futura implementação
deve testar concorrência, reinício, alteração de política e vínculo, além de
vincular IP, interface e evidência à verificação. A revalidação atômica da
política e do cadastro antes de alterar Host pertence à T-57.

Nenhuma operação de coleta ou alteração de Host está habilitada por este
desenho. A integração futura também deve impor limites de sondagem e privilégio
mínimo, rejeitar operações não previstas e não registrar credenciais.

## Situação da implementação

O inventário de interfaces e o planejamento da interseção com a política não
enviam tráfego e não confirmam identidade. A coleta permanece desabilitada:
`ResolveIpNetEntry2` não documenta um prazo ou cancelamento que comprove o
limite de 250 ms por sonda. O pacote da T-56.2 fornece um processo e serviço Windows independentes; sua
instalação e recuperação estão em `src/main/windows-agent/README.md`. O código
de vínculo, o cliente HTTPS e o armazenamento de credenciais ainda não estão
integrados ao agente nem formam um canal operacional. A indisponibilidade de
evidência não deve ser interpretada como dispositivo desligado.
