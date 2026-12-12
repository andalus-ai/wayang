# DMN Plugin Repository Boundary

## Status

The plugin-owned repository port and the Studio adapter are introduced as the
first migration slice. The current DMN screen/controller still contains legacy
Studio repository access; this document does not claim that the full DMN
plugin has been decoupled yet.

## Ownership

- `wy_dmn_plugin` owns DMN decision-table models, editor behavior, and the
  narrow `DmnRepositoryPort` contract.
- Studio owns `WayangRepository`, its API client, definition-kind mapping,
  and the concrete `StudioDmnRepositoryAdapter`.
- The host supplies the port through
  `dmnRepositoryPortProvider` at the Studio composition root.
- The plugin contract exposes decision-table operations only. It does not
  expose Studio's generic repository, API transport, or definition-kind enum.

## Contract operations

| Operation | Contract result |
|---|---|
| Load draft/latest table | `DmnDecisionTable` |
| Save draft | Saved `DmnDecisionTable` |
| Validate | `ValidationReport` |
| Publish | Immutable published version number |

Host transport errors are translated to `DmnRepositoryException`; the plugin
must not need to know the host's `WayangApiException`.

## Remaining migration

1. Move `DmnController` onto `DmnRepositoryPort` and remove its dependency on
   `WayangRepository` / `DefinitionKind`.
2. Move list-level table actions behind a separate, narrow catalog/actions
   contract rather than expanding the editor port.
3. Replace the DMN screen's remaining legacy imports with public package APIs.
4. Move undo/redo tests into `wy_dmn_plugin` using a fake port, preserving the
   coalescing window, bounded history, epoch behavior, and redo invalidation.
5. Add adapter and composition tests; only then claim the DMN plugin is
   independently hostable.

This staged approach keeps the editor persistence contract small and avoids
turning the repository port into a generic Studio service locator.

## Catalog boundary

The DMN table picker has a separate `DmnCatalogPort` contract for listing
decision-table summaries and deleting mutable drafts. Its host-neutral
`DmnTableSummary` does not expose Studio's generic `DefinitionSummary` or
`DefinitionKind`. Studio adapts its definition catalog in
`StudioDmnCatalogAdapter` and registers it at the host composition root.
The editor's `DmnRepositoryPort` remains focused on one table's load, save,
validate, and publish lifecycle.

The legacy screen has not yet been switched to these package providers; that
integration remains a separate migration step.
