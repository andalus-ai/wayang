/// Not running in a browser: nothing is stored.
String? readPreferenceImpl(String key) => null;

void writePreferenceImpl(String key, String? value) {}
