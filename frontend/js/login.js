const campo = id => document.getElementById(id);
const login = campo("entrar");
const solicitar = campo("pedir-codigo");
const validar = campo("validar-codigo");
const registrar = campo("registrar-demonstracao");
const paginaCadastro = window.location.pathname === "/revisao/cadastro";
const retorno = campo("acesso-retorno");
const primeiraEtapa = { cadastro: "Crie sua conta de teste", recuperacao: "Recupere sua senha" };
let opcoes = {};
let finalidade = "cadastro";
let emailConfirmacao = "";
let liberadoEm = 0;
let emEnvio = false;

function configurarIdentificador() {
    const usuario = campo("login-email");
    const misto = !paginaDemonstracao && opcoes.demonstracao;
    const permiteUsuario = paginaDemonstracao || misto;
    usuario.type = permiteUsuario ? "text" : "email";
    usuario.autocapitalize = "none";
    usuario.spellcheck = false;
    usuario.placeholder = paginaDemonstracao ? "Seu usuário" : misto ? "E-mail ou usuário" : "nome@empresa.com";
    document.querySelector('label[for="login-email"]').textContent =
        paginaDemonstracao ? "Usuário" : misto ? "E-mail ou usuário" : "E-mail";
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
    for (const id of ["confirmar-senha", "registro-confirmacao"]) {
        campo(id).value = "";
        campo(id).setCustomValidity("");
    }
}

function mostrar(etapa, focar = true) {
    login.hidden = etapa !== "entrar";
    solicitar.hidden = etapa !== "solicitar";
    validar.hidden = etapa !== "confirmar";
    registrar.hidden = etapa !== "registrar";
    const cadastroPorUsuario = paginaDemonstracao ? opcoes.cadastro : opcoes.cadastro_demonstracao;
    campo("cadastro-por-usuario").hidden = login.hidden || !cadastroPorUsuario;
    campo("mostrar-cadastro").hidden = login.hidden || paginaDemonstracao || !opcoes.cadastro;
    campo("mostrar-recuperacao").hidden = login.hidden || !opcoes.recuperacao;
    campo("voltar-login").hidden = solicitar.hidden && validar.hidden;
    campo("voltar-demonstracao").hidden = registrar.hidden;

    let descricaoEntrada = "Use seu e-mail e senha para continuar.";
    if (paginaDemonstracao) {
        descricaoEntrada = "Use o usuário e a senha da demonstração.";
    } else if (opcoes.demonstracao) {
        descricaoEntrada = "Use seu e-mail ou seu usuário de teste para entrar.";
    }
    const rotulos = {
        entrar: [paginaDemonstracao ? "Entre na demonstração" : "Entre no CRM", descricaoEntrada],
        solicitar: [primeiraEtapa[finalidade], "Informe o endereço em que você pode receber o código."],
        confirmar: ["Confirme seu e-mail", "Confira sua caixa de entrada e a pasta de spam."],
        registrar: ["Crie sua conta de teste", "Escolha um usuário e uma senha para entrar na demonstração."],
    };
    const [titulo, descricao] = rotulos[etapa];
    campo("acesso-titulo").textContent = titulo;
    campo("acesso-descricao").textContent = descricao;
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
        const identificador = campo("login-email").value.trim();
        const usaDemonstracao = paginaDemonstracao || !identificador.includes("@");
        const caminho = usaDemonstracao && !paginaDemonstracao ? "/revisao/api/auth/login" : "/api/auth/login";
        await chamarCRM(caminho, jsonCRM("POST", {
            [usaDemonstracao ? "usuario" : "email"]: identificador,
            senha: campo("login-senha").value,
        }));
        limparSenhas();
        window.location.replace(usaDemonstracao ? "/revisao/" : "/");
    });
});

registrar.addEventListener("submit", evento => {
    evento.preventDefault();
    const senha = campo("registro-senha").value;
    const confirmacao = campo("registro-confirmacao");
    if (senha !== confirmacao.value) {
        confirmacao.setCustomValidity("Confirme a mesma senha.");
        confirmacao.reportValidity();
        return;
    }
    executar(evento.submitter, async () => {
        const novaConta = await chamarCRM("/api/auth/registrar", jsonCRM("POST", {
            usuario: campo("registro-usuario").value.trim(), senha,
        }));
        limparSenhas();
        campo("login-email").value = novaConta.usuario;
        window.history.replaceState(null, "", urlCRM("/login"));
        mostrar("entrar");
        campo("login-senha").focus();
        feedback("Conta criada. Entre com seu usuário e senha.");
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
for (const id of ["registro-senha", "registro-confirmacao"]) {
    campo(id).addEventListener("input", () => campo("registro-confirmacao").setCustomValidity(""));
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

if (paginaDemonstracao) {
    configurarIdentificador();
    mostrar("entrar", false);
}
if (new URLSearchParams(window.location.search).has("expirada")) feedback("Sua sessão terminou. Entre novamente.");
chamarCRM("/api/auth/opcoes").then(dados => {
    opcoes = dados;
    configurarIdentificador();
    if (paginaCadastro && opcoes.cadastro) {
        mostrar("registrar", false);
    } else if (!login.hidden) {
        mostrar("entrar", false);
        if (paginaCadastro) feedback("O cadastro de teste está fechado.", "erro");
    }
}).catch(() => {});
