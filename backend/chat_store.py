import json
import os
import re
import time
from contextvars import ContextVar
from uuid import uuid4
from functools import lru_cache
from hashlib import sha256
from pathlib import Path

from sqlalchemy import (
    Boolean, ForeignKey, Integer, String, Text, UniqueConstraint, and_, create_engine, func, or_, select, true, update,
)
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, sessionmaker

import database


class ChatBase(DeclarativeBase):
    pass


conta_whatsapp: ContextVar[str | None] = ContextVar("conta_whatsapp", default=None)


class DadosConversa:

    id: Mapped[str] = mapped_column(String(128), primary_key=True)
    telefone: Mapped[str | None] = mapped_column(String(24), unique=True)
    bsuid: Mapped[str | None] = mapped_column(String(128), unique=True)
    nome: Mapped[str] = mapped_column(String(255))
    lida_ate: Mapped[int] = mapped_column(Integer, default=0)
    ia_pausada: Mapped[bool] = mapped_column(Boolean, default=False)


class Conversa(DadosConversa, ChatBase):
    __tablename__ = "crm_whatsapp_conversas"


class ConversaConta(DadosConversa, ChatBase):
    __tablename__ = "crm_conta_conversas"
    __table_args__ = (UniqueConstraint("conta", "telefone"), UniqueConstraint("conta", "bsuid"))

    conta: Mapped[str] = mapped_column(String(36))
    telefone: Mapped[str | None] = mapped_column(String(24))
    bsuid: Mapped[str | None] = mapped_column(String(128))


