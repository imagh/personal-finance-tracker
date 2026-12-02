"""Generate the database ER diagram from the exported Room schema.

The exported schema JSON (`app/schemas/<db class>/<version>.json`) is the
canonical description of the database and is regenerated on every build, so a
diagram derived from it cannot drift. This script reads the highest-numbered
schema file and renders a Mermaid `erDiagram` — one entity per table with its
columns (type, primary-key and foreign-key markers, nullability) and one edge
per foreign key — then injects it between the generated-section markers in the
data-model document.

Run it after a schema change (or in `--check` mode on push) so the committed
diagram always matches the schema:

    python3 tools/erdiagram/erdiagram.py           # rewrite the section
    python3 tools/erdiagram/erdiagram.py --check    # fail if it is stale

It is pure standard library and runs under `python3 -I`.
"""

import argparse
import json
import re
import sys
from pathlib import Path

#: Markers delimiting the generated block in the data-model document. The text
#: between them is owned by this script; everything else in the file is hand-written.
BEGIN = "<!-- BEGIN GENERATED: er-diagram (tools/erdiagram) -->"
END = "<!-- END GENERATED: er-diagram -->"

#: Defaults relative to the repository root (this file is tools/erdiagram/erdiagram.py).
_REPO = Path(__file__).resolve().parents[2]
DEFAULT_SCHEMAS = _REPO / "app" / "schemas" / "dev.imagh.pft.app.data.PftDatabase"
DEFAULT_DOC = _REPO / "docs" / "architecture" / "data-model.md"


def latest_schema(schemas_dir: Path) -> Path:
    """The schema JSON with the greatest version, compared as an integer."""
    versioned = [p for p in schemas_dir.glob("*.json") if p.stem.isdigit()]
    if not versioned:
        raise FileNotFoundError(f"no versioned schema JSON in {schemas_dir}")
    return max(versioned, key=lambda p: int(p.stem))


def load_database(path: Path) -> dict:
    """The `database` object of an exported Room schema file."""
    return json.loads(path.read_text())["database"]


def _foreign_key_columns(entity: dict) -> dict:
    """Map each foreign-key column of `entity` to the table it references."""
    columns: dict = {}
    for fk in entity.get("foreignKeys") or []:
        for col in fk["columns"]:
            columns[col] = fk["table"]
    return columns


def render_entity(entity: dict) -> list[str]:
    """The Mermaid entity block (name plus one attribute line per column).

    A column is tagged `PK`, `FK` or `PK,FK` from the primary and foreign keys,
    and annotated `"nullable"` when it is not `NOT NULL`. FTS virtual tables have
    an empty primary key, no foreign keys and fields without `notNull`; all three
    are handled without special-casing.
    """
    primary = set(entity.get("primaryKey", {}).get("columnNames", []))
    foreign = _foreign_key_columns(entity)
    lines = [f"    {entity['tableName']} {{"]
    for field in entity["fields"]:
        col = field["columnName"]
        affinity = field.get("affinity") or "TEXT"
        keys = [k for k, present in (("PK", col in primary), ("FK", col in foreign)) if present]
        parts = [f"        {affinity}", col]
        if keys:
            parts.append(",".join(keys))
        if not field.get("notNull"):
            parts.append('"nullable"')
        lines.append(" ".join(parts))
    lines.append("    }")
    return lines


def render_relationships(entities: list) -> list[str]:
    """One `parent ||--o{ child : "cols"` edge per foreign key (parent to child)."""
    edges = []
    for entity in entities:
        for fk in entity.get("foreignKeys") or []:
            label = ", ".join(fk["columns"])
            edges.append(f'    {fk["table"]} ||--o{{ {entity["tableName"]} : "{label}"')
    return edges


def render_mermaid(db: dict) -> str:
    """The full `erDiagram` body (no code fence)."""
    entities = db["entities"]
    lines = ["erDiagram"]
    for entity in entities:
        lines.extend(render_entity(entity))
    edges = render_relationships(entities)
    if edges:
        lines.append("")
        lines.extend(edges)
    return "\n".join(lines)


def render_section(db: dict, source_name: str) -> str:
    """The generated section content: a provenance note then a fenced Mermaid block."""
    note = (
        f"_Generated from `{source_name}` (schema v{db['version']}) by `tools/erdiagram`. "
        "Do not edit by hand — run `python3 tools/erdiagram/erdiagram.py` after a schema change._"
    )
    return f"{note}\n\n```mermaid\n{render_mermaid(db)}\n```"


def inject(doc_text: str, section_text: str) -> str:
    """Replace the text between the markers with `section_text` (markers kept)."""
    if BEGIN not in doc_text or END not in doc_text:
        raise ValueError(
            f"markers not found in document; add a section delimited by\n  {BEGIN}\n  {END}"
        )
    pattern = re.compile(re.escape(BEGIN) + r".*?" + re.escape(END), re.DOTALL)
    replacement = f"{BEGIN}\n\n{section_text}\n\n{END}"
    return pattern.sub(lambda _match: replacement, doc_text, count=1)


def generate(schemas_dir: Path, doc_path: Path) -> str:
    """The document rewritten with the diagram for the latest schema."""
    schema = latest_schema(schemas_dir)
    section = render_section(load_database(schema), schema.name)
    return inject(doc_path.read_text(), section)


def is_fresh(schemas_dir: Path, doc_path: Path) -> bool:
    """True when the document already holds the diagram for the latest schema."""
    return doc_path.read_text() == generate(schemas_dir, doc_path)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="Generate the database ER diagram.")
    parser.add_argument("--schemas-dir", type=Path, default=DEFAULT_SCHEMAS)
    parser.add_argument("--doc", type=Path, default=DEFAULT_DOC)
    parser.add_argument(
        "--check",
        action="store_true",
        help="exit non-zero if the diagram is out of date instead of rewriting it",
    )
    args = parser.parse_args(argv)

    if args.check:
        if is_fresh(args.schemas_dir, args.doc):
            return 0
        print(
            f"{args.doc} is out of date with {args.schemas_dir}. "
            "Run: python3 tools/erdiagram/erdiagram.py",
            file=sys.stderr,
        )
        return 1

    args.doc.write_text(generate(args.schemas_dir, args.doc))
    print(f"Wrote the ER diagram for the latest schema into {args.doc}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
