import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';

import '../models/secret_meta.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_release/release/models/key_status.dart';

final secretsProvider = FutureProvider.autoDispose<List<SecretMeta>>(
  (ref) => ref.watch(repositoryProvider).listSecrets(),
);

/// The text typed in the secrets search box.
final secretSearchProvider = StateProvider.autoDispose<String>((ref) => '');

final keyStatusProvider = FutureProvider.autoDispose<KeyStatus?>((ref) async {
  try {
    return await ref.watch(repositoryProvider).secretKeyStatus();
  } catch (_) {
    return null; // not permitted or not available: the screen just omits the banner
  }
});
