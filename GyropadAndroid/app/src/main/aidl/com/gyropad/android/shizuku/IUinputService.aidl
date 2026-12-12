package com.gyropad.android.shizuku;

interface IUinputService {
    boolean start(String registerCommandJson) = 1;
    void sendCommand(String commandJson) = 2;
    boolean isAlive() = 3;
    void destroy() = 16777114;
}
