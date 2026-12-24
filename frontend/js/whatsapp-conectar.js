const abrirMeta = document.getElementById("continuar-meta");
const escolhaNumero = document.getElementById("escolher-numero");
const numerosMeta = document.getElementById("numeros-meta");
let tentativaEscolha;
const retornoMeta = document.getElementById("conexao-status");
const origensMeta = new Set([
    "https://www.facebook.com", "https://web.facebook.com", "https://m.facebook.com", "https://business.facebook.com",
]);
const idMeta = /^[0-9]{5,32}$/;
let sessaoMeta;
let fluxoMeta;
let sdkMeta;

function statusConexao(mensagem = "", tipo = "") {
    retornoMeta.textContent = mensagem;
    retornoMeta.dataset.tipo = tipo;
    retornoMeta.hidden = !mensagem;
}

function carregarSdkMeta(config) {
    if (!sdkMeta) {
        sdkMeta = new Promise((resolve, reject) => {
            const script = document.createElement("script");
            script.src = "https://connect.facebook.net/pt_BR/sdk.js";
            script.async = true;
            const falhar = () => {
                clearTimeout(espera);
                script.remove();
                delete window.fbAsyncInit;
                reject(new Error("O SDK da Meta não carregou. Confira sua conexão e tente novamente."));
            };
            const espera = setTimeout(falhar, 15_000);
            window.fbAsyncInit = () => {
                clearTimeout(espera);
                delete window.fbAsyncInit;
                try {
                    FB.init({ appId: config.app_id, autoLogAppEvents: false, xfbml: false, version: config.versao });
                    resolve();
                } catch (erro) {
                    reject(erro);
                }
            };
            script.onerror = falhar;
            document.head.append(script);
        }).catch(erro => {
            sdkMeta = undefined;
            throw erro;
        });
    }
    return sdkMeta;
}

async function prepararConexao() {
    abrirMeta.disabled = true;
    statusConexao("Preparando a conexão…");
    try {
        const config = await chamarCRM("/api/whatsapp/incorporado/iniciar", { method: "POST" });
        await carregarSdkMeta(config);
        sessaoMeta = config;
        abrirMeta.disabled = false;
        abrirMeta.textContent = "Continuar com a Meta";
        statusConexao();
    } catch (erro) {
        if (erro.status === 401) {
            location.replace("/login?expirada=1");
            return;
        }
        mostrarTentativaFalhou(erro.message);
    }
}

function mostrarTentativaFalhou(mensagem) {
    clearTimeout(fluxoMeta?.espera);
    fluxoMeta = undefined;
    sessaoMeta = undefined;
    tentativaEscolha = undefined;
    escolhaNumero.hidden = true;
    abrirMeta.hidden = false;
    abrirMeta.disabled = false;
    abrirMeta.textContent = "Tentar novamente";
    statusConexao(mensagem, "erro");
}

async function concluirConexao(fluxo) {
    if (fluxo !== fluxoMeta || fluxo.enviando || !fluxo.codigo || !fluxo.dados) return;
    fluxo.enviando = true;
    clearTimeout(fluxo.espera);
    statusConexao("Validando o número e o recebimento de mensagens…");
    try {
        const canal = await chamarCRM("/api/whatsapp/incorporado/concluir", jsonCRM("POST", {
            tentativa: sessaoMeta.tentativa, codigo: fluxo.codigo, ...fluxo.dados,
        }));
        if (canal.tentativa_escolha) {
            tentativaEscolha = canal.tentativa_escolha;
            numerosMeta.replaceChildren(new Option("Selecione o número", ""));
            for (const numero of canal.numeros) {
                const rotulo = [numero.display_phone_number || numero.id, numero.verified_name].filter(Boolean).join(" · ");
                numerosMeta.add(new Option(rotulo, numero.id));
            }
            abrirMeta.hidden = true;
            escolhaNumero.hidden = false;
            statusConexao();
            numerosMeta.focus();
        } else {
            exibirConexao(canal);
        }
    } catch (erro) {
        mostrarTentativaFalhou(erro.message);
    } finally {
        fluxo.codigo = "";
    }
}

