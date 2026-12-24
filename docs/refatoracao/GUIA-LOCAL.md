# NWL Tech CRM — refatoração local (Java 21 / Spring Boot)

**Não publicar, não usar o banco Railway, não ligar o WhatsApp principal e não enviar mensagens reais durante a validação.** Os diretórios legados `backend` e `frontend` continuam preservados. A versão nova usa `backend-java`, `backend-python-worker` e `frontend-angular`. Não houve commit ou push.

## Arquitetura
- Java: autenticação, empresas/convites, cadastro por código, recuperação, isolamento por empresa, leads, Kanban, painel, tarefas, WhatsApp, webhook, modelos, configuração Meta, cadastro incorporado, configuração e materiais de IA, persistência de insights.
- Python worker: processamento IA contextual e Buscador Apify via API interna autenticada. Sem acesso direto ao banco de dados do CRM.
- Angular: interface de operação, dashboard, prioridades e IA contextual; refatoração independente do frontend legado.
- Fila da IA no Java: cria recomendações consultivas em eventos de leads e conversas. Opt-in separado da automação de WhatsApp. Nenhum envio ou mudança de etapa é realizado pelo modelo. O worker não tem ferramentas para escrever no CRM.
- Contas master/owner/reviewer: escopo SQL por empresa; somente master tem Buscador. Cadastro demo gera reviewer com expiração de 14 dias, convite empresarial gera owner.
- Webhook assinado HMAC-SHA256, tenant resolvido pelo WABA e ID do telefone; mensagens e ecos deduplicados; entrada reabre conversa e cria lead (quando há telefone) e tarefa única em aberto.
- Credenciais Meta/OpenAI cifradas por empresa com AES-GCM e chave do ambiente, sem retorno da chave ao navegador.

## Primeira validação (somente quando Norwal decidir iniciar)
1. No terminal Java, configure credenciais **novas, locais**, não copie .env da produção:
   ```powershell
   $env:CRM_V2_MASTER_EMAIL="teste@example.invalid"
   # Defina CRM_V2_MASTER_PASSWORD com senha local de pelo menos 14 caracteres.
   # Não digite senha real do CRM nem faça commit da credencial.
   mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
   ```
   Por padrão o perfil usa H2 isolado em `backend-java/data`, bind 127.0.0.1:8082. O administrador só é criado quando e-mail e senha locais estão definidos.
2. Use o Angular local com proxy apontando para 127.0.0.1:8082. Consulte README da pasta Angular. Nenhum endereço de produção na refatoração.
3. Para integrar o worker, configure o mesmo `CRM_V2_WORKER_TOKEN` forte (mínimo 24 caracteres) nos dois terminais. Inicie o worker conforme README dele, porta 8091. Deixe os provedores desabilitados no primeiro teste.
4. Para MySQL local (opcional), crie primeiro um banco separado `nwl_crm_v2` e usuário dedicado; defina `CRM_V2_DB_URL=jdbc:mysql://127.0.0.1:3306/nwl_crm_v2`, `CRM_V2_DB_DRIVER=com.mysql.cj.jdbc.Driver`, `CRM_V2_DB_USER` e `CRM_V2_DB_PASSWORD`. Não reutilize tabelas ou URL Railway. Flyway cria as tabelas por migrations V1–V6. As tabelas usam prefixo `crm_v2_`. A migração dos dados antigos não foi executada. O perfil prod tem placeholders e migrations desativadas por padrão.
5. Cofre: `CRM_V2_VAULT_KEY` deve ser uma chave aleatória de 32 bytes em Base64, estável entre execuções, armazenada com segurança fora do Git. Sem o cofre configurado, credenciais reais são rejeitadas.
6. Integrações externas começam **desligadas**. Somente em teste autorizado: habilitar CRM_V2_ENABLE_PAID_SEARCH tanto no Java quanto no worker; CRM_V2_ENABLE_OPENAI no worker; CRM_V2_AI_CORE_ENABLED no Java e opt-in por empresa; CRM_V2_META_ENABLED e configurações Meta, apenas com número de teste; CRM_V2_EMAIL_ENABLED no Java e configurações SMTP, apenas com e-mail autorizado. Não habilitar automaticamente todos os serviços.

