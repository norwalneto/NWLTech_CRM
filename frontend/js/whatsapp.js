const atendimentoWhatsApp = {
    conversas: [],
    rascunhos: new Map(),
    mensagensDigitadas: new Map(),
    ativa: null,
    filtro: "TODOS",
    modo: "conversas",
    buscaNovaConversa: false,
    buscaEnvio: false,
    destino: null,
    modelos: new Map(),
    timer: null,
    atualizando: false,
    enviando: false,
    revisao: 0,
    marcando: new Set(),
    htmlHistorico: "",
};

const STATUS_WHATSAPP = {
    accepted: "Aceita pela Meta", sent: "Enviada", delivered: "Entregue", read: "Lida", failed: "Falha na entrega",
};

function numeroWhatsApp(valor) {
    const bruto = String(valor || "").trim();
    let digitos = normalizarTelefone(bruto);
    if (bruto.startsWith("00")) digitos = digitos.slice(2);
    else if (!bruto.startsWith("+") && (digitos.length === 10 || digitos.length === 11)) digitos = "55" + digitos;
    return digitos.length >= 8 && digitos.length <= 15 ? digitos : "";
}

function varianteCelularBR(numero) {
    if (/^55[1-9][1-9][6-9]\d{7}$/.test(numero)) return numero.slice(0, 4) + "9" + numero.slice(4);
    if (/^55[1-9][1-9]9[6-9]\d{7}$/.test(numero)) return numero.slice(0, 4) + numero.slice(5);
    return "";
}

function telefonesEquivalentes(a, b) {
    return Boolean(a && b && (a === b || varianteCelularBR(a) === b));
}

function exibirTelefone(valor) {
    const digitos = normalizarTelefone(valor);
    if (!digitos) return "";
    if (/^55\d{10,11}$/.test(digitos)) {
        const local = digitos.slice(4);
        return `+55 (${digitos.slice(2, 4)}) ${local.slice(0, -4)}-${local.slice(-4)}`;
    }
    return "+" + digitos;
}

function horaDaMensagem(m) {
    if (!m?.instante) return m?.hora || "";
    return new Intl.DateTimeFormat("pt-BR", { hour: "2-digit", minute: "2-digit" }).format(m.instante * 1000);
}

function dataDaMensagem(m) {
    if (!m.instante) return "Histórico anterior";
    const data = new Date(m.instante * 1000);
    const hoje = new Date();
    if (hoje.toDateString() === data.toDateString()) return "Hoje";
    hoje.setDate(hoje.getDate() - 1);
    if (hoje.toDateString() === data.toDateString()) return "Ontem";
    return new Intl.DateTimeFormat("pt-BR", { day: "numeric", month: "short", year: "numeric" }).format(data);
}

function abaWhatsAppVisivel() {
    return document.getElementById("tab-chat").classList.contains("active")
        && atendimentoWhatsApp.modo === "conversas" && !document.hidden;
}

function ajustarSincronizacaoWhatsApp() {
    const wa = atendimentoWhatsApp;
    clearInterval(wa.timer);
    wa.timer = abaWhatsAppVisivel() ? setInterval(carregarConversasWhatsApp, 4000) : null;
}

function mudarSubAbaWhatsApp(modo) {
    atendimentoWhatsApp.modo = modo;
    for (const aba of ["conversas", "envios", "modelos"]) {
        const ativa = modo === aba;
        document.getElementById(`wa-view-${aba}`).hidden = !ativa;
        const botao = document.getElementById(`wa-tab-btn-${aba}`);
        botao.classList.toggle("active", ativa);
        botao.setAttribute("aria-pressed", String(ativa));
    }
    if (modo === "conversas") carregarConversasWhatsApp();
    else if (modo === "envios") {
        renderizarContatosEnvio();
        carregarTemplatesMeta();
    } else if (modo === "modelos") carregarCatalogoModelos();
    ajustarSincronizacaoWhatsApp();
}

async function carregarConversasWhatsApp() {
    const wa = atendimentoWhatsApp;
    if (wa.atualizando || !abaWhatsAppVisivel()) return;
    wa.atualizando = true;
    const revisao = wa.revisao;
    try {
        const dados = await apiCRM("/api/whatsapp/conversas?resumo=true&estado=todas");
        if (wa.revisao !== revisao) return;
        wa.conversas = dados.conversas || [];
        for (const [id, rascunho] of wa.rascunhos) {
            const confirmada = wa.conversas.find(conv => conv.id === id || telefonesEquivalentes(conv.telefone, rascunho.telefone));
            if (!confirmada) continue;
            wa.rascunhos.delete(id);
            if (wa.ativa?.id === id) {
                const texto = wa.mensagensDigitadas.get(id);
                if (texto && id !== confirmada.id) {
                    wa.mensagensDigitadas.delete(id);
                    wa.mensagensDigitadas.set(confirmada.id, texto);
                }
                wa.ativa = { mensagens: [], ...confirmada };
            }
        }
        renderizarConversasWhatsApp();
        if (wa.ativa) await atualizarConversaAtiva(revisao);
        mostrarFeedback("wa-sync-status");
    } catch (erro) {
        if (wa.revisao === revisao) mostrarFeedback("wa-sync-status", "Aguardando conexão com o CRM.", "erro");
    } finally {
        wa.atualizando = false;
    }
}

