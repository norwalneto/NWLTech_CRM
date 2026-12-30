# NWL Tech CRM — MCP para múltiplas IAs (homologação)

O CRM existente já usa MCP com a Dot, mas o adaptador privado da Dot depende da identidade autenticada pelo ambiente OpenAI. Este novo adaptador é independente: padrão MCP Streamable HTTP, com credenciais individuais e escopos limitados. Não substitui o adaptador da Dot, não modifica o Java, o banco nem o webhook do WhatsApp.

**Estado inicial:** não publicado, nenhum cliente conectado, nenhuma chave criada. Não ativar em produção antes de validar em homologação e receber autorização. A integração externa fica desligada por padrão.

## Compatibilidade e conexão

A URL abaixo é ilustrativa: substitua pelo endereço HTTPS real do adaptador após publicação autorizada. Nunca use o token privado da Dot, a chave da Meta ou uma chave do outro cliente.

| Plataforma | Forma de conexão |
| --- | --- |
| Claude / Claude Desktop | Conector remoto personalizado; URL do MCP e cabeçalho Authorization nas configurações compatíveis. |
| Claude Code | Transporte HTTP, URL e credencial no cabeçalho. |
| Gemini CLI | Servidor HTTP remoto (httpUrl e Authorization). |
| Grok | API de Responses ou SDK oficial, ferramenta MCP com server_url e authorization. O suporte da interface de chat não é assumido. |
| Outros | Cliente MCP com Streamable HTTP e cabeçalho Bearer, compatível com as versões negociadas. |

