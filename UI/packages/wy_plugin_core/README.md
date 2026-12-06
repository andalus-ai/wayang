# wy_plugin_core

Shared contracts for composing Wayang Studio capability packages. It defines
plugin contributions, capability manifests, mode descriptors, and a validated
catalog that projects plugin navigation and dock contributions into a host.

## Import

```dart
import 'package:wy_plugin_core/wy_plugin_core.dart';
```

## Composition contract

- `StudioPlugin` declares stable plugin identity, a capability manifest,
  optional navigation and dock contributions.
- `StudioPluginCatalog.fromPlugins` validates the installed static inventory
  once and exposes immutable navigation, dock and manifest projections.
- Navigation entries are filtered from the capability manifest's
  `studioModes`. An empty mode set means shared across modes; `all` includes
  every registered plugin.
- `PluginNavEntry.group` and `order` are optional host presentation hints.
  The host remains responsible for final ordering and navigation rendering.
- Dock tab IDs must be unique across the catalog.

The catalog rejects duplicate/empty plugin IDs, plugin/manifest identity
mismatches, invalid capability manifests and duplicate/empty dock tab IDs.
It does not dynamically load code, resolve arbitrary package dependencies,
sandbox extensions, authenticate publishers, or authorize access.

## Ownership

The Studio host owns the installed plugin inventory, activation policy, route
registration, permissions, navigation state and rendering. Capability
packages own their editors, domain models and behavior. WDS owns only shared
presentation primitives.

Keep this package independent of Studio implementation classes and individual
capability packages. Additive contract evolution and validation tests should
precede changes consumed by multiple plugins.

## Verification

Run `flutter test` and `flutter analyze` from this package, then verify all
registered capability packages and Studio composition. This package is an
internal path dependency, not currently a published pub.dev API.
