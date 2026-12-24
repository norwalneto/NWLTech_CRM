# NWL Tech CRM – frontend Angular local

Esta versão está separada do frontend legado em `../frontend`. Nenhum serviço de produção é consultado, nenhuma credencial antiga é reutilizada.

## Para testar depois de concluir o backend
1. Inicie o backend Java **somente no perfil local dev** na porta 8082, usando conta e banco de testes conforme o README dele.
2. Nesta pasta, execute `npm start`. O proxy de desenvolvimento redireciona `/api` e `/revisao/api` exclusivamente ao localhost:8082; o frontend usa URLs relativas e sessão JWT por cookie HTTP-only; o Angular envia o token XSRF-TOKEN no cabeçalho X-XSRF-TOKEN em mutações same-origin. O GET de sessão após login valida o cookie e permite emitir o token CSRF.
3. Abra o endereço local fornecido pelo Angular (normalmente http://localhost:4200) e entre com as credenciais de teste configuradas.
4. Para checagem estática: `npx ngc -p tsconfig.app.json --noEmit`.
5. Para testes unitários: `npm test` (mock HTTP, sem serviços reais).

Não use chave de produção, número principal ou base real para esses testes. A versão SSR existente usa renderização client-only para nunca consultar contatos durante pré-renderização. O proxy é **de desenvolvimento**, não uma configuração de produção.

## Fluxos
- Login, sessão, logout e senha; cadastro de revisão por usuário somente se flag dev habilitada, empresa isolada do master.
- Painel com dados do backend, alertas determinísticos e recomendações persistidas (sem números demonstrativos).
- Kanban (movimentação por arrastar ou seletor), clientes, cadastro e edição, filtros por presença online/telefone/etapa, limpeza de contatos sem telefone e remoção explícita, exportação CSV.
- Atendimento: sincronização local 4s com aba visível, lista/histórico, filtros de não lidas/a responder/janela/arquivo, busca de leads, arquivar e reabrir, marcação de leitura, rascunhos preservados e de IA revisáveis, catálogo/criação de modelos e envio sujeito ao backend; nova conversa ou janela fechada exige modelo aprovado.
- Agenda: criar tarefa, relacionar lead, vencimento, concluir, cancelar, reabrir.
- Inteligência: orientações, materiais, simulação opcional e sugestões contextuais, configuração de IA core e automação separadas.
- Perfil da empresa (contatos públicos, cidade, documento cadastral, logotipo PNG/JPEG de até 512 KiB), conexão WhatsApp local com canal de revisão dedicado somente quando o backend autoriza e provisiona, cadastro incorporado condicional (somente carrega SDK depois de disponibilidade e ação explícita), segurança e convite de empresa. Recuperação de senha e cadastro de revisão dependem das flags do backend.
- Buscador restrito ao master por guard **e** autorização server-side esperada; ação paga exige confirmação no frontend e habilitação do backend.

Sem API disponível, cada tela apresenta estado de erro/indisponibilidade, em vez de dados falsos. As integrações pagas permanecem desligadas no perfil local. Não há envio automático disparado pelo Angular.

## Critérios de teste manual
- Conta master tem Buscador; empresa sem autorização não vê nem abre a rota.
- Verificar isolamento entre empresas com dois logins de teste distintos, inclusive acesso a um ID de lead de outra empresa.
- Criar lead, mover etapa via seletor/drag, editar e exportar; conferir contagens e custos reais.
- Criar tarefa, vincular lead, mudar status e conferir painel.
- Conferir convites e aceitação só em contas de teste.
- Verificar leitura de histórico, arquivamento, rascunhos e status de mensagem com payloads fictícios no backend.
- Dispositivo 320px, tablet e desktop; navegação por teclado, foco, contraste, leitor de tela e preferência por redução de movimento/transparência. Acessibilidade completa requer teste em navegador; o design evita baixo contraste deliberadamente.
- Testar estado desconectado, 401/403, 404/501 e falhas do banco. Não confundir simulação com resultado real.




