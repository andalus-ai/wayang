# WDS semantic theme foundations

This document defines the semantic color layer used by Wayang Studio. It
complements the existing spacing, radius, control-size, motion, breakpoint and
layout tokens in `tokens.dart`.

## Goals

- Keep component styling independent of the active appearance.
- Give every Studio mode the same semantic surface, border, text, focus and
  feedback roles.
- Support Material theme interpolation when users switch appearance.
- Preserve `AppColors` as a compatibility source while existing feature
  screens migrate incrementally.

## Semantic roles

| Role | Intended use |
|---|---|
| `canvas` | Application/page background |
| `surface` | Standard cards, sheets and panels |
| `surfaceSubtle` | Muted sections, selected navigation backgrounds |
| `surfaceRaised` | Menus, popovers and elevated panels |
| `border` | Default separators and outlines |
| `borderStrong` | Emphasized boundaries |
| `textPrimary` | Primary labels and content |
| `textSecondary` | Supporting copy and metadata |
| `textMuted` | Low-emphasis helper text |
| `focus` | Keyboard focus indicator |
| `success`, `warning`, `danger`, `info` | Semantic feedback and status |

## Usage

Import the public WDS entry point:

```dart
import 'package:wayang_studio/design_system/wds.dart';

final colors = WdsSemanticColors.of(context);

DecoratedBox(
  decoration: BoxDecoration(
    color: colors.surface,
    border: Border.all(color: colors.border),
    borderRadius: BorderRadius.circular(WdsRadius.lg),
  ),
  child: Text(
    'Workspace',
    style: TextStyle(color: colors.textPrimary),
  ),
);
```

Prefer `WdsSemanticColors.of(context)` in reusable components. It provides a
brightness-aware fallback for tests and host contexts that have not registered
the extension. Do not use semantic colors to encode domain-specific meanings
such as BPMN event types or connector categories; those remain feature-owned.

## Appearance policy

Light appearance is the default for new Studio sessions because it provides a
familiar workspace surface for business users. Dark appearance remains fully
supported and is user-selectable. The theme preference provider remains the
single source of truth for the active mode.

## Migration rules

1. New shared components use semantic WDS roles.
2. Existing `AppColors` references remain compatible during migration.
3. Migrate feature screens in focused PRs; do not mass-rewrite unrelated
   screens as part of the foundation.
4. Preserve contrast and visible focus in both appearances.
5. Add tests for semantic palette registration and theme-aware resolution.

## Verification

Run from `studio/`:

```sh
flutter analyze
flutter test test/design_system_theme_test.dart
```
