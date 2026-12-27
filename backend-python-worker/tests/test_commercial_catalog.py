from pydantic import ValidationError
from nwl_worker.domain.contracts import AnalyzeRequest
from nwl_worker.application.intelligence import analyze_payload

def test_commercial_document_keeps_all_twelve_user_materials():
    docs = [{"nome": f"arquivo-{i}.md", "conteudo": "Informação fictícia"} for i in range(12)]
    docs.append({"nome": "perfil-comercial-empresa.md", "conteudo": "SERVICO · instalação de câmeras\nPreço: Sob consulta"})
    req = AnalyzeRequest.model_validate({
        "materiais": docs, "mensagens": [{"direcao": "received", "tipo": "text", "texto": "orçamento câmera"}],
        "contexto": {"perfil_comercial": "Perfil comercial cadastrado: instalação de câmeras."},
    })
    assert len(req.materiais) == 13
    assert "perfil-comercial-empresa.md" in str(analyze_payload(req, "", ""))
    try:
        AnalyzeRequest.model_validate({"materiais": docs + [docs[-1]]})
    except ValidationError:
        pass
    else:
        raise AssertionError("14 materiais deveriam ser rejeitados")
