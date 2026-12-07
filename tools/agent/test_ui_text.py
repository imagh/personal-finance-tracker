"""Tests for ui_text.py: a short text view of a uiautomator dump, and finding a node to tap."""
import io
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import ui_text  # noqa: E402

DUMP = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
  <node index="0" text="" content-desc="" clickable="false" bounds="[0,0][1080,2400]" package="dev.imagh.pft"
        class="android.widget.FrameLayout" resource-id="" checkable="false" focusable="false">
    <node index="0" text="Budgets" content-desc="" clickable="false" bounds="[40,100][400,180]"/>
    <node index="1" text="" content-desc="Add budget" clickable="true" bounds="[900,2100][1040,2240]"/>
    <node index="2" text="Groceries&#10;96% used" content-desc="" clickable="true" bounds="[0,300][1080,460]"/>
    <node index="3" text="Groceries" content-desc="" clickable="true" bounds="[0,500][1080,660]"/>
  </node>
</hierarchy>
"""


class UiTextTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dump = Path(self.tmp.name) / "ui.xml"
        self.dump.write_text(DUMP)

    def tearDown(self):
        self.tmp.cleanup()

    def run_cli(self, *args):
        out = io.StringIO()
        with redirect_stdout(out):
            code = ui_text.main(list(args))
        return code, out.getvalue()

    def test_lists_only_nodes_with_text_or_a_description_one_line_each(self):
        code, out = self.run_cli("list", str(self.dump))
        self.assertEqual(0, code)
        self.assertEqual([
            "[40,100][400,180]     Budgets",
            "[900,2100][1040,2240] [C] Add budget",
            "[0,300][1080,460] [C] Groceries | 96% used",
            "[0,500][1080,660] [C] Groceries",
        ], out.splitlines())
        self.assertNotIn("FrameLayout", out)

    def test_find_prints_the_centre_of_the_nth_match(self):
        self.assertEqual((0, "970 2170\n"), self.run_cli("find", str(self.dump), "Add budget"))
        self.assertEqual((0, "540 380\n"), self.run_cli("find", str(self.dump), "Groceries"))
        self.assertEqual((0, "540 580\n"), self.run_cli("find", str(self.dump), "Groceries", "2"))

    def test_find_without_a_match_fails(self):
        code, out = self.run_cli("find", str(self.dump), "Loans")
        self.assertEqual(1, code)
        self.assertIn("no match", out)


if __name__ == "__main__":
    unittest.main()
