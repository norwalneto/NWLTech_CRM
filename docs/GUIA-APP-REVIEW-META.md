# NWL Tech CRM · Guia para o App Review da Meta

Use o número de teste da Meta para validar envio, recebimento e criação de modelos. Seu número principal continua no WhatsApp Business do celular durante essa etapa.

## 1. Prepare o ambiente de revisão no Railway

Suba o frontend e o backend da mesma revisão em um ambiente de demonstração com um **MySQL exclusivo e vazio**. Use as pastas `frontend` e `backend` como raiz dos serviços. O frontend precisa de um domínio HTTPS público. O backend pode ficar na rede privada do Railway.

| Variável | Onde e o que colocar |
| --- | --- |
| `CRM_BACKEND_URL` | No frontend, a origem interna do backend, com protocolo e porta. Use a mesma porta em que o backend escuta. |
| `CRM_REVIEW_MODE` | No backend de demonstração, valor `1`. |
| `CRM_REVIEW_DATABASE_URL` | No backend de demonstração, a URL do MySQL exclusivo. Use a referência Railway ao serviço de banco desse ambiente. |
| `CRM_REVIEW_RECIPIENTS` | No backend, os telefones que podem trocar mensagens no teste. Use o formato `+55DDDNUMERO`, separados por vírgula. Aqui entra o número do aparelho que vai **receber** a mensagem, com código do país. |
| `CRM_ADMIN_EMAIL` | Seu e-mail de administrador para preparar os testes. |
| `CRM_ADMIN_PASSWORD_HASH` | O hash da sua senha inicial, gerado pelo comando abaixo. |
| `CRM_CREDENTIALS_KEY` | Chave gerada pelo comando abaixo. Guarde a mesma chave para o ambiente enquanto houver segredos cadastrados. |

Com as dependências do backend instaladas, execute na raiz do repositório. Digite a senha inicial quando o terminal pedir e copie somente o resultado de cada comando para a variável correspondente.

```sh
python backend/contas.py gerar-hash
python -c "from cryptography.fernet import Fernet; print(Fernet.generate_key().decode())"
```

A senha inicial é aplicada quando a conta de administrador é criada. Depois, use **Ajustes → Sua conta → Alterar senha**. Em caso de perda de acesso, a recuperação por e-mail funciona quando o SMTP está configurado. O comando `python contas.py definir-admin --email seu-email@exemplo.com`, executado no terminal do backend, também redefine a conta.

## 2. Configure o SMTP do Google

1. Ative a **Verificação em duas etapas** na Conta Google que vai enviar os e-mails.
2. Gere uma **senha de app** com um nome que identifique o CRM. Use uma conta da empresa dedicada a essa finalidade se você tiver uma.
3. Preencha as variáveis abaixo no **backend**, faça o deploy e use **Criar conta de teste** no domínio de demonstração. Confirme o recebimento antes de gravar. O código tem seis dígitos, vale por dez minutos e só pode ser usado uma vez.

| Variável | Valor |
| --- | --- |
| `CRM_SMTP_HOST` | `smtp.gmail.com` |
| `CRM_SMTP_PORT` | `587` |
| `CRM_SMTP_TLS` | `starttls` |
| `CRM_SMTP_USERNAME` | O endereço completo da Conta Google usada para enviar. |
| `CRM_SMTP_PASSWORD` | A **senha de app** gerada pelo Google. |
| `CRM_EMAIL_FROM` | `NWL Tech CRM <seu-email@gmail.com>`, com o e-mail que você configurou. |

O Railway libera SMTP de saída a partir do **plano Pro**. Em caso de timeout, confira o plano do ambiente antes de trocar credenciais. Se o Google recusar o login, confirme a senha de app e se a conta permite essa opção. Guarde a senha de app nas variáveis do serviço e oculte esse painel ao gravar.

Se quiser usar uma conta de teste conhecida para o roteiro da Meta, confirme o cadastro com uma caixa sua ou use `python contas.py definir-revisor --email email-de-teste@exemplo.com` no backend de demonstração. Compartilhe somente as credenciais dessa conta no App Review. Contas de revisão expiram em 14 dias, e o backend bloqueia o Buscador, a IA, os leads comerciais e as credenciais da integração. Para encerrar novos cadastros ao final da revisão, use `CRM_REVIEW_SIGNUP=0` no backend de demonstração.

