import 'package:flutter_riverpod/flutter_riverpod.dart';

/// Creates a provider for a capability that must be supplied by the host.
///
/// Required host capabilities deliberately have no fallback implementation:
/// an application that composes a plugin must override the provider at its
/// composition root. Failing immediately prevents accidental no-op behavior
/// or hidden global service lookup.
Provider<T> requiredHostProvider<T>(String contractName) {
  if (contractName.trim().isEmpty) {
    throw ArgumentError.value(contractName, 'contractName', 'must not be empty');
  }

  return Provider<T>((ref) {
    throw StateError(
      '$contractName has not been provided by the containing application.',
    );
  });
}
