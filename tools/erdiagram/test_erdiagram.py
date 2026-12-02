"""Unit tests for the ER-diagram generator.

Hermetic: every test builds its own fixture schema JSON and document in a temp
directory, so the suite does not change when the real database schema does.
"""

import json
import tempfile
import unittest
from pathlib import Path

import erdiagram


def _db(version=7, entities=None):
    """A minimal exported-schema `database` object for a fixture JSON file."""
    return {"database": {"version": version, "entities": entities or []}}


def _entity(table, fields, pk=None, fks=None):
    return {
        "tableName": table,
        "fields": fields,
        "primaryKey": {"columnNames": pk or []},
        "foreignKeys": fks,
    }


def _field(name, affinity="TEXT", not_null=True):
    return {"columnName": name, "affinity": affinity, "notNull": not_null}


class LatestSchemaTest(unittest.TestCase):
    def test_picks_highest_version_numerically_not_lexically(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            for n in (2, 6, 10):
                (root / f"{n}.json").write_text(json.dumps(_db(version=n)))
            (root / "notes.json").write_text("{}")  # non-numeric stem ignored
            self.assertEqual(erdiagram.latest_schema(root).name, "10.json")

    def test_raises_when_no_versioned_schema(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(FileNotFoundError):
                erdiagram.latest_schema(Path(d))


class RenderEntityTest(unittest.TestCase):
    def test_marks_pk_fk_and_nullability(self):
        entity = _entity(
            "budget_revision",
            [
                _field("id"),
                _field("budget_id"),
                _field("limit_amount", "INTEGER"),
                _field("custom_end_date", not_null=False),
            ],
            pk=["id"],
            fks=[{"table": "budget", "columns": ["budget_id"], "referencedColumns": ["id"]}],
        )
        lines = erdiagram.render_entity(entity)
        text = "\n".join(lines)
        self.assertIn("budget_revision {", text)
        self.assertRegex(text, r"TEXT\s+id\s+PK")
        self.assertRegex(text, r"TEXT\s+budget_id\s+FK")
        self.assertRegex(text, r"INTEGER\s+limit_amount")
        # a nullable column is annotated so a reviewer sees it at a glance
        self.assertRegex(text, r"TEXT\s+custom_end_date\s+\"nullable\"")

    def test_column_that_is_both_pk_and_fk_gets_both_keys(self):
        entity = _entity(
            "budget_category",
            [_field("budget_id"), _field("category_id")],
            pk=["budget_id", "category_id"],
            fks=[
                {"table": "budget", "columns": ["budget_id"], "referencedColumns": ["id"]},
                {"table": "category", "columns": ["category_id"], "referencedColumns": ["id"]},
            ],
        )
        text = "\n".join(erdiagram.render_entity(entity))
        self.assertRegex(text, r"TEXT\s+budget_id\s+PK,FK")
        self.assertRegex(text, r"TEXT\s+category_id\s+PK,FK")

    def test_fts_entity_without_keys_or_notnull_renders(self):
        # An FTS4 external-content table: empty PK, no foreignKeys, fields lack notNull.
        entity = {
            "tableName": "transaction_fts",
            "fields": [{"columnName": "title", "affinity": "TEXT"}],
            "primaryKey": {"columnNames": []},
            "foreignKeys": None,
        }
        text = "\n".join(erdiagram.render_entity(entity))
        self.assertIn("transaction_fts {", text)
        # no notNull means it is treated as nullable, and nothing blows up
        self.assertRegex(text, r"TEXT\s+title\s+\"nullable\"")


class RelationshipsTest(unittest.TestCase):
    def test_edge_points_from_parent_to_child_labelled_by_column(self):
        entities = [
            _entity("budget", [_field("id")], pk=["id"]),
            _entity(
                "budget_revision",
                [_field("id"), _field("budget_id")],
                pk=["id"],
                fks=[{"table": "budget", "columns": ["budget_id"], "referencedColumns": ["id"]}],
            ),
        ]
        rels = erdiagram.render_relationships(entities)
        self.assertEqual(rels, ['    budget ||--o{ budget_revision : "budget_id"'])

    def test_no_edges_when_no_foreign_keys(self):
        entities = [_entity("budget", [_field("id")], pk=["id"])]
        self.assertEqual(erdiagram.render_relationships(entities), [])


class RenderMermaidTest(unittest.TestCase):
    def test_starts_with_erdiagram_and_lists_every_table(self):
        db = _db(
            entities=[
                _entity("account", [_field("id")], pk=["id"]),
                _entity("category", [_field("id")], pk=["id"]),
            ]
        )["database"]
        out = erdiagram.render_mermaid(db)
        self.assertTrue(out.startswith("erDiagram"))
        self.assertIn("account {", out)
        self.assertIn("category {", out)


class InjectTest(unittest.TestCase):
    def test_replaces_between_markers_and_is_idempotent(self):
        doc = f"# Data model\n\nbefore\n\n{erdiagram.BEGIN}\nOLD\n{erdiagram.END}\n\nafter\n"
        once = erdiagram.inject(doc, "SECTION")
        self.assertIn("SECTION", once)
        self.assertNotIn("OLD", once)
        self.assertIn("before", once)
        self.assertIn("after", once)
        # running again over its own output changes nothing
        self.assertEqual(once, erdiagram.inject(once, "SECTION"))

    def test_raises_when_markers_absent(self):
        with self.assertRaises(ValueError):
            erdiagram.inject("# Data model\n\nno markers here\n", "SECTION")


class GenerateAndCheckTest(unittest.TestCase):
    def _fixture(self, root: Path):
        schemas = root / "schemas"
        schemas.mkdir()
        db = _db(
            version=3,
            entities=[
                _entity("budget", [_field("id"), _field("name")], pk=["id"]),
                _entity(
                    "budget_revision",
                    [_field("id"), _field("budget_id")],
                    pk=["id"],
                    fks=[{"table": "budget", "columns": ["budget_id"], "referencedColumns": ["id"]}],
                ),
            ],
        )
        (schemas / "3.json").write_text(json.dumps(db))
        doc = root / "data-model.md"
        doc.write_text(f"# Data model\n\n{erdiagram.BEGIN}\n\nstale\n\n{erdiagram.END}\n")
        return schemas, doc

    def test_generate_embeds_a_mermaid_block_citing_the_version(self):
        with tempfile.TemporaryDirectory() as d:
            schemas, doc = self._fixture(Path(d))
            new = erdiagram.generate(schemas, doc)
            self.assertIn("```mermaid", new)
            self.assertIn("erDiagram", new)
            self.assertIn("schema v3", new)
            self.assertIn('budget ||--o{ budget_revision', new)

    def test_check_is_true_when_fresh_false_when_stale(self):
        with tempfile.TemporaryDirectory() as d:
            schemas, doc = self._fixture(Path(d))
            self.assertFalse(erdiagram.is_fresh(schemas, doc))  # still "stale"
            doc.write_text(erdiagram.generate(schemas, doc))
            self.assertTrue(erdiagram.is_fresh(schemas, doc))


if __name__ == "__main__":
    unittest.main()
