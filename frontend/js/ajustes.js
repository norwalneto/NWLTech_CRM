const ajustesCampos = ["phone_number_id", "waba_id", "verify_token", "access_token", "app_secret"];
const ajustesCampo = nome => document.getElementById(`meta-${nome}`);

function mostrarAjustes() {
    document.querySelector('[data-action="copiar-webhook"]').disabled = true;
    document.getElementById("config-webhook-url").value = "";
    carregarConfiguracoesMetaSalvas();
}

async function carregarConfiguracoesMetaSalvas() {
    try {
        const dados = await apiCRM("/api/whatsapp/config");
        mostrarFeedback("meta-config-feedback");
        const empresa = dados.incorporado === true;
        const coexistencia = empresa ? dados : dados.coexistencia;
        document.getElementById("meta-config-empresa").hidden = !coexistencia;
        document.getElementById("meta-config-manual").hidden = empresa;
        document.getElementById("meta-config-manual-titulo").hidden = !dados.coexistencia;
        if (coexistencia) atualizarConexaoEmpresa(coexistencia, dados.canal_ativo);
        if (empresa) return;
        document.getElementById("config-webhook-url").value = new URL(urlCRM(dados.webhook), location.origin).href;
        document.querySelector('[data-action="copiar-webhook"]').disabled = false;
        document.getElementById("credenciais-meta").hidden = contaCRM.compartilhada;
        for (const nome of ajustesCampos) {
            const campo = ajustesCampo(nome);
            campo.value = dados[nome] || "";
            campo.disabled = dados.do_ambiente.includes(nome);
            if (campo.type === "password") {
                campo.placeholder = dados.configurados[nome] ? "Configurado" : "";
            }
        }
        const basicos = dados.configurados.phone_number_id && dados.configurados.waba_id && dados.configurados.access_token;
        const webhook = dados.configurados.verify_token && dados.configurados.app_secret;
        if (!coexistencia) {
            const estado = document.getElementById("meta-config-estado");
            estado.textContent = basicos && webhook ? "Campos preenchidos" : "Configuração pendente";
            estado.dataset.pronto = String(basicos && webhook);
        }
        document.getElementById("meta-testar").disabled = !basicos;
        const ativar = document.getElementById("meta-ativar");
        ativar.hidden = contaCRM.compartilhada;
        ativar.disabled = !basicos || !webhook || contaCRM.compartilhada;
    } catch (erro) {
        mostrarFeedback("meta-config-feedback", erro.message, "erro");
    }
}

function atualizarConexaoEmpresa(dados, canalAtivo) {
    const estado = document.getElementById("meta-config-estado");
    estado.textContent = dados.conectado ? "Coexistência conectada" : dados.vinculado ? "Reconexão necessária" : "Aguardando conexão";
    estado.dataset.pronto = String(dados.conectado);
    const numero = document.getElementById("meta-numero-empresa");
    const rotulo = [dados.nome_verificado, dados.telefone].filter(Boolean).join(" · ");
    numero.textContent = rotulo || "Conecte o número que você já usa no WhatsApp Business.";
    const conectar = document.getElementById("meta-conectar");
    conectar.hidden = !dados.disponivel;
    conectar.textContent = dados.vinculado ? "Reconectar WhatsApp" : "Conectar WhatsApp";
    document.getElementById("meta-disponibilidade").hidden = dados.disponivel;
    document.getElementById("meta-conectar-indisponivel").hidden = dados.disponivel;
    const atual = document.getElementById("meta-canal-atual");
    const trocar = document.getElementById("meta-trocar-canal");
    const administraCanal = Boolean(canalAtivo && dados.autorizado);
    atual.hidden = !administraCanal;
    trocar.hidden = !administraCanal;
    if (administraCanal) {
        const usaCoexistencia = canalAtivo === "incorporado";
        atual.textContent = usaCoexistencia
            ? "Atendimento pelo número conectado."
            : "Atendimento pelo canal manual.";
        trocar.textContent = usaCoexistencia ? "Usar canal manual" : "Usar número conectado";
        trocar.dataset.canal = usaCoexistencia ? "manual" : "incorporado";
    }
}

async function trocarCanalMeta(botao) {
    if (botao.disabled || !botao.dataset.canal) return;
    botao.disabled = true;
    try {
        await apiCRM("/api/whatsapp/config/canal", jsonCRM("POST", { canal: botao.dataset.canal }));
        history.replaceState(null, "", "/#ajustes");
        location.reload();
    } catch (erro) {
        mostrarFeedback("meta-config-feedback", erro.message, "erro");
        botao.disabled = false;
    }
}

