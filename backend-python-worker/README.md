# NWL Tech CRM — worker Python local

Este diretório é **novo e isolado**: não usa banco de dados, não faz cadastro de empresas, autenticação de usuário, enfileiramento, envio de WhatsApp nem deploy. Essas responsabilidades, assim como autorização de perfis, persistência e deduplicação entre pesquisas, são do Java/Spring Boot. Python fica responsável exclusivamente pelo Buscador e IA contextual. O backend Python legado fica intacto.

## Organização modular

Monólito modular Python interno e stateless, com as fronteiras do worker separadas por responsabilidade:

    backend-python-worker/
    ├── nwl_worker/
    │   ├── __main__.py
    │   ├── domain/             # contratos e erros independentes do HTTP
    │   ├── application/        # casos de uso de IA e Buscador; portas para provedores
    │   ├── infrastructure/     # adaptadores Apify/OpenAI e configuração de ambiente
    │   └── interfaces/         # API FastAPI, autenticação de serviço e limite de corpo
    ├── tests/                  # suíte mockada
    ├── requirements.txt
    └── requirements-dev.txt

O domínio não conhece FastAPI nem serviços externos; os casos de uso recebem os adaptadores como dependências. A borda HTTP converte erros e aplica os controles de acesso. Esta camada não duplica as regras de negócio, persistência ou autenticação de usuário do Java.

## Contrato interno

- Host local: `127.0.0.1:8091`, inicialização explícita pelo módulo `nwl_worker`.
- Todo endpoint interno exige `Authorization: Bearer <CRM_V2_WORKER_TOKEN>`. Como alternativa única, `X-CRM-Worker-Token`. Não envie ambos. O token é obrigatório, deve ter pelo menos 24 caracteres e ser igual no Java e Python; deve ser ASCII sem espaços; recomenda-se token aleatório de 32 ou mais caracteres.
- Sem token configurado: HTTP 503; token ausente/incorreto: 401; corpo acima de 4 MiB: 413. Validação retorna apenas erro genérico e não ecoa dados/chaves.
- `GET /internal/health`: estado do worker e guardas (sem executar provedores).
- `POST /internal/search`: `{nicho, cidade, estado, raio_km, max_resultados, apenas_sem_site, api_key?}`. Máximo 80 resultados e raio solicitado entre 1 e 100 km, alinhados ao Java. O Java verifica o perfil master **antes** da chamada. Retorna `{coordenadas_cidade:{endereco_formatado,raio_km,raio_aplicado:false},raio_aplicado:false,total_encontrados,leads}`; cada lead segue o formato legado. Assim como antes, o ator não envia o filtro de raio a Apify; não usar esse campo como garantia de distância.
- `POST /internal/ai/analyze`: `{api_key, modelo, instrucoes, conhecimento, exemplos, mensagens:[{direcao,tipo,texto}], materiais:[{nome,conteudo}], modo:"atendimento"|"insight", contexto:{...}}`.
- `materiais` contém no máximo 12 textos de arquivos originais de até 128 KiB cada, mais o perfil comercial estruturado gerado pelo backend (UTF-8 ou UTF-16 com BOM, já decodificados pelo Java). A seleção lexical mantém os sinônimos e pesos de preço do legado, trechos de até 960 caracteres e até quatro trechos relevantes. O histórico projeta os campos direcao/tipo/texto das últimas 14 mensagens persistidas, até 1600 caracteres cada. Conhecimento aceita 20.000 caracteres (perfil da empresa + texto cadastrado); exemplos até 10.000. O worker não guarda arquivos nem conversas. A chave OpenAI é recebida do Java para o escopo da empresa, não vem de uma chave global.
- A resposta de IA contém `{resposta, transferir, materiais_consultados, resumo, prioridade, proxima_acao, dados_lead:{nome,necessidade}}`. Prioridade: `BAIXA|MEDIA|ALTA|URGENTE|NAO_DEFINIDA`. Dados desconhecidos são strings vazias. A IA produz somente sugestões; não envia mensagens, altera lead, grava tarefas ou aciona ferramentas.
- O Spring Boot deve limitar entrada ao contexto da empresa autenticada, armazenar chaves cifradas, nunca enviá-las ao navegador, e validar/aprovar as sugestões antes de alterar dados ou contatar clientes. Dedicamos regras de prompt, dados JSON separados, sem ferramentas e verificação de saída estruturada; isso reduz interferências de conteúdo malicioso, mas não torna respostas de modelo infalíveis. O Java continua dono das regras de negócio.

