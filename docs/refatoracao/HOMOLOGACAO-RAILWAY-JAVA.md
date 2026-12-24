# Homologação Java no Railway, sem converter o banco legado

Revisão do código em `refatoracao` (`b1f8f46` como base). O banco original Python continua sendo um ativo independente: não executar DDL, limpar dados, renomear tabelas nem copiar credenciais para Git. Esta homologação usa um schema vazio e não importa dados anteriores. A troca de serviço deve ser precedida de autorização, backup, inventário e plano de reversão.

## Serviços e ambiente

- Frontend Angular/gateway: diretório `/frontend-angular`, único domínio público HTTPS. O host público não deve ser trocado durante o ensaio. Gateway sobrescreve `Forwarded`, `X-Forwarded-Host`, `X-Forwarded-Proto`, `X-Forwarded-Port` e demais cabeçalhos de encaminhamento, com origem pública fixa. Preserva Origin, cookies, CSRF e bytes dos webhooks.
- Backend Java: diretório `/backend-java`, branch `refatoracao`, Dockerfile deste diretório. Sem domínio público. `PORT` fornecida pelo Railway; `SPRING_PROFILES_ACTIVE=prod`. Saúde de implantação `/readyz` (não apenas `/`); falha se não houver estrutura/migrações válidas ou master.
- Python worker: diretório `/backend-python-worker`, privada, com o mesmo token interno do Java, integrações pagas desabilitadas.
- MySQL: usar schema lógico separado `nwl_crm_v2_homologacao`; não apontar o Java para `railway` ou `nwl_crm_revisao_meta`. Se for autorizado criar a base, fazê-lo com conta de serviço de privilégios mínimos. Alternativa explicitamente aprovada: JDBC `createDatabaseIfNotExist=true`, somente com o nome novo verificado e usuário autorizado. Preferir criar schema e conceder acesso antes; não ampliar permissões gerais.

Variáveis do Java (referências Railway, sem revelar valores):

| Nome | Requisito |
|---|---|
| `CRM_PROD_DB_URL` | `jdbc:mysql://<host-privado>:<porta>/nwl_crm_v2_homologacao`, conferir o nome exato do schema |
| `CRM_PROD_DB_USER`, `CRM_PROD_DB_PASSWORD` | Conta autorizada apenas ao schema novo; usar referências de serviço/segredos, sem credenciais no Git |
| `CRM_PROD_MIGRATIONS_ENABLED` | `true` **somente** para criar as tabelas v2 na base vazia autorizada; padrão false, jamais apontar para o schema legado |
| `CRM_PROD_JWT_SECRET`, `CRM_PROD_VAULT_KEY` | Duas chaves aleatórias independentes de 32 bytes em Base64 padrão, externas ao Git |
| `CRM_PROD_MASTER_EMAIL`, `CRM_PROD_MASTER_PASSWORD` | Bootstrap explícito do master da homologação; e-mail válido, senha 14–128. Não copiar hash/senha para chat. Não recria um master existente |
| `CRM_PROD_WORKER_URL` | URL privada do worker (porta definida naquele serviço) |
| `CRM_PROD_WORKER_TOKEN` | Igual ao token interno do worker, mínimo 24 chars, fora do Git |
| `CRM_PROD_DEMO_SIGNUP` | `true` durante o ensaio se solicitado; limitar exposição ao final |
| `CRM_PROD_ENABLE_PAID_SEARCH`, `CRM_PROD_AI_CORE_ENABLED`, `CRM_PROD_AI_AUTO_REPLY_ENABLED`, `CRM_PROD_EMAIL_ENABLED`, `CRM_PROD_META_ENABLED`, `CRM_PROD_REVIEW_CHANNEL_ENABLED` | `false` no ensaio; não acionar fornecedores, enviar mensagens nem vincular número |
| `CRM_PROD_META_WEBHOOK_ENABLED` | `false` durante o ensaio: POST empresarial retorna 503; o GET challenge permanece compatível. Não alterar segredos Meta legados. |

O segredo de callback empresarial antigo pode ser derivado de `CRM_CREDENTIALS_KEY` pelo código legado; a integração real necessita canal migrado, dados e segredos próprios, assinatura correta e inscrição já existente. Ativar Graph ou receber webhook real no banco vazio não constitui teste seguro. Não mudar app, callback, tokens ou número no Meta Developers. Se eventos reais chegarem durante essa janela, não dar ACK 200 para eventos que não serão persistidos. A homologação deve ser apresentada como **sem WhatsApp/Meta real**. Uma validação real exigirá ambiente/canal de teste dedicado ou a migração controlada do canal e histórico.

