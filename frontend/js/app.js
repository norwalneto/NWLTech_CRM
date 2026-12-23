const API_NO_MESMO_DOMINIO = window.NWL_CRM_SAME_ORIGIN === true;
const URL_PADRAO_BACKEND = API_NO_MESMO_DOMINIO
    ? window.location.origin
    : "https://nwltechcrm-production.up.railway.app";
let API_URL = API_NO_MESMO_DOMINIO
    ? URL_PADRAO_BACKEND
    : localStorage.getItem("nwl_backend_url") || URL_PADRAO_BACKEND;
let LEADS_CACHE = [];
let clienteSelecionadoId = "";
const clientesViewport = window.matchMedia("(max-width: 767px)");

async function apiCRM(caminho, opcoes = {}) {
    const resposta = await fetch(`${API_URL}${caminho}`, { cache: "no-store", ...opcoes });
    const dados = await resposta.json().catch(() => null);
    if (!resposta.ok || dados?.sucesso === false || dados === null) {
        const mensagem = typeof dados?.detail === "string" ? dados.detail : `Falha na comunicação (HTTP ${resposta.status}).`;
        const erro = new Error(mensagem);
        erro.status = resposta.status;
        throw erro;
    }
    return dados;
}

function jsonCRM(metodo, dados, headers = {}) {
    return { method: metodo, headers: { "Content-Type": "application/json", ...headers }, body: JSON.stringify(dados) };
}

function mostrarFeedback(id, texto = "", variante = "") {
    const el = document.getElementById(id);
    if (!el) return;
    el.textContent = texto;
    el.hidden = !texto;
    el.dataset.tipo = variante;
}

function normalizarBusca(valor) {
    return String(valor ?? "").normalize("NFD").replace(/\p{M}/gu, "").toLowerCase().trim();
}

function normalizarTelefone(valor) {
    return String(valor ?? "").replace(/\D/g, "");
}

function bateBusca(termo, textos, telefones = []) {
    const busca = normalizarBusca(termo);
    if (!busca) return true;
    if (/^[\d+().\s-]+$/.test(busca) && /\d/.test(busca)) {
        return telefones.some(telefone => normalizarTelefone(telefone).includes(normalizarTelefone(busca)));
    }
    const base = normalizarBusca([...textos, ...telefones, ...telefones.map(normalizarTelefone)].join(" "));
    return busca.split(/\s+/).every(parte => base.includes(parte));
}

