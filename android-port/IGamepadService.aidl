package com.gyropad.android;

interface IGamepadService {
    boolean startDevice() = 1;
    void sendState(int buttons, float leftX, float leftY, float rightX, float rightY) = 2;
    void stopDevice() = 3;
    String status() = 4;
    void destroy() = 16777114;
}