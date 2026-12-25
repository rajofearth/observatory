package dev.observatory.probe;
import android.app.job.JobService;
import android.app.job.JobParameters;
import android.content.SharedPreferences;
public final class PulseJob extends JobService {
  @Override public boolean onStartJob(JobParameters p) {
    SharedPreferences s = getSharedPreferences(SignalListener.PREFS, MODE_PRIVATE);
    if (p.getJobId() == 601 || p.getJobId() == 602) {
      s.edit().putLong("job_"+p.getJobId()+"_ran_ms", System.currentTimeMillis()).commit();
    }
    return false;
  }
  @Override public boolean onStopJob(JobParameters p) { return true; }
}
