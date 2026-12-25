import 'preferences_stub.dart' if (dart.library.js_interop) 'preferences_web.dart';

/// Small per-browser preferences (a mode name, never a secret). Reads and writes never throw: outside a browser, with storage
/// blocked, or with a custom `index.html` that lacks the helper script, [readPreference] gives null and [writePreference] does nothing.
String? readPreference(String key) => readPreferenceImpl(key);

void writePreference(String key, String? value) => writePreferenceImpl(key, value);
