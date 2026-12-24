# Avaliação da coleta IPv4 — T-56.4

## Resultado

Há uma integração experimental de comandos e coordenação, desabilitada por
padrão. A opção `scanPolling=true` habilita sua consulta no agente; as rotas
do servidor também exigem `lumenet.agent.scans.enabled=true`, além das opções
existentes do canal e de comandos. Enquanto houver reserva ativa, a remoção de
CIDRs é recusada; uma reserva ambígua não é liberada automaticamente. A
integração não está aprovada para produção nem substitui as validações da T-56.7.

T-56.4 está concluída como investigação, não como aprovação de uma técnica.
A comprovação de T-56.4a tem uma implementação experimental. Ela usa ARP somente para
encontrar um MAC candidato e exige, em seguida, um ICMP Echo Reply com um
desafio aleatório de 128 bits, vinculado ao par IPv4, ao par MAC e à interface
capturada. A resposta precisa ter timestamp posterior ao envio do desafio e
checksums válidos. O desafio reduz a aceitação de respostas atrasadas, mas não
autentica o dispositivo nem exclui proxy ou falsificação por alguém capaz de
observar a rede.

Um único orçamento monotônico de 250 ms cobre a operação da sonda. Resultados
fora do orçamento ou após cancelamento são descartados. Timeout não interrompe
nem comprova o término do trabalho nativo: a tentativa permanece ativa até a
operação retornar, inclusive em erro ou cancelamento. O chamador deve manter a
reserva ocupada até confirmar esse término.

Os testes sintéticos de quadros ARP/ICMP, correlação do desafio, resposta
atrasada, erros, timeout e cancelamento passaram. Não foi adicionada dependência
Java; Npcap continua sendo um pré-requisito externo do Windows, sem instalação,
redistribuição ou alteração de permissões pelo projeto.
A suíte normal `mvn test` passou com 319 testes, sem falhas ou erros e 4
ignorados. O teste opt-in de enumeração e configuração pré-ativação do Npcap
passou com 3 testes, sem falhas ou erros.

Em 17 de dezembro de 2026, a validação Windows sem tráfego enumerou adaptadores
Npcap, listou os tipos de timestamp `host`, `host_hiprec_unsynced` e
`host_lowprec`, e aceitou a configuração `host_lowprec` antes da ativação.
Esse teste não ativou captura nem enviou quadros, portanto não comprova o envio,
a resposta ao desafio ou o tempo de término nativo.

Foram feitas duas tentativas ativas controladas, cada uma com consentimento
explícito e uma base temporária isolada autorizando apenas o alvo da tentativa.
Na primeira, a abertura levou 23 ms, o envio ARP 2 ms, o envio do desafio ICMP
6 ms e houve 100 leituras; nenhum Echo Reply correspondente foi aceito dentro
dos 250 ms. Na segunda, antes de restringir o filtro de captura, a abertura
levou 29 ms, o envio ARP 18 ms, o desafio ICMP 1 ms e houve 123 leituras; também
terminou em timeout sem evidência. Em ambas, a operação nativa terminou sem erro
tardio e a reserva só foi liberada depois do término.

As leituras elevadas motivaram restringir o filtro Npcap a quadros ARP cujo IP
de origem ou destino é o alvo, mais ICMP para esse IP. Após essa alteração, uma
única tentativa ativa autorizada chegou a um Echo Reply correspondente dentro
do orçamento: abertura 38 ms, envio ARP 4 ms, desafio ICMP 2 ms, 82 leituras e
fechamento inferior a 1 ms. O MAC observado correspondeu ao esperado. A tentativa
terminou sem erro tardio e a reserva foi liberada após o término nativo. Essa
prova confirma o fluxo para o alvo, interface e ambiente testados, não garante
resposta de outros dispositivos, precisão universal dos timestamps ou identidade
autenticada.

