package dev.observatory.probe;
/** Exact package allowlist; no notification content is needed by this policy. */
final class ProbePolicy {
  private ProbePolicy() {}
  static boolean isWhatsApp(String packageName) { return "com.whatsapp".equals(packageName); }
  static boolean isActiveSignal(String packageName, boolean enabled, long now, long expires) {
    return enabled && isWhatsApp(packageName) && expires > 0 && now <= expires;
  }
}
