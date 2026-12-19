# Lumenet

## Problema
Um técnico precisa identificar e diagnosticar problemas de rede em diferentes
locais, inclusive sem acesso administrativo ao roteador. IPs podem mudar e
ser reutilizados, fazendo uma verificação responder por outro equipamento.
Dados, diagnósticos e intervenções também precisam ser organizados por cliente.

## Objetivo
Evoluir o Lumenet de monitor de rede para plataforma de apoio ao diagnóstico e
atendimento técnico, acessível pela web e futuramente por desktop e celular,
com uso local sem conta e sincronização opcional entre aparelhos da mesma conta.
O monitoramento deve distinguir conectividade de identidade, sem depender de
acesso ao roteador nem afirmar que outro dispositivo é o alvo cadastrado.

## Alcance e evolução
Os requisitos RF e RN abaixo preservam a base existente; REQ-001 a REQ-052
descrevem o comportamento futuro e prevalecem quando indicarem mudança
explícita. Não significam funcionalidades já implementadas. A ordem e as
dependências estão no plano e nas tarefas. Enquanto uma etapa não for entregue,
não anunciar sua capacidade como disponível.

Para a versão 1.0, ficam adiados o agente Windows, a recuperação automática de
endereço por MAC, a separação por clientes e locais e os alertas. O código
experimental existente não torna essas funcionalidades prontas para uso. O monitoramento
continua registrando conectividade, mas, sem evidência de identidade, os
resultados são indeterminados e não abrem nem fecham incidentes automaticamente.
Essa limitação deve ser informada; a versão 1.0 não está automaticamente pronta
para publicação apenas por esta decisão.

Premissas: instalação existente preservada; agente local Windows opcional,
sem exigir credenciais de roteador; web responsiva antes de aplicativos
independentes; limites de latência configuráveis por dispositivo. A verificação
de identidade por MAC é evidência local, não autenticação criptográfica.
Uso sem conta, armazenamento no aparelho e sincronização são objetivos
futuros, não capacidades da base atual. Sua arquitetura deve respeitar a
constituição vigente; caso precise alterá-la, a decisão e a mudança da
constituição ocorrem antes da implementação e em commit separado.

## Usuários
- Administrador: cadastra dispositivos, envia logs e altera o sistema
- Leitor: consulta dispositivos, incidentes, logs e métricas, sem alterar nada
- Origem de logs: equipamento ou script que envia logs usando a conta de um
  administrador

## Diretriz de interação com o Copilot
- Sempre que o Copilot apresentar opções ao usuário, deve identificar
  explicitamente qual opção recomenda

## Histórias
- Como administrador, quero cadastrar um dispositivo e dizer como ele é
  verificado, para ser avisado quando cair
- Como administrador, quero enviar logs de rede ao sistema, para tê-los junto
  dos incidentes
- Como leitor, quero ver os incidentes abertos, para saber o que está fora do
  ar agora
- Como leitor, quero ver os logs ao redor de um incidente, para entender o que
  aconteceu antes da queda
- Como leitor, quero ver o histórico de verificações de um dispositivo, para
  avaliar sua estabilidade
- Como leitor, quero ver quais dispositivos são mais instáveis, para priorizar
  o que investigar
- Como administrador ou leitor, quero acompanhar dispositivos, incidentes e
  métricas em uma página web, para ver o que está fora do ar e o que aconteceu
  antes da queda sem montar chamadas à API
- Como administrador, quero cadastrar um dispositivo pela tela de dispositivos,
  para adicioná-lo ao monitoramento sem montar uma chamada à API
- Como administrador, quero administrar os CIDRs autorizados pela interface,
  para controlar os alvos permitidos sem editar variáveis de ambiente e
  consultar o histórico dessas alterações
- Como administrador, quero manter endereços DHCP estáveis para os dispositivos
  monitorados, para evitar que uma concessão nova interrompa as verificações e
  saber como proceder mesmo sem acesso administrativo ao roteador

## Requisitos funcionais
- RF-01: o administrador cadastra um dispositivo informando nome, endereço,
  tipo (roteador, switch, servidor ou site) e como ele é verificado: protocolo
  (TCP, HTTP ou ICMP), porta, caminho e status esperado (quando HTTP), intervalo e
  tempo limite; o endereço MAC é opcional
- RF-02: o sistema permite consultar, alterar e desativar um dispositivo
- RF-03: o sistema verifica um dispositivo por conexão TCP e registra se a
  porta respondeu e em quanto tempo
- RF-04: o sistema verifica um dispositivo por requisição HTTP e registra se
  o status recebido é o esperado e em quanto tempo
  - a requisição usa o método GET e o protocolo HTTP sem TLS
  - o campo caminho é obrigatório para HTTP e deve iniciar com `/`
  - o campo status esperado é obrigatório para HTTP e deve ser um código HTTP
    inteiro entre 100 e 599
- RF-05: o sistema repete a verificação de cada dispositivo ativo no intervalo
  configurado, sem que um dispositivo lento atrase os demais
- RF-06: o sistema abre um incidente quando um dispositivo falha em
  verificações consecutivas e o fecha quando ele volta a responder
- RF-07: o leitor consulta o histórico de verificações de um dispositivo por
  período e a lista de incidentes por situação (aberto ou fechado)
- RF-08: o administrador envia logs em lote, em um formato único; cada linha
  traz horário, equipamento de origem, ação (ALLOW, DENY ou DROP), endereço de
  origem, endereço de destino, porta de destino e protocolo; linhas inválidas
  são recusadas individualmente, com número da linha e motivo
  - cada linha do lote é um objeto JSON independente, codificado em UTF-8
  - os campos obrigatórios são: horário, equipamento de origem, ação, endereço
    de origem, endereço de destino, porta de destino e protocolo
  - os nomes dos campos são, respectivamente: `timestamp`, `source_device`,
    `action`, `source_address`, `destination_address`, `destination_port` e
    `protocol`
  - o horário deve usar uma data e hora com fuso horário
- RF-09: o leitor consulta logs filtrando por equipamento de origem, ação,
  porta de destino e período
- RF-10: o leitor consulta os logs que aconteceram ao redor de um incidente
- RF-11: a pessoa se autentica com usuário e senha e recebe um token de acesso
  de curta duração
- RF-12: cada operação respeita o perfil da pessoa: o administrador altera e
  envia logs, o leitor só consulta
- RF-13: o sistema devolve três métricas: disponibilidade (%) por dispositivo,
  os cinco dispositivos com mais incidentes, e cada incidente com a quantidade
  de logs de negação (ação DENY ou DROP) ao seu redor
