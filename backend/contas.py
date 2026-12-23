"""Administra credenciais a partir do terminal do serviço."""
import argparse
import getpass
import time
from uuid import uuid4

from pydantic import EmailStr, SecretStr, TypeAdapter

import autenticacao as auth
import chat_store
import database
from cadastro import VALIDADE_REVISOR


def ler_senha():
    senha = getpass.getpass("Senha (14 a 128 caracteres): ")
    if senha != getpass.getpass("Confirme a senha: "):
        raise SystemExit("As senhas digitadas precisam coincidir.")
    try:
        return auth.criar_hash(SecretStr(senha))
    except ValueError as exc:
        raise SystemExit(str(exc)) from exc


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("acao", choices=["gerar-hash", "definir-admin", "definir-revisor", "encerrar-revisao"])
    parser.add_argument("--email")
    args = parser.parse_args()
    if args.acao == "gerar-hash":
        print(ler_senha())
        return
    if args.acao in {"definir-revisor", "encerrar-revisao"} and not database.modo_revisao():
        parser.error("A ação exige o ambiente isolado de revisão.")
    if not args.email:
        parser.error("--email é obrigatório.")
    email = auth.email_normalizado(TypeAdapter(EmailStr).validate_python(args.email))
    senha_hash = "" if args.acao == "encerrar-revisao" else ler_senha()
    with chat_store.sessoes().begin() as db:
        if args.acao == "encerrar-revisao":
            pessoa = auth.localizar_usuario(db, email)
            if pessoa is None or pessoa.papel != "revisor":
                parser.error("Conta de revisão não encontrada.")
            auth.substituir_senha(db, pessoa, auth.hash_ausente)
            pessoa.expira_em = int(time.time())
        elif args.acao == "definir-admin":
            admin = db.get(auth.Usuario, "admin")
            existente = auth.localizar_usuario(db, email)
            if existente and existente.id != "admin":
                parser.error("E-mail já usado por outra conta.")
            if admin:
                admin.email = email
                auth.substituir_senha(db, admin, senha_hash)
            else:
                db.add(auth.Usuario(id="admin", email=email, papel="admin", senha_hash=senha_hash))
        else:
            pessoa = auth.localizar_usuario(db, email)
            if pessoa and pessoa.papel != "revisor":
                parser.error("E-mail já usado pela administração.")
            if pessoa:
                auth.substituir_senha(db, pessoa, senha_hash)
                pessoa.expira_em = int(time.time()) + VALIDADE_REVISOR
            else:
                db.add(auth.Usuario(id=str(uuid4()), email=email, papel="revisor", senha_hash=senha_hash,
                                    expira_em=int(time.time()) + VALIDADE_REVISOR))
    print("Conta atualizada.")


if __name__ == "__main__":
    main()
