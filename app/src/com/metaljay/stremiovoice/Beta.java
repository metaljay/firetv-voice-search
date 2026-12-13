package com.metaljay.stremiovoice;

/**
 * The one place the app knows it is a beta build. While it is true: "Voice typing in keyboards" starts On
 * when nothing is saved, and Help shows a "Save log" button. The 2.9.0 release sets this to false, and
 * flips "beta=1" in module/module.prop at the same time (the add-on script reads that one).
 */
public final class Beta {

    public static final boolean ON = true;

    private Beta() { }
}
