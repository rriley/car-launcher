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
 * The volume is reported as message 515, in the head unit's format: level in the first argument,
 * the highest level at the end of the second.
 */
public class TWUtil {
    private static int frequency = 9850;
    private static int volume = 12;
    private static int muted = 0; // Or the top bit.
    private static int preset = 2;
    /** The saved stations, with an empty place in the middle and at the end. */
    private static final int[] PRESETS = {9190, 9320, 9850, 0, 10170, 0};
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
        if (what == 516 && arg1 != 255) throw new IllegalArgumentException("would set the brightness");
        if (what == 516) broadcast(516, 0, 0x1E50); // Day, brightness 80 by day and 30 by night.
        if (what == 769) handler.obtainMessage(769, 1, 0).sendToTarget();
        if (what == 515 && arg1 == 255) reportVolume();
        if (what == 1025) {
            handler.obtainMessage(1025, 1, 1).sendToTarget();
            handler.obtainMessage(1025, 2, frequency, "Car FM  ").sendToTarget();
            for (int i = 0; i < PRESETS.length; i++) broadcast(1026, i, PRESETS[i]);
            handler.obtainMessage(1025, 4, preset).sendToTarget();
        }
        return 0;
    }

    public int write(int what, int arg1, int arg2) {
        Log.i("FakeRadio", "channel " + type + ": " + what + "," + arg1 + "," + arg2);
        if (what == 513) {
            volume = Math.max(0, Math.min(40, volume + (arg2 == 1 ? 1 : -1)));
            reportVolume();
            return 0;
        }
        if (what == 515) {
            if (arg1 == 1) volume = arg2;
            if (arg1 == 0) muted = arg2 == 1 ? 0x80000000 : 0;
            reportVolume();
            return 0;
        }
        if (what == 1026) {
            preset = arg1;
            frequency = PRESETS[arg1];
            broadcast(1025, 2, frequency);
            broadcast(1025, 4, preset);
            return 0;
        }
        if (what != 1025 || arg1 != 1) throw new IllegalArgumentException("not a command we should send");
        frequency += arg2 == 0 ? 510 : -510;
        handler.obtainMessage(1025, 2, frequency).sendToTarget();
        return 0;
    }

    private static void reportVolume() { broadcast(515, volume | muted, 0x80000028); }

    private static void broadcast(int what, int arg1, int arg2) {
        synchronized (listeners) {
            for (Handler h : listeners) h.obtainMessage(what, arg1, arg2).sendToTarget();
        }
    }
}