## Antes de substituir serviços

1. Registrar SHA, branch, raiz, configuração Railway e IDs de deployments dos dois serviços antigos; registrar nomes das variáveis, sem imprimir valores. Obter backup/snapshot verificável do MySQL (principal e revisão), além de confirmar que restauração é possível. O usuário poderá optar por não importar dados de demonstração, mas isso não autoriza apagar as tabelas.
2. Confirmar privacidade de Java/worker, domínio público fixo, origem HTTP→HTTPS correta; não estabelecer domínio público no backend. O código Java confia nos headers normalizados pelo gateway, não em cabeçalhos arbitrários do navegador.
3. Confirmar schema novo e isolado, vazio, sem `crm_auth_*`, `leads` ou `crm_whatsapp_*`. Rodar as seis migrações exclusivamente nele. Verificar Flyway e master. Depois de migrações, decidir se o runtime pode usar permissões DML sem DDL e deixar automigração false.
4. Testar via HTTPS real: página pública, cadastro/local de revisão autorizado, login master, novo lead, mudança manual de etapa, agenda, configurações e logo, logout. Confirmar 403 a mutação de Origin errado e isolamento por tenant. Não inventar integração conectada.
5. Se qualquer healthcheck ou fluxo básico falhar, não abandonar o backend/gateway antigo; restaurar _os dois_ serviços de modo coordenado, sem DDL nem alteração dos dados originais. Deixar serviço v2/worker separado e desligar se não usado.

## Reversão

Retornar backend para branch/commit antigo e diretório `/backend`; retornar frontend para branch/commit antigo e diretório `/frontend`; restaurar comandos, proxy/gateway, configuração e referências registradas antes da troca. Preservar as variáveis originais e o schema `railway` e `nwl_crm_revisao_meta` intocados. Não copiar dados de homologação de volta ao legado. Verificar `/readyz`/saúde antiga conforme contrato, login antigo, leads e conexão do webhook sem disparar mensagens reais. Mudanças criadas exclusivamente na base v2 durante o ensaio não existem no sistema antigo, então manter essa base para análise ou descartar só após autorização explícita.

## Inventário para eventual migração de dados (não realizado)

O código Python declara 18 tabelas. Os schemas principal e de revisão podem conter subconjuntos diferentes. Antes de migrar, consultar metadados e contagens exatas no snapshot autorizado. Não registrar valores, contagens reais, dados de clientes ou segredos neste repositório.