function telefoneDoLead(lead) {
    if (lead.telefone?.trim()) return lead.telefone.trim();
    const link = String(lead.whatsapp_link || "");
    const numero = link.match(/^https?:\/\/wa\.me\/(\d+)(?:[/?#]|$)/i)?.[1];
    return numero ? "+" + numero : "";
}

function siteInformado(lead) {
    return lead.tem_site === true || Boolean(lead.website?.trim());
}

function aplicarUrlNoInput() {
    const backendInput = document.getElementById("config-backend-url");
    backendInput.value = API_URL;
    backendInput.readOnly = API_NO_MESMO_DOMINIO;
    document.getElementById("config-salvar-url").classList.toggle("hidden", API_NO_MESMO_DOMINIO);

    const webhookInput = document.getElementById("config-webhook-url");
    webhookInput.value = API_NO_MESMO_DOMINIO ? "" : `${API_URL}/webhook`;
    webhookInput.placeholder = API_NO_MESMO_DOMINIO ? "Webhook público ainda não configurado" : "";
    carregarConfiguracoesMetaSalvas();
}

function escaparAspas(valor) {
    return String(valor ?? "").replace(/[\\'"<>&\u0000-\u001f\u2028\u2029]/g,
        caractere => "\\u" + caractere.charCodeAt(0).toString(16).padStart(4, "0"));
}

function escaparHtml(valor) {
    return String(valor ?? "").replace(/[&<>"']/g, caractere => ({
        "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
    }[caractere]));
}

function obterIniciais(nome) {
    const partes = String(nome || "Contato").trim().split(/\s+/).filter(Boolean);
    if (partes.length < 2) return (partes[0] || "CT").slice(0, 2).toUpperCase();
    return (partes[0][0] + partes.at(-1)[0]).toUpperCase();
}

async function verificarConexao() {
    const dot = document.getElementById("status-dot");
    const label = document.getElementById("status-text");
    try {
        const dados = await apiCRM(API_NO_MESMO_DOMINIO ? "/backend-status" : "/");
        dot.className = "dot online";
        label.textContent = dados.banco_railway_conectado ? "Online" : "Online · Armazenamento local";
        carregarLeads();
    } catch {
        dot.className = "dot offline";
        label.textContent = "Backend indisponível";
        mostrarFeedback("painel-feedback", "Não foi possível consultar os leads.", "erro");
    }
}

function salvarConfiguracoes() {
    if (API_NO_MESMO_DOMINIO) return;

    const input = document.getElementById("config-backend-url");
    let url = input.value.trim() || URL_PADRAO_BACKEND;
    if (!/^https?:\/\//i.test(url)) url = "https://" + url;
    try {
        const validada = new URL(url);
        if (validada.username || validada.password) throw new Error();
        API_URL = url.replace(/\/+$/, "");
    } catch {
        alert("Informe uma URL válida do backend.");
        return;
    }
    localStorage.setItem("nwl_backend_url", API_URL);
    reiniciarConexaoWhatsApp();
    fecharSessaoIA();
    aplicarUrlNoInput();
    verificarConexao();
}

async function carregarConfiguracoesMetaSalvas() {
    let legado = {};
    try {
        legado = JSON.parse(localStorage.getItem("nwl_meta_config") || "{}") || {};
    } catch {
        localStorage.removeItem("nwl_meta_config");
    }
    try {
        const cfg = await apiCRM("/api/whatsapp/config");
        document.getElementById("config-phone-number-id").value = cfg.phone_number_id || legado.phone_number_id || "";
        document.getElementById("config-waba-id").value = cfg.waba_id || legado.waba_id || "";
        document.getElementById("config-verify-token").value = legado.verify_token || "";
        document.getElementById("config-access-token").value = cfg.access_token_configurado ? "" : (legado.access_token || "");
        mostrarFeedback("meta-config-feedback", cfg.access_token_configurado ? "Token configurado no backend." : "");
    } catch (erro) {
        mostrarFeedback("meta-config-feedback", erro.message, "erro");
    }
}

async function salvarConfiguracoesMeta() {
    const payload = {
        verify_token: document.getElementById("config-verify-token").value.trim(),
        phone_number_id: document.getElementById("config-phone-number-id").value.trim(),
        waba_id: document.getElementById("config-waba-id").value.trim(),
        access_token: document.getElementById("config-access-token").value.trim(),
    };
    const chave = document.getElementById("meta-admin-token").value.trim() || tokenAdminIA();
    try {
        const headers = chave ? cabecalhosAdmin(chave) : {};
        await apiCRM("/api/whatsapp/config", jsonCRM("POST", payload, headers));
        localStorage.removeItem("nwl_meta_config");
        document.getElementById("config-access-token").value = "";
        document.getElementById("config-verify-token").value = "";
        document.getElementById("meta-admin-token").value = "";
        mostrarFeedback("meta-config-feedback", "Configurações salvas no backend.", "sucesso");
        carregarTemplatesMeta();
    } catch (erro) {
        if (erro.status === 401) document.getElementById("meta-admin-box").hidden = false;
        mostrarFeedback("meta-config-feedback", erro.message, "erro");
    }
}

function mudarAba(abaId, elemento = document.getElementById(`nav-${abaId}`)) {
    document.querySelectorAll(".tab-content").forEach(el => el.classList.remove("active"));
    document.querySelectorAll(".nav-item, .painel-entrada").forEach(el => {
        el.classList.remove("active");
        el.removeAttribute("aria-current");
    });
    document.getElementById(`tab-${abaId}`)?.classList.add("active");
    elemento?.classList.add("active");
    elemento?.setAttribute("aria-current", "page");

    if (["painel", "kanban", "clientes"].includes(abaId)) carregarLeads();
    if (abaId === "config") aplicarUrlNoInput();
    if (abaId === "chat") {
        carregarTemplatesMeta();
        carregarConversasWhatsApp();
    }
    ajustarSincronizacaoWhatsApp();
}

// Buscador (Estado + Cidade opcional)
function executarBusca() {
    const nichoInput = document.getElementById("busca-nicho");
    const estadoInput = document.getElementById("busca-estado");
    const cidadeInput = document.getElementById("busca-cidade");
    const maxInput = document.getElementById("busca-max");
    const semSiteInput = document.getElementById("busca-sem-site");

    const nicho = nichoInput ? nichoInput.value.trim() : "";
    const estado = estadoInput ? estadoInput.value.trim() : "";
    const cidade = cidadeInput ? cidadeInput.value.trim() : "";
    const max_resultados = maxInput ? maxInput.value : 20;
    const apenas_sem_site = semSiteInput ? Boolean(semSiteInput.checked) : false;

    if (!nicho) {
        alert("Preencha o nicho ou palavra-chave.");
        return;
    }
    if (!cidade && !estado) {
        alert("Informe pelo menos a cidade ou o estado.");
        return;
    }

    const box = document.getElementById("busca-resultado-box");
    const msg = document.getElementById("busca-status-msg");
    if (box) box.classList.remove("hidden");
    if (msg) msg.innerText = "Minerando leads... Aguarde.";

    fetch(`${API_URL}/api/buscar`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
            nicho,
            estado,
            cidade,
            max_resultados: parseInt(max_resultados, 10) || 20,
            apenas_sem_site
        })
    })
    .then(async res => {
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
            throw new Error(data.detail || `Erro HTTP ${res.status}`);
        }
        return data;
    })
    .then(data => {
        if (data.sucesso) {
            if (msg) {
                msg.innerText = `Busca concluída! ${data.novos_salvos} novos leads salvos (${data.duplicados_ignorados || 0} já existiam).`;
            }

            if (Array.isArray(data.leads) && data.leads.length > 0) {
                atualizarLeadsNaTela(data.leads);
            } else {
                carregarLeads();
            }
        } else if (msg) {
            msg.innerText = "Erro na busca: " + (data.detail || "Desconhecido");
        }
    })
    .catch(err => {
        if (msg) msg.innerText = "Erro na busca: " + (err.message || "Falha de conexão com o servidor.");
        console.error(err);
    });
}

