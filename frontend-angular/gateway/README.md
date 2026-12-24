# Gateway do frontend Angular — homologação / Railway

O projeto gera um aplicativo de navegador CSR. O gateway Node (sem dependências em runtime) serve somente rotas conhecidas e recursos do build e encaminha os endpoints ao Java privado; não serve o SSR scaffold em produção. O serviço Java continua responsável por JWT, isolamento multiempresa, autorização, CSRF, assinatura HMAC, verificação do webhook e regras de negócio. Não publique o Java, o worker Python nem o banco na Internet.

## Configuração do serviço frontend existente

- Branch: `refatoracao`; mantenha a branch e deploy anteriores disponíveis para rollback.
- Root Directory: `/frontend-angular`; builder Dockerfile (`Dockerfile` nessa raiz).
- Start command: padrão do Dockerfile `node gateway/server.mjs` (não use `ng serve` nem o exemplo SSR em produção). O gateway escuta em IPv6 dual-stack `::` na porta `PORT` (8080 se ausente).
- Healthcheck Path: `/healthz`; configurações de timeout Railway devem contemplar a inicialização do Java. A rota faz uma verificação de `/readyz` do Java e traduz sucesso/falha em HTTP 200/503 sem resposta privada. Não depende de login e não expõe dados.
- `CRM_PUBLIC_ORIGIN=https://nwltechcrmfrontend-production.up.railway.app` (se este for o domínio público existente, confirme sem alterá-lo; sem caminho, query ou fragmento).
- `CRM_V2_BACKEND_URL=http://<dominio-privado-do-servico-java>:8080` (preferencial; use referência Railway para o domínio privado do serviço Java existente, mantenha a variável legada `CRM_BACKEND_URL` intacta para rollback). `CRM_BACKEND_URL` é fallback apenas enquanto `CRM_V2_BACKEND_URL` estiver ausente. A URL deve ser uma origem fixa HTTP(S), diferente do domínio público.
- `CRM_GATEWAY_TIMEOUT_MS=120000`, opcional (1000 a 300000 ms).
- O backend recebe `Host`, `X-Forwarded-Host`, `X-Forwarded-Proto=https`, `X-Forwarded-Port` **sobrescritos** com a origem fixa. Ative `server.forward-headers-strategy=framework` no Java privado e não permita acesso público direto. Origin, Cookie, X-XSRF-TOKEN e X-Hub-Signature-256 seguem sem transformação. A API rejeita Origin diferente da origem configurada; o Java valida CSRF, incluindo cookies Secure. Nunca configure CORS wildcard.

## URLs preservadas

- `/webhook`, `/revisao/webhook`, `/api/webhook/whatsapp`, `/api/webhooks/whatsapp/empresas`: sem autenticação de navegador, CSRF ou redirects no gateway; query e corpo em bytes intactos, limitados a 3 MiB. Java verifica assinatura e token. Nenhum callback da Meta é alterado.
- `/api/*`, `/revisao/api/*`: passam ao backend sem reescrita, inclusive POST/PATCH/PUT/DELETE, cookies e CSRF. O gateway não analisa JSON nem repete requisições. Logo até 512 KiB, APIs em geral até 256 KiB (Java aplica seus limites próprios). Redirecionamentos para outro domínio são rejeitados. Nenhuma autorização é concedida pelo gateway.
- `/`, `/login`, `/revisao/login`, `/revisao/cadastro`, `/revisao/`, `/cadastro-empresa`, `/whatsapp/conectar`: compatibilidade por CSR. Outras rotas Angular conhecidas também servem a shell sem dados privados; a API continua autenticada. URLs desconhecidas não viram HTML.
- `/privacidade`, `/exclusao-de-dados`, `/termos` e `/css/legal.css`: cópias byte a byte do legado, públicos, sem mudança de textos. Links das páginas legais e login permanecem no mesmo domínio. Rever textos legais antes de comercializar a nova versão.
- CSP restritiva por padrão, permite imagens `blob:` para logotipo, CSS inline necessário ao Angular e scripts somente locais. O documento da conexão recebe exceções específicas para o SDK/iframes Meta. Na saída, recarrega o documento com CSP estrita. A integração fica condicionada às flags do backend e ação explícita; não teste com credenciais reais sem autorização.

## Testes locais sem produção

`npm ci && npm run build && npm run test:gateway && npm test -- --watch=false`.

Os testes do gateway usam HTTP loopback e HMAC fictício, sem rede externa. Validam os quatro webhooks assinados byte a byte, desafios GET, cookies múltiplos, CSRF e headers, rejeição de host/origin incorretos, resposta de prontidão sem dados, tamanhos e URLs públicas. O Dockerfile precisa ser construído em ambiente com Docker ou Railway; a build Angular e o runtime Node podem ser validados sem Docker. Homologação do SDK real e da autenticação Java ponta a ponta exige serviço privado e origem HTTPS real com credenciais e canal de teste autorizados; não confundir build com publicação ou homologação Meta.
