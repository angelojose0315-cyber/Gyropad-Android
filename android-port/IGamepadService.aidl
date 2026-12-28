package com.gyropad.android;

interface IGamepadService {
    boolean startDevice() = 1;
    void sendState(int buttons, float leftX, float leftY, float rightX, float rightY, float leftTrigger, float rightTrigger) = 2;
    void stopDevice() = 3;
    String status() = 4;
    void destroy() = 57320;
}