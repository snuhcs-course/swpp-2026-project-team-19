"""The E2E database: `prepare` builds it once per run, `reset` empties it before each test.

    cd backend
    uv run python ../e2e/backend/e2e_db.py prepare   # create bottlemap_e2e if needed, migrate, seed the catalogue
    uv run python ../e2e/backend/e2e_db.py reset     # back to the state right after prepare
    uv run python ../e2e/backend/e2e_db.py reset --operator SUBJECT EMAIL NAME   # and add an operator

`prepare` drops and rebuilds the schema from the Alembic migrations, loads the product catalogue
(ai/catalog/, no bars) with scripts/seed_catalog.py, and copies every table that has rows into the
schema `e2e_snapshot`. `reset` empties every table and copies the snapshot back, so each test starts
with the catalogue and nothing else. Only a database whose name ends with `_e2e` is touched
(e2e_env.configure); the development and test databases and the deployed one never are.
"""

import json
import subprocess
import sys
from uuid import uuid4

from e2e_env import BACKEND_DIR, RUN_DIR, configure

DATABASE = configure()

from sqlalchemy import create_engine, inspect, text  # noqa: E402
from sqlalchemy.sql.ddl import sort_tables  # noqa: E402
from sqlalchemy.engine import URL  # noqa: E402
from sqlalchemy.exc import ProgrammingError  # noqa: E402

from app.core.config import get_database_url  # noqa: E402
import app.models  # noqa: E402,F401  (registers every table on Base.metadata)
from app.db.base import Base  # noqa: E402

SNAPSHOT = "e2e_snapshot"


def _create_database() -> None:
    url: URL = get_database_url()
    admin = create_engine(url.set(database="postgres"), isolation_level="AUTOCOMMIT")
    with admin.connect() as conn:
        exists = conn.scalar(text("SELECT 1 FROM pg_database WHERE datname = :name"), {"name": DATABASE})
        if not exists:
            try:
                conn.execute(text(f'CREATE DATABASE "{DATABASE}"'))
            except ProgrammingError as error:
                sys.exit(
                    f"Cannot create {DATABASE} as {url.username} ({error.orig}). Create it once as a superuser:\n"
                    f"    sudo -u postgres createdb -O {url.username} {DATABASE}"
                )
            print(f"created database {DATABASE}")
    admin.dispose()


def _tables(conn) -> list[str]:
    """The app's tables (not alembic_version) that the database has."""
    present = set(inspect(conn).get_table_names(schema="public"))
    return sorted(name for name in Base.metadata.tables if name in present)


def _parents_first(names: set[str]) -> list[str]:
    """`names` in an order that inserts parents before children, looking only at the keys among them (the
    whole schema has a cycle, extracted_items and products, that the catalogue tables are not part of)."""
    tables = [Base.metadata.tables[name] for name in names]
    return [table.name for table in sort_tables(tables, skip_fn=lambda key: key.column.table.name not in names)]


def prepare() -> None:
    _create_database()
    engine = create_engine(get_database_url())
    with engine.begin() as conn:
        conn.execute(text("DROP SCHEMA IF EXISTS public CASCADE"))
        conn.execute(text(f"DROP SCHEMA IF EXISTS {SNAPSHOT} CASCADE"))
        conn.execute(text("CREATE SCHEMA public"))

    run = lambda *args: subprocess.run([sys.executable, *args], cwd=BACKEND_DIR, check=True)  # noqa: E731
    run("-m", "alembic", "upgrade", "head")
    RUN_DIR.mkdir(parents=True, exist_ok=True)
    no_bars = RUN_DIR / "no_bars.json"
    no_bars.write_text(json.dumps({"version": "e2e_no_bars", "bars": []}), encoding="utf-8")
    run("scripts/seed_catalog.py", "--bars", str(no_bars))

    with engine.begin() as conn:
        conn.execute(text(f"CREATE SCHEMA {SNAPSHOT}"))
        kept = []
        for name in _tables(conn):
            if conn.scalar(text(f'SELECT EXISTS (SELECT 1 FROM public."{name}")')):
                conn.execute(text(f'CREATE TABLE {SNAPSHOT}."{name}" AS TABLE public."{name}"'))
                kept.append(name)
    engine.dispose()
    print(f"prepared {DATABASE}; snapshot of {', '.join(kept) or 'no tables'}")


def reset(operators: list[tuple[str, str, str]]) -> None:
    """Empty the database back to the snapshot, then add a users row of type operator for each
    (auth subject, email, name): operators are set in the database (iter3 decision), not by applying."""
    engine = create_engine(get_database_url())
    with engine.begin() as conn:
        tables = _tables(conn)
        snapshot = set(inspect(conn).get_table_names(schema=SNAPSHOT))
        if not snapshot and not conn.scalar(
            text("SELECT EXISTS (SELECT 1 FROM information_schema.schemata WHERE schema_name = :s)"), {"s": SNAPSHOT}
        ):
            sys.exit(f"{DATABASE} has no snapshot; run `e2e_db.py prepare` first")
        conn.execute(text("TRUNCATE " + ", ".join(f'public."{name}"' for name in tables) + " CASCADE"))
        for name in _parents_first(snapshot):
            conn.execute(
                text(f'INSERT INTO public."{name}" OVERRIDING SYSTEM VALUE SELECT * FROM {SNAPSHOT}."{name}"')
            )
        for subject, email, name in operators:
            conn.execute(
                text(
                    "INSERT INTO users (id, auth_subject, email, display_name, user_type) "
                    "VALUES (:id, :subject, :email, :name, 'operator')"
                ),
                {"id": uuid4(), "subject": subject, "email": email, "name": name},
            )
    engine.dispose()


if __name__ == "__main__":
    command = sys.argv[1] if len(sys.argv) > 1 else ""
    if command == "prepare":
        prepare()
    elif command == "reset":
        # reset [--operator SUBJECT EMAIL NAME]...
        args, operators = sys.argv[2:], []
        while args[:1] == ["--operator"] and len(args) >= 4:
            operators.append((args[1], args[2], args[3]))
            args = args[4:]
        if args:
            sys.exit(f"unexpected arguments: {args}")
        reset(operators)
    else:
        sys.exit("usage: e2e_db.py prepare | reset [--operator SUBJECT EMAIL NAME]...")
