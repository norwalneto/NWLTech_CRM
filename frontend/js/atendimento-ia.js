let iaConfig = null;

function exibirConfigIA(dados) {
    iaConfig = dados;
    document.getElementById("ia-painel").hidden = false;
    document.getElementById("ia-modelo").value = dados.modelo;
    document.getElementById("ia-instrucoes").value = dados.instrucoes;
    document.getElementById("ia-conhecimento").value = dados.conhecimento;
    document.getElementById("ia-exemplos").value = dados.exemplos;
    document.getElementById("ia-chave-api").value = "";
    document.getElementById("ia-chave-api").disabled = dados.origem_chave === "ambiente";
    document.getElementById("ia-chave-status").textContent = dados.origem_chave === "ambiente"
        ? "Chave fornecida pelo ambiente do backend."
        : dados.chave_configurada ? "Chave cadastrada. Preencha o campo para substituí-la." : "Cadastre sua chave para testar o agente.";
    document.getElementById("ia-remover-chave").hidden = dados.origem_chave !== "crm";
    const auto = document.getElementById("ia-automatica");
    auto.checked = dados.automatica;
    auto.disabled = contaCRM.compartilhada || !dados.webhook_assinado;
    document.getElementById("ia-automatica-status").textContent = contaCRM.compartilhada
        ? "Use o simulador para testar o atendimento com sua chave nesta conta de demonstração."
        : dados.webhook_assinado
        ? "Use em mensagens recebidas na janela de atendimento. O agente pausa ao encaminhar para uma pessoa."
        : "Informe a chave secreta do app da Meta em Ajustes para liberar a automação.";
    atualizarControlesIAConversa();
}

async function abrirAjustesIA() {
    try {
        exibirConfigIA(await apiCRM("/api/ia/config"));
        mostrarFeedback("ia-feedback");
    } catch (erro) {
        mostrarFeedback("ia-feedback", erro.message, "erro");
    }
}

async function salvarAjustesIA(remover = false) {
    const botao = document.getElementById("ia-salvar");
    if (botao.disabled) return;
    const dados = {
        modelo: document.getElementById("ia-modelo").value.trim(),
        instrucoes: document.getElementById("ia-instrucoes").value.trim(),
        conhecimento: document.getElementById("ia-conhecimento").value.trim(),
        exemplos: document.getElementById("ia-exemplos").value.trim(),
        automatica: !remover && document.getElementById("ia-automatica").checked,
        remover_chave: remover,
    };
    const chave = document.getElementById("ia-chave-api").value.trim();
    if (chave && !remover) dados.chave_api = chave;
    botao.disabled = true;
    try {
        const salvo = await apiCRM("/api/ia/config", jsonCRM("PUT", dados));
        exibirConfigIA(salvo);
        mostrarFeedback("ia-feedback", remover ? "Chave removida. Respostas automáticas pausadas." : "Ajustes de IA salvos.", "sucesso");
    } catch (erro) {
        mostrarFeedback("ia-feedback", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}

function removerChaveIA() {
    const botao = document.getElementById("ia-remover-chave");
    if (botao.textContent === "Confirmar remoção") {
        botao.textContent = "Remover chave cadastrada";
        salvarAjustesIA(true);
    } else {
        botao.textContent = "Confirmar remoção";
    }
}

async function testarAtendimentoIA() {
    const botao = document.getElementById("ia-testar");
    if (botao.disabled) return;
    const mensagem = document.getElementById("ia-mensagem-teste").value.trim();
    if (!mensagem) return;
    botao.disabled = true;
    mostrarFeedback("ia-resposta-teste", "Preparando resposta…");
    try {
        const dados = await apiCRM("/api/ia/testar", jsonCRM("POST", { mensagem }));
        mostrarFeedback("ia-resposta-teste", dados.resposta + (dados.transferir ? "\n\nEncaminhamento à equipe" : ""));
    } catch (erro) {
        mostrarFeedback("ia-resposta-teste", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}

function atualizarControlesIAConversa() {
    const botao = document.getElementById("wa-ai-pause");
    const conversa = atendimentoWhatsApp.ativa;
    botao.hidden = contaCRM?.compartilhada || !conversa || !iaConfig?.automatica || atendimentoWhatsApp.rascunhos.has(conversa.id);
    botao.textContent = conversa?.ia_pausada ? "Retomar IA" : "Pausar IA";
}

async function pedirRascunhoIA() {
    const conversa = atendimentoWhatsApp.ativa;
    const botao = document.getElementById("wa-ai-draft");
    if (!conversa || botao.disabled) return;
    if (atendimentoWhatsApp.rascunhos.has(conversa.id)) {
        mostrarFeedback("wa-chat-feedback", "A sugestão usa uma mensagem já recebida nesta conversa.");
        return;
    }
    botao.disabled = true;
    mostrarFeedback("wa-chat-feedback", "Preparando resposta…");
    try {
        const dados = await apiCRM(`/api/ia/conversas/${encodeURIComponent(conversa.id)}/sugerir`,
            jsonCRM("POST", {}));
        const atual = atendimentoWhatsApp.mensagensDigitadas.get(conversa.id) || "";
        const texto = [atual.trim(), dados.resposta].filter(Boolean).join("\n\n").slice(0, 4096);
        atendimentoWhatsApp.mensagensDigitadas.set(conversa.id, texto);
        if (atendimentoWhatsApp.ativa?.id !== conversa.id) return;
        const input = document.getElementById("wa-input-mensagem");
        input.value = texto;
        input.focus();
        mostrarFeedback("wa-chat-feedback", dados.transferir
            ? "A IA sugere encaminhar para a equipe. Revise o rascunho antes de enviar."
            : "Rascunho pronto. Revise a resposta antes de enviar.", "sucesso");
    } catch (erro) {
        if (atendimentoWhatsApp.ativa?.id === conversa.id) mostrarFeedback("wa-chat-feedback", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}

async function alternarPausaIA() {
    const conversa = atendimentoWhatsApp.ativa;
    const botao = document.getElementById("wa-ai-pause");
    if (!conversa || botao.disabled) return;
    botao.disabled = true;
    try {
        const { pausada } = await apiCRM(`/api/ia/conversas/${encodeURIComponent(conversa.id)}`,
            jsonCRM("PATCH", { pausada: !conversa.ia_pausada }));
        if (atendimentoWhatsApp.ativa?.id !== conversa.id) return;
        atendimentoWhatsApp.ativa.ia_pausada = pausada;
        mostrarFeedback("wa-chat-feedback", pausada ? "IA pausada nesta conversa." : "IA ativa para as próximas mensagens.");
        atualizarControlesIAConversa();
    } catch (erro) {
        if (atendimentoWhatsApp.ativa?.id === conversa.id) mostrarFeedback("wa-chat-feedback", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}