- RF-13a: toda consulta das métricas recebe um período inicial e final
  informado pelo chamador
- RF-13b: disponibilidade é o percentual de verificações bem-sucedidas em
  relação a todas as verificações iniciadas no período
- RF-13c: os cinco dispositivos com mais incidentes são ordenados pela
  quantidade de incidentes cuja abertura ocorreu no período e, em empate,
  pelo nome
- RF-13d: a quantidade de negações de um incidente considera somente os logs
  DENY ou DROP presentes na janela desse incidente
- RF-13e: quando não houver verificações de um dispositivo no período informado,
  a disponibilidade desse dispositivo será nula, sem percentual calculado
- RF-14: dispositivos, verificações, incidentes e logs são persistidos em
  banco de dados para que não se percam após reinício da aplicação
- RF-15: todas as consultas que podem devolver múltiplos registros usam
  paginação; a resposta informa o total de registros e o identificador ou
  índice da próxima página
  - o tamanho da página padrão é 100 registros e o máximo é 1000
  - resultados de logs e verificações são ordenados do mais recente ao mais
    antigo
  - resultados de incidentes são ordenados pela abertura mais recente
  - resultados de dispositivos são ordenados pelo nome
- RF-16: o sistema oferece uma interface web com cinco áreas: login;
  dispositivos, com o resultado da última verificação e a latência de cada
  um; incidentes abertos e fechados, com os logs ao redor de cada incidente;
  painel com as três métricas; e administração de CIDRs, exclusiva de ADMIN
  - após o login, a interface abre a tela de dispositivos; o cadastro manual
    é a ação principal e a descoberta de RF-17 é uma ação secundária
  - a interface acessa dados somente pela API; novas rotas previstas nesta
    especificação devem respeitar autenticação, autorização e isolamento
  - ADMIN pode cadastrar, editar e desativar dispositivos pela tela de
    dispositivos; LEITOR só pode consultar, e a API aplica as permissões
  - a administração de CIDRs e a consulta de sua auditoria são exclusivas de
    ADMIN, com autorização aplicada também pela API
  - o cadastro pela interface envia os campos já definidos para
    `POST /api/devices`; para HTTP, caminho e status esperado são informados,
    para TCP esses campos não são solicitados e para ICMP não se solicita porta
  - o cadastro manual é o fluxo principal; a descoberta é uma ação secundária
    e nunca é iniciada automaticamente ao abrir a tela ou após o login
  - a interface mostra erros de validação e de política de alvos devolvidos
    pela API sem ocultar o motivo
  - a tela de dispositivos mantém uma ação para atualizar os dados e, quando
    vazia, apresenta a ação de cadastro somente para administradores
  - a tela de dispositivos considera a última verificação das últimas 24
    horas; sem verificações nesse período, mostra "sem verificações recentes"
  - o período do painel é escolhido na tela, com padrão de 24 horas até
    agora
  - a tela de logs ao redor do incidente permite escolher a janela de 1 a 60
    minutos, com padrão de 5
  - cada tela tem uma ação para atualizar os dados manualmente
  - listas paginadas permitem avançar e voltar entre as páginas
- RF-17: o administrador pode iniciar, de forma opcional, a descoberta de
  dispositivos candidatos em uma rede autorizada
  - a descoberta é uma ação secundária acessível pela tela de dispositivos;
    não substitui nem antecede o fluxo principal de cadastro manual
  - o administrador informa a rede dentro dos CIDRs configurados; a API
    recusa redes que não estejam integralmente contidas em uma rede permitida
  - cada execução fica restrita a uma única rede e tem limites máximos de
    endereços e duração, definidos e documentados antes da implementação; a
    API recusa solicitações que excedam esses limites
  - a descoberta apenas apresenta candidatos; não cria dispositivos nem
    inicia verificações recorrentes automaticamente
  - o administrador seleciona um candidato e confirma o cadastro pelo fluxo
    normal, preenchendo os demais campos necessários
  - a API aplica ao candidato as mesmas regras de alvos permitidos do cadastro
    manual, inclusive ao confirmar o cadastro
- RF-18: o administrador pode gerenciar pela interface web a lista persistida
  de CIDRs autorizados e consultar sua trilha de auditoria
  - a interface permite listar, adicionar e remover CIDRs e consultar o
    histórico de alterações com paginação de RF-15; todas essas ações e
    consultas são exclusivas de ADMIN
  - a API valida cada CIDR como uma rede IPv4 ou IPv6 literal, normaliza sua
    representação e recusa entradas inválidas, duplicadas ou que excedam 256
    endereços, ou que incluam destinos bloqueados por RN-02
  - as proteções de RN-02 prevalecem sobre a lista: nenhum CIDR permite
    verificar endereços de metadados de nuvem ou link-local, nem loopback fora
    de desenvolvimento
  - a lista é persistida no banco; lista vazia significa nenhum alvo permitido
    e nenhuma alteração exige reiniciar a aplicação
  - cada inclusão ou remoção registra, de forma append-only, o CIDR, a ação,
    o usuário ADMIN responsável e o instante UTC; a trilha também é persistida
    e só pode ser consultada por ADMIN
  - antes de confirmar uma inclusão, a interface exibe a rede normalizada e o
    número de endereços autorizados; inclusão e remoção exigem confirmação
    explícita e o cancelamento não altera política nem auditoria
  - após uma remoção, o CIDR deixa imediatamente de autorizar novos cadastros,
    descobertas e verificações; a interface avisa que dispositivos existentes
    fora da política podem deixar de ser verificados
  - valores de `LUMENET_ALLOWED_TARGET_CIDRS` de instalações anteriores podem
    ser importados uma única vez durante o primeiro bootstrap do banco; a
    importação é registrada como ação do sistema, e depois disso o banco é a
    única fonte da política, inclusive quando a lista for esvaziada
