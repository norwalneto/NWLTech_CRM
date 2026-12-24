# Cadastro incorporado do WhatsApp para empresas

Na conta administrativa, abra **Ajustes → WhatsApp Business → Conectar WhatsApp** para vincular seu próprio número. Após a primeira conexão, o atendimento passa ao número conectado. A opção **Usar canal manual** volta ao atendimento anterior. Cada canal mantém suas conversas e configurações de IA separadas.

Para cadastrar outra empresa, a administração gera o link em **Ajustes → Sua conta → Convidar empresa**. A pessoa convidada tem 48 horas para definir a senha. Depois de entrar com o e-mail do convite, abre **Ajustes → WhatsApp Business → Conectar WhatsApp** e autoriza seu número.

O vínculo usa o identificador da conta empresarial no CRM e os IDs de WABA e telefone confirmados na Graph API. Cada empresa usa seu próprio token de integração. Um WABA e um telefone só podem pertencer a uma conta empresarial no CRM. Esta versão permite reconectar o mesmo número e armazena mensagens novas, inclusive as enviadas pelo celular. Conversas anteriores do celular dependem de uma futura importação de histórico.

## Ativar no app da Meta

1. Em **Login do Facebook para Empresas → Configurações**, copie o Config ID numérico da configuração v4 **NWL config**. Verifique a configuração de Cadastro incorporado e as permissões avançadas `whatsapp_business_management` e `whatsapp_business_messaging`.
2. Nas configurações OAuth do mesmo produto, autorize o domínio `nwltechcrmfrontend-production.up.railway.app`, habilite o login com o SDK JavaScript e inclua `https://nwltechcrmfrontend-production.up.railway.app/whatsapp/conectar` nas URLs válidas de redirecionamento.
3. No webhook de conta WhatsApp Business do app, assine `messages`, `smb_message_echoes` e `account_update`. A inscrição de cada WABA empresarial usa a URL alternativa `/api/webhooks/whatsapp/empresas`; o callback padrão do app continua atendendo o canal já configurado.

## Variáveis do backend no Railway

| Nome | Valor |
| --- | --- |
| `WHATSAPP_EMBEDDED_APP_ID` | ID do aplicativo **API-Oficial-NWLTech**, mostrado no topo do painel da Meta. |
| `WHATSAPP_EMBEDDED_CONFIG_ID` | Config ID de **NWL config**. |
| `WHATSAPP_EMBEDDED_APP_SECRET` | App Secret do mesmo aplicativo, salvo como variável protegida no Railway. |
| `WHATSAPP_EMBEDDED_PUBLIC_ORIGIN` | `https://nwltechcrmfrontend-production.up.railway.app` |
| `CRM_CREDENTIALS_KEY` | Chave Fernet já existente no serviço. Mantê-la estável permite ler os tokens empresariais criptografados. |

A Graph API da conexão empresarial usa v27.0 por padrão, com substituição opcional por `WHATSAPP_EMBEDDED_GRAPH_API_VERSION`. O token de verificação do callback empresarial é gerado no servidor a partir da chave de credenciais. Se o operador precisa de um valor específico, pode configurar `WHATSAPP_EMBEDDED_VERIFY_TOKEN` com um segredo independente de pelo menos 24 caracteres.

## Validar com uma empresa piloto

Use um número elegível com o WhatsApp Business atualizado e diferente do número da revisão. Conclua a janela da Meta e confira a indicação **Coexistência conectada**. Envie uma mensagem ao número a partir de outro telefone, responda pelo CRM e depois pelo celular. Confira as duas respostas na mesma conversa. Repita numa segunda empresa para confirmar que suas conversas e modelos aparecem separadamente. Se o token expirar ou for revogado, a pessoa proprietária pode reconectar o mesmo número em Ajustes.

Referências oficiais da Meta: [Implementação](https://developers.facebook.com/documentation/business-messaging/whatsapp/embedded-signup/implementation), [coexistência](https://developers.facebook.com/documentation/business-messaging/whatsapp/embedded-signup/onboarding-business-app-users) e [callbacks alternativos](https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/override).