// Buscar leads do backend e atualizar Kanban + Clientes
function carregarLeads() {
    fetch(`${API_URL}/api/leads`)
        .then(async res => {
            const data = await res.json().catch(() => ({}));
            if (!res.ok) throw new Error(data.detail || `Erro HTTP ${res.status}`);
            return data;
        })
        .then(data => atualizarLeadsNaTela(Array.isArray(data.leads) ? data.leads : []))
        .catch(err => {
            mostrarFeedback("painel-feedback", "Não foi possível atualizar os leads.", "erro");
            console.error("Erro ao carregar leads:", err);
        });
}

function atualizarLeadsNaTela(leads) {
    LEADS_CACHE = leads;
    renderizarPainel(leads);
    renderizarKanban(leads);
    renderizarClientes(leads);
    atualizarBuscasDeContatos();
}

function renderizarPainel(leads) {
    if (!document.getElementById("tab-painel")) return;

    const etapas = {
        NOVO: "Novos",
        PENDENTE: "Pendentes",
        CONTATO: "Em contato",
        FECHADO: "Fechados",
    };
    const contagem = { NOVO: 0, PENDENTE: 0, CONTATO: 0, FECHADO: 0 };
    const fechados = [];
    for (const lead of leads) {
        const status = String(lead.status_kanban || "NOVO").trim().toUpperCase();
        contagem[Object.hasOwn(etapas, status) ? status : "NOVO"]++;
        if (status === "FECHADO") fechados.push(lead);
    }

    const total = leads.length;
    const taxa = total ? (fechados.length / total).toLocaleString("pt-BR", {
        style: "percent",
        maximumFractionDigits: 1,
    }) : "—";
    document.getElementById("painel-total").textContent = total.toLocaleString("pt-BR");
    document.getElementById("painel-andamento").textContent = (total - fechados.length).toLocaleString("pt-BR");
    document.getElementById("painel-fechados").textContent = fechados.length.toLocaleString("pt-BR");
    document.getElementById("painel-taxa").textContent = taxa;

    document.getElementById("painel-funil").innerHTML = Object.entries(etapas).map(([etapa, titulo]) => {
        const quantidade = contagem[etapa];
        const proporcao = total ? (quantidade / total) * 100 : 0;
        return `<li class="painel-etapa" data-etapa="${etapa}">
            <div class="painel-etapa-rotulo">
                <span>${titulo}</span> <strong>${quantidade.toLocaleString("pt-BR")}</strong>
            </div>
            <span class="painel-etapa-trilho" aria-hidden="true"><span style="width: ${proporcao}%"></span></span>
        </li>`;
    }).join("");

    document.getElementById("painel-lista-fechados").innerHTML = fechados.slice(0, 4).map(lead => {
        const nome = lead.nome || "Sem nome";
        const detalhes = [lead.cidade, lead.nicho].filter(Boolean).join(" · ");
        return `<li class="painel-fechado">
            <span class="cliente-avatar" aria-hidden="true">${escaparHtml(obterIniciais(nome))}</span>
            <div>
                <strong>${escaparHtml(nome)}</strong>
                ${detalhes ? `<small>${escaparHtml(detalhes)}</small>` : ""}
            </div>
        </li>`;
    }).join("") || '<li class="painel-vazio">Nenhum lead fechado ainda.</li>';
    mostrarFeedback("painel-feedback");
}