async function convidarEmpresa(form) {
    const botao = form.querySelector("button[type=submit]");
    if (botao.disabled) return;
    botao.disabled = true;
    document.getElementById("empresa-convite-link").value = "";
    document.getElementById("empresa-convite-gerado").hidden = true;
    mostrarFeedback("empresa-convite-feedback");
    try {
        const email = document.getElementById("empresa-email").value.trim();
        const dados = await apiCRM("/api/empresas/convites", jsonCRM("POST", { email }));
        document.getElementById("empresa-convite-link").value = new URL(dados.caminho, location.origin).href;
        document.getElementById("empresa-convite-gerado").hidden = false;
        mostrarFeedback("empresa-convite-feedback", "Compartilhe o link com a pessoa convidada.", "sucesso");
    } catch (erro) {
        mostrarFeedback("empresa-convite-feedback", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}

async function copiarConvite() {
    const campo = document.getElementById("empresa-convite-link");
    if (!campo.value) return;
    try {
        await navigator.clipboard.writeText(campo.value);
        mostrarFeedback("empresa-convite-feedback", "Convite copiado.", "sucesso");
    } catch {
        campo.focus();
        campo.select();
        mostrarFeedback("empresa-convite-feedback", "Copie o link selecionado.");
    }
}

async function salvarConfiguracoesMeta(form) {
    const botao = form.querySelector("button[type=submit]");
    const payload = Object.fromEntries(ajustesCampos
        .map(nome => [nome, ajustesCampo(nome)])
        .filter(([, campo]) => !campo.disabled && campo.value.trim())
        .map(([nome, campo]) => [nome, campo.value.trim()]));
    if (!Object.keys(payload).length || botao.disabled) return;
    botao.disabled = true;
    try {
        await apiCRM("/api/whatsapp/config", jsonCRM("POST", payload));
        form.querySelectorAll("input[type=password]").forEach(campo => { campo.value = ""; });
        await carregarConfiguracoesMetaSalvas();
        mostrarFeedback("meta-config-feedback", "Ajustes do WhatsApp salvos.", "sucesso");
    } catch (erro) {
        mostrarFeedback("meta-config-feedback", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}

async function testarConfiguracoesMeta(botao) {
    if (botao.disabled) return;
    botao.disabled = true;
    mostrarFeedback("meta-config-feedback", "Consultando o número na Meta…");
    try {
        const dados = await apiCRM("/api/whatsapp/config/testar", { method: "POST" });
        const numero = `Número confirmado: ${dados.telefone || "ID válido"}.`;
        let mensagem = numero;
        if (dados.inscricao === true) mensagem += " Aplicativo inscrito na WABA. Envie uma resposta real para validar o webhook.";
        else if (dados.inscricao === false) mensagem += " Aplicativo ainda não inscrito. Clique em Ativar recebimento.";
        else if (dados.aviso_inscricao) mensagem += " Inscrição não verificada: " + dados.aviso_inscricao;
        else if (dados.aplicativos?.length) mensagem += " Apps inscritos: " + dados.aplicativos.join(", ") + ". Não foi possível identificar o app do token; use Ativar recebimento para confirmar.";
        else if (!contaCRM.compartilhada) mensagem += " Inscrição não confirmada. Use Ativar recebimento.";
        mostrarFeedback("meta-config-feedback", mensagem, dados.inscricao === true ? "sucesso" : "");
    } catch (erro) {
        mostrarFeedback("meta-config-feedback", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}


async function ativarRecebimentoMeta(botao) {
    if (botao.disabled || contaCRM.compartilhada) return;
    botao.disabled = true;
    mostrarFeedback("meta-config-feedback", "Inscrevendo o aplicativo na conta do WhatsApp…");
    try {
        const dados = await apiCRM("/api/whatsapp/config/ativar-recebimento", { method: "POST" });
        if (dados.inscricao !== true) throw new Error("A Meta não confirmou a inscrição.");
        mostrarFeedback("meta-config-feedback", "Meta confirmou a inscrição do aplicativo na WABA. Confira se o campo messages está assinado e envie uma resposta pelo WhatsApp para validar o recebimento.", "sucesso");
    } catch (erro) {
        mostrarFeedback("meta-config-feedback", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}

async function copiarWebhook() {
    const input = document.getElementById("config-webhook-url");
    try {
        await navigator.clipboard.writeText(input.value);
        mostrarFeedback("meta-config-feedback", "URL copiada.", "sucesso");
    } catch {
        input.focus();
        input.select();
        mostrarFeedback("meta-config-feedback", "Selecione e copie a URL do campo.");
    }
}

async function criarModeloMeta(form) {
    const botao = form.querySelector("button[type=submit]");
    const nome = document.getElementById("tpl-nome").value.trim().toLowerCase().replace(/[^a-z0-9_]/g, "_");
    const corpo = document.getElementById("tpl-corpo").value.trim();
    if (botao.disabled) return;
    botao.disabled = true;
    mostrarFeedback("tpl-resultado-msg", "Enviando modelo para a Meta…");
    try {
        const dados = await apiCRM("/api/whatsapp/criar-template", jsonCRM("POST", {
            nome, corpo, categoria: document.getElementById("tpl-categoria").value,
            idioma: document.getElementById("tpl-idioma").value,
        }));
        mostrarFeedback("tpl-resultado-msg", `Modelo ${nome} enviado. Status na Meta: ${rotuloStatusModelo(dados.status_meta)} (${dados.status_meta}).`, "sucesso");
        form.reset();
        await carregarCatalogoModelos(dados.template);
        document.getElementById("tpl-catalog-title").scrollIntoView({block: "start", behavior: "smooth"});
    } catch (erro) {
        mostrarFeedback("tpl-resultado-msg", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}

async function mudarSenhaCRM(form) {
    const botao = form.querySelector("button[type=submit]");
    const atual = document.getElementById("conta-senha-atual");
    const nova = document.getElementById("conta-senha-nova");
    const confirmar = document.getElementById("conta-senha-confirmacao");
    if (botao.disabled) return;
    if (nova.value !== confirmar.value) {
        mostrarFeedback("conta-feedback", "A confirmação precisa coincidir com a nova senha.", "erro");
        confirmar.focus();
        return;
    }
    botao.disabled = true;
    try {
        await apiCRM("/api/auth/senha", jsonCRM("POST", { senha_atual: atual.value, nova_senha: nova.value }));
        form.reset();
        location.replace(urlCRM("/login"));
    } catch (erro) {
        mostrarFeedback("conta-feedback", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}
