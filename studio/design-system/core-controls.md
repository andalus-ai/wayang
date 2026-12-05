# WDS core controls and feedback

This phase extends the existing component library with common form controls,
inline feedback and loading primitives. It does not create a second component
package or move feature state into WDS.

## Form controls

### WdsTextField

Use for editable text in forms and configuration panels. The host owns the
controller, validation, submission and persistence.

```dart
WdsTextField(
  label: 'Project name',
  hint: 'e.g. Customer onboarding',
  helperText: 'Use a name your team will recognize.',
  onChanged: onNameChanged,
  validator: validateProjectName,
)
```

### WdsSelectField

Use a typed option list and a controlled selected value. The host owns the
selected value and option loading.

```dart
WdsSelectField<String>(
  label: 'Environment',
  value: environment,
  options: const [
    WdsSelectOption(value: 'dev', label: 'Development'),
    WdsSelectOption(value: 'prod', label: 'Production'),
  ],
  onChanged: onEnvironmentChanged,
)
```

### WdsCheckboxField and WdsSwitchField

Use checkbox rows for explicit opt-in selections and switches for immediate
on/off preferences. Both are controlled and expose optional supporting text.

## Feedback

### WdsAlert

Use inline alerts for contextual information and recovery guidance. The
component supports neutral, info, success, warning and danger tones, an
optional title, action slot and dismiss callback. The host must implement the
actual recovery or dismissal state.

### WdsProgressBar

Supports determinate progress (0.0–1.0) and indeterminate progress (null).
Provide a label when the progress has meaning to assistive technology.

### WdsSkeleton

A static, decorative placeholder for loading layouts. Prefer stable geometry
that matches the content being replaced. It is excluded from semantics; the
host should provide an overall loading announcement where necessary.

## Ownership and accessibility

- Inputs expose standard Flutter callbacks and validation hooks; no API or
  persistence dependencies are permitted.
- Select options are typed and can be disabled individually.
- Disabled controls defer to Flutter's disabled interaction and semantics.
- Alerts announce live updates and use semantic color roles.
- Progress exposes its label and percentage when determinate.
- Skeletons are decorative and excluded from the semantics tree.
- Verify both light and dark themes, keyboard traversal and large text scales.

## Verification

Run from `studio/`:

```sh
flutter analyze
flutter test test/design_system_controls_test.dart
```
