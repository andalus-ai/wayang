# Wayang Feedback Plugin

A reusable Flutter capability for submitting and administering user feedback.

## Package boundary

The plugin owns its feedback models, request validation, dialog, list screen and
`FeedbackHost` contract. It does not import Studio implementation files or
construct API clients.

The containing application supplies `feedbackHostProvider` at its composition
root. The provider uses the shared `requiredHostProvider` factory from
`wy_plugin_core`, so a missing adapter fails fast. The host adapter is
responsible for authentication, tenant context, authorization and repository
access. The plugin receives only feature-level operations and a non-secret API
base URL used to construct an export command.

## Integration

1. Add `wy_feedback_plugin` as a package dependency.
2. Implement `FeedbackHost` using the application's repository/API layer.
3. Override `feedbackHostProvider` in the Riverpod scope containing the plugin.
4. Render `FeedbackScreen` or call `showFeedbackDialog`.

The backend remains authoritative for permissions. Listing, exporting and
changing feedback status may be restricted to tenant administrators; sending
feedback is available to signed-in users.

See [Plugin host contract testing](../../design-system/docs/plugin-host-contract-testing.md)
for the common contract conformance pattern.
