# Avaliação da coleta IPv4 — T-56.4

## Resultado

T-56.4 está concluída como investigação, não como aprovação de uma técnica.
A comprovação necessária para coleta e integração foi adiada para T-56.4a.
Nenhuma técnica foi comprovada para uso pelo agente. A coleta permanece
desabilitada. A especificação distingue o orçamento de espera de 250 ms do
término efetivo da operação nativa. Um timeout no chamador não prova que o
trabalho nativo ou do driver terminou. A reserva da busca não pode ser liberada
enquanto houver operação ativa.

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

Em 15 de dezembro de 2026, foi realizada uma tentativa controlada para o alvo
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

Após o intervalo mínimo, uma única tentativa autorizada para `192.168.20.4`,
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

O primeiro teste não identificou a etapa responsável pelo timeout. A resposta
observada na segunda tentativa não comprova que ela foi causada pela solicitação,
nem sua idade ou a identidade do dispositivo. A validação ainda deve tratar essa
ambiguidade e registrar resultados e limitações para erros, cancelamento e
ausência de resposta; deve respeitar também os limites de busca e a coordenação
por local. Outros testes ativos exigem confirmação prévia do procedimento e dos
alvos.
Uma resposta ARP é evidência local sujeita a falsificação, não garantia de
identidade.

## Alternativa a investigar: desafio ICMP

Uma alternativa não implementada é usar ARP apenas para obter um candidato e
enviar a esse MAC um Echo Request IPv4 com um valor aleatório imprevisível,
único por tentativa. A RFC 792 exige que os dados sejam devolvidos no Echo
Reply. Uma captura na interface selecionada poderia conferir o valor, o
endereço IP, os endereços Ethernet, o formato e os checksums, usando relógio
monotônico para limitar o tempo desde o início da tentativa. Respostas sem o
desafio esperado, atrasadas ou ambíguas seriam indeterminadas; a reserva
continuaria ocupada até o término efetivo de toda a E/S.

Esse desafio reduziria a chance de aceitar uma resposta antiga como se fosse
desta tentativa, mas não autentica o dispositivo: alguém na rede pode observar
e falsificar a resposta, e um proxy ou intermediário pode alterar a relação
entre IP e MAC. Dispositivos que bloqueiam ICMP também não forneceriam evidência.
Ainda seria necessário tratar conflitos, idade na avaliação pelo servidor,
privilégios e todas as limitações de execução do Npcap. Não há demonstração de
que essa alternativa satisfaça integralmente REQ-012 ou REQ-013. Não foi
enviado ICMP nem alterada a política para investigá-la.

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
