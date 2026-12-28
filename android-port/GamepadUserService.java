package com.gyropad.android;

import android.content.Context;
import android.util.Log;
import androidx.annotation.Keep;

/** Shell-UID UserService launched and managed by iAdb. */
@Keep
public final class GamepadUserService extends IGamepadService.Stub {
    private static final String TAG = "GamepadUinput";
    private volatile boolean created = false;
    private volatile int deviceFd = -1;
    private volatile String lastError = "none";
    private volatile boolean nativeLibraryLoaded = false;

    @Keep
    public GamepadUserService() {
        super();
        Log.i(TAG, "GamepadUserService constructor entered");
    }

    @Keep
    public GamepadUserService(Context context) {
        this();
    }

    private native int nativeCreate();
    private native boolean nativeSend(int fd, int buttons, float lx, float ly, float rx, float ry, float lt, float rt);
    private native void nativeDestroy(int fd);

    @Override
    public synchronized boolean startDevice() {
        if (created && deviceFd >= 0) return true;
        try {
            if (!nativeLibraryLoaded) {
                System.loadLibrary("gamepad_uinput");
                nativeLibraryLoaded = true;
            }
            deviceFd = nativeCreate();
            created = deviceFd >= 0;
            lastError = created ? "none" : "nativeCreate errno=" + (-deviceFd);
            Log.i(TAG, "uinput create result fd=" + deviceFd + " error=" + lastError);
            return created;
        } catch (Throwable t) {
            lastError = t.getClass().getName() + ": " + (t.getMessage() == null ? "no detail" : t.getMessage());
            Log.e(TAG, "Unable to create uinput device: " + lastError, t);
            created = false; deviceFd = -1; return false;
        }
    }

    @Override
    public void sendState(int buttons, float leftX, float leftY, float rightX, float rightY, float leftTrigger, float rightTrigger) {
        final int fd=deviceFd;
        if(!created || fd<0) return;
        try { nativeSend(fd,buttons,clamp(leftX),clamp(leftY),clamp(rightX),clamp(rightY),clamp(leftTrigger),clamp(rightTrigger)); }
        catch(Throwable t) {
            Log.e(TAG,"uinput event write failed",t);
            lastError="nativeSend: "+t.getClass().getSimpleName()+": "+t.getMessage();
        }
    }

    private static float clamp(float value) { return Math.max(-1.0f,Math.min(1.0f,value)); }

    @Override
    public synchronized void stopDevice() {
        final int fd=deviceFd;
        if(fd>=0) try { nativeDestroy(fd); } catch(Throwable t) { Log.w(TAG,"uinput destroy failed",t); }
        deviceFd=-1;created=false;
    }

    @Override
    public String status() {
        return "uid="+android.system.Os.getuid()+", pid="+android.system.Os.getpid()
                +", uinput="+(created?"connected":"disconnected")+", error="+lastError;
    }

    @Override
    public void destroy() {
        Log.i(TAG,"Destroying iAdb GamepadUserService");
        stopDevice();
        System.exit(0);
    }
}