## Pontos de validação
- Primeiro: login, isolamento de empresas, CRUD de lead, duplicidade de telefone, Kanban, painel, tarefas e logout.
- Webhook: só evento sintético assinado, deduplicação, rejeição de WABA incorreto, criação de lead/tarefa e echo.
- IA: primeiro simulação com material fictício; depois fila proativa e limite de uso. A resposta automática foi migrada como opt-in separado (`CRM_V2_AI_AUTO_REPLY_ENABLED=false` por padrão), requer canal validado e inscrito, segredo, chave e opt-in por empresa; não foi executada ou testada. Primeiro validar handoff e pausa após uma resposta humana.
- Buscador: verificar pool interno com mock; busca real tem custo e fica bloqueada por padrão.
- Coexistência: código migrado com estado vinculado a sessão, OAuth, escopos, verificação de números, seleção e inscrição; exige Meta e número elegível para validar, não foi testado ao vivo.
- Revisão/OTP: habilitar e-mail de teste, confirmação, tentativa inválida, expiração, recuperação, descarte de sessão. Não testar no número principal.
- Testes preparados: `CoreMigrationTests` e `WebhookMigrationTests`; executar `mvn -Dtest=CoreMigrationTests,WebhookMigrationTests test` quando autorizado.
- Maven offline encontrou o parent/plugin do IDE no cache, mas faltaram dependências da versão 3.16.0 do compilador. Resolver dependências com acesso a Maven Central no momento do teste. O starter de e-mail também pode precisar ser baixado. Os fontes Java passaram na verificação estática `javac` com bibliotecas em cache; ainda não foi executado o build Maven completo nem a suíte de integração.
- O perfil dev não é configuração pronta para produção: antes de deploy, revisar TLS/proxy, segredos, filas duráveis, migrations, backups, logs e testes de integração reais. A fila marca erros sem retry automático para não gerar consumo duplicado.

## Sem alterações no ambiente publicado
GitHub, Railway, Meta, Apify, OpenAI, banco remoto, frontend e backend Python legados não foram alterados. Não há migração de dados antigos, credenciais ou configurações reais. Nenhum serviço foi iniciado.



- JWT HS256 com Spring Security; defina CRM_V2_JWT_SECRET (32 bytes Base64) para uma chave persistente de desenvolvimento. Sem isso, a chave local é aleatória e as sessões expiram ao reiniciar. Cookie HttpOnly, CSRF Angular e revogação de sessão.


- O application.properties original foi restaurado conforme solicitado; o dev/prod não mudou. As credenciais locais originais não devem entrar no Git. O dev mantém seu próprio datasource por padrão; para aproveitar o MySQL local neste perfil, forneça CRM_V2_DB_URL, CRM_V2_DB_DRIVER, CRM_V2_DB_USER e CRM_V2_DB_PASSWORD.
- A organização final está em docs/refatoracao/ARQUITETURA.md.


## Conferência estática final — 24/12/2026
- Java: `javac --release 21` compilou os 102 arquivos Java principais e fontes de testes com bibliotecas em cache; somente notas de APIs depreciadas, sem erros. Não é build Maven completo.
- Fronteiras DDD: os oito módulos possuem domain/application/infrastructure/web; não há import JDBC em application/web. Arquitetura testável com ArchitectureBoundaryTests (preparado, não executado).
- Python: 16 arquivos no pacote nwl_worker validados por AST e imports locais; inicialização futura `python -m nwl_worker` a partir de backend-python-worker.
- Angular: compilação estática de app e specs com templates strict e Sass, sem erro; proxy local/CSRF confirmado pelos fontes.
- Flyway: 16 tabelas organizadas em V1–V4, índices V5 e metadados V6; nenhuma migration executada. Perfis dev/prod e application.properties original conferidos.
- Maven: baixar as dependências faltantes no cache (incluindo starter Spring Security/Flyway/mail e compiler) no primeiro teste autorizado; não iniciar serviços reais nem reutilizar banco de produção.
- Não houve commit, push, deploy, execução de teste runtime, contato com fornecedores ou mudança do código legado. Alterações locais aguardam a validação funcional que Norwal fará depois.

