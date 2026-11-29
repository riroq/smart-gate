package pl.smartgate.ak52;
import android.content.Context;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
public final class UpdateWorker extends Worker {
    public UpdateWorker(Context c,WorkerParameters p){super(c,p);}
    @Override public Result doWork(){Updates.run(getApplicationContext(),getInputData().getBoolean("manual",false),getInputData().getBoolean("download",false));return Result.success();}
}
