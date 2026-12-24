import re
import time
import unicodedata
from pathlib import PurePath
from uuid import uuid4

from fastapi import HTTPException
from sqlalchemy import ForeignKey, Integer, String, Text, case, delete, or_, select
from sqlalchemy.orm import Mapped, mapped_column

import chat_store
from autenticacao import Usuario

LIMITE_ARQUIVOS = 12
LIMITE_BYTES = 128 * 1024
TAMANHO_TRECHO = 960
LIMITE_TRECHOS = 4
PALAVRAS_COMUNS = frozenset("""
    agora algo algumas alguns ainda ao aos aqui aquele aquela as assim ate cada com como da das deles dela
    de depois desde do dos
    dois ela ele eles elas em entao entre essa esse esta este estou fale favor fazer foi gostaria isso isto ja
    la mais mas me meu meus minha minhas muito na nao nas nem no nos nossa nossas nosso nossos numa num nunca ola
    onde os ou outra outras outro outros para pela pelo pelas pelos pois por porque posso pode podemos poderia
    quais qual quando que quem quero queria sabe saber se seja sem ser seu seus sua suas sim sobre sou tem
    tenho temos ter toda todas todo todos tudo um uma umas uns voce voces obrigado obrigada
""".split())
TERMOS_DE_PRECO = frozenset("custa custam custar custo custos investimento orcamento orcamentos preco precos valor valores".split())


class Material(chat_store.ChatBase):
    __tablename__ = "crm_ia_materiais"

    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    conta_id: Mapped[str] = mapped_column(ForeignKey(Usuario.id, ondelete="CASCADE"), index=True)
    nome: Mapped[str] = mapped_column(String(120))
    tamanho: Mapped[int] = mapped_column(Integer)
    criado_em: Mapped[int] = mapped_column(Integer)


class Trecho(chat_store.ChatBase):
    __tablename__ = "crm_ia_trechos"

    material_id: Mapped[str] = mapped_column(ForeignKey(Material.id, ondelete="CASCADE"), primary_key=True)
    posicao: Mapped[int] = mapped_column(Integer, primary_key=True)
    texto: Mapped[str] = mapped_column(Text)
    termos: Mapped[str] = mapped_column(Text)


def _termos(texto: str):
    normalizado = unicodedata.normalize("NFKD", texto.casefold())
    normalizado = "".join(letra for letra in normalizado if not unicodedata.combining(letra))
    palavras = re.findall(r"[a-z0-9]{2,40}", normalizado)
    termos = []
    for palavra in palavras:
        if palavra in PALAVRAS_COMUNS:
            continue
        if palavra in TERMOS_DE_PRECO:
            termos.append("preco")
        else:
            termos.append(palavra.removesuffix("s") if len(palavra) > 4 else palavra)
    return list(dict.fromkeys(termos))


def _texto_do_arquivo(dados: bytes):
    if len(dados) > LIMITE_BYTES:
        raise HTTPException(413, "Cada arquivo pode ter até 128 KB.")
    try:
        codificacao = "utf-16" if dados.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig"
        texto = dados.decode(codificacao).replace("\r\n", "\n").replace("\r", "\n").strip()
    except UnicodeError as exc:
        raise HTTPException(422, "Salve o arquivo como texto UTF-8 e tente novamente.") from exc
    if not texto or re.search(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f-\x9f]", texto):
        raise HTTPException(422, "Escolha um arquivo de texto com conteúdo legível.")
    return texto


