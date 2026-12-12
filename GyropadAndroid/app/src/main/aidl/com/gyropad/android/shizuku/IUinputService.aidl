package com.gyropad.android.shizuku;
interface IUinputService {
 boolean start(String registerCommandJson);
 void sendCommand(String commandJson);
 boolean isAlive();
 void destroy() = 16777114;
}