Documentação oficial: [Claude](https://support.claude.com/en/articles/11175166-get-started-with-custom-connectors-using-remote-mcp), [Gemini CLI](https://google-gemini.github.io/gemini-cli/docs/tools/mcp-server), [Grok API](https://docs.grok.com/developers/tools/remote-mcp), [MCP HTTP](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports). Estes caminhos documentados foram identificados; ainda não foram testados com contas reais de cada serviço. Se a interface disponível exigir OAuth em vez de aceitar um Bearer configurado, implementar o fluxo OAuth 2.1 do MCP antes de utilizá-la; não publicar este endpoint sem autenticação como atalho.

Exemplo Gemini CLI (ambiente local, use armazenamento seguro para a credencial e não faça commit da configuração):
```json
{
  "mcpServers": {
    "nwl-crm": {
      "httpUrl": "https://mcp.exemplo.invalid/mcp",
      "headers": { "Authorization": "Bearer <TOKEN_EXCLUSIVO_GEMINI>" },
      "includeTools": ["status_crm", "contexto_empresa"]
    }
  }
}
```

Exemplo Grok Responses API: só a configuração da ferramenta, não um pedido completo nem uma chamada paga.
```json
{
  "type": "mcp",
  "server_url": "https://mcp.exemplo.invalid/mcp",
  "server_label": "nwl_crm",
  "authorization": "<TOKEN_EXCLUSIVO_GROK>",
  "allowed_tools": ["status_crm", "contexto_empresa"]
}
```

## Permissões

- `status:read`: status do CRM, sem acesso a dados de conversas.
- `profile:read`: catálogo e regras comerciais; conteúdo pode incluir dados internos da empresa.
- `conversation:read`: fila e histórico das conversas da empresa, potencialmente com dados pessoais. **Não habilitar** sem aprovação específica e avaliação de privacidade/LGPD e termos de processamento de cada provedor.
- Não há ferramentas de enviar mensagem, fechar orçamento, pausar nem retomar conversa. O atendimento da Dot continua separado. Uma futura permissão de escrita exige identidade por cliente, regras de negócio no Java, deduplicação compartilhada durável, auditoria, testes e autorização explícita para operação com clientes.
- O backend atual resolve somente a empresa master; não disponibilizar o adaptador a terceiros nem usar como solução multi-tenant. Um futuro SaaS precisa de autenticação e isolamento por empresa no servidor.

## Configuração em homologação

1. Implantar este Worker em ambiente isolado que aceite Request/Response e secretos de runtime. Não reutilizar a publicação privada da Dot nem o domínio de produção. A rota é POST /mcp; GET/DELETE retornam 405 (servidor sem sessão). Encaminhamento apenas à origem HTTPS previamente definida; sem redirecionamentos.
2. Configurar `CRM_ORIGIN` como a origem HTTPS homologada do CRM e `CRM_DOT_TOKEN` como a credencial interna homologada, somente no ambiente do servidor remoto.
3. Definir `NWL_MULTI_MCP_ENABLED=false` até autorização. Para cada provedor, gerar um token aleatório de 32 bytes/base64url em ambiente seguro. Guardar o token do cliente em seu gerenciador de segredos; configurar **somente seu SHA-256 hexadecimal** no manifesto secreto `NWL_MCP_CLIENTS`. Exemplo de objeto (placeholders; não é uma credencial):
```json
[
  {
    "name": "claude",
    "active": true,
    "token_sha256": "<64 caracteres hexadecimais>",
    "scopes": ["status:read", "profile:read"],
    "expires_epoch": 0
  }
]
```
   O exemplo expira intencionalmente. Configure uma expiração futura real; o servidor rejeita token vencido, revogado, desconhecido, ambíguo ou com escopo inválido. Um token por cliente. Rotação: remover o hash anterior, gerar token novo e cadastrar hash novo. Não gravar tokens em logs, arquivos versionados ou chat.
4. `NWL_MCP_ALLOWED_ORIGINS`: lista JSON de origens confiáveis quando um cliente envia Origin (padrão: nenhuma). Servidores remotos normalmente não enviam Origin. Não usar curingas. Configure limitação de requisições e auditoria de metadados no ambiente antes de conectar clientes externos; não registrar payloads pessoais.
5. Ativar somente mediante autorização. Testar primeiro com CRM de homologação e dados fictícios: token ausente/incorreto deve falhar; token válido pode executar tools/list e status_crm. Não usar conversas de clientes como teste.
6. Conferir o botão MCP do CRM: a rota Java exige MCP ativo para perfil e conversas. Desativar o adaptador externo em qualquer momento com `NWL_MULTI_MCP_ENABLED=false`, sem alterar a Dot. Validação real por provedor fica pendente até a conexão autorizada.

## Verificação local

```sh
node --test integrations/multi-mcp/worker.test.mjs integrations/dot-mcp/worker.test.mjs frontend-angular/gateway/server.test.mjs
```

Os testes exercitam o entrypoint HTTP do Worker com CRM simulado: negação por padrão, expiração, revogação, negociação MCP, ferramentas por escopo, proteção de tenant, bloqueio de envio e de origem, ausência de vazamento de credencial, erros de upstream e manutenção do comportamento do adaptador da Dot/gateway. Não criam mensagem WhatsApp, usuário ou venda.

## Próxima versão, após aprovação

Adicionar cards e gestão de credenciais no painel IA do CRM para selecionar provedores, copiar URL, gerar/revogar credenciais, limitar escopos por empresa e registrar último acesso, com autenticação OAuth quando necessária. O módulo de provedores internos de IA (chaves para modelos que o CRM chama) é uma integração diferente de um assistente externo acessando o CRM via MCP.

### Variante Railway
A mesma pasta contém um entrypoint Node HTTP sem dependências externas, com `GET /health` e `POST /mcp`. Configure um serviço exclusivamente para esta pasta, raiz `/integrations/multi-mcp`, Dockerfile local ou comando `npm start`, healthcheck `/health`. Não altere os serviços existentes. Sem variáveis de autenticação a rota MCP rejeita toda chamada (401). Não copie credenciais de produção: homologar antes de habilitar.

## OAuth e painel Ajustes (refatoração)
A tela separa **assistentes externos que acessam o CRM** e **servidores externos cadastrados para futura utilização pelo CRM**. O segundo registro é apenas uma preferência por empresa; não executa ferramentas, não envia dados e não abre URLs fornecidas pelo usuário. Não é a configuração das chaves de modelos de IA.

OAuth usa client ID cadastrado manualmente pelo proprietário, consentimento autenticado no CRM, authorization code de uso único com PKCE S256, escopos `status:read` e `profile:read` (apenas perfil público cadastrado, não catálogo interno), access token de uma hora e refresh token rotativo com vencimento máximo de 30 dias. O banco armazena somente hashes dos tokens. Revogar o cadastro invalida os tokens. Cada token e client ID pertence à empresa autenticada; o usuário não pode escolher tenant por parâmetro. Sem mensagens, histórico de clientes ou escrita. Não há DCR, CIMD, SSO externo ou encaminhamento do token privado da Dot. A opção de cliente OAuth deve permitir Client ID próprio e PKCE sem segredo. Nenhuma conexão de terceiros é automaticamente autorizada. Não inclua credenciais em URLs ou commits.

Configuração (ambiente de homologação, depois de aprovar as migrações V7 e V8):
- Backend Java privado: `CRM_MCP_OAUTH_ENABLED=true`, `CRM_MCP_OAUTH_ISSUER=https://<domínio público do MCP>` (sem /mcp ou barra final).
- Serviço Node MCP: `NWL_MCP_OAUTH_ENABLED=true`, `NWL_MCP_OAUTH_ISSUER` igual ao issuer acima, `CRM_OAUTH_FRONTEND_ORIGIN=https://<origem pública do CRM>`, `CRM_OAUTH_BACKEND_ORIGIN=http://<domínio privado Railway do Java>:8080`.
- A rota de consentimento pública é `/mcp/autorizar` no frontend, mas a autorização exige a sessão do CRM, proprietário/master e CSRF.
- Metadados `/.well-known/oauth-protected-resource/mcp` e `/.well-known/oauth-authorization-server`; autorização `/authorize`, token `/token`. OAuth usa o recurso exato `<issuer>/mcp` nas solicitações. O backend Java continua privado.
- Para Claude (conector manual), retorne em `https://claude.ai/api/mcp/auth_callback`; Gemini CLI pode usar `http://localhost:7777/oauth/callback` ou seu retorno local cadastrado. Para Grok/ChatGPT/outros, confirme o retorno específico e se a interface aceita cliente manual. Não declarar compatibilidade ponta a ponta sem teste no cliente real.
- Testar apenas dados fictícios em homologação; não autorizar escopos ou clientes reais sem autorização do proprietário. Se os flags estiverem desligados, rotas OAuth são bloqueadas e a conexão antiga da Dot continua independente.

Referências oficiais: https://modelcontextprotocol.io/specification/2025-11-25/basic/authorization ; https://support.claude.com/en/articles/11175166-get-started-with-custom-connectors-using-remote-mcp ; https://google-gemini.github.io/gemini-cli/docs/tools/mcp-server ; https://docs.grok.com/build/agents-window/mcp .

## Permissões operacionais ampliadas
O proprietário pode escolher **Acesso operacional completo** na tela de registro. A seleção apenas configura os escopos permitidos para a conexão; o assistente ainda precisa iniciar OAuth e o titular precisa consentir. Autorizações existentes não são ampliadas automaticamente.

- `crm:read`: consultar painel, leads e etapas, tarefas, perfil e catálogo da empresa.
- `crm:write`: cadastrar/alterar leads e tarefas; registrar etapas confirmadas e alterar informações do perfil. Não acessa senhas, credenciais administrativas ou contas de outras empresas. Não apaga registros nem negocia pagamentos.
- `whatsapp:read`: consultar status, conversas e histórico paginado. Os dados consultados poderão ser usados pelo provedor de IA. Não expõe credenciais Meta, identificadores Meta ou telefone de destino.
- `whatsapp:write`: responder novo contato elegível a partir do consentimento e encaminhar casos ao responsável. Não envia mensagens proativas, campanhas ou duplicadas. A operação valida janela de 24h, última mensagem textual, pausas e atendimento humano; bloqueia envio ao detectar automação Dot/API em atividade. Orçamento, fechamento e contato do gerente do posto seguem com Norwal. Um registro persistente evita repetição do envio mesmo se o resultado da Meta for incerto.
- O servidor não executa atendimentos sozinho: cada chamada parte do cliente MCP. Não foi conectado a uma IA externa durante os testes.

As novas migrações V9 e V10 preservam o horário original de autorização e registram tentativas de resposta sem conteúdo de mensagem. Revogação cancela novos acessos. As chaves individuais/escopos do transporte legado e o módulo privado Dot não são expandidos. Os quatro novos escopos funcionam apenas no transporte OAuth.

### Buscador (somente master)
O escopo OAuth adicional `buscador:execute` permite três ferramentas: `status_buscador`, `buscar_empresas` e `resultado_buscador`. Não integra o transporte legado nem o perfil owner de outras empresas. Habilitar a permissão na conexão existente conserva o Client ID, mas não amplia tokens anteriores; o master deve reconectar e consentir novamente. O acesso operacional completo padrão não inclui este escopo.

`buscar_empresas` reutiliza o SearchService já existente (Google Maps/Apify, importação deduplicada para a empresa). Exige consentimento específico do proprietário para critérios e custo, chave UUID, limite de até 80 resultados e flag de busca paga já habilitada no CRM/worker. Não inclui credenciais nem inicia atendimento a leads. A migração V11 reserva a chave antes de iniciar uma busca paga e permite consultar seu resumo, inclusive se a conexão cair; não repita a operação em caso de resultado incerto. Testes usam dados fictícios, sem chamar o provedor.
