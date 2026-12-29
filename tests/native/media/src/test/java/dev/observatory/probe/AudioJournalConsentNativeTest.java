package dev.observatory.probe;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Synthetic consent UI and service entry only. Never acquires a real microphone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=30,manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class AudioJournalConsentNativeTest {
    @Test public void unapprovedStartCannotRecordAndNoStickyRestart()throws Exception{
        AudioJournalService service=Robolectric.buildService(AudioJournalService.class).create().get();
        assertEquals(android.app.Service.START_NOT_STICKY,service.onStartCommand(null,0,1));
        assertEquals(android.app.Service.START_NOT_STICKY,service.onStartCommand(new Intent().setAction(AudioJournalService.START),0,2));
        assertFalse(AudioJournalService.busy);assertFalse(AudioJournalService.recording);assertNull(Shadows.shadowOf(service).getLastForegroundNotification());service.onDestroy();
    }
    @Test public void localOnlyConsentAndUnpairedShare()throws Exception{
        AudioJournalActivity activity=Robolectric.buildActivity(AudioJournalActivity.class).setup().get();View root=activity.getWindow().getDecorView();
        View start=StatsExportNativeTest.waitView(root,"Start recording");assertFalse(start.isEnabled());
        CheckBox capture=(CheckBox)StatsExportNativeTest.waitView(root,"Everyone being recorded");assertFalse(capture.isChecked());
        assertFalse(((CheckBox)StatsExportNativeTest.waitView(root,"I have permission to share")).isChecked());
        StatsExportNativeTest.waitView(root,"No approved desktop yet");capture.performClick();
        assertTrue(start.isEnabled());assertFalse(AudioJournalService.recording);
        assertNull(StatsExportNativeTest.find(root,"Send to my private journal"));activity.finish();
    }
}
