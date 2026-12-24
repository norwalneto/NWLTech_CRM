# Como executar o NWL Tech CRM no NETO-PC1

Abra três terminais PowerShell separados. Não use nenhuma chave, conta, senha ou URL do ambiente de produção. Na primeira execução use H2 local (perfil dev). Java, Node e Python já foram encontrados no PC.

## 1. Backend Java (Spring Boot)

```powershell
cd "$HOME\OneDrive\Área de Trabalho\projetos\NWLTech_CRM\backend-java"

$env:CRM_V2_MASTER_EMAIL = 'teste@nwl.local'
$localSenha = Read-Host 'Crie uma senha LOCAL de 14 ou mais caracteres' -AsSecureString
$env:CRM_V2_MASTER_PASSWORD = [System.Net.NetworkCredential]::new('', $localSenha).Password

$env:CRM_V2_WORKER_TOKEN = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
# Copie apenas para o próximo terminal local (não envie no chat).
$env:CRM_V2_WORKER_TOKEN

mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

A primeira execução pode baixar dependências Maven faltantes; não use `-o`. Aguarde o Spring Boot iniciar na porta 8082 e aplicar as migrations Flyway apenas ao banco local. O master é provisionado quando o banco novo não tem um master. A senha informada não sobrescreve uma conta existente na próxima inicialização. O perfil dev usa H2 em arquivo local por padrão. O application.properties original foi restaurado; para testar MySQL, escolha um banco local **novo e separado**, configure CRM_V2_DB_URL, CRM_V2_DB_DRIVER=com.mysql.cj.jdbc.Driver, CRM_V2_DB_USER e CRM_V2_DB_PASSWORD, sem usar Railway. Não execute Flyway em dados preexistentes sem revisão.

## 2. Worker Python

Em outro terminal:
```powershell
cd "$HOME\OneDrive\Área de Trabalho\projetos\NWLTech_CRM\backend-python-worker"
if (!(Test-Path .venv)) { python -m venv .venv }
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
$env:CRM_V2_WORKER_TOKEN = Read-Host 'Cole o mesmo token interno local do terminal Java'
$env:CRM_V2_ENABLE_PAID_SEARCH = 'false'
$env:CRM_V2_ENABLE_OPENAI = 'false'
.\.venv\Scripts\python.exe -m nwl_worker
```
O worker deve iniciar em 127.0.0.1:8091. O token deve ser idêntico nos terminais; Java não precisa de API externa para operações básicas. As chaves da IA e do Buscador só serão usadas se habilitadas explicitamente depois.

## 3. Frontend Angular

```powershell
cd "$HOME\OneDrive\Área de Trabalho\projetos\NWLTech_CRM\frontend-angular"
# Se node_modules não existir, execute npm ci antes.
npm start
```
Abra `http://localhost:4200`. O proxy encaminha /api e /revisao/api para localhost:8082. Entre com teste@nwl.local e a senha local criada no passo 1. Ao terminar cada terminal, Ctrl+C.

## Ordem recomendada de testes
1. Login, sessão e logout.
2. Lead fictício: cadastrar, editar, evitar duplicata, mover etapa, filtrar, exportar; conferir painel.
3. Criar conta de empresa por convite de teste: confirmar que os dados são isolados e o Buscador não aparece.
4. Tarefa, materiais de referência e perfil/logo fictícios.
5. Executar as suítes mockadas separadamente quando quiser: Maven test, npm test, pytest. Não é necessário chamar fornecedores.
6. Só depois de a validação anterior passar: simular a IA, validar webhook com payload assinado fictício e escolher canal real de TESTE autorizado. Não use a chave, número ou banco principal. Reviewer tem canal dedicado desligado por padrão; não há compartilhamento do master.

Não foi iniciado nenhum serviço durante esta preparação. Nenhuma alteração foi publicada no GitHub/Railway; Docker fica para outra etapa.