async function atualizarConversaAtiva(revisao = atendimentoWhatsApp.revisao) {
    const wa = atendimentoWhatsApp;
    const id = wa.ativa?.id;
    if (!id || wa.rascunhos.has(id)) return;
    const { conversa } = await apiCRM(`/api/whatsapp/conversas/${encodeURIComponent(id)}`);
    if (wa.ativa?.id !== id || wa.revisao !== revisao) return;
    wa.ativa = conversa;
    const resumo = wa.conversas.find(conv => conv.id === id);
    if (resumo) Object.assign(resumo, conversa);
    sincronizarFiltroDaConversa(conversa);
    renderizarConversaAtiva();
    marcarConversaLida(conversa);
}

function selecionarFiltroConversa(filtro) {
    const wa = atendimentoWhatsApp;
    wa.buscaNovaConversa = false;
    wa.filtro = filtro;
    for (const btn of document.querySelectorAll(".inbox-filter-chips button")) {
        const ativo = btn.dataset.filtro === filtro;
        btn.classList.toggle("active", ativo);
        btn.setAttribute("aria-pressed", String(ativo));
    }
    mostrarFeedback("wa-arquivo-feedback");
    if (wa.ativa && Boolean(wa.ativa.arquivada) !== (filtro === "ARQUIVADAS")) voltarParaListaConversas();
    else renderizarConversasWhatsApp();
}

function sincronizarFiltroDaConversa(conversa) {
    if (Boolean(conversa.arquivada) !== (atendimentoWhatsApp.filtro === "ARQUIVADAS")) {
        selecionarFiltroConversa(conversa.arquivada ? "ARQUIVADAS" : "TODOS");
    }
}

function renderizarConversasWhatsApp() {
    const wa = atendimentoWhatsApp;
    const lista = document.getElementById("wa-lista-conversas");
    const termo = document.getElementById("wa-filtro-busca").value;
    const mostraContatos = renderizarContatosNasConversas(termo);
    const contatos = [...wa.rascunhos.values(), ...wa.conversas].filter(conv => {
        if (Boolean(conv.arquivada) !== (wa.filtro === "ARQUIVADAS")) return false;
        if (!bateBusca(termo, [conv.nome], [conv.telefone])) return false;
        if (wa.filtro === "NAO_LIDAS") return conv.nao_lidas > 0;
        if (wa.filtro === "AGUARDANDO") return conv.ultima_direcao === "received";
        if (wa.filtro === "JANELA_24H") return conv.janela_24h;
        return true;
    });
    lista.hidden = wa.buscaNovaConversa || (mostraContatos && !contatos.length);
    if (lista.hidden) return;
    const vazio = !termo && wa.filtro === "ARQUIVADAS" ? "Nenhuma conversa arquivada."
        : !termo && wa.filtro === "TODOS" ? "As mensagens recebidas aparecem aqui." : "Nenhuma conversa encontrada.";
    lista.innerHTML = contatos.map(conv => {
        const ativa = conv.id === wa.ativa?.id;
        return `<button type="button" class="inbox-row${ativa ? " selected" : ""}" data-conversa="${escaparHtml(conv.id)}" aria-current="${ativa}">
            <span class="inbox-avatar" aria-hidden="true">${escaparHtml(obterIniciais(conv.nome))}</span>
            <span class="inbox-row-text">
                <strong>${escaparHtml(conv.nome)}</strong>
                <span>${escaparHtml(conv.ultima_mensagem || exibirTelefone(conv.telefone) || "Conversa nova")}</span>
            </span>
            <span class="inbox-row-meta">
                <span>${horaDaMensagem(conv)}</span>
                ${conv.nao_lidas > 0 ? `<span class="inbox-unread" aria-label="${Number(conv.nao_lidas)} não lidas">${Number(conv.nao_lidas)}</span>` : ""}
            </span>
        </button>`;
    }).join("") || `<p class="inbox-empty">${vazio}</p>`;
}

async function marcarConversaLida(conversa) {
    const wa = atendimentoWhatsApp;
    if (!abaWhatsAppVisivel() || !conversa.nao_lidas || wa.marcando.has(conversa.id)) return;
    const mensagemId = conversa.mensagens.reduce((maior, m) => Math.max(maior, Number(m.id) || 0), 0);
    if (!mensagemId) return;
    wa.marcando.add(conversa.id);
    try {
        await apiCRM(`/api/whatsapp/conversas/${encodeURIComponent(conversa.id)}/ler`, jsonCRM("POST", { mensagem_id: mensagemId }));
        const resumo = wa.conversas.find(conv => conv.id === conversa.id);
        if (resumo && resumo.ultimo_id === conversa.ultimo_id) resumo.nao_lidas = 0;
        renderizarConversasWhatsApp();
    } catch {
        // A próxima sincronização recupera a contagem do backend.
    } finally {
        wa.marcando.delete(conversa.id);
    }
}

