# NWL Tech CRM

CRM de prospecção e atendimento com frontend estático e backend FastAPI. As telas mantêm a busca do Google Maps, o Kanban e os modelos do WhatsApp.

## Conversas do WhatsApp

1. No serviço Python do Railway, configure `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_WABA_ID` e `WHATSAPP_VERIFY_TOKEN`.
2. Em **Meta Developers → WhatsApp → Configuração**, use a URL pública do backend com o final `/webhook`, informe o mesmo token de verificação e assine o campo `messages` na conta de WhatsApp que contém o número.
3. Envie uma mensagem de teste e responda pelo aparelho destinatário. Com a aba **WhatsApp → Conversas** aberta, a resposta aparece na próxima sincronização (a cada quatro segundos). A indicação de entrega muda quando a Meta envia o status correspondente.

O histórico usa o banco configurado no backend. Se o arquivo legado `whatsapp_conversas.json` estiver disponível no serviço, ele é importado uma vez. Para uma instalação sem banco remoto, o backend cria um SQLite em `CRM_DATA_DIR` (por padrão, a pasta do backend). Em hospedagem, aponte essa pasta para um volume persistente caso use SQLite.

## IA de atendimento

1. Crie um segredo aleatório para `CRM_ADMIN_TOKEN` no backend. Para gerar um localmente, use `python -c "import secrets; print(secrets.token_urlsafe(32))"`.
2. Abra a aba **IA**, use esse segredo para liberar os ajustes e cadastre sua chave da OpenAI. Também é possível usar `OPENAI_API_KEY` nas variáveis do serviço. A chave cadastrada na interface fica criptografada no banco. Se trocar `CRM_ADMIN_TOKEN`, cadastre a chave novamente.
3. Escolha o modelo, salve as instruções, a base de atendimento e os exemplos de conversas. Teste em **Simular atendimento** ou gere um rascunho em uma conversa. A simulação exibe o resultado na tela de IA.
4. Para habilitar **Responder automaticamente**, configure `WHATSAPP_APP_SECRET` com o segredo do app da Meta. A configuração começa desativada. A resposta automática usa o histórico recente, atua após mensagens de texto recebidas na janela de 24 horas e pode ser pausada por conversa. Pedidos de atendimento humano encaminham a conversa para a equipe.

## Testes de regressão

Com Python 3.11+, na pasta `backend`:

```sh
python -m pip install -r requirements.txt httpx
python -m unittest discover -s tests -v
```

Os testes usam um banco temporário e simulam as APIs da Meta e da OpenAI.
