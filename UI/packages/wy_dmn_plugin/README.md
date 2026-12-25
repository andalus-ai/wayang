# Wayang DMN plugin

The DMN plugin owns decision-table authoring semantics, editor state, and the
host-facing contracts required by its table picker and editor.

## Ownership boundaries

- `DmnDecisionTable`, rules, columns, hit policies, CSV helpers, and DMN XML
  serialization are plugin-owned domain behavior.
- `DmnController` edits one table through `DmnRepositoryPort`; it does not
  depend on Studio repositories, API clients, or definition-kind enums.
- The table picker uses `DmnCatalogPort` and `DmnTableSummary` for listing,
  creation, duplication, rename, and draft deletion.
- The host implements both ports and supplies them through
  `dmnRepositoryPortProvider` and `dmnCatalogPortProvider`.
- Studio owns project selection, API transport, definition catalog mapping,
  ID generation, and error translation in its adapter/composition layer.

## Host integration

A host must provide the repository and catalog ports in the same provider
scope as the plugin UI. Missing overrides fail fast with a descriptive
`StateError`; the plugin does not silently fall back to Studio or a global
repository.

The catalog contract deliberately exposes DMN summaries rather than
`DefinitionSummary` or `DefinitionKind`. This keeps Studio's generic
definition model and project-selection implementation outside the plugin.

## Tests

The package tests cover editor/controller behavior and catalog-action
delegation through fake host ports. Host adapters should additionally be
tested against their owning repository mapping and error translation.
