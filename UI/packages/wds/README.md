# Wayang Design System (WDS)

WDS is Wayang's reusable Flutter presentation package. It provides accessible,
theme-aware and responsive visual primitives for the Studio host and capability
packages. WDS is presentation-only: it does not fetch data, own providers,
navigate between product routes, discover plugins or execute workflows.

## Import

```dart
import 'package:wds/wds.dart';
```

The public entry point exports shared components, controls, navigation and
editor composition, data tables, inspector patterns, execution presentation,
node visuals, showcase APIs, semantic colors and design tokens. Prefer this
entry point for cross-package usage; relative imports are for implementation
files inside this package only.

## Component areas

- Components: buttons, badges, breadcrumbs, page headers, surfaces and empty
  states.
- Controls: text/select/checkbox/switch fields, alerts, progress and skeletons.
- Navigation: destination models, responsive rails and compact bars. The host
  supplies destinations and handles selection.
- Data and inspector: controlled tables, property rows and field messages.
- Editors and nodes: toolbars, panels, node cards and port presentation.
- Execution: neutral status, step and event presentation models.
- Showcase: host-mounted component catalog; the host owns route registration
  and access control.

## Ownership contract

WDS receives immutable display data and callbacks. The host or feature owns
state, validation rules, data fetching, permissions, routing, graph topology,
pointer gestures, execution lifecycle, retries and persistence. Do not add
feature-specific concepts to WDS merely because two screens currently look
similar. Host-level feedback helpers and unsaved-edit confirmation flows are
not part of the WDS public barrel because their policy and lifecycle belong
to the host application.

## Theme and layout

Use semantic Material theme roles and exported `WdsSemanticColors`,
`WdsSpacing`, `WdsRadius`, `WdsControlSize`, `WdsBreakpoint` and
`WdsLayout` tokens. Components must support light and dark themes, text
scaling and constrained widths. Avoid hard-coded colors when a semantic role
exists.

## Contribution and verification

1. Extend an existing component before creating a parallel primitive.
2. Keep constructors additive where practical; document breaking changes.
3. Test normal, disabled/loading, interaction and semantics states.
4. Test light/dark and compact/expanded layouts when relevant.
5. Run `flutter test` and `flutter analyze` from this package, then verify
   Studio integration.

WDS is currently an internal path package (`publish_to: none`); its public
barrel is a stable in-repository import boundary, not a pub.dev compatibility
promise.
