package dev.observatory.probe;
/** Explicit user opt-in keeps an existing foreground collector available.
 * Never starts a background service solely for files. */
final class NearbyRunPolicy {
 static boolean active(boolean screen,boolean collector,boolean enabled){return screen||(collector&&enabled);}
}
