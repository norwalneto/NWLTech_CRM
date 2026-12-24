# Arquitetura — NWL Tech CRM
## Monólito modular (Java 21 + Spring Boot)
Um processo Spring Boot, um banco por ambiente, escopo por empresa; sem microserviços Java. O worker Python é somente a fronteira dos fornecedores IA e Buscador (serviço interno autenticado). Angular usa APIs relativas e JWT HttpOnly. O código legado continua preservado.
 
```
backend-java/src/main/java/nwltech/crm/backendjava/
  BackendJavaApplication.java
  modules/
    identity/       # login JWT, Spring Security, usuários, OTP e recuperação
    companies/      # empresas, perfil, logo e convites
    leads/          # agregado Lead, etapas, cadastro e deduplicação
    tasks/          # tarefas e acompanhamento
    dashboard/      # métricas de leitura por empresa
    whatsapp/       # conversas, mensagens, webhook, canal, cadastro incorporado
    intelligence/   # configuração, materiais, fila e recomendações/assistência
    search/         # busca autorizada e importação de leads
  shared/
    domain/         # value objects e validação compartilhada
    events/         # portas de eventos internos
    security/       # cifragem de credenciais
    infrastructure/ # transporte privado Java → Python
    web/            # tratamento de erros e proteção de origem
```

Cada módulo usa quatro camadas:
- `domain`: entidades, value objects, enums e contratos/portas, sem Spring/HTTP/JDBC.
- `application`: serviços e casos de uso, transações e orquestração; trabalha com abstrações.
- `infrastructure`: implementações dos repositórios JDBC, segurança, Meta, SMTP e adaptadores Python.
- `web`: controllers/DTOs e contratos HTTP. Controllers não consultam banco diretamente.

A identidade JWT é assinada pelo adaptador JJWT. Spring Security autentica e autoriza a requisição; o navegador usa cookie HttpOnly, XSRF-TOKEN e X-XSRF-TOKEN. Logout e troca de senha revogam sessões persistidas. O master é o único papel autorizado a acionar o Buscador.
 
Eventos de lead/conversa atravessam a porta `CrmDomainEvents` e chegam ao módulo Intelligence; nenhum modelo modifica entidades por conta própria. A fila de recomendações e a automação de atendimento têm opt-ins independentes e limites. Integrações reais começam desligadas no ambiente dev.
 
## Configuração
- `application.properties`: configurações locais originais do Norwal preservadas; perfil padrão dev. Contém credenciais locais preexistentes e é mantido fora do Git até substituição definitiva por placeholders.
- `application-dev.properties`: banco isolado, porta 8082, integrações externas desabilitadas, Flyway ativo. O perfil dev por padrão usa H2; para testar com MySQL local use variáveis CRM_V2_DB_* que prevalecem sobre os defaults do dev.
- `application-prod.properties`: template com variáveis obrigatórias; migrações e integrações reais não são habilitadas automaticamente. Não foi implantado.
- `src/main/resources/db/migration/`: V1 identidade/empresas, V2 leads/tarefas, V3 WhatsApp, V4 inteligência, V5 índices, V6 metadados do canal WhatsApp. Não há schema-refatoracao.sql nem execução de migrations nesta etapa.
 
Não há Dockerfile/docker-compose novos nem configuração Railway. A etapa de container/deploy está fora do escopo atual.
 
## Validação e limites
A validação de fontes é estática; testes de arquitetura, autenticação/isolamento e webhook sintético foram preparados, não executados. A verificação completa com Maven exige baixar dependências ausentes no cache e rodar no ambiente dev quando solicitado. Uma validação de produção exige revisão do ambiente, testes de segurança e migrações, e autorização expressa. Nenhum dado ou segredo de produção foi migrado.