Um codificador e verificador de quadros Ethernet/ARP foi adicionado para
testes sintéticos, sem acesso à rede e sem integração com o agente. Ele
reconhece somente respostas unicast Ethernet/IPv4 com endereços coerentes;
VLAN com etiqueta e outras formas de resposta não são aceitas. A correspondência
do quadro não comprova sua idade, autorização, interface ou identidade.
Um controle isolado de espera por sonda também foi exercitado com operações
sintéticas: timeout e cancelamento não interrompem a operação nem a marcam
como encerrada, o resultado tardio é descartado e falhas posteriores podem ser
consultadas após o término. A operação fornecida ao controle deve retornar
somente depois da conclusão nativa confirmada. Esse controle não reserva buscas
por local e ainda não está integrado a nenhuma chamada nativa.

Foi adicionada uma interface nativa experimental para o Npcap, ainda sem uso
pelo agente. Em 15 de dezembro de 2026, a enumeração de adaptadores e a
configuração anterior à ativação foram testadas no Windows, sem ativar captura
ou enviar quadros. O adaptador consultado informou os tipos de timestamp
`host`, `host_hiprec_unsynced` e `host_lowprec`. A configuração de
`host_lowprec` foi aceita antes da ativação, o que não comprova sua aceitação
depois da ativação, sua precisão nem a idade de uma resposta. A captura, o
envio e o encerramento com operações pendentes ainda não foram comprovados.

Em 15 de dezembro de 2026, antes da implementação do desafio, foi realizada
uma tentativa ARP controlada para o alvo
autorizado `192.168.20.3`, a partir de `192.168.20.2`, após conferir a
identidade do banco, a política e a reserva do local. A espera terminou em
timeout, sem resposta confirmada. O teste não registrou em qual etapa terminou
o orçamento, portanto não é possível afirmar se a solicitação chegou a ser
enviada. A operação retornou posteriormente sem exceção registrada; só então
a reserva foi liberada. Uma segunda tentativa, autorizada especificamente para
o mesmo alvo, observou resposta compatível com o MAC esperado dentro do
orçamento. Nessa tentativa, a abertura levou 22 ms, o envio 9 ms e o fechamento
menos de 1 ms; houve 52 leituras. Esses valores são uma única medição, não
limites garantidos. A reserva foi liberada após o término. O segundo alvo não
foi testado nessa tentativa.

Após o intervalo mínimo, uma única tentativa ARP autorizada para `192.168.20.4`,
pela mesma interface, também observou resposta compatível dentro do orçamento.
A abertura levou 14 ms, o envio 2 ms e o fechamento menos de 1 ms; houve 30
leituras. A reserva foi liberada após o término. Essas medições não garantem
prazos e estão sujeitas às mesmas limitações de idade e vínculo da resposta.

## Alternativas avaliadas

- **SendARP:** pode retornar uma entrada já existente na tabela ARP, sem
  comprovar a idade da evidência. Sua documentação não especifica prazo nem
  cancelamento para a chamada.
- **ResolveIpNetEntry2:** remove a entrada existente e solicita nova resolução,
  vinculada à interface; sua documentação não especifica prazo nem
  cancelamento para a chamada.
- **Npcap:** permite enviar e receber quadros na interface escolhida, sem usar
  a tabela ARP como evidência. O modo não bloqueante documentado abrange a
  leitura; a documentação de envio não garante prazo ou cancelamento em
  250 ms. O timeout de buffer de captura não garante que uma leitura retorne
  dentro do prazo. Logo, ainda é necessário demonstrar o término efetivo de
  todas as operações, inclusive as do driver.

A E/S assíncrona, por si só, não resolve esse limite: a Microsoft informa que
`CancelIoEx` não garante o cancelamento e que é preciso aguardar a conclusão
antes de reutilizar os recursos. `CancelSynchronousIo` também não espera a
operação terminar. O envio do Npcap usa `WriteFile` sobre o dispositivo do
driver, portanto um pedido de cancelamento ou o encerramento da espera não
comprova que a transmissão já parou. Sockets IPv4 brutos do Windows trabalham
na camada IP e exigem administrador; não constituem uma alternativa
demonstrada para enviar e receber quadros ARP com privilégio mínimo.