class ArquivoConversa(ChatBase):
    __tablename__ = "crm_whatsapp_arquivamentos"
    __table_args__ = (UniqueConstraint("canal", "conversa_id", "vigente"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    canal: Mapped[str] = mapped_column(String(36))
    conversa_id: Mapped[str] = mapped_column(String(128))
    # NULL permite manter os ciclos encerrados e limitar a um arquivamento vigente.
    vigente: Mapped[bool | None] = mapped_column(Boolean)
    arquivada_em: Mapped[int] = mapped_column(Integer)
    arquivada_por: Mapped[str] = mapped_column(String(36))
    motivo: Mapped[str] = mapped_column(String(240))
    reaberta_em: Mapped[int | None] = mapped_column(Integer)
    reaberta_por: Mapped[str | None] = mapped_column(String(36))


class DadosMensagem:

    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    direcao: Mapped[str] = mapped_column(String(12))
    tipo: Mapped[str] = mapped_column(String(24), default="text")
    texto: Mapped[str] = mapped_column(Text)
    instante: Mapped[int] = mapped_column(Integer)
    hora_legada: Mapped[str | None] = mapped_column(String(12))


class Mensagem(DadosMensagem, ChatBase):
    __tablename__ = "crm_whatsapp_mensagens"
    conversa_id: Mapped[str] = mapped_column(ForeignKey(Conversa.id), index=True)
    meta_id: Mapped[str | None] = mapped_column(String(191), unique=True)


class MensagemConta(DadosMensagem, ChatBase):
    __tablename__ = "crm_conta_mensagens"
    __table_args__ = (UniqueConstraint("conta", "meta_id"),)

    conta: Mapped[str] = mapped_column(String(36))
    conversa_id: Mapped[str] = mapped_column(ForeignKey(ConversaConta.id), index=True)
    meta_id: Mapped[str | None] = mapped_column(String(191))


class Entrega(ChatBase):
    __tablename__ = "crm_whatsapp_entregas"

    meta_id: Mapped[str] = mapped_column(String(191), primary_key=True)
    estado: Mapped[str] = mapped_column(String(16))
    ordem: Mapped[int] = mapped_column(Integer)


class EntregaConta(ChatBase):
    __tablename__ = "crm_conta_entregas"
    conta: Mapped[str] = mapped_column(String(36), primary_key=True)
    meta_id: Mapped[str] = mapped_column(String(191), primary_key=True)
    estado: Mapped[str] = mapped_column(String(16))
    ordem: Mapped[int] = mapped_column(Integer)


class Preferencia(ChatBase):
    __tablename__ = "crm_preferencias"

    chave: Mapped[str] = mapped_column(String(100), primary_key=True)
    valor: Mapped[str] = mapped_column(Text)


ORDEM_ENTREGA = {"accepted": 0, "sent": 1, "failed": 2, "delivered": 3, "read": 4}


def telefone_internacional(valor: str) -> str:
    valor = str(valor or "").strip()
    digitos = re.sub(r"[^0-9]", "", valor)
    if valor.startswith("00"):
        digitos = digitos[2:]
    elif not valor.startswith("+") and len(digitos) in (10, 11):
        digitos = "55" + digitos
    return digitos if 8 <= len(digitos) <= 15 else ""


def variante_celular_br(telefone: str) -> str:
    """Outra representação do mesmo celular brasileiro (WA ID sem o nono dígito).
    Não modifica fixos, números internacionais ou prefixos não reconhecidos.
    """
    if re.fullmatch(r"55[1-9][1-9][6-9][0-9]{7}", telefone or ""):
        return telefone[:4] + "9" + telefone[4:]
    if re.fullmatch(r"55[1-9][1-9]9[6-9][0-9]{7}", telefone or ""):
        return telefone[:4] + telefone[5:]
    return ""


def telefones_equivalentes(a: str, b: str) -> bool:
    return bool(a and b and (a == b or variante_celular_br(a) == b))


def preservar_celular_completo(a: str, b: str) -> str:
    return max((a, b), key=len) if telefones_equivalentes(a, b) else b or a


def _importar_historico(session_factory, caminho: Path):
    if not caminho.is_file():
        return
    chave = "whatsapp_historico_json_importado"
    historico = json.loads(caminho.read_text(encoding="utf-8"))
    try:
        with session_factory.begin() as db:
            if db.get(Preferencia, chave):
                return
            db.add(Preferencia(chave=chave, valor="true"))
            db.flush()
            for item in historico:
                if not isinstance(item, dict):
                    continue
                telefone = telefone_internacional(item.get("telefone") or item.get("id"))
                if not telefone:
                    continue
                conversa = db.get(Conversa, telefone)
                if not conversa:
                    conversa = Conversa(id=telefone, telefone=telefone, nome=(item.get("nome") or telefone)[:255])
                    db.add(conversa)
                    db.flush()
                mensagens = []
                for indice, registro in enumerate(item.get("mensagens") or []):
                    if not isinstance(registro, dict):
                        continue
                    legado = f"{item.get('id') or telefone}:{indice}"
                    identificador = "legacy-" + sha256(legado.encode()).hexdigest()
                    direcao = "received" if registro.get("direcao") == "received" else "sent"
                    novo = Mensagem(
                        conversa_id=conversa.id, meta_id=identificador, direcao=direcao,
                        texto=str(registro.get("texto") or ""), instante=0,
                        hora_legada=str(registro.get("hora") or "")[:12],
                    )
                    mensagens.append(novo)
                    db.add(novo)
                db.flush()
                recebidas = [m.id for m in mensagens if m.direcao == "received"]
                nao_lidas = max(0, int(item.get("nao_lidas") or 0))
                lidas = recebidas[:-nao_lidas] if nao_lidas else recebidas
                conversa.lida_ate = max([conversa.lida_ate, *lidas])
    except IntegrityError:
        with session_factory() as db:
            if not db.get(Preferencia, chave):
                raise


def sessoes():
    demonstracao = database.banco_demonstracao.get()
    return demonstracao if demonstracao is not None else sessoes_principais()


@lru_cache(maxsize=1)
def sessoes_principais():
    pasta = Path(os.getenv("CRM_DATA_DIR") or database.BASE_DIR).resolve()
    if database.engine:
        engine = database.engine
    elif database.DATABASE_URL:
        engine = create_engine(database.DATABASE_URL, pool_pre_ping=True)
    else:
        pasta.mkdir(parents=True, exist_ok=True)
        engine = create_engine(f"sqlite:///{pasta / 'crm_atendimento.sqlite3'}", connect_args={"timeout": 15})
    ChatBase.metadata.create_all(engine)
    session_factory = sessionmaker(engine, expire_on_commit=False)
    if not database.modo_revisao():
        legado = pasta / "whatsapp_conversas.json"
        if not legado.is_file():
            legado = database.BASE_DIR / "whatsapp_conversas.json"
        _importar_historico(session_factory, legado)
    return session_factory


def _modelos():
    return (ConversaConta, MensagemConta) if conta_whatsapp.get() else (Conversa, Mensagem)


def _escopo():
    conta = conta_whatsapp.get()
    return {"conta": conta} if conta else {}


def _contato(db: Session, telefone: str, bsuid: str, conversa_id: str | None):
    conversa, _ = _modelos()
    consulta = select(conversa).filter_by(**_escopo())
    registro = None
    if telefone:
        registro = db.scalar(consulta.where(conversa.telefone == telefone))
    if not registro and telefone:
        alternativo = variante_celular_br(telefone)
        if alternativo:
            registro = db.scalar(consulta.where(conversa.telefone == alternativo))
    if not registro and bsuid:
        registro = db.scalar(consulta.where(conversa.bsuid == bsuid))
    if not registro and conversa_id:
        registro = db.scalar(consulta.where(conversa.id == conversa_id))
    return registro


def _arquivo_vigente(conversa_id):
    return (ArquivoConversa.canal == (conta_whatsapp.get() or "manual"),
            ArquivoConversa.conversa_id == conversa_id, ArquivoConversa.vigente == true())


def definir_arquivamento(conversa_id: str, arquivada: bool, motivo: str, usuario_id: str) -> bool:
    factory = sessoes()
    modelo, _ = _modelos()
    for tentativa in range(2):
        try:
            with factory.begin() as db:
                conversa = db.scalar(select(modelo.id).filter_by(id=conversa_id, **_escopo()).with_for_update())
                if conversa is None:
                    return False
                registro = db.scalar(select(ArquivoConversa).where(*_arquivo_vigente(conversa_id)))
                agora = int(time.time())
                if arquivada and registro is None:
                    db.add(ArquivoConversa(
                        canal=conta_whatsapp.get() or "manual", conversa_id=conversa_id, vigente=True,
                        arquivada_em=agora, arquivada_por=usuario_id, motivo=motivo,
                    ))
                elif not arquivada and registro is not None:
                    registro.vigente = None
                    registro.reaberta_em = agora
                    registro.reaberta_por = usuario_id
            return True
        except IntegrityError:
            if tentativa:
                raise


def registrar_mensagem(*, telefone="", bsuid="", conversa_id=None, nome="", texto, direcao,
                       meta_id=None, instante=None, tipo="text"):
    factory = sessoes()
    modelo, mensagens = _modelos()
    for tentativa in range(2):
        try:
            with factory.begin() as db:
                ja_registrada = db.scalar(select(mensagens).filter_by(meta_id=meta_id, **_escopo())) if meta_id else None
                if ja_registrada:
                    return ja_registrada.conversa_id, ja_registrada.id, False
                conversa = _contato(db, telefone, bsuid, conversa_id)
                reabrir = conversa is not None and direcao == "received" and tipo not in {"reaction", "system"}
                if reabrir:
                    # Serializa a chegada da mensagem com a ação de arquivar a mesma conversa.
                    db.refresh(conversa, with_for_update=True)
                if not conversa:
                    identificador = str(uuid4()) if conta_whatsapp.get() else telefone or bsuid
                    conversa = modelo(**_escopo(), id=identificador, nome=(nome or telefone or "Contato do WhatsApp")[:255])
                    db.add(conversa)
                elif nome and conversa.nome in (conversa.id, conversa.telefone, "Contato do WhatsApp"):
                    conversa.nome = nome[:255]
                if telefone:
                    conversa.telefone = preservar_celular_completo(conversa.telefone or "", telefone)
                if bsuid:
                    conversa.bsuid = bsuid
                db.flush()
                mensagem = mensagens(
                    **_escopo(),
                    conversa_id=conversa.id, meta_id=meta_id, direcao=direcao, texto=texto, tipo=tipo,
                    instante=int(time.time()) if instante is None else instante,
                )
                db.add(mensagem)
                db.flush()
                if reabrir:
                    db.execute(update(ArquivoConversa).where(
                        *_arquivo_vigente(conversa.id), ArquivoConversa.arquivada_em <= mensagem.instante,
                    ).values(vigente=None, reaberta_em=int(time.time())))
                return conversa.id, mensagem.id, True
        except IntegrityError:
            if tentativa:
                raise


def registrar_entrega(meta_id: str, estado: str):
    ordem = ORDEM_ENTREGA.get(estado)
    if not meta_id or ordem is None:
        return
    modelo = EntregaConta if conta_whatsapp.get() else Entrega
    chave = dict(meta_id=meta_id, **_escopo())
    factory = sessoes()
    for tentativa in range(2):
        try:
            with factory.begin() as db:
                entrega = db.get(modelo, chave)
                if entrega is None:
                    db.add(modelo(**chave, estado=estado, ordem=ordem))
                else:
                    db.query(modelo).filter_by(**chave).filter(modelo.ordem < ordem).update(
                        {modelo.estado: estado, modelo.ordem: ordem}, synchronize_session=False
                    )
            return
        except IntegrityError:
            if tentativa:
                raise


def _mensagem_publica(mensagem: Mensagem, estado: str | None):
    return {
        "id": mensagem.id,
        "meta_id": mensagem.meta_id,
        "direcao": mensagem.direcao,
        "tipo": mensagem.tipo,
        "texto": mensagem.texto,
        "instante": mensagem.instante,
        "hora": mensagem.hora_legada or "",
        "status": estado or ("accepted" if mensagem.direcao == "sent" and mensagem.meta_id
                             and not mensagem.meta_id.startswith("legacy-") else None),
    }


def _consultar_conversas(conversa_id: str | None, resumo: bool, estado="todas"):
    conta = conta_whatsapp.get()
    contatos, historico_modelo = _modelos()
    entregas = EntregaConta if conta else Entrega
    ult_id = (select(historico_modelo.id).where(historico_modelo.conversa_id == contatos.id)
              .order_by(historico_modelo.instante.desc(), historico_modelo.id.desc()).limit(1).correlate(contatos).scalar_subquery())
    recebido = historico_modelo.conversa_id == contatos.id, historico_modelo.direcao == "received"
    ult_recebida = (select(func.max(historico_modelo.instante)).where(*recebido)
                    .correlate(contatos).scalar_subquery())
    novas = (select(func.count(historico_modelo.id)).where(*recebido, historico_modelo.id > contatos.lida_ate)
             .correlate(contatos).scalar_subquery())
    query = (select(contatos, historico_modelo, novas, ult_recebida, ArquivoConversa)
             .outerjoin(historico_modelo, historico_modelo.id == ult_id)
             .outerjoin(ArquivoConversa, and_(*_arquivo_vigente(contatos.id)))
             .order_by(historico_modelo.instante.desc(), historico_modelo.id.desc()))
    if conta:
        query = query.where(contatos.conta == conta)
    if conversa_id is not None:
        query = query.where(contatos.id == conversa_id)
    if estado == "ativas":
        query = query.where(ArquivoConversa.id.is_(None))
    elif estado == "arquivadas":
        query = query.where(ArquivoConversa.id.is_not(None))
    with sessoes()() as db:
        registros = db.execute(query).all()
        mensagens = {}
        if not resumo and registros:
            ids = [conversa.id for conversa, *_ in registros]
            vinculo = entregas.meta_id == historico_modelo.meta_id
            if conta:
                vinculo &= entregas.conta == conta
            historico = (select(historico_modelo, entregas.estado).outerjoin(entregas, vinculo)
                         .where(historico_modelo.conversa_id.in_(ids)).order_by(historico_modelo.instante, historico_modelo.id))
            for mensagem, estado in db.execute(historico):
                mensagens.setdefault(mensagem.conversa_id, []).append(_mensagem_publica(mensagem, estado))
        agora = int(time.time())
        resultado = []
        for conversa, ultima, nao_lidas, recebida, arquivo in registros:
            expira = recebida + 86400 if recebida else 0
            dado = {
                "id": conversa.id, "nome": conversa.nome, "telefone": conversa.telefone or "",
                "bsuid": conversa.bsuid or "", "ia_pausada": conversa.ia_pausada,
                "nao_lidas": nao_lidas, "janela_24h": expira > agora, "janela_expira_em": expira,
                "ultima_mensagem": ultima.texto if ultima else "",
                "ultima_direcao": ultima.direcao if ultima else None,
                "ultimo_id": ultima.id if ultima else None,
                "instante": ultima.instante if ultima else 0,
                "hora": (ultima.hora_legada or "") if ultima else "",
                "arquivada": arquivo is not None,
                "arquivada_em": arquivo.arquivada_em if arquivo else None,
                "motivo_arquivamento": arquivo.motivo if arquivo else "",
            }
            if not resumo:
                dado["mensagens"] = mensagens.get(conversa.id, [])
            resultado.append(dado)
        return resultado


def listar_conversas(resumo=False, estado="ativas"):
    return _consultar_conversas(None, resumo, estado)


def obter_conversa(conversa_id: str):
    registros = _consultar_conversas(conversa_id, False)
    return registros[0] if registros else None


def marcar_como_lida(conversa_id: str, mensagem_id: int):
    with sessoes().begin() as db:
        contatos, mensagens = _modelos()
        mensagem = db.scalar(select(mensagens).filter_by(id=mensagem_id, **_escopo()))
        if not mensagem or mensagem.conversa_id != conversa_id:
            return
        db.query(contatos).filter_by(id=conversa_id, **_escopo()).filter(contatos.lida_ate < mensagem_id).update(
            {contatos.lida_ate: mensagem_id}, synchronize_session=False
        )


def pausar_ia(conversa_id: str, pausada: bool):
    with sessoes().begin() as db:
        conversa = _contato(db, "", "", conversa_id)
        if not conversa:
            return False
        conversa.ia_pausada = pausada
        return True


def ler_preferencia(chave: str) -> dict:
    with sessoes()() as db:
        dado = db.get(Preferencia, chave)
        return json.loads(dado.valor) if dado else {}


def salvar_preferencia(chave: str, valor: dict):
    with sessoes().begin() as db:
        db.merge(Preferencia(chave=chave, valor=json.dumps(valor, ensure_ascii=False)))