// Desenhar os cards nas colunas do Kanban
function renderizarKanban(leads) {
    const colunas = {
        "NOVO": document.getElementById("list-novo"),
        "PENDENTE": document.getElementById("list-pendente"),
        "CONTATO": document.getElementById("list-contato"),
        "FECHADO": document.getElementById("list-fechado")
    };

    const contadores = { "NOVO": 0, "PENDENTE": 0, "CONTATO": 0, "FECHADO": 0 };

    Object.values(colunas).forEach(col => {
        if (col) col.innerHTML = "";
    });

    (leads || []).forEach(lead => {
        let status = (lead.status_kanban || "NOVO").toUpperCase().trim();
        if (!colunas[status]) {
            status = "NOVO";
        }

        contadores[status]++;
        const leadIdSeguro = escaparAspas(lead.id || lead.place_id || "");
        const nomeSeguro = escaparHtml(lead.nome || "Sem Nome");
        const cidadeSegura = escaparHtml(lead.cidade || "");
        const nichoSeguro = escaparHtml(lead.nicho || "");
        const telefoneSeguro = escaparHtml(lead.telefone || "");
        const contato = telefoneDoLead(lead);
        const idWhatsApp = escaparHtml(lead.id || lead.place_id);

        const card = document.createElement("div");
        card.className = "lead-card";
        card.innerHTML = `
            <div class="lead-name">${nomeSeguro}</div>
            <div class="lead-info">
                ${cidadeSegura} ${nichoSeguro ? "• " + nichoSeguro : ""}<br>
                ${telefoneSeguro
                    ? `<span style="color: var(--accent-green);"><i class="fa-solid fa-phone"></i> ${telefoneSeguro}</span>`
                    : '<span style="opacity:0.6;">Sem telefone cadastrado</span>'}
            </div>
            <div class="lead-actions">
                ${contato
                    ? `<button type="button" class="btn-sm" data-whatsapp-lead="${idWhatsApp}" aria-label="Abrir conversa no CRM"><i class="fa-brands fa-whatsapp" aria-hidden="true"></i></button>`
                    : ""}
                ${status !== "PENDENTE" ? `<button class="btn-sm" onclick="mudarStatusLead('${leadIdSeguro}', 'PENDENTE')">Pend.</button>` : ""}
                ${status !== "CONTATO" ? `<button class="btn-sm" onclick="mudarStatusLead('${leadIdSeguro}', 'CONTATO')">Contato</button>` : ""}
                ${status !== "FECHADO" ? `<button class="btn-sm" onclick="mudarStatusLead('${leadIdSeguro}', 'FECHADO')">Fechado</button>` : ""}
                <button class="btn-sm" onclick="abrirModalEditarLead('${leadIdSeguro}')">Editar</button>
                <button class="btn-sm" onclick="excluirLead('${leadIdSeguro}')">Excluir</button>
            </div>
        `;

        if (colunas[status]) {
            colunas[status].appendChild(card);
        }
    });

    const cNovo = document.getElementById("count-novo");
    const cPend = document.getElementById("count-pendente");
    const cCont = document.getElementById("count-contato");
    const cFech = document.getElementById("count-fechado");

    if (cNovo) cNovo.innerText = contadores["NOVO"];
    if (cPend) cPend.innerText = contadores["PENDENTE"];
    if (cCont) cCont.innerText = contadores["CONTATO"];
    if (cFech) cFech.innerText = contadores["FECHADO"];
}