Npcap depende de driver e biblioteca instalados. A opção administrativa
restringe captura e injeção a SYSTEM e administradores; permitir acesso mais
amplo expõe recursos de captura e injeção a outros usuários. Essa escolha precisa
ser compatibilizada com a conta de serviço de privilégio mínimo, sem enfraquecer
a segurança da máquina. A edição gratuita limita instalações e não permite
redistribuição; a distribuição ou implantação em escala exige avaliar a licença
adequada. Não foi adotada dependência nem alterada configuração do sistema.

ARP não tem identificador de transação: esvaziar o buffer e ler depois do envio
não elimina a possibilidade de resposta antiga atrasada ou de tráfego capturado
entre essas operações. É necessário avaliar como tratar essa ambiguidade antes
de apresentar o resultado como evidência atual; filtrar endereço e MAC não a
resolve. Os timestamps podem sofrer atrasos, ajustes e reordenação; a própria
precisão declarada não comprova a precisão efetiva de uma captura.

## Validação pendente

Os resultados ARP de 15 de dezembro não comprovam que a resposta foi causada
pela solicitação, nem sua idade ou a identidade do dispositivo; não são evidência
da nova sequência com desafio. A validação positiva posterior demonstra somente
que o método obteve evidência correlacionada a um desafio no cenário controlado.
Uma resposta ICMP com desafio é evidência local correlacionada à tentativa,
sujeita a proxy ou falsificação, não garantia de identidade. Qualquer teste
ativo adicional exige confirmação prévia do procedimento e do alvo.

## Técnica experimental: desafio ICMP

O código sintético valida Echo Reply, nonce, endereços, checksums, interface e
timestamp. Uma validação ativa controlada no Windows demonstrou captura Npcap e
resposta correlacionada ao desafio dentro do orçamento em um cenário. Isso não
generaliza para outros dispositivos nem aprova uso em produção; veja o
[relatório de validação](./runtime-validation-report.md). Dispositivos que
bloqueiam ICMP não fornecem evidência por esta técnica. Mesmo com o desafio
correto, alguém na rede pode observar e falsificar a resposta, e um proxy pode
alterar a relação entre IP e MAC. A validação no servidor deve continuar a
verificar política, vínculo, idade e resultado completo; este protótipo não é
fonte de identidade.

## Referências

- [Microsoft: SendARP](https://learn.microsoft.com/en-us/windows/win32/api/iphlpapi/nf-iphlpapi-sendarp)
- [Microsoft: ResolveIpNetEntry2](https://learn.microsoft.com/en-us/windows/win32/api/netioapi/nf-netioapi-resolveipnetentry2)
- [Microsoft: CancelSynchronousIo](https://learn.microsoft.com/en-us/windows/win32/api/ioapiset/nf-ioapiset-cancelsynchronousio)
- [Microsoft: cancelamento de E/S pendente](https://learn.microsoft.com/en-us/windows/win32/fileio/canceling-pending-i-o-operations)
- [Microsoft: sockets IP brutos](https://learn.microsoft.com/en-us/windows/win32/winsock/tcp-ip-raw-sockets-2)
- [Npcap: API de captura e timeout](https://npcap.com/guide/wpcap/pcap.html)
- [Npcap: arquitetura e envio ao driver](https://npcap.com/guide/npcap-internals.html)
- [Npcap: leitura não bloqueante](https://npcap.com/guide/wpcap/pcap_setnonblock.html)
- [Npcap: limitações dos timestamps](https://npcap.com/guide/wpcap/pcap-tstamp.html)
- [Npcap: envio de pacotes](https://npcap.com/guide/wpcap/pcap_inject.html)
- [Npcap: opções de instalação e permissões](https://npcap.com/guide/npcap-users-guide.html)
- [Npcap: licença e redistribuição](https://npcap.com/#license)
- [RFC 792: ICMP Echo Request e Echo Reply](https://www.rfc-editor.org/rfc/rfc792)
