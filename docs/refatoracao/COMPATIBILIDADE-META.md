# Compatibilidade com a integração Meta existente

Auditoria de contratos do backend Python e do gateway Nginx que acompanham a main, sem consultar segredos ou efetuar chamadas à Meta.

## Rotas e comportamento

| Contrato legado | Estado da versão Java |
| --- | --- |
| GET/POST `/api/webhooks/whatsapp/empresas` (callback corporativo, plural) | Mantido como caminho canônico; GET responde desafio em texto puro e POST autentica HMAC-SHA256 dos bytes originais. |
| GET/POST `/webhook` e `/api/webhook/whatsapp` | Aliases existentes, sem autenticação de navegador; assinaturas continuam obrigatórias. Configurações manuais legadas podem ter outro App Secret/token; inventariar antes de migração. |
| GET/POST `/api/webhook/whatsapp/{conta_id}` | Alias mantido; nenhum encaminhamento arbitrário por ID de URL. O roteamento continua por WABA e phone_number_id persistidos. A migração precisa reconciliar IDs de contas. |
| GET/POST `/api/webhook/whatsapp/empresas` | Alias da refatoração, preservado. |
| GET/POST `/revisao/webhook` | Rota histórica preservada, fechada até existir número dedicado autorizado e suas credenciais independentes. Não aceita eventos de outro canal. |
| POST `/api/whatsapp/incorporado/iniciar`, `/concluir`, `/selecionar-numero` | Métodos/caminhos mantidos; estado associado ao usuário, sessão e tentativa de autorização. |
| `/whatsapp/conectar` | Alias Angular autenticado da tela de integração. |

O formato da assinatura é `X-Hub-Signature-256: sha256=<hex>`, sem parse/re-serialização prévia. Limite legado de 3 MiB e ACK `status=recebido` mantidos. A versão Java aceita o nome de campo `ok` adicional para seus consumidores atuais. A resposta de verificação só é emitida com token correto e desafio não vazio.

## Configuração compatível

A versão Java aceita os nomes anteriores de APP_ID, CONFIG_ID, APP_SECRET, versão da Graph API (padrão corporativo legado v27.0), PUBLIC_ORIGIN e VERIFY_TOKEN do cadastro incorporado quando a variável nova correspondente não foi configurada. O texto de verificação antigo era explicitamente informado ou derivado por HMAC-SHA256 do valor ASCII da chave Fernet `CRM_CREDENTIALS_KEY`, com contexto fixo legado. A derivação é reproduzida apenas para essa verificação, sem expor nem reaproveitar a chave antiga como novo cofre. O fallback de origem HTTPS concatena exatamente `/api/webhooks/whatsapp/empresas`. O callback configurado explicitamente precisa manter o caminho corporativo canônico. A integração continua desligada por padrão.

A chamada de ativação exige callback HTTPS canônico, verificação configurada, app e permissões adequadas. Não é necessário trocar no painel Meta o caminho corporativo já cadastrado, desde que a publicação mantenha o mesmo domínio público, gateway e dados de integração e o token anterior seja preservado. Essa condição ainda precisa ser comprovada no ensaio de homologação.

## Antes de publicar

- Não alterar a Meta, a main ou Railway durante este ensaio.
- Preservar gateway público atual (domínio e todos os caminhos de callbacks) na futura implantação Angular. O proxy Angular de desenvolvimento não substitui o Nginx público. Servir os arquivos CSR do Angular com fallback controlado; manter as rotas de API/webhook fora do fallback e preservar bytes, cabeçalho, query e status. Manter o callback sem autenticação de navegador, validar HMAC no Java e cookies/CSRF/Origin nas APIs de usuário.
- Manter URLs públicas de privacidade, exclusão de dados, termos, login, cadastro e revisão. Revisar os textos legais para a versão SaaS e preservar os arquivos antigos até aprovação. CSP do SDK Meta precisa ser aplicada no documento carregado; a navegação Angular não muda os headers do documento. Tratar a infraestrutura/gateway como etapa separada quando autorizada.
- Inventariar bancos, contas, WABA, phone IDs e tokens legados antes de importar. Os tokens antigos são Fernet; o novo cofre é AES-GCM e exige migração segura e uma chave própria. Apenas preservar endpoints não torna registros e credenciais antigos utilizáveis pela versão Java.
- Revisão Meta: não compartilhar credenciais ou dados com master; preparar um canal/número dedicado e os segredos de webhook próprios, antes de testar o percurso real.
- Validar numa cópia MySQL, com fixtures sintéticas, assinaturas corretas/incorretas, payload alterado, número desconhecido, deduplicação e roteamento por empresa; testar ida e volta real apenas com número de teste autorizado.
