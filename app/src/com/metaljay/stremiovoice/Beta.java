package com.metaljay.stremiovoice;

/**
 * The one place the app knows it is a beta build. While it is true: "Voice typing in keyboards" starts On
 * when nothing is saved, Help shows a "Save log" button and the keyboard logs go in the upload. Release
 * builds (2.9.0 on) have it false; a beta build sets it true together with "beta=1" in module/module.prop
 * (the add-on script reads that one).
 */
public final class Beta {

    public static final boolean ON = false;

    private Beta() { }
}
