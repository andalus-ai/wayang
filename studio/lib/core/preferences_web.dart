import 'dart:js_interop';

@JS('wayangPrefGet')
external JSString? _prefGet(JSString key);

@JS('wayangPrefSet')
external void _prefSet(JSString key, JSString? value);

/// Reads through the helper in `web/index.html` (localStorage, key prefixed `wayang.`).
String? readPreferenceImpl(String key) {
  try {
    return _prefGet(key.toJS)?.toDart;
  } catch (_) {
    return null;
  }
}

void writePreferenceImpl(String key, String? value) {
  try {
    _prefSet(key.toJS, value?.toJS);
  } catch (_) {
    // storage blocked or the helper script is missing: the choice just is not remembered
  }
}
