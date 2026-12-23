const campo = id => document.getElementById(id);
const login = campo("entrar");
const solicitar = campo("pedir-codigo");
const validar = campo("validar-codigo");
const retorno = campo("acesso-retorno");
const primeiraEtapa = { cadastro: "Crie sua conta de teste", recuperacao: "Recupere sua senha" };
let opcoes = {};
let finalidade = "cadastro";
let emailConfirmacao = "";
let liberadoEm = 0;
let emEnvio = false;

if (paginaDemonstracao) {
    document.querySelector('label[for="login-email"]').textContent = "Usuário";
    const usuario = campo("login-email");
    usuario.type = "text";
    usuario.placeholder = "Usuário de teste";
    usuario.autocapitalize = "none";
    usuario.spellcheck = false;
}

function feedback(texto = "", tipo = "") {
    retorno.textContent = texto;
    retorno.dataset.tipo = tipo;
    retorno.hidden = !texto;
}

function limparSenhas() {
    for (const botao of document.querySelectorAll("[data-senha]")) {
        const senha = campo(botao.dataset.senha);
        senha.value = "";
        senha.type = "password";
        botao.textContent = "Mostrar";
        botao.setAttribute("aria-pressed", "false");
    }
    campo("confirmar-senha").value = "";
    campo("confirmar-senha").setCustomValidity("");
}

function mostrar(etapa, focar = true) {
    login.hidden = etapa !== "entrar";
    solicitar.hidden = etapa !== "solicitar";
    validar.hidden = etapa !== "confirmar";
    campo("mostrar-cadastro").hidden = login.hidden || !opcoes.cadastro;
    campo("mostrar-recuperacao").hidden = login.hidden || !opcoes.recuperacao;
    campo("voltar-login").hidden = !login.hidden;
    campo("acesso-titulo").textContent = login.hidden
        ? validar.hidden ? primeiraEtapa[finalidade] : "Confirme seu e-mail"
        : paginaDemonstracao ? "Entre na demonstração" : "Entre no CRM";
    campo("acesso-descricao").textContent = !login.hidden
        ? paginaDemonstracao ? "Use o usuário e a senha de teste." : "Use seu e-mail e senha para continuar."
        : validar.hidden
            ? "Informe o endereço em que você pode receber o código."
            : "Confira sua caixa de entrada e a pasta de spam.";
    campo("confirmar-codigo").textContent = finalidade === "cadastro" ? "Confirmar cadastro" : "Redefinir senha";
    if (focar) campo("acesso-titulo").focus();
}

async function executar(botao, trabalho) {
    if (emEnvio) return;
    emEnvio = true;
    botao.disabled = true;
    feedback("Aguarde…");
    try {
        await trabalho();
    } catch (erro) {
        feedback(erro.status ? erro.message : "Não foi possível conectar ao CRM. Tente novamente.", "erro");
    } finally {
        botao.disabled = false;
        emEnvio = false;
    }
}

async function enviarCodigo(email) {
    const resposta = await chamarCRM("/api/auth/codigo", jsonCRM("POST", { email, finalidade }));
    liberadoEm = Date.now() + 60_000;
    feedback(resposta.mensagem);
}

function iniciar(tipo) {
    if (emEnvio) return;
    finalidade = tipo;
    campo("codigo-email").value = campo("login-email").value;
    limparSenhas();
    feedback();
    mostrar("solicitar");
    campo("codigo-email").focus();
}

login.addEventListener("submit", evento => {
    evento.preventDefault();
    executar(evento.submitter, async () => {
        await chamarCRM("/api/auth/login", jsonCRM("POST", {
            email: campo("login-email").value.trim(), senha: campo("login-senha").value,
        }));
        limparSenhas();
        window.location.replace(urlCRM("/"));
    });
});

solicitar.addEventListener("submit", evento => {
    evento.preventDefault();
    executar(evento.submitter, async () => {
        const email = campo("codigo-email").value.trim();
        await enviarCodigo(email);
        emailConfirmacao = email;
        campo("codigo-email-confirmado").value = email;
        campo("codigo-recebido").value = "";
        mostrar("confirmar");
        campo("codigo-recebido").focus();
    });
});

validar.addEventListener("submit", evento => {
    evento.preventDefault();
    const senha = campo("nova-senha").value;
    if (senha !== campo("confirmar-senha").value) {
        campo("confirmar-senha").setCustomValidity("Confirme a mesma senha.");
        campo("confirmar-senha").reportValidity();
        return;
    }
    executar(evento.submitter, async () => {
        await chamarCRM("/api/auth/confirmar", jsonCRM("POST", {
            email: emailConfirmacao, finalidade, codigo: campo("codigo-recebido").value.trim(), senha,
        }));
        campo("login-email").value = emailConfirmacao;
        limparSenhas();
        campo("codigo-recebido").value = "";
        mostrar("entrar");
        campo("login-senha").focus();
        feedback(finalidade === "cadastro" ? "Conta de teste criada. Entre com sua senha." : "Senha redefinida. Entre novamente.");
    });
});

campo("reenviar-codigo").addEventListener("click", evento => {
    if (Date.now() < liberadoEm) {
        feedback("Aguarde um minuto entre os envios.", "erro");
        return;
    }
    executar(evento.currentTarget, () => enviarCodigo(emailConfirmacao));
});

for (const id of ["nova-senha", "confirmar-senha"]) {
    campo(id).addEventListener("input", () => campo("confirmar-senha").setCustomValidity(""));
}
for (const botao of document.querySelectorAll("[data-senha]")) {
    botao.addEventListener("click", () => {
        const senha = campo(botao.dataset.senha);
        const mostrarSenha = senha.type === "password";
        senha.type = mostrarSenha ? "text" : "password";
        botao.textContent = mostrarSenha ? "Ocultar" : "Mostrar";
        botao.setAttribute("aria-pressed", String(mostrarSenha));
    });
}
campo("mostrar-cadastro").addEventListener("click", () => iniciar("cadastro"));
campo("mostrar-recuperacao").addEventListener("click", () => iniciar("recuperacao"));
campo("voltar-login").addEventListener("click", () => {
    if (emEnvio) return;
    limparSenhas();
    campo("codigo-recebido").value = "";
    feedback();
    mostrar("entrar");
});

if (paginaDemonstracao) mostrar("entrar", false);
if (new URLSearchParams(window.location.search).has("expirada")) feedback("Sua sessão terminou. Entre novamente.");
chamarCRM("/api/auth/opcoes").then(dados => {
    opcoes = dados;
    if (!login.hidden) mostrar("entrar", false);
}).catch(() => {});