[Gerar senha de app](https://myaccount.google.com/apppasswords) · [Ajuda da Conta Google](https://support.google.com/accounts/answer/185833?hl=pt-BR) · [SMTP no Railway](https://docs.railway.com/networking/outbound-networking)

## 3. Conecte o número de teste do WhatsApp

No [Meta for Developers](https://developers.facebook.com/apps/), abra o app e entre em **Casos de uso → WhatsApp → Configuração da API**. Selecione o número de teste em **De**, gere o token e adicione em **Para** o celular que vai receber a mensagem. Confirme o destinatário quando a Meta pedir. Adicione esse mesmo celular em `CRM_REVIEW_RECIPIENTS`.

No CRM, entre com o administrador e abra **Ajustes → WhatsApp Business → Editar credenciais**.

| Campo no CRM | Valor e origem |
| --- | --- |
| **ID do número de telefone** | **Phone Number ID** do remetente selecionado na Meta. É o identificador mostrado junto aos dados do número de teste. O telefone com DDD vai no campo **Destinatário** dos envios. |
| **ID da conta do WhatsApp** | **WhatsApp Business Account ID** (WABA ID), também exibido como **Messaging account ID** em alguns painéis. |
| **Token de acesso** | Token gerado em **Configuração da API** para o teste. Se expirar, gere outro e salve antes de gravar. |
| **Token de verificação** | Um valor aleatório criado por você com, no mínimo, 24 caracteres. Exemplo para gerar um valor próprio com Python — `python -c "import secrets; print(secrets.token_urlsafe(32))"`. |
| **Chave secreta do app da Meta** | **App Secret**, em **Configurações do app → Básico**. O backend usa esse valor para validar a assinatura dos eventos recebidos. |

Salve e clique em **Verificar conexão**. O CRM confere se o telefone pertence à conta informada. Em **Meta → WhatsApp → Configuração → Webhook**, cole a URL que aparece no CRM (o **domínio do frontend de revisão** seguido de `/webhook`). No campo **Verify token**, repita o valor que você criou. Salve, assine **messages** e confira se o app está inscrito nos webhooks da mesma conta do WhatsApp usada no teste.

Se quiser gerenciar as credenciais diretamente no Railway, use `CRM_REVIEW_WHATSAPP_PHONE_NUMBER_ID`, `CRM_REVIEW_WHATSAPP_WABA_ID`, `CRM_REVIEW_WHATSAPP_ACCESS_TOKEN`, `CRM_REVIEW_WHATSAPP_VERIFY_TOKEN` e `CRM_REVIEW_WHATSAPP_APP_SECRET` no backend de demonstração. Os campos correspondentes aparecem bloqueados em Ajustes.

[Configuração da Cloud API](https://developers.facebook.com/documentation/business-messaging/whatsapp/get-started) · [Webhook da Meta](https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/create-webhook-endpoint)

## 4. Ensaie e grave os vídeos

**Vídeo de mensagens — `whatsapp_business_messaging`.** Comece na tela de login. Entre como revisor, abra **WhatsApp → Envios**, informe e selecione o destinatário de teste e envie o modelo aprovado `hello_world` em inglês, se disponível na sua conta. Mostre a mensagem chegando ao aparelho. Responda por lá e mostre a resposta no histórico em **WhatsApp → Conversas**. Com a janela de atendimento aberta pela resposta, envie um texto a partir do CRM e mostre a chegada no aparelho.

**Vídeo de modelos — `whatsapp_business_management`.** Entre como revisor e abra **Ajustes → Modelos de mensagem → Criar modelo na Meta**. Preencha um nome único, como `confirmacao_atendimento_teste_01`, selecione **Utilidade** e **Português (Brasil)** e informe um texto coerente com a categoria. Por exemplo, “Olá, confirmamos o recebimento da sua solicitação de atendimento. Vamos acompanhar por aqui.” Envie e mostre o resultado. `PENDING` significa que a Meta ainda vai analisar o modelo. Esse status serve para mostrar o envio do modelo para análise. Para enviar uma mensagem no primeiro vídeo, use um modelo aprovado.

Conclua a verificação da empresa em **Tech Provider onboarding**. Em **Configurações do app → Básico**, confira a categoria, o ícone e a URL da política de privacidade.

Em **Tech Provider onboarding → App Review**, associe cada gravação à sua permissão e descreva qual função do CRM usa aquele acesso. Informe o endereço HTTPS da demonstração, as credenciais do revisor e a sequência de cliques. Você pode explicar que o cadastro também aceita código por e-mail. Preserve o acesso de teste e a conexão com o número de demonstração enquanto a Meta avalia.

Se a mensagem sair e a resposta não aparecer, confirme o campo **messages**, o vínculo do app com a WABA de teste, o **App Secret** e a lista de números autorizados. Se a Meta recusar texto livre por janela expirada, envie um modelo aprovado e peça uma resposta do aparelho.

O teste acima usa a Cloud API. A etapa seguinte para conectar seu próprio número mantendo o aplicativo do celular é o **Cadastro Incorporado com Coexistência**, após cumprir a trilha aplicável da Meta. O cadastro e o login do CRM servem para controlar quem entra no sistema.

[Requisitos do App Review](https://developers.facebook.com/documentation/business-messaging/whatsapp/solution-providers/app-review) · [Trilha Tech Provider](https://developers.facebook.com/documentation/business-messaging/whatsapp/solution-providers/get-started-for-tech-providers) · [Coexistência](https://developers.facebook.com/documentation/business-messaging/whatsapp/embedded-signup/onboarding-business-app-users)