- RF-19: a documentação operacional orienta, de forma independente de
  fabricante, como investigar e manter estável o endereço de dispositivos
  monitorados que usam DHCP
  - a pessoa escolhe os dispositivos no momento da manutenção; não é necessário
    definir nomes ou modelos de roteador previamente
  - a recomendação é solicitar ao administrador da rede uma reserva DHCP que
    associe cada MAC de interface que precise de endereço estável a um IP
    disponível dentro de um CIDR autorizado; interfaces diferentes podem
    precisar de reservas separadas
  - antes da reserva, deve-se conferir concessões, reservas e conflitos; o
    procedimento varia entre fabricantes e a documentação não presume uma
    interface ou API específica de roteador
  - quem não administra o roteador pode encaminhar uma solicitação ao
    responsável da rede com o rótulo do dispositivo, endereço cadastrado,
    MAC confirmado, IP pretendido e CIDR autorizado; a solicitação não inclui
    credenciais
  - como alternativa à reserva, pode ser usado um nome DNS local quando o
    roteador atualiza esse nome conforme a concessão DHCP e ele resolve para
    um endereço dentro de um CIDR autorizado
  - o nome digitado no cadastro é apenas um rótulo; não identifica o aparelho
    nem permite acompanhar sozinho uma mudança de IP. A reserva é associada
    ao MAC de cada interface
  - o Lumenet não configura roteadores nem consulta concessões DHCP; após a
    manutenção, a pessoa atualiza o `Host` manualmente quando a recuperação por
    MAC não puder ser concluída. A eventual coleta de credenciais para backup
    somente de leitura depende de REQ-027 e REQ-028
- RF-20: a tela de dispositivos informa o endereço IP e o endereço MAC de
  cada dispositivo cadastrado
  - o campo `host` continua sendo o IP ou nome usado pela verificação e é
    exibido na coluna IP
  - zero ou mais MACs opcionais podem ser associados ao mesmo dispositivo para
    representar interfaces Wi-Fi e cabeadas; cada endereço aceita
    `AA:BB:CC:DD:EE:FF` ou `AA-BB-CC-DD-EE-FF` e é persistido
  - o cadastro manual permite informar um MAC por linha; ao selecionar um
    candidato da descoberta, a interface pode preencher um MAC quando
    disponível, e outros aliases podem ser adicionados
  - quando nenhum MAC estiver disponível, a interface mostra "—" sem impedir o
    cadastro ou a verificação; a API mantém `macAddress` como campo legado e
    também expõe `macAddresses`
  - a descoberta não identifica automaticamente nome, modelo ou tipo; o MAC
    pode ser resolvido a partir da tabela ARP local e é opcional na resposta;
    a identificação futura de fabricante segue REQ-024
- RF-21: a tela de dispositivos organiza os registros em uma tabela recolhível
  por cada CIDR autorizado
  - cada CIDR autorizado possui uma tabela própria; a tabela começa aberta e
    o usuário pode fechá-la ou reabri-la sem recarregar a página
  - dispositivos cujo endereço literal pertença ao CIDR aparecem na tabela
    correspondente; nomes DNS ou endereços fora dos CIDRs aparecem separados
    em uma tabela identificadora de fora da classificação
  - a tabela agrupada preserva IP, MAC, tipo, última verificação e latência
  - a interface mantém a paginação já definida por RF-15
- RF-22: ADMIN pode editar um dispositivo pela tela de dispositivos
  - a ação de edição preenche o formulário com os valores atuais e envia
    `PUT /api/devices/{id}` com os campos definidos no contrato de cadastro
  - tipo, endereço, aliases MAC, protocolo de verificação, porta, caminho HTTP,
    status esperado, intervalo e tempo limite podem ser alterados; campos
    específicos de HTTP só são obrigatórios quando o protocolo é HTTP
  - sucesso atualiza a tabela e informa a conclusão; erros de validação,
    conflito e autorização são apresentados sem perder os valores digitados
  - mudanças operacionais fecham o incidente aberto e reiniciam a contagem de
    falhas consecutivas; mudanças apenas de nome ou aliases MAC não alteram
    verificações em andamento nem o estado operacional
- RF-23: as três métricas do Painel são agrupadas por CIDR em tabelas
  recolhíveis, abertas inicialmente e controláveis sem recarregar a página
  - disponibilidade, dispositivos mais instáveis e negações de incidentes
    aparecem em grupos independentes por CIDR
  - registro sem endereço IP literal associado a um CIDR autorizado aparece
    em "Outros / CIDR não identificado"
  - o Painel pode exibir somente o CIDR associado a cada dispositivo de métrica
    para todos os perfis autenticados; não expõe a listagem completa nem a
    administração de CIDRs para LEITOR
- RF-24: em evolução posterior à versão 1.0, após falha, divergência ou
  identidade indeterminada, o sistema poderá buscar o endereço atual do
  dispositivo usando os MACs cadastrados, sujeito a REQ-001 a REQ-018
  - a busca considera somente o espaço IPv4 que está simultaneamente em um
    CIDR autorizado vigente e diretamente conectado ao Lumenet; redes roteadas,
    incluindo outras VLANs, não são varridas porque o MAC visível pode ser o do
    gateway
  - a busca só começa se a soma dos endereços locais autorizados não exceder
    256
  - a busca respeita os orçamentos, limites e a reserva definidos em REQ-013;
    a técnica de coleta ainda deve ser comprovada antes de sua adoção
  - somente evidência atual, conclusão da busca e correspondência única podem
    justificar a alteração de `Host`, conforme REQ-014 e REQ-015
  - após uma atualização única, a verificação original é repetida contra o
    novo `Host`; o resultado final segue a política normal de falhas e
    incidentes
  - sem MAC cadastrado, sem correspondência, com mais de um endereço
    correspondente, durante outra descoberta ou acima do limite, o `Host` não
    é alterado e o resultado permanece indeterminado com o motivo
  - sem rede autorizada diretamente conectada, o `Host` não é alterado; a
    pessoa usa DNS local ou atualização manual para redes roteadas

## Regras de negócio
- RN-01: o nome do dispositivo é único em todo o sistema
  - após a implantação do multicliente de REQ-019, a unicidade passa a ser
    por local, sem perder dispositivos existentes
- RN-02: o sistema só verifica endereços permitidos pela configuração; nunca
  verifica endereços de metadados de nuvem nem link-local, e só verifica
  loopback em ambiente de desenvolvimento
  - o cadastro aceita endereço IPv4, IPv6 ou nome DNS
  - antes do cadastro, o nome DNS é resolvido e todos os endereços resultantes
    devem pertencer à lista de permitidos
  - um nome DNS que não possa ser resolvido ou que resulte em algum endereço
    não permitido é recusado
  - durante a operação, o sistema atualiza periodicamente os endereços
    resolvidos de um nome DNS
  - ao atualizar um nome DNS, o sistema recusa a configuração atual caso alguma
    resolução contenha endereço não permitido
- RN-03: um incidente abre após 3 falhas consecutivas de verificação (uma falha
  isolada não abre incidente)
  - após REQ-004, resultados indeterminados não contam como falhas e interrompem
    a sequência, sem fechar incidentes existentes
