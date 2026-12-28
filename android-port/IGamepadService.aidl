package com.gyropad.android;

interface IGamepadService {
    boolean startDevice();
    void sendState(int buttons, float leftX, float leftY, float rightX, float rightY);
    void stopDevice();
    String status();
    void destroy() = 16777114;
}