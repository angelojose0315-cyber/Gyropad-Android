package com.gyropad.android;

interface IGamepadService {
    boolean startDevice() = 1;
    void sendState(int buttons, float leftX, float leftY, float rightX, float rightY, float leftTrigger, float rightTrigger) = 2;
    void stopDevice() = 3;
    String status() = 4;
    void destroy() = 57320;
    boolean startTouchDevice(int width, int height) = 5;
    boolean sendTouch(boolean down, int x, int y, int width, int height) = 6;
    void stopTouchDevice() = 7;
}