- RN-04: um dispositivo tem no máximo um incidente aberto; o incidente fecha na
  primeira verificação bem-sucedida seguinte
  - após REQ-004, somente sucesso com identidade confirmada fecha incidente
  - ao desativar um dispositivo, todo incidente aberto dele é fechado
- RN-05: nenhuma verificação ultrapassa o tempo limite do dispositivo, que
  fica entre 100 ms e 10 s
- RN-06: o intervalo de verificação é de no mínimo 10 segundos
  - o intervalo é contado entre o início de uma verificação e o início da
    próxima
  - uma nova verificação não é iniciada enquanto houver uma verificação anterior
    do mesmo dispositivo em execução
- RN-07: desativar um dispositivo preserva todo o seu histórico
  - ao alterar endereço, protocolo, porta, status esperado, caminho, intervalo
    ou tempo limite de um dispositivo, todo incidente aberto é fechado e a
    contagem consecutiva de falhas é reiniciada
- RN-08: o conteúdo de um log é sempre tratado como dado, nunca como
  instrução, e nunca é exibido sem escape
- RN-09: um lote de logs tem no máximo 500 linhas e 256 KB
  - cada linha deve ser um objeto JSON válido e conter os campos de RF-08
  - `timestamp` deve ser uma data e hora ISO 8601 com fuso horário
  - `source_device` não pode estar vazio
  - `source_address` e `destination_address` devem ser endereços IPv4 ou IPv6
    válidos
  - `action` aceita somente ALLOW, DENY ou DROP
  - `destination_port` deve ser inteiro entre 1 e 65535
  - `protocol` aceita somente TCP, UDP ou ICMP
- RN-10: a janela de um incidente é de 5 minutos antes da abertura até 5
  minutos depois do fechamento (ou depois de agora, se ainda aberto); o
  chamador pode ampliá-la até 60 minutos
  - os limites antes e depois da abertura ou fechamento são inclusivos
  - a ampliação definida pelo chamador é aplicada igualmente antes e depois,
    reduzindo o limite inicial e ampliando o limite final
- RN-11: senhas nunca são guardadas em texto puro nem aparecem em logs
- RN-12: o token de acesso expira em até 15 minutos
- RN-13: o leitor nunca altera dados; o administrador é o único que cadastra,
  altera, desativa e envia logs, além de gerenciar a política de CIDRs
- RN-14: após 5 logins incorretos em 15 minutos para o mesmo usuário, novos
  logins desse usuário são recusados por 15 minutos
  - a contagem usa uma janela móvel de 15 minutos
  - um login bem-sucedido reinicia a contagem de logins incorretos do usuário
  - após 15 minutos de bloqueio, o usuário pode tentar novamente
- RN-15: log de negação é todo log cuja ação é DENY ou DROP
- RN-16: todo conteúdo vindo da API (nomes, endereços, logs e mensagens de
  erro) é exibido como texto na interface, nunca interpretado como HTML ou
  script
- RN-17: o token de acesso fica somente na memória da página, nunca em
  armazenamento do navegador, cookie ou URL; recarregar a página exige novo
  login
- RN-18: quando a API recusa o token (401), a interface descarta o token e
  volta ao login sem mostrar dados anteriores; quando o login é bloqueado
  (429), informa o bloqueio temporário
- RN-19: as páginas da interface são servidas com restrição da origem dos
  conteúdos e com cabeçalhos de segurança que impedem a execução de scripts de
  outra origem e a incorporação da página dentro de outros sites
- RN-20: os arquivos da interface são públicos e não contêm dado do sistema
  nem segredo; todo dado vem da API, mediante token
- RN-21: a interface só oferece o cadastro de dispositivos a administradores,
  mas a autorização é sempre aplicada pela API e não depende dos controles
  visuais da página
- RN-22: a descoberta é iniciada explicitamente por um ADMIN e limitada a uma
  rede integralmente contida nos CIDRs configurados; cada candidato é
  revalidado pela política de alvos, e nenhum candidato é cadastrado sem
  confirmação explícita
- RN-23: a lista de CIDRs autorizados e sua trilha de auditoria são persistidas
  no banco; na ausência de CIDRs, nenhum alvo é permitido
  - a variável `LUMENET_ALLOWED_TARGET_CIDRS` é aceita somente como fonte de
    importação legada no primeiro bootstrap, nunca como fallback em execuções
    posteriores
  - uma marca persistida impede que a configuração legada seja importada de
    novo, inclusive depois que um administrador remover todos os CIDRs
- RN-24: somente ADMIN pode consultar ou alterar CIDRs pela API; o servidor
  aplica a autorização independentemente da interface, e cada alteração
  bem-sucedida gera um registro de auditoria append-only com ator, ação, CIDR
  e instante UTC
- RN-25: cada CIDR gerenciado deve ser IPv4 ou IPv6 literal válido, é
  armazenado em forma de rede normalizada, não pode abranger mais de 256
  endereços nem incluir destinos bloqueados por RN-02; as demais negações de
  segurança de RN-02 sempre prevalecem
- RN-26: a política persistida é a fonte de autorização em tempo de execução;
  inclusão e remoção passam a valer sem reiniciar a aplicação e cadastro,
  descoberta, resolução DNS e cada nova conexão revalidam o alvo contra a
  política vigente
- RN-27: aliases MAC são metadados opcionais de identificação e não concedem
  autorização para sondar um endereço
  - cada alias deve usar o formato `AA:BB:CC:DD:EE:FF` ou
    `AA-BB-CC-DD-EE-FF`; valores malformados são recusados com mensagem de
    validação
  - os aliases são normalizados para maiúsculas com separador `:` e duplicatas
    do mesmo dispositivo são removidas
  - a ausência de aliases é representada por uma lista vazia na API; o campo
    legado singular `macAddress` continua disponível para clientes anteriores
  - a recuperação por alias sempre respeita RF-24 e a política de alvos RN-02
- RN-28: a exclusão pela interface é uma desativação administrativa
    - somente ADMIN vê e executa a ação de excluir
    - a API exige confirmação explícita na interface e responde 204 em caso de
      sucesso
    - desativar preserva histórico de verificações e incidentes
    - dispositivos desativados deixam de aparecer nas consultas paginadas e não
      são verificados pelo agendador
- RN-29: somente ADMIN pode editar dispositivos; a autorização é aplicada no
  servidor e a interface não é um controle de segurança