function idDoCliente(lead) {
    return String(lead.id || lead.place_id || "");
}

function clienteSelecionado() {
    return LEADS_CACHE.find(lead => idDoCliente(lead) === clienteSelecionadoId);
}

function renderizarClientes(leads = LEADS_CACHE) {
    const lista = document.getElementById("lista-clientes");
    const ficha = document.getElementById("cliente-ficha");
    const desktop = document.getElementById("cliente-ficha-desktop");
    if (ficha.parentElement !== desktop) desktop.appendChild(ficha);

    const termo = document.getElementById("filtro-cliente-texto").value;
    const status = document.getElementById("filtro-cliente-status").value;
    const site = document.getElementById("filtro-cliente-site").value;
    const apenasComZap = document.getElementById("filtro-cliente-whatsapp").checked;
    const filtrados = leads.filter(lead => {
        const telefone = telefoneDoLead(lead);
        return bateBusca(termo, [lead.nome, lead.cidade, lead.nicho], [telefone])
            && (!status || (lead.status_kanban || "NOVO").trim().toUpperCase() === status)
            && (!site || siteInformado(lead) === (site === "com"))
            && (!apenasComZap || Boolean(telefone));
    });
    const selecionado = clienteSelecionadoId && filtrados.find(lead => idDoCliente(lead) === clienteSelecionadoId);
    if (!selecionado && clienteSelecionadoId) {
        if (document.getElementById("editor-cliente").parentElement.id === "cliente-edicao-local") fecharModalEditarLead();
        clienteSelecionadoId = "";
    }

    lista.innerHTML = filtrados.map(lead => {
        const id = idDoCliente(lead);
        const ativo = Boolean(selecionado && id === clienteSelecionadoId);
        const nome = lead.nome || "Sem Nome";
        const telefone = telefoneDoLead(lead);
        const dados = [exibirTelefone(numeroWhatsApp(telefone)) || telefone || "Sem telefone", lead.cidade, lead.nicho]
            .filter(Boolean).join(" · ");
        return `<button type="button" class="cliente-item${ativo ? " selecionado" : ""}"
                data-cliente-id="${escaparHtml(id)}" aria-controls="cliente-ficha" aria-expanded="${ativo}" ${id ? "" : "disabled"}>
            <span class="cliente-avatar" aria-hidden="true">${escaparHtml(obterIniciais(nome))}</span>
            <span class="cliente-item-texto">
                <strong>${escaparHtml(nome)}</strong>
                <small>${escaparHtml(dados)}</small>
            </span>
            <span class="cliente-status">${escaparHtml(lead.status_kanban || "NOVO")}</span>
            <span class="cliente-item-seta" aria-hidden="true">›</span>
        </button>`;
    }).join("") || '<div class="lead-card"><div class="lead-info">Nenhum cliente encontrado com os filtros aplicados.</div></div>';

    ficha.hidden = !selecionado;
    document.getElementById("cliente-ficha-vazia").hidden = Boolean(selecionado);
    if (selecionado) preencherFichaCliente(selecionado);
    posicionarFichaCliente();
}

