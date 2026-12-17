// URL padrão do backend
const URL_PADRAO_BACKEND = "https://nwltechcrm-production.up.railway.app";
let API_URL = localStorage.getItem("nwl_backend_url") || URL_PADRAO_BACKEND;
let LEADS_CACHE = [];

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
    document.getElementById("config-backend-url").value = API_URL;
    document.getElementById("config-webhook-url").value = `${API_URL}/webhook`;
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
        const dados = await apiCRM("/");
        dot.className = "dot online";
        label.textContent = dados.banco_railway_conectado ? "Online" : "Online · Armazenamento local";
        carregarLeads();
    } catch {
        dot.className = "dot offline";
        label.textContent = "Backend indisponível";
    }
}

function salvarConfiguracoes() {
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

function mudarAba(abaId, elemento) {
    document.querySelectorAll(".tab-content").forEach(el => el.classList.remove("active"));
    document.querySelectorAll(".nav-item").forEach(el => el.classList.remove("active"));
    document.getElementById(`tab-${abaId}`)?.classList.add("active");
    elemento?.classList.add("active");

    if (abaId === "kanban" || abaId === "clientes") carregarLeads();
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
                LEADS_CACHE = data.leads;
                renderizarKanban(LEADS_CACHE);
                renderizarClientes(LEADS_CACHE);
                if (document.getElementById('modal-nova-conversa').open) renderizarListaNovaConversa();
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
        .then(data => {
            const leads = Array.isArray(data.leads) ? data.leads : [];
            LEADS_CACHE = leads;
            renderizarKanban(leads);
            renderizarClientes(leads);
            if (document.getElementById('modal-nova-conversa').open) renderizarListaNovaConversa();
        })
        .catch(err => console.error("Erro ao carregar leads:", err));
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

// Desenhar lista completa na aba Clientes com filtros
function renderizarClientes(leads = LEADS_CACHE) {
    const lista = document.getElementById("lista-clientes");
    if (!lista) return;

    const termo = document.getElementById("filtro-cliente-texto")?.value || "";
    const status = document.getElementById("filtro-cliente-status")?.value || "";
    const site = document.getElementById("filtro-cliente-site")?.value || "";
    const apenasComZap = Boolean(document.getElementById("filtro-cliente-whatsapp")?.checked);

    const filtrados = (leads || []).filter(lead => {
        const telefone = telefoneDoLead(lead);
        return bateBusca(termo, [lead.nome, lead.cidade, lead.nicho], [telefone])
            && (!status || (lead.status_kanban || "NOVO").trim().toUpperCase() === status)
            && (!site || siteInformado(lead) === (site === "com"))
            && (!apenasComZap || Boolean(telefone));
    });

    if (!filtrados.length) {
        lista.innerHTML = `<div class="lead-card"><div class="lead-info">Nenhum cliente encontrado com os filtros aplicados.</div></div>`;
        return;
    }

    lista.innerHTML = filtrados.map(lead => {
        const idSeguro = escaparAspas(lead.id || lead.place_id || "");
        const nome = escaparHtml(lead.nome || "Sem Nome");
        const telefone = escaparHtml(lead.telefone || "Sem telefone");
        const cidade = escaparHtml(lead.cidade || "-");
        const nicho = escaparHtml(lead.nicho || "-");
        const status = escaparHtml(lead.status_kanban || "NOVO");
        const obs = escaparHtml(lead.observacoes || "");
        const contato = telefoneDoLead(lead);
        const idWhatsApp = escaparHtml(lead.id || lead.place_id);
        const site = /^https?:\/\//i.test(lead.website || "") ? escaparHtml(lead.website) : "";

        return `
            <div class="lead-card">
                <div class="lead-name">${nome} <span style="font-size:0.75rem; opacity:0.8;">[${status}]</span></div>
                <div class="lead-info">
                    📞 ${telefone} • 📍 ${cidade}<br>
                    🏷️ ${nicho} ${site ? `• <a href="${site}" target="_blank" rel="noopener noreferrer">Site</a>` : "• Sem site informado"}
                    ${obs ? `<br>📝 ${obs}` : ""}
                </div>
                <div class="lead-actions">
                    ${contato ? `<button type="button" class="btn-sm" data-whatsapp-lead="${idWhatsApp}">Conversar no CRM</button>` : ""}
                    <button class="btn-sm" onclick="abrirModalEditarLead('${idSeguro}')">Editar</button>
                    <button class="btn-sm" onclick="excluirLead('${idSeguro}')">Excluir</button>
                </div>
            </div>
        `;
    }).join("");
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

    fetch(`${API_URL}/api/leads`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload)
    })
    .then(async res => {
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data.detail || `Erro HTTP ${res.status}`);
        return data;
    })
    .then(data => {
        fecharModalNovoLead();
        if (Array.isArray(data.leads)) {
            LEADS_CACHE = data.leads;
            renderizarKanban(LEADS_CACHE);
            renderizarClientes(LEADS_CACHE);
            if (document.getElementById('modal-nova-conversa').open) renderizarListaNovaConversa();
        } else {
            carregarLeads();
        }
    })
    .catch(err => alert("Erro ao cadastrar cliente: " + (err.message || "Falha de conexão.")));
}