- RN-30: as respostas do Painel podem incluir apenas o CIDR autorizado que
  corresponde ao dispositivo de cada métrica para viabilizar o agrupamento
  - esse campo não autoriza operações nem permite consultar a lista completa
    de CIDRs; GET/POST/DELETE de administração continuam exclusivos de ADMIN

## Requisitos da evolução da plataforma

### Identidade, monitoramento e status
- REQ-001: armazenar separadamente resultado da verificação, latência,
  identidade observada, motivo e instante da evidência. Uma resposta de rede
  não prova que o dispositivo cadastrado respondeu.
- REQ-002: para dispositivos com MAC cadastrado, confirmar identidade apenas
  quando evidência local atual corresponder a um dos aliases; distinguir MAC
  divergente de MAC indisponível. Um MAC é evidência não criptográfica e pode
  ser falsificado.
- REQ-003: dispositivo sem MAC, sem evidência atual, com agente indisponível ou
  fora do alcance local tem identidade indeterminada, nunca confirmada por
  inferência. A consulta continua disponível e explica o motivo.
- REQ-004: registrar resultado final como sucesso confirmado, falha confirmada
  de verificação ou indeterminado. Um sucesso só existe com identidade
  confirmada. MAC divergente, falta de evidência ou bloqueio de política gera
  indeterminado; não abrir nem fechar incidente com esse resultado. Uma falha
  é confirmada apenas se houver evidência atual do MAC esperado e o protocolo
  verificado falhar; uma busca concluída sem resposta não prova que o aparelho
  esteja desligado.
- REQ-005: manter histórico anterior sem atribuir confirmação de identidade
  retroativamente. Identificar registros legados como identidade desconhecida e
  manter seu resultado original consultável.
- REQ-006: incluir na tabela uma coluna **Status** com bolinha, texto e motivo,
  sem depender apenas de cor. Em sucesso confirmado, usar a latência da última
  verificação: verde-escuro para menos de 20 ms, verde para 20 a menos de
  50 ms, amarelo para 50 a menos de 100 ms, laranja para 100 a menos de
  200 ms e vermelho para 200 ms ou mais. Falha confirmada também é vermelha;
  sem verificação recente, identidade indeterminada ou dados legados sem
  confirmação, usar cinza. Manter a coluna de resultado e a latência em ms.
- REQ-007: ADMIN pode configurar por dispositivo os quatro limites inteiros em
  ms, estritamente crescentes e maiores que zero; valores padrão são 20, 50,
  100 e 200. Valores inválidos são recusados sem alterar os anteriores. A cor
  expressa somente o tempo do protocolo configurado, não qualidade geral.
- REQ-008: considerar recente a última verificação das últimas 24 horas;
  sem resultado recente mostrar cinza e "sem verificações recentes". Valores
  desconhecidos, cancelados ou antigos não recebem classificação de latência.
- REQ-009: nova métrica de disponibilidade confirmada divide sucessos
  confirmados pela soma de sucessos e falhas confirmados; indeterminados e
  dados legados sem identidade são excluídos e informados separadamente. Se
  não houver resultados elegíveis, exibir "sem dados". Preservar a métrica
  histórica RF-13b identificada como legada durante a transição.

### Agente local e troca de IP
- REQ-010: oferecer agente local opcional para Windows, instalado e vinculado
  explicitamente por ADMIN a um local quando esse modo for escolhido; não
  exigir sua instalação para uso local sem agente. O monitoramento contínuo
  depende de um componente habilitado e de um computador ligado. Não exigir
  acesso ou credenciais de administrador do roteador. A fonte e o escopo dos
  dados locais e sincronizados seguem REQ-047 e REQ-048.
- REQ-011: o agente informa seu estado, última comunicação, interfaces locais
  elegíveis e limitações; se estiver desligado ou desconectado, a interface
  informa o motivo e não apresenta confirmação baseada em evidência expirada.
- REQ-012: usar evidência atual obtida na rede IPv4 diretamente conectada ao
  agente, somente dentro dos CIDRs vigentes autorizados para o local. Não
  pressupor que tabelas ARP do contêiner Docker no Windows exponham MACs da
  rede física, nem usar MAC de gateway como identidade de destino remoto.
  Evidência atual deve estar vinculada ao IP, interface e agente da verificação
  e ter no máximo 30 segundos na avaliação; entradas de cache sem instante
  comprovável não são evidência atual.
- REQ-013: após falha, divergência de MAC, identidade indeterminada ou endereço
  desatualizado, buscar os aliases apenas no escopo autorizado e diretamente
  conectado; limitar cada busca à soma de 256 endereços e 32 sondagens
  simultâneas. O orçamento de espera é de 5 segundos por busca e 250 ms por
  sonda, medidos por relógio monotônico; resultados recebidos fora do prazo,
  após erro ou cancelamento não confirmam identidade. Esses prazos não garantem
  que uma chamada nativa termine ou que o sistema escalone o processo a tempo.
  A reserva permanece ocupada até a confirmação do término efetivo de todas as
  operações, inclusive após timeout, cancelamento ou reinício; enquanto isso
  a identificação é indeterminada e novas buscas do local são recusadas.
  Coordenar buscas por local com no máximo uma busca ativa e uma inicialização
  por minuto; verificações podem compartilhar o resultado atual. Se for
  impossível concluir a busca, informar que a identificação é indeterminada.
- REQ-014: atualizar Host automaticamente apenas após evidência atual e única,
  conclusão da busca, política ainda autorizada e ausência de edição
  concorrente. Registrar endereço anterior, novo, momento, agente e motivo em
  auditoria; repetir a verificação no novo endereço.
- REQ-015: se não houver correspondência única, houver aliases duplicados ou
  múltiplas interfaces encontradas, tempo esgotado, política revogada ou agente
  indisponível, manter Host e informar motivo; nunca substituir endereço com
  resultado parcial ou ambíguo. Busca concluída exige resposta final de todas
  as sondas previstas dentro do prazo, sem erro ou cancelamento global.
- REQ-016: detectar mudança de rede sem autorizar automaticamente a nova faixa.
  ADMIN visualiza CIDR proposto e aprova sua inclusão pela política auditada;
  até então não ocorre sondagem dessa faixa.
- REQ-017: agente autentica o servidor e é autenticado por credencial própria
  vinculada a um único local, revogável e renovável; proteger transporte,
  limitar operações e não compartilhar token de usuário nem credenciais em
  logs. Comandos e resultados devem carregar local e validade, e ser recusados
  se expirados, repetidos ou fora da política vigente.