function preencherFichaCliente(lead) {
    const nome = lead.nome || "Sem Nome";
    const telefone = telefoneDoLead(lead);
    const numero = numeroWhatsApp(telefone);
    const campos = {
        avatar: obterIniciais(nome),
        nome,
        status: lead.status_kanban || "NOVO",
        telefone: exibirTelefone(numero) || telefone || "Sem telefone",
        cidade: lead.cidade || "–",
        nicho: lead.nicho || "–",
        obs: lead.observacoes || "–",
    };
    for (const [campo, valor] of Object.entries(campos)) {
        document.getElementById(`ficha-cliente-${campo}`).textContent = valor;
    }
    const site = document.getElementById("ficha-cliente-site");
    if (/^https?:\/\//i.test(lead.website || "")) {
        const link = document.createElement("a");
        link.href = lead.website;
        link.textContent = lead.website;
        link.target = "_blank";
        link.rel = "noopener noreferrer";
        site.replaceChildren(link);
    } else {
        site.textContent = lead.website || "Sem site informado";
    }
    document.getElementById("ficha-cliente-conversar").hidden = !numero;
}

function posicionarFichaCliente() {
    const ficha = document.getElementById("cliente-ficha");
    const selecionado = document.querySelector("#lista-clientes .cliente-item.selecionado");
    if (clientesViewport.matches && selecionado) selecionado.after(ficha);
    else document.getElementById("cliente-ficha-desktop").appendChild(ficha);
}

function selecionarCliente(id) {
    if (id === clienteSelecionadoId) return;
    fecharModalEditarLead();
    clienteSelecionadoId = id;
    renderizarClientes();
    document.querySelector("#lista-clientes .cliente-item.selecionado")?.focus({ preventScroll: true });
    if (clientesViewport.matches) document.getElementById("cliente-ficha").scrollIntoView({ block: "nearest" });
}

function conversarComClienteSelecionado() {
    const lead = clienteSelecionado();
    if (lead) iniciarConversaComLead(lead.nome, telefoneDoLead(lead));
}

// Cadastro Manual de Cliente (POST /api/leads)
function abrirModalNovoLead() {
    const campos = [
        "novo-lead-nome",
        "novo-lead-telefone",
        "novo-lead-cidade",
        "novo-lead-nicho",
        "novo-lead-website",
        "novo-lead-obs"
    ];
    campos.forEach(id => {
        const el = document.getElementById(id);
        if (el) el.value = "";
    });
    const statusEl = document.getElementById("novo-lead-status");
    if (statusEl) statusEl.value = "NOVO";

    document.getElementById("modal-novo-lead")?.classList.remove("hidden");
}

function fecharModalNovoLead() {
    document.getElementById("modal-novo-lead")?.classList.add("hidden");
}