function abrirModalEditarLead(leadId) {
    const lead = (LEADS_CACHE || []).find(item => String(item.id || item.place_id) === String(leadId));
    if (!lead) return;

    const idInput = document.getElementById("edit-lead-id");
    const nomeInput = document.getElementById("edit-lead-nome");
    const telInput = document.getElementById("edit-lead-telefone");
    const cidInput = document.getElementById("edit-lead-cidade");
    const statusSelect = document.getElementById("edit-lead-status");
    const obsInput = document.getElementById("edit-lead-obs");
    const modal = document.getElementById("modal-editar-lead");

    if (idInput) idInput.value = lead.id ?? lead.place_id ?? "";
    if (nomeInput) nomeInput.value = lead.nome || "";
    if (telInput) telInput.value = lead.telefone || "";
    if (cidInput) cidInput.value = lead.cidade || "";
    if (statusSelect) statusSelect.value = (lead.status_kanban || "NOVO").toUpperCase();
    if (obsInput) obsInput.value = lead.observacoes || "";
    if (modal) modal.classList.remove("hidden");
}

function fecharModalEditarLead() {
    const modal = document.getElementById("modal-editar-lead");
    if (modal) modal.classList.add("hidden");
}

function salvarEdicaoLead() {
    const leadId = document.getElementById("edit-lead-id")?.value;
    if (!leadId) return;

    const payload = {
        nome: document.getElementById("edit-lead-nome")?.value.trim() || "",
        telefone: document.getElementById("edit-lead-telefone")?.value.trim() || "",
        cidade: document.getElementById("edit-lead-cidade")?.value.trim() || "",
        status_kanban: document.getElementById("edit-lead-status")?.value || "NOVO",
        observacoes: document.getElementById("edit-lead-obs")?.value.trim() || ""
    };

    fetch(`${API_URL}/api/leads/${encodeURIComponent(leadId)}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload)
    })
    .then(async res => {
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data.detail || `Erro HTTP ${res.status}`);
        return data;
    })
    .then(() => {
        fecharModalEditarLead();
        carregarLeads();
    })
    .catch(err => alert("Erro ao salvar edição: " + (err.message || "Falha de conexão.")));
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
    document.addEventListener("click", event => {
        const button = event.target.closest("[data-whatsapp-lead]");
        if (!button) return;
        const lead = LEADS_CACHE.find(item => String(item.id || item.place_id) === button.dataset.whatsappLead);
        if (lead && telefoneDoLead(lead)) iniciarConversaComLead(lead.nome, telefoneDoLead(lead));
    });
});
