package android.tw.john;

import android.os.Handler;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Pretends to be the TopWay MCU, so debug builds can show the radio and the volume on an
 * emulator. On a real unit the firmware's own class is found first, and release builds do not
 * contain this one.
 *
 * The volume is reported as message 517 with a flag in the high bits, a made-up format that
 * the volume learner has to work out for itself.
 */
public class TWUtil {
    private static int frequency = 9850;
    private static int volume = 12;
    private static final List<Handler> listeners = new ArrayList<>();
    private Handler handler;
    private final int type;

    public TWUtil(int type) { this.type = type; }

    public int open(short[] messages) {
        Log.i("FakeRadio", "channel " + type + " open, " + messages.length + " messages");
        return 0;
    }

    public int open(short[] messages, int speed) {
        Log.i("FakeRadio", "channel " + type + " open, speed " + speed + ", " + messages.length + " messages");
        return 0;
    }

    public void start() { }

    public void stop() { }

    public void close() { Log.i("FakeRadio", "channel " + type + " closed"); }

    public void addHandler(String tag, Handler handler) {
        this.handler = handler;
        synchronized (listeners) { listeners.add(handler); }
    }

    public void removeHandler(String tag) {
        synchronized (listeners) { listeners.remove(handler); }
        handler = null;
    }

    public int write(int what, int arg1) {
        Log.i("FakeRadio", "channel " + type + ": " + what + "," + arg1);
        if (type != 1) return 0;
        if (what == 769) handler.obtainMessage(769, 1, 0).sendToTarget();
        if (what == 1025) handler.obtainMessage(1025, 2, frequency, "Car FM  ").sendToTarget();
        return 0;
    }

    public int write(int what, int arg1, int arg2) {
        Log.i("FakeRadio", "channel " + type + ": " + what + "," + arg1 + "," + arg2);
        if (what == 513) {
            volume = Math.max(0, Math.min(40, volume + (arg2 == 1 ? 1 : -1)));
            // Some unrelated chatter on a neighbouring message, as a real MCU would send.
            broadcast(516, (int) (System.nanoTime() & 3), 0);
            broadcast(517, 0x100 | volume, 0);
            return 0;
        }
        frequency += arg2 == 0 ? 510 : -510;
        handler.obtainMessage(1025, 2, frequency).sendToTarget();
        return 0;
    }

    private static void broadcast(int what, int arg1, int arg2) {
        synchronized (listeners) {
            for (Handler h : listeners) h.obtainMessage(what, arg1, arg2).sendToTarget();
        }
    }
}