- REQ-018: informar que descoberta por MAC pode falhar por isolamento Wi-Fi,
  VLAN, equipamentos que não respondem, rede roteada ou limitações de
  permissões. Permitir correção manual e DNS local autorizado; não prometer
  descoberta universal, nem alterar DHCP.

### Multicliente e acesso
- REQ-019: organizar dados por cliente e por local dentro do cliente;
  dispositivos, CIDRs, agentes, verificações, incidentes, logs, alertas,
  diagnósticos e relatórios pertencem ao local correspondente. Um usuário
  autorizado escolhe o contexto antes de consultar ou operar.
- REQ-020: conceder acesso por cliente e local com papéis ADMIN e LEITOR.
  Toda consulta, escrita, execução, exportação e busca de identificador deve
  verificar a associação no servidor; LEITOR não executa ferramentas nem
  altera dados. Negar acesso cruzado mesmo quando o identificador é conhecido.
- REQ-021: migrar dados existentes e política para um cliente e local padrão
  únicos, vinculando usuários existentes sem perda de histórico nem ampliação
  de acesso. Não permitir mistura de dados ou colisão de nomes na migração.
- REQ-022: manter política de alvos independente por local, negando por padrão;
  aprovação, remoção, auditoria, bloqueios, limite de 256 endereços por CIDR
  e revalidação existentes continuam obrigatórios para agente e servidor.
  Instalação anterior conserva as autorizações já existentes no local padrão.

### Funcionalidades de diagnóstico e atendimento
- REQ-023: permitir a ADMIN configurar alertas de incidente e de latência por
  local e dispositivo, com destinatário, limite, janela e regras de
  recuperação; evitar repetição durante o mesmo estado e registrar envio,
  falha e tentativa. Resultados indeterminados não são anunciados como queda.
  Oferecer e-mail e Telegram por integrações configuradas; avaliar WhatsApp
  oficial separadamente quanto a custos, consentimento e disponibilidade.
- REQ-024: descoberta exibe fabricante provável a partir de uma base OUI
  versionada e sua data, sem enviar MACs a terceiros automaticamente; MAC
  desconhecido ou aleatório aparece como "fabricante desconhecido". Fabricante
  não comprova tipo, modelo nem identidade e candidato continua exigindo
  confirmação de cadastro.
- REQ-025: Painel permite selecionar local, dispositivo e período e visualizar
  série temporal de latência e disponibilidade confirmada com pontos sem
  dados identificados; continuar oferecendo as métricas e histórico existentes.
- REQ-026: mapa permite organizar dispositivos e conexões por local, com
  edição manual por ADMIN; indica origem e data de cada vínculo. Inferências
  automáticas, se futuras, devem aparecer como não confirmadas até aprovação;
  não presumir topologia a partir de simples resposta a ping.
- REQ-027: mediante autorização explícita e credenciais fornecidas para cada
  equipamento compatível, obter cópias somente de leitura de configuração,
  versioná-las e comparar versões; registrar falhas e suportabilidade.
  Nunca alterar configurações nem prometer suporte universal.
- REQ-028: proteger credenciais e cópias de configuração em repouso e em
  trânsito, restringir consulta e exportação por local e papel, mascarar
  segredos na visualização e nos relatórios, registrar acesso e definir
  retenção e exclusão antes da entrega. Não armazenar credenciais em logs.
- REQ-029: coletar, quando disponível e autorizado, tráfego por interface,
  CPU e memória via SNMP; apresentar unidade, instante, origem e ausência de
  suporte. Usar contadores e intervalo para calcular taxas, tratando
  reinicialização e estouro de contador sem gerar picos falsos; preferir
  SNMPv3 autenticado e protegido.
- REQ-030: oferecer Wake-on-LAN e scanner de portas apenas por ação explícita
  de ADMIN no local autorizado, com destino, portas, limites, duração e
  confirmação apresentados antes da execução; auditar e exibir resultados
  parciais e falhas. Não realizar varredura recorrente nem operação fora do
  escopo autorizado. Broadcast necessário ao Wake-on-LAN deve ser limitado
  à rede local autorizada e tratado como exceção explícita e auditada.
- REQ-031: oferecer calculadora local de sub-rede sem sondagem e consulta
  WHOIS/IP sob demanda. Antes de enviar um endereço a serviço externo,
  informar o destino e exigir confirmação; não enviar IP privado ou MAC
  automaticamente, nem contornar a política de alvos para sondagens.
- REQ-032: criar ordem de serviço por cliente e local com técnico, datas,
  observações, procedimentos e evidências antes/depois; permitir gerar PDF com
  contexto, períodos e dados selecionados. Respeitar permissões e não incluir
  segredos; distinguir evidência medida de observação manual.

### Canais, qualidade e segurança
- REQ-033: fornecer web responsiva para desktop e celular, com modo campo
  enxuto para selecionar local, consultar status, registrar atendimento e
  consultar ferramentas permitidas. Sem conectividade, informar limitação e
  não afirmar que dados antigos são atuais.
- REQ-034: planejar aplicativos desktop e mobile como clientes da API;
  não exigir que o celular descubra MACs nem que permaneça aberto para
  monitorar. Aplicativos instaláveis e notificações nativas são etapas
  posteriores, sujeitos a avaliação de viabilidade e aos requisitos de uso
  local e sincronização opcional.
- REQ-035: para qualquer novo recurso, manter segurança no servidor: acesso
  mínimo, segregação por local, auditoria de operações sensíveis, tratamento
  seguro de dados e segredos e confirmação explícita de ações potencialmente
  invasivas; não expor a API diretamente à internet por padrão.
- REQ-036: documentar instalação, permissões e atualização do agente, requisito
  de computador ligado, limites de rede e procedimentos para estado
  indeterminado; não sugerir acesso administrativo ao roteador como requisito.
- REQ-037: limites e comportamento dos testes de identidade, disponibilidade,
  privacidade, recuperação, visualização e isolamento devem ser verificáveis
  com dados sintéticos; preservação de dados existentes exige teste de migração.

### Jornadas e critérios de aceite da evolução
- REQ-038: dado IP reutilizado pela TV e MAC da câmera cadastrado, ao verificar
  a câmera, nunca indicar sucesso confirmado com a identidade da TV. Se a
  câmera for encontrada de forma única e autorizada, atualizar seu IP, auditar
  e verificar novamente.
- REQ-039: dado que o agente não enxerga o MAC ou a rede autorizada, ao
  consultar a câmera, mostrar cinza e o motivo; não atualizar seu IP nem abrir
  ou fechar incidente por identidade indeterminada.