function salvarNovoLeadManual() {
    const nome = document.getElementById("novo-lead-nome")?.value.trim() || "";
    if (!nome) {
        alert("Informe o nome do cliente.");
        return;
    }

    const payload = {
        nome,
        telefone: document.getElementById("novo-lead-telefone")?.value.trim() || "",
        cidade: document.getElementById("novo-lead-cidade")?.value.trim() || "",
        nicho: document.getElementById("novo-lead-nicho")?.value.trim() || "",
        website: document.getElementById("novo-lead-website")?.value.trim() || "",
        status_kanban: document.getElementById("novo-lead-status")?.value || "NOVO",
        observacoes: document.getElementById("novo-lead-obs")?.value.trim() || ""
    };

    apiCRM("/api/leads", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload)
    })
    .then(data => {
        fecharModalNovoLead();
        if (Array.isArray(data.leads)) {
            atualizarLeadsNaTela(data.leads);
        } else {
            carregarLeads();
        }
    })
    .catch(err => alert("Erro ao cadastrar cliente: " + (err.message || "Falha de conexão.")));
}

function abrirModalEditarLead(leadId, dentroFicha = false) {
    const lead = LEADS_CACHE.find(item => idDoCliente(item) === String(leadId));
    if (!lead) return;
    fecharModalEditarLead();

    const campos = {
        id: idDoCliente(lead),
        nome: lead.nome || "",
        telefone: lead.telefone || "",
        cidade: lead.cidade || "",
        nicho: lead.nicho || "",
        website: lead.website || "",
        status: (lead.status_kanban || "NOVO").toUpperCase(),
        obs: lead.observacoes || "",
    };
    for (const [campo, valor] of Object.entries(campos)) {
        document.getElementById(`edit-lead-${campo}`).value = valor;
    }
    if (dentroFicha) {
        const local = document.getElementById("cliente-edicao-local");
        local.appendChild(document.getElementById("editor-cliente"));
        document.getElementById("cliente-ficha-info").hidden = true;
        local.hidden = false;
    } else {
        document.getElementById("modal-editar-lead").classList.remove("hidden");
    }
    document.getElementById("edit-lead-nome").focus();
}

function fecharModalEditarLead() {
    const modal = document.getElementById("modal-editar-lead");
    const editor = document.getElementById("editor-cliente");
    modal.classList.add("hidden");
    if (editor.parentElement !== modal) modal.appendChild(editor);
    document.getElementById("cliente-edicao-local").hidden = true;
    document.getElementById("cliente-ficha-info").hidden = false;
    mostrarFeedback("edit-lead-feedback");
}

async function salvarEdicaoLead() {
    const leadId = document.getElementById("edit-lead-id").value;
    const botao = document.getElementById("edit-lead-salvar");
    if (!leadId || botao.disabled) return;
    const lerCampo = campo => document.getElementById(`edit-lead-${campo}`).value.trim();
    const payload = {
        nome: lerCampo("nome"), telefone: lerCampo("telefone"), cidade: lerCampo("cidade"),
        nicho: lerCampo("nicho"), website: lerCampo("website"), status_kanban: lerCampo("status"),
        observacoes: lerCampo("obs"),
    };
    if (!payload.nome) {
        mostrarFeedback("edit-lead-feedback", "Informe o nome do cliente.", "erro");
        document.getElementById("edit-lead-nome").focus();
        return;
    }

    botao.disabled = true;
    try {
        await apiCRM(`/api/leads/${encodeURIComponent(leadId)}`, jsonCRM("PUT", payload));
        if (document.getElementById("edit-lead-id").value === leadId) fecharModalEditarLead();
        carregarLeads();
    } catch (erro) {
        if (document.getElementById("edit-lead-id").value === leadId) mostrarFeedback("edit-lead-feedback", erro.message, "erro");
    } finally {
        botao.disabled = false;
    }
}

function excluirLead(leadId) {
    if (!leadId) return;
    if (!confirm("Deseja realmente excluir este cliente?")) return;

    fetch(`${API_URL}/api/leads/${encodeURIComponent(leadId)}`, {
        method: "DELETE"
    })
    .then(async res => {
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data.detail || `Erro HTTP ${res.status}`);
        return data;
    })
    .then(() => carregarLeads())
    .catch(err => alert("Erro ao excluir cliente: " + (err.message || "Falha de conexão.")));
}

