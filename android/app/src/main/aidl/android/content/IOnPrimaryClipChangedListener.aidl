package android.content;

/**
 * Hidden platform callback. Declared here so the Shizuku UserService can
 * register with IClipboard without compiling against hidden framework stubs.
 */
oneway interface IOnPrimaryClipChangedListener {
    void dispatchPrimaryClipChanged();
}