| Legado (Python) | Destino Java | Regras e bloqueios |
|---|---|---|
| `crm_auth_usuarios` | `crm_v2_companies`, `crm_v2_users` | Um tenant por ID de conta anterior, determinístico até existir modelo multiusuário. `admin`→`master`, `empresa`→`owner`, `revisor`→`reviewer` somente ambiente revisão, manter expiração/estado. `argon2id` com m=65536,t=3,p=1 é compatível em princípio com Spring; provar autenticação com fixture e depois validação do próprio usuário, sem senha em logs. Não inferir nomes legais com e-mail. A conta demo `revisor-meta` (username `admin`) não é master. |
| `crm_auth_sessoes`, `crm_auth_limites`, `crm_auth_codigos`, `crm_empresa_convites` | Nenhuma cópia de estado efêmero | Cookies/sessões JWT novos; usuários fazem login; renovar convites/códigos. Guardar legado no backup. |
| `leads` | `crm_v2_leads` do master | IDs antigos, campos correspondentes; nulos, datas, status e telefone canônico validados. `leads` não tem tenant ID. Nunca distribuir entre empresas por inferência. |
| `leads_revisao` | `crm_v2_leads` da conta `usuario_id` | O código legado usa essa tabela tanto para empresa quanto revisão, conforme o schema; não enviar toda tabela ao master. |
| `crm_whatsapp_conversas`, `crm_whatsapp_mensagens`, `crm_whatsapp_entregas` (globais) | Histórico manual do master, ou demo global no schema de revisão | V2 possui só um canal por empresa. Não combinar automaticamente histórico manual com incorporado; se ambos existirem, preservar em arquivo legado somente leitura ou implementar modelo de múltiplos canais antes da migração. |
| `crm_conta_conversas`, `crm_conta_mensagens`, `crm_conta_entregas` | `crm_v2_conversations`, `crm_v2_messages` | Conta explícita, IDs de conversa legados podem ter até 128 chars: mapear para UUID de 36 com tabela de correspondência auditável; preservar IDs Meta deduplicados por empresa. ID de mensagem novo determina read pointer; recalcular a partir dos IDs antigos lidos da conversa, sem reduzir mensagens não lidas. Meta ID nulo → ID legado determinístico com marca, nunca inventar ID Meta. Mapear entrega por Meta ID/conta; manter ordem/instante e evitar abrir janela de 24h com data desconhecida. Se telefone canônico colidir, bloquear e revisar, sem mesclar silenciosamente. |
| `crm_whatsapp_arquivamentos` | Estado vigente e data/motivo em `crm_v2_conversations` | V2 não guarda ciclos/auditoria antiga, preservar o histórico completo no backup/arquivo e sinalizar limitação. |
| `crm_empresa_whatsapp` | `crm_v2_whatsapp_channels` | Uma conexão por tenant; conservar WABA/phone, nome, telefone, expiração. Token Fernet não é AES-GCM Java. Rewrap em memória, offline, com chaves antigas autorizadas e novo cofre por tenant (AAD `companyId:meta`), verificar decriptação de ida e volta sem log. Não atribuir `verified=true`/`subscribed=true` só por haver token; verificar artefato da inscrição e janela antes de habilitar env real. |
| `crm_empresa_whatsapp_tentativas` | Nenhuma cópia | State/nonce e sessões antigos são efêmeros; não reutilizar tentativas de cadastro incorporado. |
| `crm_preferencias` | `crm_v2_ai_settings` e canal selecionado | JSON por conta e global (IA/manual). Determinar canal efetivamente ativo do master, não misturar. Preferências de OpenAI podem usar Fernet da chave de credenciais ou derivação do antigo admin token; somente converter após autorização, AAD `companyId:openai`. Preferir fornecedor desligado, não importar opt-ins de disparo automático sem confirmar. Se havia chave de ambiente global, não mover para tenant sem autorização. |
| `crm_ia_materiais`, `crm_ia_trechos` | `crm_v2_materials` | Segmentos ordenados por posição; original pode não ser recuperável bit a bit (seções/títulos repetidos e espaços normalizados pelo legado). Preservar texto reconstruído e indicar limitações; não alegar recuperar arquivo original. |
| Sem equivalente | `crm_v2_tasks`, `crm_v2_ai_jobs`, `crm_v2_ai_insights`, logos, perfil empresarial | Iniciar vazios; não fabricar histórico de tarefas, IA nem identidade visual. |

## Estratégia executável futura (somente snapshot aprovado)

1. Inventário apenas de metadados e contagens exatas por tabela/tenant em snapshot protegido; validar constraints, charset, versão, associação de WABA/phone e quaisquer registros órfãos. Scripts usam conexão somente leitura ao snapshot e conexão de escrita exclusiva à nova base; nunca a mesma URL/schema. Gerar relatório de divergências sem valores de cliente, hashes ou tokens.
2. Backup testado, quiescer gravações/webhooks no corte autorizado e obter snapshot consistente. Criação de v2 via Flyway separadamente. Importador _one-shot_, não ApplicationRunner nem migration de inicialização; dry-run completo, transaction DML, ordenação tenants→users→leads→channels→conversations→messages→delivery/archive→settings/materials; para colisão, dado ambíguo, token inválido ou divergência de contagem, rollback integral da importação e relatório. Não descartar dados, não usar INSERT IGNORE para ocultar falhas.
3. Comparar contagens exatas por empresa/tabela, identidade de IDs, distribuição de etapas, total de mensagens, não lidas, entrega/arquivamento e expirados. Testar senha no Java com fixture Argon2id sintética, preservação/reauth nos casos reais pelo titular, criptografia Fernet→AES-GCM sintética; validar nova chave por empresa e ausência de vazamentos cruzados. Não exportar senhas, tokens, dumps nem payloads para Git/ChatGPT.
4. Reconciliar exceções e apresentar resultado antes de liberar tráfego; se desejada migração real, realizar primeiro em cópia protegida com dados fictícios/anonimizados. O código atual não importa o legado automaticamente e a homologação nova não exige importar os dados antigos.

Este documento é um procedimento de prontidão e não um script de migração cega. Sem a estrutura exata, dados autorizados e decisão para históricos/chaves, uma conversão executável não está pronta para os registros reais.
