# Tarefas

> O assistente não deve executar `git commit` nem `git push`. Após mudanças relevantes no código, deve sempre enviar nesta conversa uma mensagem de commit conforme o padrão em `constitution.md`, para o usuário realizar o commit e o push manualmente.

| ID | Tarefa | Origem | Depende de | Concluída quando |
|---|---|---|---|---|
| T-01 | Criar projeto, estrutura de pastas, Docker Compose e pipeline de CI | Constituição | | Projeto compila e o pipeline fica verde |
| T-02 | Adicionar .gitignore e .dockerignore | Constituição (Segurança) | T-01 | `.gitignore` bloqueia `.env`, `target/` (ou `build/`), arquivos de IDE e logs; `.dockerignore` exclui `.git`, `.env`, `target/` e `docs/` da imagem; `.env.example` com valores fictícios está versionado; `git status` não mostra `.env` |
| T-03 | Adicionar modelo e validação de mensagens de commit | Constituição (Convenções) | T-01 | `.gitmessage` traz o modelo; o script `.githooks/commit-msg` recusa mensagem fora do padrão (título em minúscula, até 100 caracteres e sem ponto final; linha em branco; itens com `- ` e inicial maiúscula); o pipeline roda o mesmo script nos commits do push; teste do script com 1 mensagem válida e 4 inválidas |
| T-04 | Modelar a entidade Device e a migração | RF-01, RF-14, RN-01 | T-01 | Migração aplica no banco de teste |
| T-05 | Validar os campos do dispositivo | RF-01, RN-05, RN-06 | T-01 | Teste cobre porta, intervalo, tempo limite e endereço vazio, e lista todos os campos inválidos |
| T-06 | Política de alvos permitidos | RN-02, D-05 | T-01 | Teste recusa endereço de metadados de nuvem e link-local, e loopback fora do perfil de desenvolvimento |
| T-07 | Cadastrar dispositivo | RF-01, RN-01 | T-04, T-05, T-06 | Teste de integração cria e retorna 201; nome duplicado retorna 409 |
| T-08 | Consultar, alterar e desativar dispositivo | RF-02, RF-15, RN-07 | T-07 | Teste retorna 200, 200 e 204, 404 para id inexistente, histórico preservado ao desativar e lista paginada com items, total e nextPage |
| T-09 | Verificação TCP com tempo limite | RF-03, RN-05 | T-06 | Teste cobre porta aberta, porta fechada e tempo esgotado |
| T-10 | Verificação HTTP sem seguir redirecionamento | RF-04, RN-05 | T-06 | Teste cobre status esperado, outro status, erro de conexão e redirecionamento |
| T-11 | Agendador paralelo de verificações | RF-05, RN-06, D-02 | T-07, T-09, T-10 | Teste mostra que dispositivo lento não atrasa os demais, que desativado não é verificado, que o intervalo mínimo é contado entre inícios e que não há execução simultânea do mesmo dispositivo |
| T-12 | Gravar o resultado de cada verificação | RF-05, RF-07 | T-11 | Resultado persistido com sucesso, latência e motivo do erro |
| T-13 | Abrir e fechar incidente | RF-06, RN-03, RN-04, D-03, D-04 | T-12 | Teste: 3 falhas abrem, 1 sucesso fecha, e teste concorrente não cria dois incidentes abertos |
| T-14 | Preservar estado após reinício | RF-14, RN-03 | T-13 | Teste de integração reinicia o contexto e incidente aberto e contagem de falhas continuam |
| T-15 | Consultas de histórico e de incidentes | RF-07, RF-15, D-09 | T-12, T-13 | Teste de integração retorna histórico paginado por período e incidentes por situação; a resposta informa items, total e nextPage, usa tamanho padrão 100 e rejeita tamanho acima de 1000 |
| T-16 | Documentação da API e README da fase 1 | Constituição | T-15 | `docker compose up` sobe tudo, o Swagger abre e o README explica como rodar |
| T-17 | Modelar LogEvent e a migração | RF-08, RF-14 | T-01 | Migração aplica no banco de teste |
| T-18 | Parser de objetos JSON de log | RF-08, RN-08, RN-09, D-06 | T-01 | Teste cobre objeto válido, campos faltando, ação desconhecida, objeto excessivamente grande e texto com caracteres de controle |
| T-19 | Ingestão de logs em lote | RF-08, RF-15, RN-09 | T-17, T-18 | Teste aceita objetos JSON válidos, devolve inválidos com número e motivo, recusa mais de 500 linhas (400) e mais de 256 KB (413) |
| T-20 | Consulta de logs com filtros | RF-09, RF-15, D-09 | T-19 | Teste de integração filtra por origem, ação, porta e período, com paginação que informa items, total e nextPage e respeita tamanho padrão 100 e máximo 1000 |
| T-21 | Logs ao redor de um incidente | RF-10, RF-15, RN-10 | T-13, T-19 | Teste cobre incidente aberto, fechado, janela ampliada, janela acima de 60 recusada e lista vazia; a resposta usa paginação com items, total e nextPage |
| T-22 | Modelar AppUser e guardar senha com hash | RF-11, RN-11, D-07, D-08 | T-01 | Teste prova que a senha não fica em texto puro e que os usuários iniciais vêm de configuração |
| T-23 | Login e emissão do token | RF-11, RN-12, D-07 | T-22 | Credencial correta retorna token com expiração de até 15 minutos; errada retorna 401 |
| T-24 | Proteger rotas por token e perfil | RF-12, RN-13 | T-23, T-08, T-15, T-20, T-21 | Sem token retorna 401; leitor alterando ou enviando logs retorna 403 |
| T-25 | Limite de tentativas de login | RN-14, D-11 | T-23 | Teste: a sexta tentativa em 15 minutos retorna 429 |
| T-26 | Corrigir 5 falhas listadas em security-findings.md, cada uma com teste | security-findings.md (SF-01 a SF-05), RN-02, RN-08, RN-13 | T-24, T-25 | Cada achado tem teste que reproduz a falha e falha antes da correção e passa depois; achado cujo teste já passa é registrado como não reproduzido e trocado por um da reserva (SF-06, SF-07) |
| T-27 | Documentar as 5 falhas no README | security-findings.md, Constituição (Segurança) | T-26 | README traz, para cada achado SF confirmado, o que era, como reproduzir, o teste e a correção |
| T-28 | Métrica: disponibilidade por dispositivo | RF-13, RF-13a, RF-13b, RF-13e, D-09 | T-12, T-24 | Teste com período conhecido confere o percentual bem-sucedido sobre todas as verificações iniciadas e devolve disponibilidade nula para dispositivo sem verificações no período |
| T-29 | Métrica: cinco dispositivos mais instáveis | RF-13, RF-13a, RF-13c | T-13, T-24 | Teste com período conhecido confere a contagem de incidentes pela abertura no período, a ordem, o limite de cinco dispositivos e o desempate pelo nome |
| T-30 | Métrica: incidentes com logs de negação ao redor | RF-13, RF-13a, RF-13d, RN-10, RN-15 | T-21, T-24 | Teste com período conhecido confere a contagem somente de DENY e DROP na janela inclusiva de cada incidente |
| T-31 | Servir a interface e a tela de login | RF-16, RN-17, RN-18, RN-20, D-13, D-14, D-17 | T-24, T-25 | `GET /` responde 200 sem token e a API continua respondendo 401 sem token; login válido guarda o token só em memória; credencial errada mostra mensagem genérica; 429 mostra o bloqueio temporário; teste de integração cobre arquivos públicos e rotas protegidas |
| T-32 | Cabeçalhos de segurança, CSP e varredura de padrões perigosos | RN-16, RN-17, RN-19, D-15, D-16 | T-31 | Teste de integração confere a Content-Security-Policy e os demais cabeçalhos nas respostas da interface; teste varre `static` e falha se achar innerHTML, outerHTML, insertAdjacentHTML, document.write, eval, localStorage, sessionStorage ou document.cookie; não há script nem estilo inline |
| T-33 | Tela de dispositivos | RF-16, RF-02, RF-07, RN-16 | T-32 | Lista paginada com nome, tipo, resultado da última verificação (últimas 24 horas) e latência; dispositivo sem verificação mostra "sem verificações recentes"; estado vazio e erro da API tratados; ação de atualizar |
| T-34 | Tela de incidentes | RF-16, RF-07, RN-16, RN-18 | T-32 | Lista de abertos e de fechados com dispositivo, abertura e fechamento; paginação; resposta 401 volta ao login sem dados na tela |
| T-35 | Logs ao redor do incidente na tela | RF-16, RF-10, RN-08, RN-16 | T-34 | Mostra os logs da janela escolhida (1 a 60 minutos, padrão 5) com paginação e exibe a mensagem da API para janela inválida; log e dispositivo com HTML ou script aparecem como texto e não executam, conforme roteiro manual registrado |
| T-36 | Tela do painel | RF-16, RF-13, RF-13a, RF-13e | T-32 | Mostra as três métricas para o período escolhido (padrão 24 horas); disponibilidade nula aparece como "sem dados" |
| T-37 | Registrar os achados SF-08 e SF-09 e documentar a interface | RF-16, security-findings.md (SF-08, SF-09) | T-35, T-36 | SF-08 e SF-09 têm teste ou roteiro que reproduz o risco e estado registrado (corrigido ou não reproduzido); README explica como acessar a interface e traz prints ou GIF com dados sintéticos |
| T-38 | Cadastrar dispositivos pela interface | RF-16, RN-13, RN-16, RN-21 | T-33 | A ação de cadastro aparece somente para ADMIN, inclusive no estado vazio; formulário usa POST /api/devices, solicita os campos do contrato e só solicita caminho/status para HTTP; sucesso limpa o formulário e atualiza a lista; erros de validação, conflito e CIDR são apresentados sem perder os dados; teste confirma que READER não consegue cadastrar e recebe 403 pela API; README explica como cadastrar um dispositivo manualmente |
| T-39 | Descobrir candidatos em rede autorizada | RF-17, RN-02, RN-22 | T-06, T-24, T-38 | A descoberta é secundária e nunca inicia ao abrir a tela; antes do código, define e documenta limites fixos de endereços e duração por execução; POST /api/devices/discovery exige ADMIN e recusa CIDR não autorizado, mais amplo ou acima dos limites; candidatos são apresentados sem persistência nem verificação antes da confirmação; seleção abre o cadastro manual com o endereço preenchido; POST /api/devices revalida a política; READER recebe 403 e ausência de token recebe 401; estados sem CIDR e sem candidatos são explicativos; README documenta o fluxo e seus limites |
| T-40 | Persistir CIDRs autorizados e auditoria | RF-18, RN-23, RN-24, D-01, D-10, D-18, D-19 | T-04, T-06 | Migração cria armazenamento de CIDRs normalizados, auditoria append-only e marca de bootstrap; lista vazia nega todos os alvos; CIDRs legados são importados atomicamente no máximo uma vez e registrados como SYSTEM; entrada legada inválida impede importação parcial e falha explicitamente; estado e auditoria sobrevivem a reinício; testes cobrem migração, bootstrap vazio, importação válida/inválida e remoção completa sem reimportação |
| T-41 | Aplicar política CIDR persistida em tempo de execução | RF-18, RN-02, RN-23, RN-25, RN-26, D-05, D-18 | T-40, T-06 | Cadastro, descoberta, resolução DNS e cada nova conexão consultam a política persistida vigente; alterações entram em vigor sem reinício e invalidam qualquer cache de forma segura; lista vazia recusa todos os alvos; proteções contra metadados, link-local e loopback continuam prevalecendo; testes provam que remover um CIDR bloqueia operações seguintes e que DNS não contorna a política |
| T-42 | Administrar CIDRs e consultar auditoria pela API | RF-15, RF-18, RN-13, RN-24, RN-25 | T-24, T-40, T-41 | GET lista CIDRs e GET de auditoria usam paginação de RF-15; POST adiciona e DELETE remove; todas as rotas exigem ADMIN (401 sem token, 403 para READER); API valida IPv4/IPv6 literal, normaliza, recusa inválido, duplicado, acima de 256 endereços e faixas que incluem destinos bloqueados por RN-02; alteração e auditoria ocorrem na mesma transação; não há rota para editar/apagar auditoria; testes de integração cobrem caminho feliz, autorização, validação, persistência e trilha |
| T-43 | Gerenciar CIDRs pela interface ADMIN | RF-16, RF-18, RN-16, RN-21, RN-24 | T-31, T-32, T-42 | ADMIN consegue listar, adicionar e remover CIDRs e consultar auditoria; inclusão exibe rede normalizada e número de endereços e exige confirmação; remoção exige confirmação e avisa que dispositivos podem deixar de ser verificados; cancelar não chama a API; erros são apresentados sem perder o valor digitado; READER não vê os controles e a API recusa chamadas diretas; dados são renderizados como texto; testes cobrem fluxos e erros |
| T-44 | Documentar gestão e migração de CIDRs | RF-18, RN-23, RN-24, RN-25, RN-26 | T-40, T-41, T-42, T-43 | README explica configuração inicial pela interface, limites e bloqueios, autorização ADMIN, auditoria, efeito da remoção e persistência sem reinício; documenta a importação única de instalações existentes; `LUMENET_ALLOWED_TARGET_CIDRS` deixa de ser apresentado como configuração normal e é removido do `.env.example`; contratos da API são atualizados e o pipeline relevante passa |
| T-45 | Documentar manutenção de endereços DHCP | RF-19, D-20 | T-44 | README explica que o nome cadastrado é um rótulo e que a reserva é vinculada ao MAC; documenta um fluxo manual independente de fabricante, sem presumir nomes de dispositivos ou modelos de roteador antecipadamente; recomenda verificar MAC, concessões, reservas, conflitos e CIDR autorizado; oferece alternativa DNS local; explica que quem não administra o roteador encaminha uma solicitação ao responsável sem credenciais; esclarece que o Lumenet não integra com roteadores nem consulta concessões |
| T-46 | Solicitar ou criar reserva DHCP | RF-19, D-20 | T-45 | No momento da manutenção, selecionar os dispositivos pelo nome cadastrado no Lumenet; confirmar o MAC na lista de clientes DHCP ou no próprio aparelho; verificar concessões, reservas e conflitos; solicitar ao administrador ou associar o MAC a um IP disponível dentro de um CIDR autorizado; se a pessoa não tiver acesso administrativo, preparar solicitação com rótulo, endereço cadastrado, MAC confirmado, IP pretendido e CIDR; não incluir nem registrar credenciais |
| T-47 | Atualizar e validar endereços DHCP no Lumenet | RF-19, D-20 | T-46 | Após a reserva, renovar a concessão no dispositivo sem reiniciar toda a rede como procedimento padrão e confirmar o IP recebido; quando necessário, atualizar o `Host` cadastrado por `PUT /api/devices/{id}` ou cadastrar o dispositivo após a reserva; para DNS local, confirmar que o nome resolve para endereço autorizado; executar uma verificação para confirmar conectividade |
| T-48 | Exibir IP e aliases MAC dos dispositivos | RF-20, RN-27 | T-33, T-38, T-39 | Modelo e API persistem uma lista ordenada de aliases MAC normalizados e mantêm compatibilidade com o campo singular legado; cadastro e edição aceitam um MAC por linha; descoberta pode preencher um alias disponível a partir da resolução local; tabela mostra IP e todos os aliases; ausência de aliases aparece como "—"; testes cobrem migração, cadastro, alteração, resposta da API, tabela e valores ausentes ou inválidos |
| T-49 | Separar dispositivos por CIDR e permitir exclusão | RF-21, RN-28 | T-40, T-48 | Interface cria uma tabela recolhível para cada CIDR autorizado e uma tabela para nomes DNS ou endereços fora da classificação; ADMIN pode excluir com confirmação, a API desativa sem apagar histórico e o dispositivo deixa de aparecer na listagem; estados vazio, 401 e 403 são tratados; testes unitários e de integração cobrem agrupamento IPv4, desativação e ocultação da listagem |
| T-50 | Editar dispositivos pela interface | RF-22, RN-07, RN-13, RN-29 | T-38, T-49 | ADMIN abre edição com os valores atuais, salva via PUT e recebe atualização na tabela; validação e conflitos preservam os dados digitados; READER não vê a ação e a API recusa edição sem ADMIN; mudanças operacionais fecham incidente aberto e reiniciam falhas; testes cobrem preenchimento, atualização, validação, autorização e efeitos operacionais |
| T-51 | Agrupar métricas do Painel por CIDR | RF-23, RN-30 | T-36, T-40 | Disponibilidade, instabilidade e negações são mostradas em tabelas recolhíveis por CIDR; grupos iniciam abertos e podem ser recolhidos sem reload; entradas sem CIDR ficam em grupo identificado; API de métricas revela apenas o CIDR por dispositivo, sem liberar a listagem administrativa a LEITOR; testes cobrem resolução IPv4/IPv6, CIDRs sobrepostos e ausência de correspondência |
| T-52 | Recuperar endereço por MAC | RF-24, RN-02, RN-27 | T-41, T-48 | Após uma falha ou ao detectar que um IP responsivo pertence a MAC diferente, a busca considera apenas a interseção entre CIDRs autorizados vigentes e redes IPv4 diretamente conectadas; respeita limites de 256 endereços, 5 segundos, 32 sondagens simultâneas e 250 ms por sonda; atualiza `Host` somente para correspondência alcançável e única, revalida a política e repete a verificação; sem alias, sem correspondência, com correspondências ambíguas, outra descoberta ativa, sem rede local autorizada ou acima do limite, mantém `Host` e registra a falha e o motivo; testes cobrem esses casos e os limites |

