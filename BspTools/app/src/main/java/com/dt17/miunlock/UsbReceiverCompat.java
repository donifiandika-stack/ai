package com.dt17.miunlock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.os.Build;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

public final class UsbReceiverCompat {

    private static final int RECEIVER_NOT_EXPORTED = 4;

    private UsbReceiverCompat() {
    }

    public static void register(Context context, BroadcastReceiver receiver, IntentFilter filter) {
        if (Build.VERSION.SDK_INT < 33) {
            context.registerReceiver(receiver, filter);
            return;
        }

        try {
            Method register = Context.class.getMethod("registerReceiver",
                BroadcastReceiver.class, IntentFilter.class, int.class);
            register.invoke(context, receiver, filter, RECEIVER_NOT_EXPORTED);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new IllegalStateException("Gagal mendaftarkan USB permission receiver.", cause);
        } catch (Exception e) {
            throw new IllegalStateException("API receiver Android 13 tidak tersedia.", e);
        }
    }
}