function abrirConversaWhatsApp(id) {
    const wa = atendimentoWhatsApp;
    const resumo = wa.rascunhos.get(id) || wa.conversas.find(conv => conv.id === id);
    if (!resumo) return;
    wa.revisao++;
    wa.ativa = { mensagens: [], ...resumo };
    sincronizarFiltroDaConversa(wa.ativa);
    document.getElementById("wa-view-conversas").classList.add("com-conversa");
    document.getElementById("wa-thread-empty").hidden = true;
    document.getElementById("wa-thread-view").hidden = false;
    document.getElementById("wa-templates-drawer").hidden = true;
    document.getElementById("wa-history-search").hidden = true;
    document.getElementById("wa-busca-mensagens").value = "";
    document.getElementById("wa-input-mensagem").value = wa.mensagensDigitadas.get(id) || "";
    mostrarFeedback("wa-chat-feedback");
    renderizarConversaAtiva(true);
    renderizarConversasWhatsApp();
    atualizarConversaAtiva().catch(() => {
        if (wa.ativa?.id === id) mostrarFeedback("wa-chat-feedback", "Histórico indisponível. A sincronização vai tentar novamente.", "erro");
    });
}

function voltarParaListaConversas() {
    atendimentoWhatsApp.revisao++;
    atendimentoWhatsApp.ativa = null;
    document.getElementById("wa-view-conversas").classList.remove("com-conversa");
    document.getElementById("wa-thread-view").hidden = true;
    document.getElementById("wa-thread-empty").hidden = false;
    renderizarConversasWhatsApp();
}

function renderizarConversaAtiva(rolar = false) {
    const conv = atendimentoWhatsApp.ativa;
    if (!conv) return;
    document.getElementById("wa-thread-avatar").textContent = obterIniciais(conv.nome);
    document.getElementById("wa-chat-contato-nome").textContent = conv.nome;
    document.getElementById("wa-chat-contato-info").textContent = exibirTelefone(telefoneCompletoConversa(conv)) || "Contato do WhatsApp";
    const indicador = document.getElementById("wa-janela-badge");
    indicador.textContent = conv.janela_24h ? "Janela aberta" : "Use um modelo";
    indicador.dataset.aberta = String(Boolean(conv.janela_24h));
    const botaoArquivo = document.getElementById("wa-arquivar-conversa");
    botaoArquivo.hidden = atendimentoWhatsApp.rascunhos.has(conv.id);
    botaoArquivo.textContent = conv.arquivada ? "Reabrir" : "Arquivar";
    document.getElementById("wa-arquivo-info").hidden = !conv.arquivada;
    mostrarFeedback("wa-arquivo-motivo", conv.motivo_arquivamento);
    atualizarControlesIAConversa();
    renderizarMensagensConversaAtiva(rolar);
}

function alternarArquivoWhatsApp(botao) {
    const wa = atendimentoWhatsApp;
    const conversa = wa.ativa;
    if (!conversa || wa.rascunhos.has(conversa.id)) return;
    if (conversa.arquivada) {
        salvarArquivamentoWhatsApp(conversa.id, false, "", botao);
        return;
    }
    const dialogo = document.getElementById("wa-arquivo-dialogo");
    const form = dialogo.querySelector("form");
    form.reset();
    form.dataset.conversa = conversa.id;
    mostrarFeedback("wa-arquivo-dialogo-feedback");
    dialogo.showModal();
}

function arquivarConversaWhatsApp(form) {
    const motivo = document.getElementById("wa-arquivo-observacao").value.trim();
    salvarArquivamentoWhatsApp(form.dataset.conversa, true, motivo, form.querySelector('[type="submit"]'));
}

