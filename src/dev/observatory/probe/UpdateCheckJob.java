package dev.observatory.probe;
import android.app.job.*;
public final class UpdateCheckJob extends JobService {
    @Override public boolean onStartJob(JobParameters p){if(!UpdateManager.enabled(this))return false;UpdateManager.checkAsync(this,false,()->jobFinished(p,false));return true;}
    @Override public boolean onStopJob(JobParameters p){return true;}
}
