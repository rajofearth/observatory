from pathlib import Path
import xml.etree.ElementTree as ET
import unittest
ROOT=Path(__file__).resolve().parents[2]
NS='{http://schemas.android.com/apk/res/android}'
S=ROOT/'src/dev/observatory/probe'
class NearbyServiceContract(unittest.TestCase):
 def test_manifest(self):
  manifest=ET.parse(ROOT/'AndroidManifest.xml').getroot()
  self.assertEqual(len(manifest.findall('uses-permission')),14)
  services=manifest.findall('./application/service')
  service=next(s for s in services if s.attrib[NS+'name'].endswith('.NearbySharingService'))
  self.assertEqual(service.attrib[NS+'exported'],'false')
  self.assertEqual(service.attrib[NS+'foregroundServiceType'],'connectedDevice')
 def test_no_telemetry_or_boot(self):
  share=(S/'NearbySharingService.java').read_text()
  for prohibited in ['Store.', 'CollectorJob','MotionService','SensorManager','LocationManager','SignalListener','START_STICKY']:
   self.assertNotIn(prohibited,share)
  self.assertIn('START_NOT_STICKY',share)
  self.assertIn('startForeground(',share)
  self.assertIn('Stop background sharing',share)
  self.assertNotIn('NearbySharingService',(S/'BootReceiver.java').read_text())
  self.assertNotIn('NearbyRuntime',(S/'MotionService.java').read_text())
  runtime=(S/'NearbyRuntime.java').read_text()
  self.assertNotIn('MotionService',runtime)
  self.assertNotIn('Store.active',runtime)
  self.assertIn('uiOwner!=null,sharingForeground,enabled',runtime)
  self.assertIn('Open Nearby to verify a new device',runtime)
if __name__=='__main__': unittest.main()