def _trechos(texto: str):
    for secao in re.split(r"(?m)(?=^#{1,6}[ \t]+\S)", texto, maxsplit=127):
        resto = secao.strip()
        titulo = resto.split("\n", 1)[0][:140] if resto.startswith("#") else ""
        while resto:
            limite = TAMANHO_TRECHO - len(titulo) - 1 if titulo and not resto.startswith(titulo) else TAMANHO_TRECHO
            fim = min(limite, len(resto))
            if fim < len(resto):
                separador = max(resto.rfind("\n", fim // 2, fim), resto.rfind(" ", fim // 2, fim))
                if separador != -1:
                    fim = separador
            trecho = resto[:fim].strip()
            if titulo and not trecho.startswith(titulo):
                trecho = titulo + "\n" + trecho
            yield trecho
            resto = resto[fim:].lstrip()


def _publico(material: Material):
    return {"id": material.id, "nome": material.nome, "tamanho": material.tamanho, "criado_em": material.criado_em}


def listar(conta_id: str):
    consulta = select(Material).where(Material.conta_id == conta_id).order_by(Material.criado_em.desc(), Material.nome)
    with chat_store.sessoes()() as db:
        return [_publico(material) for material in db.scalars(consulta)]


def adicionar(conta_id: str, nome: str, dados: bytes):
    nome = unicodedata.normalize("NFC", nome.strip())
    if (len(nome) > 120 or PurePath(nome).suffix.casefold() not in {".md", ".txt"}
            or any(c in "/\\" or unicodedata.category(c) in {"Cc", "Cf", "Zl", "Zp"} for c in nome)):
        raise HTTPException(422, "Escolha um arquivo .md ou .txt com um nome de até 120 caracteres.")
    texto = _texto_do_arquivo(dados)
    material = Material(id=str(uuid4()), conta_id=conta_id, nome=nome, tamanho=len(dados), criado_em=int(time.time()))
    trechos = [Trecho(material_id=material.id, posicao=i, texto=trecho, termos=" " + " ".join(_termos(trecho)) + " ")
              for i, trecho in enumerate(_trechos(texto))]
    with chat_store.sessoes().begin() as db:
        # Serializa a inclusão para que dois uploads simultâneos respeitem a cota e os nomes.
        if db.get_bind().dialect.name == "sqlite":
            db.connection().exec_driver_sql("BEGIN IMMEDIATE")
        conta = db.scalar(select(Usuario.id).where(Usuario.id == conta_id).with_for_update())
        if conta is None:
            raise HTTPException(401, "Conta indisponível.")
        nomes = db.scalars(select(Material.nome).where(Material.conta_id == conta_id)).all()
        if any(nome.casefold() == existente.casefold() for existente in nomes):
            raise HTTPException(409, "Já existe um material com esse nome.")
        if len(nomes) >= LIMITE_ARQUIVOS:
            raise HTTPException(409, "Você pode adicionar até 12 materiais de referência.")
        db.add(material)
        db.flush()
        db.add_all(trechos)
        return _publico(material)


def remover(conta_id: str, material_id: str):
    with chat_store.sessoes().begin() as db:
        material = db.scalar(select(Material).where(Material.id == material_id, Material.conta_id == conta_id))
        if material is None:
            raise HTTPException(404, "Material de referência não encontrado.")
        db.execute(delete(Trecho).where(Trecho.material_id == material.id))
        db.delete(material)


def buscar_trechos(conta_id: str, pergunta: str, contexto: str = ""):
    pesos = dict.fromkeys(_termos(contexto)[:8], 1)
    pesos.update(dict.fromkeys(_termos(pergunta)[:16], 3))
    if not pesos:
        return []
    encontrados = {termo: Trecho.termos.contains(f" {termo} ") for termo in pesos}
    relevancia = sum(case((expressao, pesos[termo]), else_=0) for termo, expressao in encontrados.items())
    consulta = (select(Material.nome, Trecho.texto, relevancia.label("relevancia"))
                .join(Material, Material.id == Trecho.material_id)
                .where(Material.conta_id == conta_id, or_(*encontrados.values()))
                .order_by(relevancia.desc(), Material.nome, Trecho.posicao).limit(LIMITE_TRECHOS))
    with chat_store.sessoes()() as db:
        resultados = db.execute(consulta).all()
    if not resultados:
        return []
    melhor = resultados[0].relevancia
    return [{"arquivo": nome, "trecho": texto} for nome, texto, pontos in resultados if pontos * 2 >= melhor]
