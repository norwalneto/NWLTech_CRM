const ativarEmpresa = document.getElementById("ativar-empresa");
const senhaEmpresa = document.getElementById("empresa-nova-senha");
const confirmarSenhaEmpresa = document.getElementById("empresa-confirmar-senha");
const retornoEmpresa = document.getElementById("empresa-retorno");
let conviteEmpresa = location.hash.slice(1);

function exibirRetornoEmpresa(texto, tipo) {
    retornoEmpresa.textContent = texto;
    retornoEmpresa.dataset.tipo = tipo;
    retornoEmpresa.hidden = false;
}

if (/^[A-Za-z0-9_-]{43}$/.test(conviteEmpresa)) {
    history.replaceState(null, "", "/cadastro-empresa");
    ativarEmpresa.hidden = false;
} else {
    conviteEmpresa = "";
    exibirRetornoEmpresa("Abra o link do convite gerado pela NWL Tech.", "erro");
}

for (const campoSenha of [senhaEmpresa, confirmarSenhaEmpresa]) {
    campoSenha.addEventListener("input", () => confirmarSenhaEmpresa.setCustomValidity(""));
}

ativarEmpresa.addEventListener("submit", async evento => {
    evento.preventDefault();
    const botao = ativarEmpresa.querySelector("button");
    if (!conviteEmpresa || botao.disabled) return;
    if (senhaEmpresa.value !== confirmarSenhaEmpresa.value) {
        confirmarSenhaEmpresa.setCustomValidity("Confirme a mesma senha.");
        confirmarSenhaEmpresa.reportValidity();
        return;
    }

    botao.disabled = true;
    exibirRetornoEmpresa("Ativando conta…", "");
    try {
        const conta = await chamarCRM("/api/empresas/convites/aceitar", jsonCRM("POST", {
            convite: conviteEmpresa, senha: senhaEmpresa.value,
        }));
        conviteEmpresa = "";
        ativarEmpresa.reset();
        ativarEmpresa.hidden = true;
        exibirRetornoEmpresa(`Conta ativada. Entre com ${conta.email} e a senha criada.`, "sucesso");
        document.querySelector('a[href="/login"]').textContent = "Ir para o login";
    } catch (erro) {
        exibirRetornoEmpresa(erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
});
