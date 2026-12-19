package dev.macroid.shizuku;

oneway interface IClipboardClipCallback {
    void onPrimaryClip(String text, boolean sensitive, int itemCount);
}
