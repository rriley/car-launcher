package android.tw.john;

import android.os.Handler;
import android.util.Log;

/**
 * Pretends to be the TopWay radio, so debug builds can show the radio on an emulator. On a real
 * unit the firmware's own class is found first, and release builds do not contain this one.
 */
public class TWUtil {
    private static int frequency = 9850;
    private Handler handler;

    public TWUtil(int type) { }

    public int open(short[] messages) { return 0; }

    public void start() { }

    public void stop() { }

    public void close() { }

    public void addHandler(String tag, Handler handler) { this.handler = handler; }

    public void removeHandler(String tag) { handler = null; }

    public int write(int what, int arg1) {
        Log.i("FakeRadio", what + "," + arg1);
        if (what == 769) handler.obtainMessage(769, 1, 0).sendToTarget();
        if (what == 1025) handler.obtainMessage(1025, 2, frequency, "Car FM  ").sendToTarget();
        return 0;
    }

    public int write(int what, int arg1, int arg2) {
        Log.i("FakeRadio", what + "," + arg1 + "," + arg2);
        frequency += arg2 == 0 ? 510 : -510;
        handler.obtainMessage(1025, 2, frequency).sendToTarget();
        return 0;
    }
}
