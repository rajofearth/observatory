package dev.observatory.probe;
/** Background file sharing requires a live, explicitly started sharing foreground
 * service. Telemetry state is not an input; persisted preference alone is insufficient. */
final class NearbyRunPolicy {
 static boolean active(boolean screen,boolean sharingForeground,boolean enabled){return screen||(sharingForeground&&enabled);}
}
