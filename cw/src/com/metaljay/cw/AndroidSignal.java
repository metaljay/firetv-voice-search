package com.metaljay.cw;

import android.content.ComponentName;
import android.content.Intent;
import android.os.IBinder;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/**
 * Amazon's own "row changed" signal for the Continue watching row, sent to the home screen app's
 * own receiver (the same broadcast Amazon's service sends after it refreshes the row), and the
 * check that the receiver exists. Root only (the receiver isn't exported). The home screen's names
 * and the payload are written here from observing the stick; none of its code is used.
 */
final class AndroidSignal implements Engine.Signal {

    static final String HOME = "com.amazon.tv.launcher";
    static final String RECEIVER = "com.amazon.tv.mediabrowse.CacheBustingAsynchronousReceiver";
    static final String ACTION = "com.amazon.dcp.messaging.topic.com.amazon.dcp.messaging.topic.ftvlauncher.cache.expire.async";
    /**
     * The receiver works through its message in the background, and a message that finds the row still
     * tagged deletes it (and Amazon's list comes back). The caller puts the tag back right after
     * send(), so send() waits until the receiver has had time to read the row.
     */
    static final long SETTLE_MS = 2500;
    static final String PAYLOAD = "{\"operationType\":\"expire\",\"tags\":[\"" + RowWriter.ROW_TAG + "\"]}";

    @Override
    public boolean receiverPresent() {
        try {
            Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "package");
            Object pm = Class.forName("android.content.pm.IPackageManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
            for (Method m : pm.getClass().getMethods()) {
                if (m.getName().equals("getReceiverInfo") && m.getParameterTypes().length == 3) {
                    Class<?>[] p = m.getParameterTypes();
                    Object flags = p[1] == long.class ? (Object) Long.valueOf(0) : (Object) Integer.valueOf(0);
                    return m.invoke(pm, new ComponentName(HOME, RECEIVER), flags, Integer.valueOf(0)) != null;
                }
            }
        } catch (Throwable t) {
            return false;
        }
        return false;
    }

    @Override
    public void send() throws Exception {
        Intent i = new Intent(ACTION);
        i.setComponent(new ComponentName(HOME, RECEIVER));
        i.putExtra("com.amazon.dcp.messaging.MESSAGE_ID", "vs-" + System.currentTimeMillis());
        i.putExtra("com.amazon.dcp.messaging.MESSAGE_PAYLOAD", PAYLOAD.getBytes(StandardCharsets.UTF_8));
        Object am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        for (Method m : am.getClass().getMethods()) {
            if (m.getName().equals("broadcastIntentWithFeature") && m.getParameterTypes().length == 14) {
                Object r = m.invoke(am, null, null, i, null, null, 0, null, null, null, -1, null, false, false, 0);
                if (r instanceof Integer && ((Integer) r).intValue() != 0) throw new IllegalStateException("the signal was refused (" + r + ")");
                Thread.sleep(SETTLE_MS);
                return;
            }
        }
        throw new IllegalStateException("the broadcast call wasn't found");
    }
}
