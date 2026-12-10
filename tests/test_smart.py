import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path
from engine.smart import sample_windows, choose_candidate, compare, smart_convert

class SmartPlannerTests(unittest.TestCase):
    def test_short_video(self):
        self.assertEqual(sample_windows(2),[(0,2)])
    def test_distributed_samples(self):
        self.assertEqual(sample_windows(100,3,4),[(0,4),(48,4),(96,4)])
    def test_budget(self):
        with self.assertRaises(ValueError):
            sample_windows(100,99)
    def test_select_smallest_passing(self):
        candidates=[dict(crf=18,sample_bytes=200,worst_sample_mean=.99),
                    dict(crf=22,sample_bytes=100,worst_sample_mean=.98),
                    dict(crf=30,sample_bytes=50,worst_sample_mean=.90)]
        self.assertEqual(choose_candidate(candidates,.98)["crf"],22)
    def test_reject_no_candidate(self):
        with self.assertRaises(ValueError):
            choose_candidate([dict(crf=30,sample_bytes=1,worst_sample_mean=.9)],.99)

@unittest.skipUnless(shutil.which("ffmpeg") and shutil.which("ffprobe"),"requires ffmpeg")
class SmartIntegrationTests(unittest.TestCase):
    def setUp(self):
        t=tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.root=Path(t.name)
        self.source=self.root/"source.mkv"
        subprocess.run(["ffmpeg","-v","error","-f","lavfi","-i","testsrc2=size=160x120:rate=24",
                        "-t","2","-c:v","ffv1","-pix_fmt","yuv420p",str(self.source)],check=True)
    def test_identical_ssim(self):
        result=compare(self.source,self.source)
        self.assertAlmostEqual(result["mean"],1,places=5)
        self.assertEqual(result["frames"],48)
    def test_smart_full_output(self):
        dest=self.root/"result.mp4"
        report=smart_convert(self.source,dest,"h264",threshold=.94,count=2,seconds=.5,candidates=(18,24))
        self.assertTrue(dest.exists())
        self.assertLess(report["output_bytes"],report["input_bytes"])
        self.assertGreaterEqual(report["full_quality"]["mean"],.94)
        self.assertEqual(report["full_quality"]["frames"],48)
        self.assertTrue(self.source.exists())
    def test_reject_impossible_quality(self):
        dest=self.root/"rejected.mp4"
        with self.assertRaises(ValueError):
            smart_convert(self.source,dest,"h264",threshold=1,count=1,seconds=.5,candidates=(40,))
        self.assertFalse(dest.exists())
        self.assertTrue(self.source.exists())
