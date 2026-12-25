# wy_core

Shared Flutter foundations used by Wayang Studio, WDS and capability packages.
This package contains semantic theme roles, design tokens, theme construction,
small cross-feature utilities, browser-safe preferences, unsaved-edit helpers
and a schema-driven form primitive.

## Import

```dart
import 'package:wy_core/wy_core.dart';
```

Use the package entry point for cross-package imports. Internal relative
imports are appropriate only within `wy_core`.

## Ownership

- Theme and tokens: shared visual foundations, not feature-specific styling.
- Preferences and unsaved edits: small host-consumable browser/editor helpers.
- Schema form: generic JSON-schema property presentation; domain validation
  and persistence remain with the consuming feature/server.
- Utilities: small deterministic helpers shared across UI packages.

Do not add application routes, API clients, plugin discovery, runtime execution
or domain-specific editors here. If a helper is only used by one capability,
keep it in that capability until a second genuine consumer appears.

## Verification

Run `flutter test` and `flutter analyze` from this package, then validate
consumers in Studio. This package is an internal path dependency, not currently
a published pub.dev API.
