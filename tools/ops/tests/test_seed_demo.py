"""演示数据入口回归测试；不连接 Docker 或数据库。"""

import importlib.util
import io
from contextlib import redirect_stdout
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


SCRIPT = Path(__file__).resolve().parents[1] / "seed-demo.py"
SPEC = importlib.util.spec_from_file_location("seed_demo", SCRIPT)
seed_demo = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(seed_demo)


class SeedDemoTest(unittest.TestCase):
    def test_existing_or_partial_demo_does_not_write(self):
        for existing in (1, 16):
            with self.subTest(existing=existing), \
                    patch("sys.argv", [str(SCRIPT)]), \
                    patch.object(seed_demo, "fetch_scalar", return_value=str(existing)), \
                    patch.object(seed_demo, "build_sql") as build, \
                    patch.object(seed_demo, "run_statements") as write, \
                    patch.object(seed_demo, "write_file_into_container") as file_write, \
                    redirect_stdout(io.StringIO()):
                seed_demo.main()
                build.assert_not_called()
                write.assert_not_called()
                file_write.assert_not_called()

    def test_empty_demo_is_written_once(self):
        statements = ["INSERT INTO synthetic_fixture VALUES (1);"]
        with patch("sys.argv", [str(SCRIPT)]), \
                patch.object(seed_demo, "fetch_scalar", side_effect=["0", "residents 16"]), \
                patch.object(seed_demo, "build_sql", return_value=(statements, [])), \
                patch.object(seed_demo, "run_statements") as write, \
                redirect_stdout(io.StringIO()):
            seed_demo.main()
            write.assert_called_once_with(statements)

    def test_check_only_reads_counts(self):
        with patch("sys.argv", [str(SCRIPT), "--check"]), \
                patch.object(seed_demo, "fetch_scalar", return_value="residents 16") as read, \
                patch.object(seed_demo, "build_sql") as build, \
                redirect_stdout(io.StringIO()):
            seed_demo.main()
            read.assert_called_once_with(seed_demo.CHECK_SQL)
            build.assert_not_called()

    def test_export_does_not_execute_sql(self):
        with tempfile.TemporaryDirectory() as directory:
            destination = Path(directory) / "demo.sql"
            with patch("sys.argv", [str(SCRIPT), "--emit-sql", str(destination)]), \
                    patch.object(seed_demo, "build_sql", return_value=(["SELECT 1;"], [])), \
                    patch.object(seed_demo, "run_statements") as write, \
                    redirect_stdout(io.StringIO()):
                seed_demo.main()
                write.assert_not_called()
                self.assertEqual(destination.read_text(), "START TRANSACTION;\nSELECT 1;\nCOMMIT;\n")


if __name__ == "__main__":
    unittest.main()