- REQ-040: para latências 19, 20, 49, 50, 99, 100, 199 e 200 ms em sucessos
  confirmados, mostrar respectivamente verde-escuro, verde, verde, amarelo,
  amarelo, laranja, laranja e vermelho; falha confirmada é vermelha.
- REQ-041: após troca para uma faixa não autorizada, nenhuma sondagem ocorre
  até ADMIN confirmar a faixa; depois da aprovação, uma descoberta válida
  poderá recuperar o IP. Cancelamento não altera política nem auditoria.
- REQ-042: usuário de um local não consegue consultar ou alterar dispositivo,
  incidente, relatório, credencial ou agente de outro local usando seu ID.
- REQ-043: nos dados sintéticos de 8 verificações, com 3 sucessos confirmados,
  1 falha confirmada, 2 indeterminados e 2 legados, a disponibilidade
  confirmada é 75%; os 4 resultados excluídos são apresentados por categoria.
- REQ-044: um atendimento sintético com uma medição antes e outra depois gera
  PDF do local correto, com períodos, observações e sem credenciais.
- REQ-045: uma descoberta interrompida ou com dois IPs correspondentes não
  altera Host nem gera sucesso confirmado, mesmo que um candidato corresponda.
- REQ-046: ao reiniciar servidor ou agente, histórico e auditoria persistem;
  evidência antiga não é convertida em confirmação atual e a interface informa
  indisponibilidade até receber nova evidência válida.

### Uso local, sincronização e planos
- REQ-047: planejar acesso web, desktop e mobile com uso local sem criação de
  conta online. Os dados devem persistir no aparelho quando o mecanismo da
  plataforma permitir; informar riscos de limpeza, desinstalação ou perda do
  aparelho e disponibilizar recuperação adequada ao modo escolhido. Não
  prometer operação offline, persistência permanente ou recursos específicos
  antes de comprová-los em cada plataforma.
- REQ-048: oferecer sincronização opcional entre aparelhos autorizados da
  mesma conta, sem misturar dados de contas diferentes. Uso local básico sem
  sincronização não exige conta online. Antes da entrega, definir autenticação,
  escopo dos dados, consentimento, tratamento de conflitos, falhas, exclusão,
  recuperação e comportamento sem conexão; proteger dados em trânsito e em
  repouso e testar isolamento e recuperação. Não decidir aqui que sincronização
  é paga.
- REQ-049: permitir que o usuário escolha monitoramento em segundo plano
  quando o ambiente suportar; sem essa opção, não prometer verificações com o
  aplicativo fechado. Explicar necessidade de processo ou agente habilitado,
  computador ligado e limitações de navegador e sistemas móveis. Ausência ou
  suspensão do componente não comprova queda nem identidade.
- REQ-050: uma conta online pode identificar direitos de uso da versão paga,
  sem tornar conta obrigatória para o uso local básico. Recursos de cada plano,
  provedor de pagamento, validação de direitos e comportamento sem conexão
  dependem de decisão posterior; não anunciar cobrança ou direitos ainda não
  implementados.
- REQ-051: antes de implementar o uso sem conta, definir e testar a autorização
  local para operações administrativas, política de CIDRs, auditoria e
  proteção dos dados, sem dispensar controles vigentes ou expor a API. Manter
  autenticação e criptografia no vínculo do agente; reavaliar mTLS somente com
  decisão de segurança e validação de alternativa. O protocolo atual permanece
  inalterado até então.
- REQ-052: agente, Docker e infraestrutura central não são exigências
  universais para o usuário final. Antes de publicar cada modo, documentar
  suas dependências e limitações e validar instalação e comunicação reais
  quando houver agente; validar a implantação Docker Desktop atualmente
  prevista enquanto for suportada e não presumir acesso do contêiner à rede
  física.

## Casos de borda
- Nome de dispositivo já em uso: recusar o cadastro e explicar o motivo
- Porta fora de 1 a 65535, intervalo abaixo de 10 s ou endereço vazio: recusar
  e listar todos os campos inválidos
- Endereço fora da lista de permitidos: recusar o cadastro
- Dispositivo que não responde dentro do tempo limite: registrar falha com o
  motivo
- Resposta HTTP com redirecionamento: não seguir; comparar o status recebido
  com o esperado
- Dispositivo desativado durante uma verificação: descartar o resultado
- Aplicação reiniciada com incidente aberto: o incidente continua aberto e a
  contagem de falhas consecutivas é preservada
- Linha de log inválida em um lote: recusar só essa linha e aceitar as demais
- Lote com mais de 500 linhas ou mais de 256 KB: recusar o lote inteiro
- Incidente sem logs na janela: devolver lista vazia
- Janela maior que 60 minutos: recusar
- Identificador inexistente: responder que o recurso não existe
- Token ausente, inválido ou expirado: recusar o acesso
- Token expirado ou inválido durante o uso da interface: voltar ao login e
  limpar os dados da tela
- Página recarregada: pedir novo login
- Login bloqueado por tentativas: mostrar a mensagem de bloqueio temporário
- Credencial errada no login da interface: mostrar mensagem genérica, sem
  indicar se o usuário existe
- Lista sem registros (dispositivos, incidentes ou logs): mostrar estado
  vazio, e não erro
- Cadastro pela interface com dados inválidos ou endereço fora dos CIDRs
  permitidos: mostrar o erro devolvido pela API e preservar os dados digitados
- Tentativa de cadastro por leitor: a API recusa com 403 e a interface não
  oferece a ação de cadastro
- Descoberta sem CIDRs configurados: a ação fica indisponível e explica que é
  necessário configurar uma rede autorizada
- CIDR de descoberta fora das redes permitidas ou mais amplo que elas: a API
  recusa a operação
- CIDR de descoberta que exceda os limites de endereços ou duração: a API
  recusa a operação
- Descoberta sem candidatos: mostrar estado vazio sem criar dispositivos
- Candidato descoberto que deixa de ser permitido antes da confirmação:
  recusar o cadastro pela mesma política de alvos usada no cadastro manual
- Tentativa de descoberta por leitor: a API recusa com 403
- Lista de CIDRs vazia: cadastro e descoberta não autorizam nenhum endereço;
  ADMIN pode configurar a lista pela interface
- Tentativa sem token de consultar ou alterar a política de CIDRs: a API
  recusa com 401; tentativa por READER recebe 403 e não altera dados
- CIDR malformado, duplicado ou com mais de 256 endereços: recusar sem alterar
  a política nem a auditoria
- Remoção de CIDR: exigir confirmação na interface, registrar a alteração e
  aplicar a política nova às operações seguintes sem reinício
