const paginaDemonstracao = window.location.pathname.startsWith("/revisao/");

function urlCRM(caminho) {
    return paginaDemonstracao ? "/revisao" + caminho : caminho;
}

function chamarCRM(caminho, opcoes) {
    return requisitarCRM(urlCRM(caminho), opcoes);
}

async function requisitarCRM(caminho, { method = "GET", headers, ...opcoes } = {}) {
    const cabecalhos = new Headers(headers);
    if (!["GET", "HEAD", "OPTIONS"].includes(method)) cabecalhos.set("X-CRM-Request", "1");
    const resposta = await fetch(caminho, {
        ...opcoes, method, headers: cabecalhos, cache: "no-store", credentials: "same-origin",
    });
    const dados = resposta.status === 204 ? {} : await resposta.json().catch(() => null);
    if (!resposta.ok || dados?.sucesso === false || dados === null) {
        const mensagem = typeof dados?.detail === "string"
            ? dados.detail : `Falha na comunicação (HTTP ${resposta.status}).`;
        throw Object.assign(new Error(mensagem), { status: resposta.status,
            aguardar: Number(resposta.headers.get("Retry-After") || 0) });
    }
    return dados;
}

function jsonCRM(method, dados) {
    return { method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(dados) };
}
