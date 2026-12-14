import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
SNAPSHOTS = Path("hipda/src/test/snapshots/images")
SCRIPT = ROOT / "scripts/screenshot_diff_report.py"


class SnapshotCoverage(unittest.TestCase):
    def check_window(self, name, width, height):
        with self.subTest(name=name), Image.open(ROOT / SNAPSHOTS / f"{name}.png") as image:
            self.assertEqual((2 * width, 2 * height), image.size)
            image.verify()

    def test_core_windows_in_both_themes(self):
        windows = [(411, 891), (559, 749), (640, 1024), (749, 559), (933, 696), (1280, 800)]
        for group in ("shell", "forum", "multipane"):
            for w, h in windows:
                for theme in ("light", "dark"):
                    self.check_window(f"{group}_w{w}_h{h}_{theme}", w, h)

    def test_shell_edge_cases(self):
        for width, height, mode in [
            (891, 411, "compact"), (340, 800, "narrow"), (749, 559, "drawer"),
            (933, 696, "collapsed"), (411, 891, "step10_font130"),
        ]:
            self.check_window(f"shell_w{width}_h{height}_{mode}_light", width, height)

    def test_thread_windows_panes_and_non_content_states(self):
        for name, width, height in [
            ("w411_light", 411, 891), ("w411_dark", 411, 891), ("w411_oled_pure_black", 411, 891),
            ("w559_light", 559, 749), ("w640_dark", 640, 1024), ("pane411_filter_light", 411, 559),
            ("pane448_dark", 448, 696), ("pane680_light", 680, 800), ("w340_step10_scale13_light", 340, 800),
        ]:
            self.check_window(f"thread_detail_{name}", width, height)
        for state in ("empty_filter", "error", "skeleton"):
            self.check_window(f"thread_detail_w411_{state}_light", 411, 891)
            self.check_window(f"thread_detail_w933_{state}_dark", 933, 696)


class ReviewReport(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.repo = Path(tmp.name)
        self.folder = self.repo / SNAPSHOTS
        self.folder.mkdir(parents=True)
        self.git("init", "-q")
        self.files = ["forum_a_light.png", "forum_b_dark.png", "forum_c_pure_black.png", "读帖 名.png"]
        for name in self.files + ["deleted.png"]:
            self.put(name, "light")
        self.commit()

    def git(self, *args):
        subprocess.run(
            ["git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
             "-c", "commit.gpgSign=false", *args],
            cwd=self.repo, check=True, capture_output=True,
        )

    def put(self, name, theme):
        shutil.copyfile(ROOT / SNAPSHOTS / f"account_w411_{theme}.png", self.folder / name)

    def commit(self):
        self.git("add", ".")
        self.git("commit", "-qm", "fixtures")

    def report(self, *args):
        return subprocess.run(
            [sys.executable, str(SCRIPT), *args], cwd=self.repo, capture_output=True, text=True,
        )

    def test_samples_each_group_and_theme_and_lists_every_addition_and_anomaly_once(self):
        for name in self.files:
            self.put(name, "dark")
        self.put("new.png", "light")
        (self.folder / "deleted.png").unlink()
        self.commit()
        for args in [(), ("--expect-region", "0,0,0.01,0.01")]:
            with self.subTest(args=args):
                result = self.report("HEAD^", "HEAD", *args)
                self.assertEqual(0, result.returncode, result.stderr)
                checklist = result.stdout.split("## 建议目视清单")[1]
                self.assertCountEqual(self.files + ["new.png"], re.findall(r"^- `([^`]+)`", checklist, re.M))
                if args:
                    self.assertEqual(4, checklist.count("OUT-OF-REGION"))

    def test_empty_diff_succeeds_but_bad_input_fails(self):
        self.assertEqual(0, self.report("HEAD", "HEAD").returncode)
        (self.folder / "bad.png").write_bytes(b"broken")
        self.commit()
        for args in [("missing", "HEAD"), ("HEAD^", "HEAD"),
                     ("HEAD", "HEAD", "--expect-region", "nan,0,1,1"),
                     ("HEAD", "HEAD", "--expect-region", "0,0,inf,1")]:
            with self.subTest(args=args):
                self.assertNotEqual(0, self.report(*args).returncode)

    def test_theme_tokens_before_step_numbers_are_covered_once(self):
        names = [f"theme_specimen_w411_{theme}_step3.png" for theme in ("light", "dark", "pure_black")]
        names.append("theme_specimen_w411_light_step5.png")
        for theme in ("light", "dark"):
            for name in names:
                self.put(name, theme)
            self.commit()
        result = self.report("HEAD^", "HEAD")
        self.assertEqual(0, result.returncode, result.stderr)
        checklist = result.stdout.split("## 建议目视清单")[1]
        selected = re.findall(r"^- `theme_specimen_w411_(.+?)_step\d+\.png`", checklist, re.M)
        self.assertCountEqual(["light", "dark", "pure_black"], selected)

    def test_truncated_png_fails_even_if_pixels_can_be_decoded(self):
        path = self.folder / self.files[0]
        path.write_bytes(path.read_bytes()[:-12])
        self.commit()
        self.assertNotEqual(0, self.report("HEAD^", "HEAD").returncode)
