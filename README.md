# NWL Tech CRM

CRM de prospecção e atendimento com frontend estático e backend FastAPI. As telas incluem busca do Google Maps, Kanban, clientes e conversas do WhatsApp.

## Acesso e configurações

O frontend Nginx usa `CRM_BACKEND_URL` para encaminhar as requisições para o FastAPI. Para inicializar o administrador, configure `CRM_ADMIN_EMAIL` e `CRM_ADMIN_PASSWORD_HASH` no backend. Use `python backend/contas.py gerar-hash` na raiz do repositório para gerar o hash da senha inicial. O login, as sessões e as permissões são gerenciados pelo CRM. O MySQL existente recebe tabelas adicionais de autenticação.

Para cadastrar credenciais na interface ou habilitar códigos por e-mail, mantenha uma chave `CRM_CREDENTIALS_KEY` no backend. O cadastro de revisores é oferecido no ambiente isolado. Consulte o [guia de configuração e App Review](docs/GUIA-APP-REVIEW-META.md) para SMTP, banco de demonstração, campos da Meta e gravação.

Ao publicar numa instalação que usava a senha compartilhada do gateway, configure a conta administrativa antes de publicar a nova versão do frontend. Para aproveitar a senha anterior em uma migração, configure `CRM_ADMIN_EMAIL` e adicione temporariamente `CRM_ADMIN_BOOTSTRAP_PASSWORD` no backend como referência à senha anterior do frontend. O CRM usa esse valor apenas na criação do administrador e grava o hash no banco. Publique frontend e backend da mesma revisão. Em testes locais por HTTP, defina `CRM_LOCAL_HTTP=1` no backend e use endereços de loopback. No Railway, use o domínio HTTPS.

## Acesso temporário para o App Review

Configure `CRM_REVIEW_DEMO_PASSWORD_HASH` no backend com o hash gerado por `python backend/contas.py gerar-hash`. O caminho `/revisao/login` permite entrar como `admin` com permissões de revisor. Em `/revisao/cadastro`, a pessoa pode criar seu usuário de teste e escolher uma senha de pelo menos 8 caracteres. As contas de revisão expiram em 14 dias. Use `CRM_REVIEW_SIGNUP=0` para fechar o cadastro público da demonstração.

Com MySQL, o backend usa o banco `nwl_crm_revisao_meta` no mesmo servidor. Uma instalação com banco de revisão próprio pode indicar sua URL em `CRM_REVIEW_DATABASE_URL`. Para a conta compartilhada `admin`, preencha as variáveis `CRM_REVIEW_WHATSAPP_*` com os dados da conta de teste e `CRM_REVIEW_RECIPIENTS` com os números autorizados. Na Meta, use o callback `/revisao/webhook` no domínio público do frontend.

O Painel, o Kanban e a lista de Clientes usam os leads da própria conta de teste. Em contas individuais, abra **Ajustes → WhatsApp Business → Editar credenciais**, salve os IDs e segredos da sua integração e clique em **Verificar conexão**. Copie a URL de retorno exibida nessa conta para a configuração do webhook do seu aplicativo na Meta. Cada conta individual tem sua própria URL, histórico e chave de IA. Para ativar respostas automáticas, configure a chave secreta do aplicativo, o envio do WhatsApp e a chave da OpenAI na aba IA. As integrações individuais usam os serviços reais vinculados às credenciais fornecidas.

O Buscador exige o perfil de administrador na produção e um e-mail incluído em `CRM_SEARCH_ALLOWED_EMAILS`. Defina essa variável no backend com os e-mails autorizados separados por vírgula.

## Conversas do WhatsApp

Os ajustes podem ser feitos em **Ajustes → WhatsApp Business** ou nas variáveis `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_WABA_ID`, `WHATSAPP_VERIFY_TOKEN` e `WHATSAPP_APP_SECRET` do backend. A URL que recebe os eventos é o domínio público do frontend seguido de `/webhook`. Assine o campo `messages` na conta do WhatsApp que contém o número. A aba **WhatsApp → Conversas** consulta o histórico a cada quatro segundos enquanto está visível.

O histórico usa o banco configurado no backend. O arquivo legado `whatsapp_conversas.json` é importado uma vez nas instalações de produção ou locais. Sem banco remoto, o backend cria um SQLite em `CRM_DATA_DIR` (por padrão, na pasta do backend). Use um volume persistente no serviço se hospedar com SQLite.

## IA de atendimento

1. Entre como administrador e abra **IA**. A chave da OpenAI pode ser cadastrada na interface ou na variável `OPENAI_API_KEY` do backend. Chaves cadastradas na interface são cifradas. Se você já usava `CRM_ADMIN_TOKEN` para a cifragem, mantenha essa variável até salvar novamente a chave da OpenAI com `CRM_CREDENTIALS_KEY` configurada.
2. Escolha o modelo, salve instruções, base de atendimento e exemplos. Use **Simular atendimento** ou gere um rascunho em uma conversa.
3. Para habilitar **Responder automaticamente**, configure o App Secret da Meta para verificar os eventos. A resposta automática usa o histórico recente, atua após mensagens de texto recebidas na janela de 24 horas e pode ser pausada por conversa.

## Testes de regressão

Execute com Python 3.11+ na pasta `backend`.

```sh
python -m pip install -r requirements.txt httpx
python -m unittest discover -s tests -v
```

Os testes usam bancos temporários e simulam SMTP, Meta e OpenAI.
