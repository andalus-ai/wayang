# wy_plugin_core

Shared contracts for composing Wayang Studio capability packages. It defines
the plugin contribution shape, capability manifests, mode descriptors and
the validated projection from installed plugin metadata to Studio modes.

## Import

```dart
import 'package:wy_plugin_core/wy_plugin_core.dart';
```

## Contract boundaries

- A plugin describes a statically registered authoring contribution.
- A capability manifest declares versioned capability metadata and mode
  participation.
- The mode registry projects validated manifests into the Studio's available
  authoring modes.
- The Studio host owns actual plugin inventory, route registration, access
  control and activation policy.

These contracts do not imply arbitrary hot-loading, sandboxing, publisher
verification or safe execution of untrusted code. Those concerns require
separate packaging, trust and runtime boundaries.

Keep this package independent of Studio implementation classes and individual
capability packages. Additive contract evolution and validation tests should
precede changes consumed by multiple plugins.

## Verification

Run `flutter test` and `flutter analyze` from this package, then verify all
registered capability packages and Studio composition. This package is an
internal path dependency, not currently a published pub.dev API.
