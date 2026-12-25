# Wayang Studio application shell

The application shell is the host-owned composition layer around feature
screens. It combines plugin-contributed destinations and platform destinations,
filters them by the selected Studio mode and server execution capability, and
keeps routing and project scope in existing Riverpod providers.

## Navigation behavior

### Desktop

- The navigation rail is expanded by default on wide screens.
- The header control lets the user collapse or expand the rail.
- The expanded/collapsed preference is stored locally under
  `sidebar.expanded`; it contains no credentials or tenant data.
- Medium-width layouts use the compact rail to preserve workspace content.

### Compact layouts

- The bottom bar retains the mode's primary destinations.
- The header's all-sections menu exposes every currently available destination,
  including plugin-contributed sections not present in the bottom bar.
- Selecting a destination updates the same `selectedNavKeyProvider` used by
  desktop navigation.

### Project scope

The header project switcher reads `projectsProvider` and
`activeProjectIdProvider`. It can select a project, return to All projects,
or navigate to project management. It does not fetch or mutate project data
itself; the repository/provider layer remains authoritative.

## Ownership boundaries

- The shell owns composition, responsive breakpoints, navigation affordances
  and the local sidebar preference.
- The plugin registry owns plugin discovery and plugin-provided destinations.
- Studio mode and execution-capability providers own visibility filtering.
- Feature screens own their data, domain behavior and mutations.
- The project repository/providers own project data and active filtering scope.
- WDS navigation primitives render supplied items and report user selection;
  they do not own routes, permissions or feature state.

## Verification

Run from `studio/`:

```sh
flutter analyze
flutter test test/workspace_project_switcher_test.dart
flutter test test/go_to_test.dart
flutter test test/mode_picker_test.dart
```

Also manually verify desktop rail expansion, 820–1199px compact rail,
sub-820px bottom navigation plus all-sections menu, project switching,
project-list loading/error states, keyboard navigation and light/dark themes.