function exibirConexao(canal) {
    statusConexao(canal.telefone ? `WhatsApp ${canal.telefone} conectado por coexistência.` : "WhatsApp conectado por coexistência.", "sucesso");
    abrirMeta.hidden = true;
    escolhaNumero.hidden = true;
    document.querySelector('a[href="/#ajustes"]').textContent = "Ver conexão em Ajustes";
}

escolhaNumero.addEventListener("submit", async evento => {
    evento.preventDefault();
    if (!tentativaEscolha) return;
    const tentativa = tentativaEscolha;
    tentativaEscolha = undefined;
    const botao = escolhaNumero.querySelector("button");
    botao.disabled = true;
    statusConexao("Conectando o número selecionado…");
    try {
        const canal = await chamarCRM("/api/whatsapp/incorporado/selecionar-numero", jsonCRM("POST", {
            tentativa, phone_number_id: numerosMeta.value,
        }));
        exibirConexao(canal);
    } catch (erro) {
        mostrarTentativaFalhou(erro.message);
    } finally {
        botao.disabled = false;
    }
});

window.addEventListener("message", evento => {
    const fluxo = fluxoMeta;
    if (!fluxo || fluxo.enviando || !origensMeta.has(evento.origin)) return;
    let mensagem;
    try {
        mensagem = typeof evento.data === "string" ? JSON.parse(evento.data) : evento.data;
    } catch {
        return;
    }
    if (mensagem?.type !== "WA_EMBEDDED_SIGNUP") return;
    if (mensagem.event === "CANCEL" || mensagem.event === "ERROR") {
        mostrarTentativaFalhou("A conexão foi interrompida na Meta. Tente novamente pelo CRM.");
        return;
    }
    if (mensagem.event === "FINISH" || mensagem.event === "FINISH_WHATSAPP_BUSINESS_APP_ONBOARDING") {
        const wabaId = String(mensagem.data?.waba_id ?? "");
        const phoneId = String(mensagem.data?.phone_number_id ?? "");
        if (!idMeta.test(wabaId) || (phoneId && !idMeta.test(phoneId))) {
            mostrarTentativaFalhou("A Meta não identificou a conta do WhatsApp. Confira a conta selecionada.");
            return;
        }
        fluxo.dados = { waba_id: wabaId, phone_number_id: phoneId || null };
        concluirConexao(fluxo);
    }
});

abrirMeta.addEventListener("click", () => {
    if (!sessaoMeta) {
        prepararConexao();
        return;
    }
    abrirMeta.disabled = true;
    statusConexao("Conclua a autorização na janela da Meta.");
    const fluxo = {};
    fluxoMeta = fluxo;
    fluxo.espera = setTimeout(() => mostrarTentativaFalhou("A janela da Meta demorou a responder. Abra uma nova tentativa."), 14 * 60_000);
    try {
        FB.login(resposta => {
            if (fluxo !== fluxoMeta || fluxo.enviando) return;
            fluxo.codigo = resposta?.authResponse?.code;
            if (!fluxo.codigo) {
                mostrarTentativaFalhou("A autorização não foi concluída. Clique em Concluir na Meta.");
                return;
            }
            clearTimeout(fluxo.espera);
            fluxo.espera = setTimeout(() => mostrarTentativaFalhou("A Meta não retornou os dados da conta. Confira o domínio permitido na configuração."), 20_000);
            concluirConexao(fluxo);
        }, {
            config_id: sessaoMeta.config_id,
            response_type: "code",
            override_default_response_type: true,
            extras: { setup: {}, featureType: "whatsapp_business_app_onboarding", sessionInfoVersion: "3" },
        });
    } catch {
        mostrarTentativaFalhou("A janela da Meta não abriu. Permita pop-ups para o CRM e tente novamente.");
    }
});

prepararConexao();