async function salvarArquivamentoWhatsApp(id, arquivada, motivo, botao) {
    if (!id || botao.disabled) return;
    const wa = atendimentoWhatsApp;
    const dialogo = document.getElementById("wa-arquivo-dialogo");
    const feedback = arquivada ? "wa-arquivo-dialogo-feedback" : "wa-chat-feedback";
    botao.disabled = true;
    mostrarFeedback(feedback);
    mostrarFeedback("wa-arquivo-feedback");
    try {
        const { conversa } = await apiCRM(`/api/whatsapp/conversas/${encodeURIComponent(id)}/arquivamento`,
            jsonCRM("PUT", { arquivada, motivo }));
        wa.revisao++;
        wa.conversas = wa.conversas.map(item => item.id === id ? conversa : item);
        if (arquivada && dialogo.querySelector("form").dataset.conversa === id) dialogo.close();
        if (wa.ativa?.id === id) {
            if (arquivada && conversa.arquivada) {
                voltarParaListaConversas();
                document.getElementById("wa-filtro-arquivadas").focus();
            } else {
                wa.ativa = conversa;
                sincronizarFiltroDaConversa(conversa);
                renderizarConversaAtiva();
                document.getElementById("wa-mensagens-box").focus();
            }
        }
        renderizarConversasWhatsApp();
        const mensagem = conversa.arquivada ? "Conversa arquivada." : "Conversa na lista principal.";
        mostrarFeedback(wa.ativa?.id === id ? "wa-chat-feedback" : "wa-arquivo-feedback", mensagem, "sucesso");
    } catch (erro) {
        mostrarFeedback(feedback, erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}

function renderizarMensagensConversaAtiva(rolar = false) {
    const conv = atendimentoWhatsApp.ativa;
    if (!conv) return;
    const caixa = document.getElementById("wa-mensagens-box");
    const termo = document.getElementById("wa-busca-mensagens").value;
    const filtradas = (conv.mensagens || []).filter(m => bateBusca(termo, [m.texto]));
    let dataAnterior = "";
    const html = filtradas.map(mensagem => {
        const dia = dataDaMensagem(mensagem);
        const separador = dia !== dataAnterior ? `<div class="inbox-day">${dia}</div>` : "";
        dataAnterior = dia;
        const enviada = mensagem.direcao === "sent";
        const status = enviada ? STATUS_WHATSAPP[mensagem.status] || "" : "";
        return `${separador}<article class="inbox-message ${enviada ? "outgoing" : "incoming"}">
            <p>${escaparHtml(mensagem.texto)}</p>
            <div class="inbox-message-meta">
                <time>${horaDaMensagem(mensagem)}</time>
                ${status ? `<span class="${mensagem.status === "failed" ? "inbox-delivery-error" : ""}">${status}</span>` : ""}
            </div>
        </article>`;
    }).join("") || `<p class="inbox-empty">${termo ? "Nenhuma mensagem corresponde à busca." : "Escreva uma mensagem ou escolha um modelo para iniciar."}</p>`;
    if (atendimentoWhatsApp.htmlHistorico === html && !rolar) return;
    const estavaNoFim = caixa.scrollHeight - caixa.scrollTop - caixa.clientHeight < 80;
    atendimentoWhatsApp.htmlHistorico = html;
    caixa.innerHTML = html;
    if (rolar || (estavaNoFim && !termo)) caixa.scrollTop = caixa.scrollHeight;
}

function alternarBuscaHistorico() {
    const area = document.getElementById("wa-history-search");
    const campo = document.getElementById("wa-busca-mensagens");
    area.hidden = !area.hidden;
    if (area.hidden) {
        campo.value = "";
        renderizarMensagensConversaAtiva(true);
    } else campo.focus();
}

function telefoneCompletoConversa(conv) {
    const numero = conv.telefone || "";
    const alternativa = varianteCelularBR(numero);
    if (alternativa.length > numero.length && LEADS_CACHE.some(lead => numeroWhatsApp(telefoneDoLead(lead)) === alternativa)) {
        return alternativa;
    }
    return numero;
}

function contatosDoCRM() {
    const contatos = new Map();
    for (const lead of LEADS_CACHE) {
        const telefone = telefoneDoLead(lead);
        const chave = numeroWhatsApp(telefone);
        if (chave && !contatos.has(chave)) contatos.set(chave, {
            nome: lead.nome || "Contato", telefone, detalhe: [lead.nicho, lead.cidade].filter(Boolean).join(" · "),
        });
    }
    for (const conversa of [...atendimentoWhatsApp.rascunhos.values(), ...atendimentoWhatsApp.conversas]) {
        const numero = conversa.telefone;
        const alternativa = varianteCelularBR(numero || "");
        const chave = numero && contatos.has(numero) ? numero :
            alternativa && contatos.has(alternativa) ? alternativa : numero || conversa.id;
        const anterior = contatos.get(chave);
        const telefone = anterior && numero && telefonesEquivalentes(numeroWhatsApp(anterior.telefone), numero)
            && numeroWhatsApp(anterior.telefone).length >= numero.length ? anterior.telefone : numero ? "+" + numero : "";
        contatos.set(chave, {
            telefone, conversaId: conversa.id,
            nome: anterior?.nome || conversa.nome, detalhe: anterior?.detalhe,
        });
    }
    return [...contatos.values()];
}

function numeroDaBusca(termo) {
    const valor = termo.trim();
    if (!/^[\s+().\d-]+$/.test(valor)) return "";
    if (!valor.startsWith("+") && !valor.startsWith("00") && normalizarTelefone(valor).length < 10) return "";
    return numeroWhatsApp(valor);
}

function opcoesDeContato(termo, somenteNovos = false) {
    const correspondencias = contatosDoCRM()
        .filter(contato => bateBusca(termo, [contato.nome, contato.detalhe], [contato.telefone]))
        .sort((a, b) => a.nome.localeCompare(b.nome, "pt-BR"));
    const contatos = somenteNovos ? correspondencias.filter(contato => !contato.conversaId) : correspondencias;
    const numero = numeroDaBusca(termo);
    const manual = numero && !correspondencias.some(contato => telefonesEquivalentes(numeroWhatsApp(contato.telefone), numero))
        ? { telefone: "+" + numero, manual: true }
        : null;
    return { contatos: contatos.slice(0, 40), manual, maisResultados: contatos.length > 40 };
}

const resultadosRenderizados = new WeakMap();

function renderizarOpcoesDeContato(lista, opcoes, modo) {
    const assinatura = JSON.stringify(opcoes);
    if (resultadosRenderizados.get(lista) === assinatura) return;
    resultadosRenderizados.set(lista, assinatura);

    const itens = document.createDocumentFragment();
    const criarOpcao = contato => {
        const telefone = exibirTelefone(numeroWhatsApp(contato.telefone));
        const nome = contato.manual ? (modo === "envio" ? "Usar este número" : "Iniciar conversa com este número") : contato.nome;
        const item = document.createElement("button");
        item.type = "button";
        item.className = "inbox-contact-option";
        item.innerHTML = `<span class="inbox-avatar" aria-hidden="true">${escaparHtml(contato.manual ? "+" : obterIniciais(nome))}</span>
            <span><strong>${escaparHtml(nome)}</strong>
                <small>${escaparHtml([telefone, contato.detalhe].filter(Boolean).join(" · ") || "Contato do WhatsApp")}</small></span>
            <span class="inbox-contact-seta" aria-hidden="true">›</span>`;
        item.addEventListener("click", () => escolherContatoWhatsApp(contato, modo));
        itens.append(item);
    };

    opcoes.contatos.forEach(criarOpcao);
    if (opcoes.manual) criarOpcao(opcoes.manual);
    lista.replaceChildren(itens);
    if (opcoes.maisResultados) {
        lista.insertAdjacentHTML("beforeend", '<p class="inbox-empty">Digite mais detalhes para encontrar um contato.</p>');
    }
    if (!lista.children.length) {
        lista.innerHTML = '<p class="inbox-empty">Nenhum contato encontrado. Digite um telefone com DDD para iniciar uma conversa.</p>';
    }
}

function abrirBuscaNovaConversa() {
    const wa = atendimentoWhatsApp;
    if (wa.modo !== "conversas") mudarSubAbaWhatsApp("conversas");
    const campo = document.getElementById("wa-filtro-busca");
    campo.value = "";
    selecionarFiltroConversa("TODOS");
    wa.buscaNovaConversa = true;
    voltarParaListaConversas();
    campo.focus();
    carregarLeads();
}

function fecharBuscaNovaConversa() {
    atendimentoWhatsApp.buscaNovaConversa = false;
    const campo = document.getElementById("wa-filtro-busca");
    campo.value = "";
    renderizarConversasWhatsApp();
    campo.focus();
}

function renderizarContatosNasConversas(termo) {
    const wa = atendimentoWhatsApp;
    const secao = document.getElementById("wa-contatos");
    const buscaNova = wa.buscaNovaConversa;
    const texto = termo.trim();
    if (!buscaNova && (!texto || wa.filtro !== "TODOS")) {
        secao.hidden = true;
        return false;
    }
    const opcoes = opcoesDeContato(texto, !buscaNova);
    secao.hidden = !buscaNova && !opcoes.contatos.length && !opcoes.manual;
    document.getElementById("wa-fechar-busca").hidden = !buscaNova;
    if (!secao.hidden) renderizarOpcoesDeContato(document.getElementById("wa-contatos-encontrados"), opcoes, "conversa");
    return !secao.hidden;
}

function abrirBuscaDestinoEnvio() {
    const wa = atendimentoWhatsApp;
    const campo = document.getElementById("chat-telefone");
    if (wa.destino) campo.value = "";
    buscarDestinoEnvio();
    campo.focus();
    carregarLeads();
}

function buscarDestinoEnvio() {
    limparDestinoSelecionado();
    atendimentoWhatsApp.buscaEnvio = true;
    renderizarContatosEnvio();
}

function renderizarContatosEnvio() {
    const lista = document.getElementById("envio-contatos-encontrados");
    lista.hidden = !atendimentoWhatsApp.buscaEnvio;
    if (lista.hidden) return;
    const termo = document.getElementById("chat-telefone").value.trim();
    renderizarOpcoesDeContato(lista, opcoesDeContato(termo), "envio");
}

function tecladoBuscaEnvio(evento) {
    if (evento.key === "Escape") {
        atendimentoWhatsApp.buscaEnvio = false;
        renderizarContatosEnvio();
    } else if (evento.key === "Enter" && !evento.isComposing) {
        evento.preventDefault();
        const lista = document.getElementById("envio-contatos-encontrados");
        if (!lista.hidden) lista.querySelector("button")?.click();
    }
}

function atualizarBuscasDeContatos() {
    if (!document.getElementById("tab-chat").classList.contains("active")) return;
    if (atendimentoWhatsApp.modo === "envios") renderizarContatosEnvio();
    else renderizarConversasWhatsApp();
}

function escolherContatoWhatsApp(contato, modo) {
    const wa = atendimentoWhatsApp;
    if (modo === "envio") {
        wa.destino = contato.manual ? { ...contato, nome: "" } : contato;
        wa.buscaEnvio = false;
        document.getElementById("chat-telefone").value = contato.telefone;
        mostrarFeedback("envio-destino-nome", contato.manual ? "" : contato.nome);
        renderizarContatosEnvio();
        return;
    }
    iniciarConversaComLead(contato.manual ? "" : contato.nome, contato.telefone, contato.conversaId);
}

function iniciarConversaComLead(nome, telefone, id) {
    const wa = atendimentoWhatsApp;
    const numero = numeroWhatsApp(telefone);
    let conv = wa.conversas.find(c => c.id === id || telefonesEquivalentes(c.telefone, numero));
    if (!conv && !numero) return;
    if (!conv) {
        conv = wa.rascunhos.get(numero) || { id: numero, nome: nome?.trim() || exibirTelefone(numero),
            telefone: numero, mensagens: [], janela_24h: false, nao_lidas: 0 };
        wa.rascunhos.set(numero, conv);
    }
    if (wa.buscaNovaConversa) document.getElementById("wa-filtro-busca").value = "";
    wa.buscaNovaConversa = false;
    mudarAba("chat", document.getElementById("nav-whatsapp"));
    mudarSubAbaWhatsApp("conversas");
    abrirConversaWhatsApp(conv.id);
}

function limparDestinoSelecionado() {
    atendimentoWhatsApp.destino = null;
    mostrarFeedback("envio-destino-nome");
}

function alternarTipoEnvio() {
    const modelo = document.getElementById("envio-tipo").value === "TEMPLATE";
    document.getElementById("envio-box-template").hidden = !modelo;
    document.getElementById("envio-box-texto").hidden = modelo;
}

function definirModelosDeEnvio(modelos) {
    atendimentoWhatsApp.modelos = new Map((modelos || []).filter(m => m.status === "APPROVED")
        .map(m => [`${m.name}:${m.language}`, m]));
    popularSelectsTemplates();
}

async function carregarTemplatesMeta() {
    const estado = document.getElementById("envio-template-status");
    try {
        const dados = await apiCRM("/api/whatsapp/templates?apenas_aprovados=true");
        definirModelosDeEnvio(dados.templates);
        estado.textContent = "Somente modelos aprovados estão disponíveis para envio.";
    } catch (erro) {
        definirModelosDeEnvio([]);
        estado.textContent = "Não foi possível consultar os modelos aprovados: " + erro.message;
    }
}

const catalogoModelos = {lista: [], recibo: null, revisao: 0};

function rotuloStatusModelo(status) {
    return ({APPROVED: "Aprovado", PENDING: "Pendente", REJECTED: "Rejeitado", PAUSED: "Pausado",
        DISABLED: "Desativado", IN_APPEAL: "Em recurso", PENDING_DELETION: "Exclusão pendente",
        DELETED: "Excluído", LIMIT_EXCEEDED: "Limite atingido", ARCHIVED: "Arquivado", UNKNOWN: "Não informado"})[status] || "Outro status";
}

function renderizarCatalogoModelos() {
    const area = document.getElementById("tpl-catalog-list");
    const termo = document.getElementById("tpl-busca").value.trim().toLowerCase();
    const filtro = document.getElementById("tpl-status-filtro").value;
    const lista = [...catalogoModelos.lista];
    if (catalogoModelos.recibo && !lista.some(m => m.id === catalogoModelos.recibo.id ||
        (m.name === catalogoModelos.recibo.name && m.language === catalogoModelos.recibo.language))) {
        lista.unshift({...catalogoModelos.recibo, aguardandoLista: true});
    }
    const visiveis = lista.filter(m => (!termo || [m.name, m.corpo, m.language].some(v => String(v || "").toLowerCase().includes(termo))) &&
        (!filtro || (filtro === "OUTROS" ? !["APPROVED","PENDING","REJECTED","PAUSED"].includes(m.status) : m.status === filtro)));
    document.getElementById("tpl-catalog-count").textContent = `${visiveis.length} de ${lista.length} modelo(s)`;
    area.replaceChildren();
    if (!visiveis.length) {
        const p = document.createElement("p");
        p.className = "inbox-empty";
        p.textContent = "Nenhum modelo encontrado.";
        area.append(p);
        return;
    }
    for (const m of visiveis) {
        const card = document.createElement("article");
        card.className = "template-item";
        card.innerHTML = `<div class="template-item-head"><strong>${escaparHtml(m.name)}</strong>
            <span class="template-status" data-status="${escaparHtml(m.status)}">${escaparHtml(rotuloStatusModelo(m.status))} · ${escaparHtml(m.status)}</span></div>
            <p class="desc-sm">${escaparHtml(({UTILITY:"Utilidade",MARKETING:"Marketing",AUTHENTICATION:"Autenticação"})[m.category] || m.category || "Categoria não informada")} · ${escaparHtml(m.language || "")}</p>
            <p class="template-preview">${escaparHtml(m.corpo || "Sem texto de corpo disponível")}</p>
            ${m.aguardandoLista ? '<p class="desc-sm">Status retornado na criação; aguardando a atualização da lista da Meta.</p>' : ""}`;
        area.append(card);
    }
}

async function carregarCatalogoModelos(recibo) {
    if (recibo) {
        catalogoModelos.recibo = recibo;
        document.getElementById("tpl-busca").value = recibo.name;
        document.getElementById("tpl-status-filtro").value = "";
        renderizarCatalogoModelos();
    }
    const revisao = ++catalogoModelos.revisao;
    const botao = document.getElementById("tpl-atualizar");
    botao.disabled = true;
    mostrarFeedback("tpl-catalog-feedback", "Consultando modelos na Meta…");
    try {
        const dados = await apiCRM("/api/whatsapp/templates");
        if (revisao !== catalogoModelos.revisao) return;
        catalogoModelos.lista = dados.templates || [];
        if (catalogoModelos.recibo && catalogoModelos.lista.some(m => m.id === catalogoModelos.recibo.id ||
            (m.name === catalogoModelos.recibo.name && m.language === catalogoModelos.recibo.language))) catalogoModelos.recibo = null;
        definirModelosDeEnvio(catalogoModelos.lista);
        renderizarCatalogoModelos();
        mostrarFeedback("tpl-catalog-feedback", dados.completa === false ? "Lista parcial da Meta. Alguns modelos podem não aparecer." : "");
    } catch (erro) {
        if (revisao !== catalogoModelos.revisao) return;
        mostrarFeedback("tpl-catalog-feedback", erro.message + " A lista anterior, se houver, pode estar desatualizada.", "erro");
        renderizarCatalogoModelos();
    } finally {
        if (revisao === catalogoModelos.revisao) botao.disabled = false;
    }
}

function popularSelectsTemplates() {
    const wa = atendimentoWhatsApp;
    for (const id of ["wa-chat-template-select", "envio-template-nome"]) {
        const select = document.getElementById(id);
        const anterior = select.value;
        const opcoes = [...wa.modelos].map(([chave, modelo]) => new Option(`${modelo.name} · ${modelo.language}`, chave));
        select.replaceChildren(...(opcoes.length ? opcoes : [new Option("Nenhum modelo aprovado encontrado", "")]));
        if (wa.modelos.has(anterior)) select.value = anterior;
    }
    atualizarPreviewTemplateChat();
}

function atualizarPreviewTemplateChat() {
    const modelo = atendimentoWhatsApp.modelos.get(document.getElementById("wa-chat-template-select").value);
    document.getElementById("wa-chat-template-preview").textContent = modelo?.corpo || "";
    const envio = atendimentoWhatsApp.modelos.get(document.getElementById("envio-template-nome").value);
    document.getElementById("envio-template-preview").textContent = envio?.corpo || "";
}

function alternarGavetaTemplates() {
    const area = document.getElementById("wa-templates-drawer");
    area.hidden = !area.hidden;
    if (!area.hidden) {
        carregarTemplatesMeta();
        document.getElementById("wa-chat-template-select").focus();
    }
}

function guardarRascunhoWhatsApp() {
    const { ativa, mensagensDigitadas } = atendimentoWhatsApp;
    if (ativa) mensagensDigitadas.set(ativa.id, document.getElementById("wa-input-mensagem").value);
    if (document.getElementById("wa-chat-feedback").dataset.tipo === "erro") mostrarFeedback("wa-chat-feedback");
}

function atalhoEnvioWhatsApp(event) {
    if (event.key !== "Enter" || event.shiftKey || event.isComposing) return;
    event.preventDefault();
    enviarMensagemConversaAtiva();
}

async function enviarWhatsApp({ ativo, conversaId, telefone, nome, modelo, mensagem, feedback }) {
    const wa = atendimentoWhatsApp;
    if (wa.enviando) return null;
    const selecionada = wa.ativa?.id;
    const idsBotoes = ["wa-send-text", "wa-send-template", "wa-send-form"];
    wa.enviando = true;
    idsBotoes.forEach(id => { document.getElementById(id).disabled = true; });
    mostrarFeedback(feedback, "Enviando à Meta…");
    try {
        const campos = { telefone: telefone || "", conversa_id: conversaId || null, nome_contato: nome || "" };
        const dados = modelo ? { ...campos, template_nome: modelo.name, idioma: modelo.language } : { ...campos, mensagem };
        const resultado = await apiCRM(`/api/whatsapp/${modelo ? "enviar-template" : "enviar"}`, jsonCRM("POST", dados));
        if (!resultado.conversa?.id) throw new Error("A Meta respondeu, mas o histórico ainda não foi confirmado. Atualize a conversa.");
        const conversa = resultado.conversa;
        wa.revisao++;
        if (ativo) wa.rascunhos.delete(selecionada);
        wa.rascunhos.delete(conversa.telefone);
        wa.conversas = [conversa, ...wa.conversas.filter(c => c.id !== conversa.id)];
        if (ativo && wa.ativa?.id === selecionada) {
            wa.ativa = conversa;
            renderizarConversaAtiva(true);
        }
        renderizarConversasWhatsApp();
        mostrarFeedback(feedback, "Mensagem aceita pela Meta.", "sucesso");
        return conversa;
    } catch (erro) {
        mostrarFeedback(feedback, erro.message, "erro");
        return null;
    } finally {
        wa.enviando = false;
        idsBotoes.forEach(id => { document.getElementById(id).disabled = false; });
    }
}

async function enviarMensagemConversaAtiva() {
    const wa = atendimentoWhatsApp;
    const conv = wa.ativa;
    const input = document.getElementById("wa-input-mensagem");
    const mensagem = input.value.trim();
    if (!conv || !mensagem) return;
    const conversa = await enviarWhatsApp({ ativo: true, conversaId: !wa.rascunhos.has(conv.id) && conv.id,
        telefone: conv.telefone ? "+" + telefoneCompletoConversa(conv) : "", nome: conv.nome, mensagem, feedback: "wa-chat-feedback" });
    if (conversa) {
        if (wa.mensagensDigitadas.get(conv.id)?.trim() === mensagem) wa.mensagensDigitadas.delete(conv.id);
        if (wa.ativa?.id === conversa.id && input.value.trim() === mensagem) input.value = "";
    }
}

async function enviarTemplateNaConversa() {
    const wa = atendimentoWhatsApp;
    const conv = wa.ativa;
    const modelo = wa.modelos.get(document.getElementById("wa-chat-template-select").value);
    if (!conv || !modelo) {
        mostrarFeedback("wa-chat-feedback", "Selecione um modelo disponível.", "erro");
        return;
    }
    const retorno = await enviarWhatsApp({ ativo: true, conversaId: !wa.rascunhos.has(conv.id) && conv.id,
        telefone: conv.telefone ? "+" + telefoneCompletoConversa(conv) : "", nome: conv.nome, modelo, feedback: "wa-chat-feedback" });
    if (retorno && wa.ativa?.id === retorno.id) document.getElementById("wa-templates-drawer").hidden = true;
}

async function enviarMensagemWhatsApp() {
    const wa = atendimentoWhatsApp;
    const telefone = document.getElementById("chat-telefone").value;
    const input = document.getElementById("chat-mensagem");
    const mensagem = input.value.trim();
    const usarModelo = document.getElementById("envio-tipo").value === "TEMPLATE";
    const modelo = usarModelo && wa.modelos.get(document.getElementById("envio-template-nome").value);
    if (!numeroDaBusca(telefone) && !wa.destino?.conversaId) {
        mostrarFeedback("envio-feedback", "Escolha um contato ou informe o telefone com DDD.", "erro");
        return;
    }
    if ((usarModelo && !modelo) || (!usarModelo && !mensagem)) {
        mostrarFeedback("envio-feedback", usarModelo ? "Selecione um modelo disponível." : "Digite uma mensagem.", "erro");
        return;
    }
    const conv = await enviarWhatsApp({ conversaId: wa.destino?.conversaId, telefone, nome: wa.destino?.nome,
        modelo, mensagem, feedback: "envio-feedback" });
    if (!conv) return;
    if (input.value.trim() === mensagem) input.value = "";
    mudarSubAbaWhatsApp("conversas");
    abrirConversaWhatsApp(conv.id);
}

document.addEventListener("DOMContentLoaded", () => {
    document.getElementById("wa-lista-conversas").addEventListener("click", evento => {
        const botao = evento.target.closest("[data-conversa]");
        if (botao) abrirConversaWhatsApp(botao.dataset.conversa);
    });
    document.addEventListener("visibilitychange", () => {
        ajustarSincronizacaoWhatsApp();
        if (abaWhatsAppVisivel()) carregarConversasWhatsApp();
    });
    popularSelectsTemplates();
});
