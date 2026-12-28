#include <jni.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <fcntl.h>
#include <unistd.h>
#include <cstring>
#include <cerrno>
#include <algorithm>
#include <cmath>

static bool emit(int fd, unsigned short type, unsigned short code, int value) {
    input_event ev{};
    ev.type = type; ev.code = code; ev.value = value;
    return write(fd, &ev, sizeof(ev)) == sizeof(ev);
}
static int axis(float v) { return (int)std::lround(std::max(-1.0f, std::min(1.0f, v)) * 32767.0f); }

extern "C" JNIEXPORT jint JNICALL
Java_com_gyropad_android_GamepadUserService_nativeCreate(JNIEnv*, jobject) {
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return -errno;
    if (ioctl(fd, UI_SET_EVBIT, EV_KEY) < 0 || ioctl(fd, UI_SET_EVBIT, EV_ABS) < 0) {
        int error = errno; close(fd); return -error;
    }
    const int keys[] = {BTN_SOUTH, BTN_EAST, BTN_WEST, BTN_NORTH, BTN_TL, BTN_TR, BTN_TL2, BTN_TR2,
        BTN_SELECT, BTN_START, BTN_THUMBL, BTN_THUMBR, KEY_UP, KEY_DOWN, KEY_LEFT, KEY_RIGHT};
    for (int k : keys) if (ioctl(fd, UI_SET_KEYBIT, k) < 0) { int error = errno; close(fd); return -error; }
    const int axes[] = {ABS_X, ABS_Y, ABS_RX, ABS_RY, ABS_HAT0X, ABS_HAT0Y};
    for (int a : axes) if (ioctl(fd, UI_SET_ABSBIT, a) < 0) { int error = errno; close(fd); return -error; }

    uinput_user_dev dev{};
    std::strncpy(dev.name, "Microsoft X-Box 360 pad", UINPUT_MAX_NAME_SIZE - 1);
    dev.id.bustype = BUS_USB; dev.id.vendor = 0x045e; dev.id.product = 0x028e; dev.id.version = 1;
    for (int a : {ABS_X, ABS_Y, ABS_RX, ABS_RY}) {
        dev.absmin[a] = -32768; dev.absmax[a] = 32767; dev.absfuzz[a] = 16; dev.absflat[a] = 128;
    }
    for (int a : {ABS_HAT0X, ABS_HAT0Y}) { dev.absmin[a] = -1; dev.absmax[a] = 1; }
    if (write(fd, &dev, sizeof(dev)) != sizeof(dev) || ioctl(fd, UI_DEV_CREATE) < 0) {
        int error = errno; close(fd); return -error;
    }
    usleep(150000);
    return fd;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_gyropad_android_GamepadUserService_nativeSend(JNIEnv*, jobject, jint fd, jint mask,
        jfloat lx, jfloat ly, jfloat rx, jfloat ry) {
    if (fd < 0) return JNI_FALSE;
    const int keyCodes[] = {BTN_SOUTH, BTN_EAST, BTN_WEST, BTN_NORTH, BTN_TL, BTN_TR, BTN_TL2, BTN_TR2,
        BTN_SELECT, BTN_START, BTN_THUMBL, BTN_THUMBR, KEY_UP, KEY_DOWN, KEY_LEFT, KEY_RIGHT};
    bool ok = true;
    for (int i = 0; i < 16; ++i) ok &= emit(fd, EV_KEY, keyCodes[i], (mask >> i) & 1);
    ok &= emit(fd, EV_ABS, ABS_X, axis(lx));
    ok &= emit(fd, EV_ABS, ABS_Y, axis(ly));
    ok &= emit(fd, EV_ABS, ABS_RX, axis(rx));
    ok &= emit(fd, EV_ABS, ABS_RY, axis(ry));
    const int hx = ((mask >> 15) & 1) - ((mask >> 14) & 1);
    const int hy = ((mask >> 13) & 1) - ((mask >> 12) & 1);
    ok &= emit(fd, EV_ABS, ABS_HAT0X, hx);
    ok &= emit(fd, EV_ABS, ABS_HAT0Y, hy);
    ok &= emit(fd, EV_SYN, SYN_REPORT, 0);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_gyropad_android_GamepadUserService_nativeDestroy(JNIEnv*, jobject, jint fd) {
    if (fd >= 0) { ioctl(fd, UI_DEV_DESTROY); close(fd); }
}