## Marcos

| Marco | Tarefas | Prazo |
|---|---|---|
| M0 | T-01 a T-03 e o repositório com estes cinco arquivos | 30/11 |
| M1 | T-04 a T-16 | 31/12 |
| M2 | T-17 a T-21 | 31/01 |
| M3 | T-22 a T-24 | 15/02 |
| M4 | T-25 a T-27 | 05/03 |
| M5 | T-28 a T-30 | 20/04 |
| M6 | T-31 a T-39 | 31/01 |
| M7 | T-40 a T-45 | A definir |
| M8 | T-46 a T-47 | Após selecionar os dispositivos para monitoramento |
| M9 | T-48 | Próxima alteração da interface e dos contratos |
| M10 | T-49 | Próxima alteração da interface de dispositivos |
| M11 | T-50 | Próxima alteração da interface de dispositivos |
| M12 | T-51 | Próxima alteração do Painel |
| M13 | T-52 | Próxima alteração do monitoramento |

Corte de segurança: se o M2 não estiver pronto em 31/01, reduzir para
analisador de arquivos de exemplo, sem endpoint de ingestão, e manter o
monitor como destaque.

Corte de segurança do M6: se o tempo apertar, adiar primeiro a descoberta
opcional (T-39); depois, se necessário, cortar a T-36 (painel). A interface
mantém dispositivos, cadastro manual, incidentes e logs ao redor.

Corte de segurança da gestão de CIDRs: não publicar a administração pela
interface ou API sem autorização ADMIN no servidor, negação por padrão,
validação de escopo e auditoria persistida. Se qualquer controle não estiver
pronto, adiar a funcionalidade inteira em vez de liberar um caminho parcial.