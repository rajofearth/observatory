from pathlib import Path
import importlib.util, sys, unittest
source=Path(__file__).resolve().parents[2]/"tools"/"frame-stats.py"
spec=importlib.util.spec_from_file_location("frame_stats",source)
m=importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)
class FrameStatsTest(unittest.TestCase):
    def test_two_windows_flags_invalid_and_budget(self):
        result=m.parse("""header
---PROFILEDATA---
Flags,IntendedVsync,FrameCompleted,
0,1000000000,1010000000,
1,1000000000,1040000000,
0,2000000000,2020000000,
0,3000000000,9223372036854775807,
0,malformed,0,
---PROFILEDATA---
---PROFILEDATA---
Flags,FrameCompleted,IntendedVsync,
0,3030000000,3000000000,
---PROFILEDATA---""",60)
        self.assertEqual(result["valid_frames"],3)
        self.assertEqual(result["excluded_flagged"],1)
        self.assertEqual(result["invalid_samples"],2)
        self.assertEqual(result["duration_ms"]["p50"],20)
        self.assertEqual(result["duration_ms"]["p95"],30)
        self.assertEqual(result["over_nominal_budget"],2)
    def test_no_frames(self):
        self.assertEqual(m.parse("empty",60)["valid_frames"],0)
        self.assertIsNone(m.parse("empty",60)["duration_ms"]["p95"])
    def test_bad_rate(self):
        for value in [0,float("nan"),float("inf"),1001]:
            with self.assertRaises(ValueError):m.parse("",value)
if __name__=="__main__":unittest.main()
