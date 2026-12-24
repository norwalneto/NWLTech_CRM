# Como executar a refatoração localmente

Este roteiro usa a branch `refatoracao` em uma pasta separada, sem alterar a cópia original, a main ou o Railway. Abra três terminais PowerShell. Não use chaves, contas, senhas, URLs ou banco de produção.

## 0. Preparar uma cópia separada

Se ainda não tiver uma pasta de teste da branch, execute uma única vez:

```powershell
cd "$HOME\OneDrive\Área de Trabalho\projetos"
git clone --branch refatoracao --single-branch https://github.com/norwalneto/NWLTech_CRM.git NWLTech_CRM_refatoracao
```

Na cópia separada, confira `git branch --show-current` antes de editar. Para atualizá-la futuramente, use `git pull --ff-only origin refatoracao` apenas se a cópia estiver limpa. Não faça checkout sobre mudanças locais da main.

## 1. Backend Java (Spring Boot, porta 8082)

```powershell
cd "$HOME\OneDrive\Área de Trabalho\projetos\NWLTech_CRM_refatoracao\backend-java"

# Banco H2 em arquivo local separado, sem dados reais.
$env:CRM_V2_DB_URL = 'jdbc:h2:file:./data/crm-v2;MODE=MySQL;DATABASE_TO_LOWER=TRUE'
$env:CRM_V2_DB_DRIVER = 'org.h2.Driver'
$env:CRM_V2_DB_USER = 'sa'
$env:CRM_V2_DB_PASSWORD = ''
$env:CRM_V2_DEMO_SIGNUP = 'true'
$env:CRM_V2_ENABLE_PAID_SEARCH = 'false'
$env:CRM_V2_AI_CORE_ENABLED = 'false'
$env:CRM_V2_AI_AUTO_REPLY_ENABLED = 'false'
$env:CRM_V2_META_ENABLED = 'false'
$env:CRM_V2_EMAIL_ENABLED = 'false'
$env:CRM_V2_REVIEW_CHANNEL_ENABLED = 'false'

# Gerar token interno que será usado também no segundo terminal.
$env:CRM_V2_WORKER_TOKEN = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
$env:CRM_V2_WORKER_TOKEN # copie somente no terminal local; não compartilhe.

.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

A primeira execução pode baixar dependências Maven; aguarde a inicialização na porta 8082. O Flyway aplica as migrations somente ao banco local configurado acima. Não é necessário criar usuário por comando: a conta de demonstração é criada pela tela `/revisao/cadastro`. Ela é isolada e não possui acesso ao Buscador master.

**Opcional, para testar a administração master:** em outro banco H2 local novo, antes de iniciar o Java, defina `CRM_V2_MASTER_EMAIL` e `CRM_V2_MASTER_PASSWORD` com uma senha local forte de pelo menos 14 caracteres. O bootstrap não altera uma conta existente. Esse é um teste separado, não requisito do cadastro de demonstração.

Para MySQL local em um segundo ensaio, crie primeiro um banco **novo e separado** e usuário dedicado. Defina CRM_V2_DB_URL, CRM_V2_DB_DRIVER (com.mysql.cj.jdbc.Driver), CRM_V2_DB_USER e CRM_V2_DB_PASSWORD. Não aponte o dev para o Railway. Não execute migrations em dados preexistentes sem plano de preservação e ensaio em cópia.

## 2. Worker Python (porta 8091)

```powershell
cd "$HOME\OneDrive\Área de Trabalho\projetos\NWLTech_CRM_refatoracao\backend-python-worker"
if (!(Test-Path .venv)) { python -m venv .venv }
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
$env:CRM_V2_WORKER_TOKEN = Read-Host 'Cole o mesmo token interno local do terminal Java'
$env:CRM_V2_ENABLE_PAID_SEARCH = 'false'
$env:CRM_V2_ENABLE_OPENAI = 'false'
.\.venv\Scripts\python.exe -m nwl_worker
```

Aguarde o worker em 127.0.0.1:8091. O token deve ser idêntico nos dois terminais. Java não precisa de APIs externas para operações básicas.

## 3. Frontend Angular (porta 4200)

```powershell
cd "$HOME\OneDrive\Área de Trabalho\projetos\NWLTech_CRM_refatoracao\frontend-angular"
npm ci
npm start
```

Abra `http://localhost:4200/revisao/cadastro` para criar seu usuário de teste pela interface. O proxy envia as rotas /api e /revisao/api ao Java local. Mantenha os três terminais abertos durante o ensaio e use Ctrl+C para parar cada serviço.

## Ordem recomendada de testes

1. Criar conta de demonstração na tela, login, atualização de página e logout. O cadastro normal de empresas requer convite do master.
2. Criar lead fictício, editar, mover etapa no Kanban, filtrar, exportar e conferir o painel.
3. Criar e concluir uma tarefa; verificar a atualização do painel. Conferir responsividade e navegação no celular.
4. Testar Ajustes, perfil e logotipo com uma conta master/empresa autorizada. Verificar as permissões da conta de demonstração e isolamento de dados.
5. Executar as suítes separadamente: Maven test, npm test, pytest (dependências de desenvolvimento do Python). Nenhum fornecedor precisa ser acionado.
6. WhatsApp e IA: com integrações reais desligadas, verificar telas, estados vazios, bloqueios e testes simulados. A simulação assinada do webhook não comprova a comunicação real com a Meta; esta exige homologação HTTPS, número de teste autorizado e conferência de logs, persistência e tela. Nada de alterar o callback de produção.

O frontend utiliza somente o backend correspondente à refatoração para estes testes. Funcionalidades ainda não implementadas devem ser sinalizadas como planejadas. A publicação de serviços no Railway, migração dos dados antigos e uso de integrações pagas são etapas separadas, dependentes de autorização.