## Inicialização local

Terminal local separado, no diretório `backend-python-worker`:

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements-dev.txt
# Defina CRM_V2_WORKER_TOKEN no ambiente local por mecanismo seguro.
# Recomenda-se token aleatório de pelo menos 32 caracteres, idêntico no Java.
$env:CRM_V2_ENABLE_PAID_SEARCH = 'false'
$env:CRM_V2_ENABLE_OPENAI = 'false'
.\.venv\Scripts\python.exe -m nwl_worker
```

Não copie o `.env` legado nem configure segredos em repositório. O modo local é o padrão e permanece fixo em `127.0.0.1:8091`, mesmo se `PORT` estiver definido. Não execute em IP público; o worker não configura CORS nem expõe Swagger.

Somente ao autorizar testes pagos reais, habilitar individualmente `CRM_V2_ENABLE_PAID_SEARCH=true` ou `CRM_V2_ENABLE_OPENAI=true`. Por padrão, a ausência dessas variáveis **não** habilita chamadas. Para busca, o token Apify pode vir da credencial do master enviada pelo Java ou da configuração local `CRM_V2_APIFY_TOKEN` (compatibilidade: `APIFY_API_TOKEN`, `APIFY_TOKEN`). A IA exige sua chave por requisição, por empresa, e usa `store:false` no pedido à API, o que não implica garantia sobre todas as políticas de retenção do provedor. Não enviar dados pessoais desnecessários.

## Preparação para Railway (somente rede privada)

Crie um serviço separado **na mesma Railway Environment do backend Java**, com nome DNS válido (exemplo `nwltech-crm-worker`), referência de código `refatoracao` após validar o commit e root directory `/backend-python-worker`. O Railpack identifica `requirements.txt` e `.python-version` (Python 3.12), sem Dockerfile nem custom build. Defina nas configurações do serviço:

| Serviço Python | Valor / origem |
| --- | --- |
| Root Directory | `/backend-python-worker` |
| Start Command | `python -m nwl_worker` |
| HTTP Healthcheck Path | `/readyz` |
| `CRM_V2_WORKER_RUNTIME` | `railway` (seleção explícita) |
| `PORT` | `8091` (mesma porta referenciada pelo Java) |
| `CRM_V2_WORKER_TOKEN` | segredo aleatório ASCII, pelo menos 24 caracteres (recomendado >=32) |
| `CRM_V2_ENABLE_OPENAI` | `false` até autorização de uso da IA |
| `CRM_V2_ENABLE_PAID_SEARCH` | `false` até autorização do buscador |

O Railway injeta `RAILWAY_ENVIRONMENT_ID` e `RAILWAY_PRIVATE_DOMAIN` no runtime; não sobrescreva esses valores. O modo Railway exige essas variáveis e rejeita configuração com domínio público ou TCP proxy. Ele abre o socket IPv6/IPv4 dual-stack em `PORT`, inclusive para ambientes antigos com DNS privado IPv6-only. **Não crie domínio público nem exponha a porta através de TCP proxy ou gateway público.** A restrição da aplicação é defesa adicional, não substitui a configuração de rede Railway. Não precisa volume, MySQL, credencial Meta ou chave OpenAI global no worker.

No serviço Java (profile `prod`), utilize as referências internas:

```
CRM_PROD_WORKER_URL=http://${{nwltech-crm-worker.RAILWAY_PRIVATE_DOMAIN}}:8091
CRM_PROD_WORKER_TOKEN=${{nwltech-crm-worker.CRM_V2_WORKER_TOKEN}}
```

Ajuste as referências ao nome real do serviço, sem copiar o segredo para o repositório. O Railway criptografa a rede privada intermódulos; por isso o endereço interno usa HTTP. Todo `/internal/*` continua autenticado inclusive `GET /internal/health` (retorna flags, sem custo). O `/readyz` é a única exceção: somente no modo Railway, devolve **204 sem corpo** se a configuração do runtime e do token estão válidas, ou 503 sem corpo caso contrário. Não consulta APIs, não indica saldo/credenciais de provedores e não prova que os testes pagos estejam habilitados. Após deploy, valide o 204 e a resposta autenticada de `/internal/health` pela rede privada antes de migrar tráfego. Mantenha flags correspondentes Java e Python desligadas até validar separadamente cada integração.

Referências oficiais: [rede privada Railway](https://docs.railway.com/networking/private-networking), [healthchecks](https://docs.railway.com/deployments/healthchecks), [Railpack Python](https://railpack.com/languages/python/).

## Testes preparados (mockados)

```powershell
.\.venv\Scripts\python.exe -m pytest -q
```

A suíte mockada valida fronteira interna, startup/prontidão Railway e rede local, guardas de consumo, contrato do Java (mensagens com metadados, limites de textos), normalização e deduplicação do Buscador, seleção lexical do legado, handoff, materiais inválidos, resposta estruturada em várias partes, limites e falhas do provedor. Toda chamada HTTP externa é simulada. A suíte mockada não inicia os serviços em rede nem contata Apify/OpenAI. O smoke test de preparação foi executado separadamente apenas em loopbacks IPv4/IPv6 da nuvem, com token fictício e provedores desabilitados.




## Auditoria de compatibilidade com o backend legado e Java

A consulta Apify mantém ator, parâmetros (nicho, cidade/estado, limite, idioma), deduplicação no lote, campos do lead e total encontrados. A diferença intencional é o tratamento seguro de URLs: URL inválida não vira hiperlink e não é considerada ausente na pesquisa de empresas sem site. O retorno inclui observação explicativa se a fonte indicou um endereço inválido. IDs não usuais que excedam 120 caracteres são normalizados com hash determinístico para não colidir por truncamento. A filtragem de raio permanece apenas informativa.

Na IA, preservamos o ranking lexical de materiais e o uso de texto recebido antes de sugerir resposta; dados de CRM adicionais são usados no modo insight. A detecção de solicitação humana trata pedidos explícitos e palavras isoladas como "atendente" ou "vendedor", evitando disparo só porque o cliente menciona a função em outro contexto. A saída mantém resposta, transferência e materiais e acrescenta resumo, prioridade, ação sugerida e dados de lead para o Java. O worker não afirma que transferiu de fato nem aplica alterações. As orientações são tratadas como preferências subordinadas às regras fixas, e conteúdos externos continuam sendo dados.

Persistência, escopo da empresa, uploads, duplicidade de material e UX de erros são responsabilidade do Java. O worker não consulta o banco legado nem usa chave OpenAI global. A codificação de arquivos originais é resolvida no Java antes de enviar texto JSON; o worker normaliza BOM/CRLF e rejeita caracteres de controle não legíveis como fazia a base antiga. O worker devolve códigos HTTP específicos; o cliente Java pode convertê-los em erro genérico sem ecoar dados privados.

Revisão de compatibilidade e testes mockados preparados localmente, sem execução de serviços ou testes de integração. Nenhum provedor foi contatado.


### Compatibilidade dos limites do Java

O limite de cada material corresponde a 128 KiB no arquivo original; texto Unicode decodificado de UTF-16 pode ocupar mais bytes em UTF-8 no transporte interno, sem ultrapassar o limite de corpo total de 4 MiB. Campos de lead e sugestões também respeitam unidades UTF-16 de `String.length` do Java, evitando cortes incorretos de emojis. As credenciais são redigidas antes de truncar a saída.
