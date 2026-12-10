import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path
from engine.convert import command, convert, probe

class PlannerTests(unittest.TestCase):
    def test_crf(self):
        args = command("in.mp4", "out.mkv", "hevc", "high")
        self.assertEqual(args[args.index("-crf") + 1], "19")
    def test_incompatible(self):
        with self.assertRaises(ValueError):
            command("in.mp4", "out.webm", "h264")
    def test_copy(self):
        self.assertIn("copy", command("in.mp4", "out.mkv", copy=True))
    def test_same_file(self):
        with self.assertRaises(ValueError):
            command("in.mp4", "in.mp4")

@unittest.skipUnless(shutil.which("ffmpeg") and shutil.which("ffprobe"), "requires ffmpeg")
class IntegrationTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.source = self.root / "source.mp4"
        subprocess.run(["ffmpeg","-v","error","-f","lavfi","-i","testsrc2=size=320x240:rate=24","-f","lavfi","-i","sine=frequency=440:sample_rate=48000","-t","2","-c:v","libx264","-crf","15","-pix_fmt","yuv420p","-c:a","aac",str(self.source)],check=True)
    def test_transcode(self):
        out = self.root / "converted.mp4"
        convert(self.source, out, "h264", "balanced")
        self.assertEqual(probe(out)["streams"][0]["codec_name"],"h264")
    def test_audio(self):
        out = self.root / "audio.mp3"
        convert(self.source, out, audio_only=True)
        self.assertEqual([s["codec_type"] for s in probe(out)["streams"]], ["audio"])
    def test_remux(self):
        out = self.root / "copy.mkv"
        convert(self.source, out, copy=True)
        self.assertEqual(probe(out)["streams"][0]["codec_name"], "h264")
    def test_no_overwrite(self):
        with self.assertRaises(FileExistsError):
            convert(self.source, self.source)
    def test_failure_no_output(self):
        out = self.root / "bad.webm"
        with self.assertRaises(ValueError):
            convert(self.source, out, "h264")
        self.assertFalse(out.exists())