- Inclusão de CIDR: mostrar a rede normalizada e o escopo antes da confirmação;
  cancelar não chama a API nem altera a política ou auditoria
- Instalação atualizada com CIDRs legados no ambiente: importar uma única vez
  no primeiro bootstrap e registrar a importação; alterações posteriores no
  ambiente não sobrescrevem o banco
- Erro durante a importação legada: não ignorar CIDRs inválidos nem iniciar
  com uma política parcialmente importada
- Auditoria de CIDRs: continua disponível após reinício e não pode ser
  alterada ou removida pela API
- Endereço concedido por DHCP muda sem reserva nem DNS local atualizado:
  o dispositivo pode ser localizado pelo MAC em RF-24; se a busca não cumprir
  os limites ou não encontrar uma correspondência única, permanece no `Host`
  anterior e a falha informa o motivo
- Dispositivo muda para uma VLAN ou sub-rede roteada:
  a recuperação por MAC não procura fora das redes diretamente conectadas; usar
  DNS local ou atualizar `Host` manualmente
- Duas ou mais interfaces do mesmo dispositivo estão ativas e respondem com
  MACs cadastrados diferentes: se mais de um endereço corresponder, não
  atualizar `Host` automaticamente
- Pessoa sem acesso administrativo ao roteador: pode preparar uma solicitação
  sem credenciais para o responsável da rede; o sistema não tenta aplicar a
  reserva
- Dispositivo sem verificação nas últimas 24 horas: mostrar "sem
  verificações recentes", sem cor de sucesso nem de falha
- Disponibilidade nula no painel: mostrar "sem dados", e não 0%
- API indisponível ou resposta com erro do servidor: mostrar mensagem de
  falha e permitir tentar de novo
- Nome ou log com HTML, script ou texto muito longo: exibido como texto sem
  quebrar a página

## Fora de escopo
- Até a entrega das etapas descritas em REQ-001 a REQ-052, os recursos novos
  são planejados, não funcionalidades existentes. Esta seção descreve limites
  da base atual, não exclusões permanentes da evolução.
- Logs em tempo real (streaming) e mais de um formato de log
- SNMP, alertas e multicliente ainda não fazem parte da base atual
- Envio de logs pela interface web
- Administração de CIDRs por leitor ou por variável de ambiente após o
  bootstrap legado inicial
- Descoberta de candidatos recorrente ou iniciada automaticamente e cadastro
  automático dos candidatos encontrados; a futura recuperação de dispositivos
  cadastrados é distinta e está adiada conforme RF-24 e REQ-013
- Integração com DHCP para criar reservas ou consultar concessões; backup de
  configuração futuro é somente leitura e depende de REQ-027 e REQ-028
- Atualização automática dos dados da interface; a pessoa atualiza
  manualmente
- Cadastro de usuários pela API; os usuários iniciais vêm de configuração

## Critérios de aceite
- Cadastrar um dispositivo com porta aberta registra conectividade bem-sucedida
  e latência, sem confirmar identidade quando não há evidência
- Dois dispositivos não podem ter o mesmo nome
- Três falhas confirmadas consecutivas abrem um incidente; um sucesso
  confirmado fecha o incidente. Sem evidência atual de identidade, o resultado
  é indeterminado e não abre nem fecha incidentes automaticamente
- Um dispositivo lento não atrasa a verificação dos demais
- Um endereço de metadados de nuvem é recusado no cadastro
- Um lote com linhas válidas e inválidas aceita as válidas e devolve as
  inválidas com número e motivo
- Os logs ao redor de um incidente são devolvidos pela janela definida
- Sem token, qualquer rota protegida responde acesso não autorizado
- O administrador consegue cadastrar um dispositivo pela tela usando a API
  existente, e a lista é atualizada após o cadastro
- O leitor não vê a ação de cadastro, e a API recusa sua tentativa com 403
- Erros de validação e de CIDR no cadastro são apresentados sem perder os
  valores preenchidos
- O cadastro manual é apresentado como caminho principal; a descoberta é
  secundária, não inicia sozinha e só pode ser iniciada por ADMIN
- A descoberta aceita somente uma rede integralmente coberta pelos CIDRs
  configurados e dentro dos limites máximos por execução; apresenta candidatos
  sem persistir dispositivos e exige confirmação explícita para cada cadastro
- A API recusa descoberta por READER e revalida o alvo antes de cadastrar um
  candidato
- Um ADMIN consegue listar, adicionar, remover e auditar CIDRs pela interface;
  um READER não vê essas ações e recebe 403 se chamar diretamente as rotas
- A política de CIDRs sobrevive a reinícios, aplica alterações sem reinício e
  nega todos os alvos quando vazia
- Cada inclusão e remoção aparece na auditoria com ator e instante; a API não
  oferece alteração ou remoção de registros de auditoria
- CIDR inválido, duplicado ou com mais de 256 endereços é recusado pela API;
  a validação não depende da interface
- Uma instalação anterior importa seus CIDRs de ambiente no máximo uma vez;
  depois do bootstrap, o banco prevalece mesmo se a lista for esvaziada
- O README documenta um fluxo DHCP independente de fabricante, incluindo
  conferência de MAC, IP e conflitos, encaminhamento ao administrador sem
  credenciais, alternativa de DNS local, recuperação do `Host` por aliases MAC,
  os limites de busca e a atualização manual quando a recuperação não se
  aplica; deixa claro que o Lumenet não altera configurações do roteador
- Após uma falha ou ao detectar que um IP responsivo pertence a outro MAC, um
  MAC único encontrado em uma rede IPv4 autorizada e diretamente conectada
  atualiza o `Host` e dispara nova verificação; redes roteadas, escopos acima
  de 256 endereços e correspondências ambíguas não alteram o `Host`
- As três métricas do painel batem com os dados de um conjunto de teste
- Após reiniciar a aplicação, os dados persistidos continuam disponíveis
- Sem login, a interface não mostra nenhum dado do sistema; com usuário e
  senha válidos, mostra dispositivos, incidentes e painel
- A tela de dispositivos mostra o resultado da última verificação e a
  latência de cada dispositivo
- A tela de incidentes mostra os logs ao redor do incidente na janela
  escolhida
- Um log ou dispositivo com HTML ou script no nome aparece como texto e não
  executa
- Com o token expirado, a próxima ação da interface volta ao login
- O token não aparece no armazenamento do navegador, nos cookies nem na URL
- Toda escrita, inclusive rotas futuras, exige autorização aplicada pela API.