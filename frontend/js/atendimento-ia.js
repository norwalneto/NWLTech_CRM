let iaConfig = null;
let consultaMateriaisIA = 0;
let alterandoMateriaisIA = false;

function exibirConfigIA(dados) {
    if (iaConfig === null && !dados.chave_configurada) document.getElementById("ia-conexao").open = true;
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
    if (!dados.modelo) {
        document.getElementById("ia-conexao").open = true;
        document.getElementById("ia-modelo").focus();
        mostrarFeedback("ia-feedback", "Informe o modelo de IA.", "erro");
        return;
    }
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

function renderizarMateriaisIA(materiais) {
    const lista = document.getElementById("ia-materiais-lista");
    const formatar = new Intl.NumberFormat("pt-BR", { maximumFractionDigits: 1 });
    lista.innerHTML = materiais.map(material => {
        const nome = escaparHtml(material.nome);
        const tamanho = material.tamanho < 1024 ? `${material.tamanho} bytes` : `${formatar.format(material.tamanho / 1024)} KB`;
        return `<li class="ai-material-row">
            <div><strong>${nome}</strong><small>${tamanho}</small></div>
            <div class="ai-file-actions">
                <button type="button" class="inbox-subtle" data-action="confirmar-material-ia" data-iniciar
                    aria-label="Remover ${nome}">Remover</button>
                <button type="button" class="inbox-subtle" data-action="confirmar-material-ia" data-cancelar hidden>Cancelar</button>
                <button type="button" class="inbox-subtle" data-action="remover-material-ia" data-confirmar
                    data-id="${escaparHtml(material.id)}" hidden>Confirmar remoção</button>
            </div>
        </li>`;
    }).join("");
    lista.hidden = materiais.length === 0;
    document.getElementById("ia-materiais-vazio").hidden = materiais.length > 0;
}

async function carregarMateriaisIA() {
    const consulta = ++consultaMateriaisIA;
    try {
        const { materiais } = await apiCRM("/api/ia/materiais");
        if (consulta !== consultaMateriaisIA) return false;
        renderizarMateriaisIA(materiais);
        mostrarFeedback("ia-materiais-feedback");
        return true;
    } catch (erro) {
        if (consulta === consultaMateriaisIA) mostrarFeedback("ia-materiais-feedback", erro.message, "erro");
        return false;
    }
}

function selecionarMateriaisIA() {
    const arquivos = Array.from(document.getElementById("ia-arquivos").files);
    document.getElementById("ia-adicionar-arquivos").disabled = alterandoMateriaisIA || arquivos.length === 0;
    mostrarFeedback("ia-arquivos-selecionados", arquivos.length > 3 ? `${arquivos.length} arquivos selecionados`
        : arquivos.map(arquivo => arquivo.name).join(" · "));
}

async function enviarMateriaisIA() {
    const input = document.getElementById("ia-arquivos");
    const arquivos = Array.from(input.files);
    if (alterandoMateriaisIA || !arquivos.length) return;
    const feedback = "ia-materiais-feedback";
    if (arquivos.length > 12) {
        mostrarFeedback(feedback, "Selecione até 12 arquivos por vez.", "erro");
        return;
    }
    alterandoMateriaisIA = true;
    input.disabled = true;
    selecionarMateriaisIA();
    mostrarFeedback(feedback, "Adicionando materiais…");
    const falhas = [];
    let adicionados = 0;
    try {
        for (const arquivo of arquivos) {
            try {
                if (arquivo.size > 128 * 1024) throw new Error("O limite por arquivo é de 128 KB.");
                await apiCRM("/api/ia/materiais", {
                    method: "POST",
                    headers: { "Content-Type": "application/octet-stream", "X-CRM-File-Name": encodeURIComponent(arquivo.name) },
                    body: arquivo,
                });
                adicionados++;
            } catch (erro) {
                falhas.push(`${arquivo.name} — ${erro.message}`);
            }
        }
        input.value = "";
        if (await carregarMateriaisIA()) {
            const sucesso = adicionados === 1 ? "1 arquivo adicionado." : adicionados ? `${adicionados} arquivos adicionados.` : "";
            mostrarFeedback(feedback, [sucesso, ...falhas].filter(Boolean).join("\n"), falhas.length ? "erro" : "sucesso");
        }
    } finally {
        alterandoMateriaisIA = false;
        input.disabled = false;
        selecionarMateriaisIA();
    }
}

function alternarRemocaoMaterialIA(botao) {
    const grupo = botao.parentElement;
    const inicio = grupo.querySelector("[data-iniciar]");
    const cancelar = grupo.querySelector("[data-cancelar]");
    const confirmar = grupo.querySelector("[data-confirmar]");
    const aberta = botao === inicio;
    inicio.hidden = aberta;
    cancelar.hidden = confirmar.hidden = !aberta;
    (aberta ? confirmar : inicio).focus();
}

async function removerMaterialIA(botao) {
    if (alterandoMateriaisIA || botao.disabled) return;
    const feedback = "ia-materiais-feedback";
    alterandoMateriaisIA = true;
    botao.disabled = true;
    selecionarMateriaisIA();
    try {
        await apiCRM(`/api/ia/materiais/${encodeURIComponent(botao.dataset.id)}`, { method: "DELETE" });
        if (await carregarMateriaisIA()) {
            mostrarFeedback(feedback, "Material removido da base de atendimento.", "sucesso");
            document.getElementById("ia-arquivos").focus();
        }
    } catch (erro) {
        mostrarFeedback(feedback, erro.message, "erro");
    } finally {
        alterandoMateriaisIA = false;
        botao.disabled = false;
        selecionarMateriaisIA();
    }
}

async function testarAtendimentoIA() {
    const botao = document.getElementById("ia-testar");
    if (botao.disabled) return;
    const mensagem = document.getElementById("ia-mensagem-teste").value.trim();
    if (!mensagem) return;
    botao.disabled = true;
    mostrarFeedback("ia-fontes-teste");
    mostrarFeedback("ia-resposta-teste", "Preparando resposta…");
    try {
        const dados = await apiCRM("/api/ia/testar", jsonCRM("POST", { mensagem }));
        mostrarFeedback("ia-resposta-teste", dados.resposta + (dados.transferir ? "\n\nEncaminhamento à equipe" : ""));
        const arquivos = dados.materiais_consultados || [];
        if (arquivos.length) mostrarFeedback("ia-fontes-teste", `Materiais consultados · ${arquivos.join(" · ")}`);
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
