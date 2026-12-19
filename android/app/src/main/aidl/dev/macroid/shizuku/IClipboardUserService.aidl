package dev.macroid.shizuku;

import dev.macroid.shizuku.IClipboardClipCallback;

interface IClipboardUserService {
    void destroy() = 16777114;
    void setCallback(IClipboardClipCallback callback) = 1;
    void startWatching() = 2;
    void stopWatching() = 3;
}
