package dev.macroid.shizuku;

interface IClipboardClipCallback {
    void onPrimaryClip(String text, boolean sensitive, int itemCount);
}