function limparLeadsSemTelefone() {
    if (!confirm("Excluir todos os clientes que estão sem telefone?")) return;

    fetch(`${API_URL}/api/leads/limpar-sem-telefone`, {
        method: "DELETE"
    })
    .then(async res => {
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data.detail || `Erro HTTP ${res.status}`);
        return data;
    })
    .then(data => {
        alert(`${data.removidos ?? 0} clientes sem telefone removidos.`);
        carregarLeads();
    })
    .catch(err => alert("Erro ao limpar sem telefone: " + (err.message || "Falha de conexão.")));
}

function mudarStatusLead(leadId, novoStatus) {
    if (!leadId) return;

    fetch(`${API_URL}/api/leads/${encodeURIComponent(leadId)}`, {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ status_kanban: novoStatus })
    })
    .then(async res => {
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data.detail || `Erro HTTP ${res.status}`);
        return data;
    })
    .then(() => carregarLeads())
    .catch(err => console.error("Erro ao atualizar status:", err));
}

// ==========================================
// CRIAR MODELO DE MENSAGEM NA META (CONFIGURAÇÕES)
// ==========================================

function criarModeloMeta() {
    const nomeInput = document.getElementById("tpl-nome");
    const catSelect = document.getElementById("tpl-categoria");
    const langSelect = document.getElementById("tpl-idioma");
    const corpoInput = document.getElementById("tpl-corpo");
    const resBox = document.getElementById("tpl-resultado-box");
    const resMsg = document.getElementById("tpl-resultado-msg");

    const nome = (nomeInput?.value || "").trim().toLowerCase().replace(/[^a-z0-9_]/g, "_");
    const categoria = catSelect?.value || "MARKETING";
    const idioma = langSelect?.value || "pt_BR";
    const corpo = (corpoInput?.value || "").trim();

    if (!nome) {
        alert("Informe o nome do modelo (ex: apresentacao_nwl).");
        return;
    }
    if (!corpo) {
        alert("Digite o texto da mensagem do modelo.");
        return;
    }

    if (resBox) resBox.classList.remove("hidden");
    if (resMsg) resMsg.innerText = "Enviando modelo para a Meta Cloud API...";

    fetch(`${API_URL}/api/whatsapp/criar-template`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
            nome,
            categoria,
            idioma,
            corpo
        })
    })
    .then(async res => {
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
            throw new Error(data.detail || `Erro HTTP ${res.status}`);
        }
        return data;
    })
    .then(data => {
        const statusMeta = data.status_meta || "PENDING";
        if (resMsg) {
            resMsg.innerHTML = `<span style="color: var(--accent-green);">Modelo <strong>${escaparHtml(nome)}</strong> criado com sucesso! Status Meta: <strong>${escaparHtml(statusMeta)}</strong>.</span>`;
        }

        carregarTemplatesMeta();

        if (nomeInput) nomeInput.value = "";
        if (corpoInput) corpoInput.value = "";
    })
    .catch(err => {
        if (resMsg) {
            resMsg.innerHTML = `<span style="color: var(--danger);">Erro ao criar modelo: ${escaparHtml(err.message || "Falha de conexão.")}</span>`;
        }
    });
}

document.addEventListener("DOMContentLoaded", () => {
    verificarConexao();
    clientesViewport.addEventListener("change", posicionarFichaCliente);
    document.getElementById("lista-clientes").addEventListener("click", event => {
        const item = event.target.closest("[data-cliente-id]");
        if (item) selecionarCliente(item.dataset.clienteId);
    });
    document.addEventListener("click", event => {
        const button = event.target.closest("[data-whatsapp-lead]");
        if (!button) return;
        const lead = LEADS_CACHE.find(item => String(item.id || item.place_id) === button.dataset.whatsappLead);
        if (lead && telefoneDoLead(lead)) iniciarConversaComLead(lead.nome, telefoneDoLead(lead));
    });
});
