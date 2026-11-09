package com.tankarena;

/** Fixed vocabulary only: no payloads, player names, endpoints, paths, secrets or exception causes. */
final class PrivacyDiagnostics {
    enum Event { SETTINGS_READ_FAILED, SETTINGS_SAVE_FAILED, SERVICE_START_FAILED }
    static void report(Event event) { System.err.println("Tank Arena: "+event.name()); }
    private PrivacyDiagnostics() { }
}
