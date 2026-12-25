# Alhambra adoption in Wayang UI

This note records how Wayang should reuse the neutral Alhambra foundation
without turning Alhambra into a Wayang-specific dependency or duplicating
generic infrastructure.

## Decision

Alhambra is a suitable upstream foundation for Wayang, but adoption is
selective and incremental. Wayang should consume stable, generic Alhambra
packages when their contracts fit and the supported Dart/Flutter toolchains
are compatible. Wayang must not depend on the transitional Alhambra host app
or import Alhambra implementation files directly.

- Alhambra owns neutral UI primitives, adaptive layout contracts and generic
  extension contribution APIs.
- Wayang owns Studio product composition, mode semantics, BPMN/DMN/EIP/agent
  authoring behavior, project context, permissions and navigation policy.
- WDS remains Wayang's presentation facade during migration. It can wrap or
  delegate to Alhambra widgets where that reduces duplication without leaking
  Wayang domain concepts upstream.
- wy_plugin_core remains the Wayang-facing capability contract. It may adapt
  Alhambra navigation, command and view contributions; Alhambra must not gain
  Wayang-specific StudioMode, capability manifest or editor types.

## Reuse assessment

| Alhambra package/API | Wayang decision | Reason |
|---|---|---|
| alhambra_core | Candidate for direct reuse | Small neutral contracts; validate each dependency before adding it |
| alhambra_ui | Preferred shared UI candidate | Tokens, responsive layouts, shell and presentation components overlap with WDS's generic responsibility |
| alhambra_plugin_api | Candidate behind an adapter | Generic navigation, commands and views are useful, but the current SDK lower bound is newer than Wayang Studio's declared minimum |
| alhambra_plugin_runtime | Do not adopt wholesale | It includes broader plugin lifecycle, composition, discovery and runtime services; Wayang already has host-specific lifecycle and capability composition needs |
| Identity/workspace/data/network/intelligence packages | Optional, case-by-case | These are application services, not mandatory UI foundations; they must not become transitive requirements of the Studio presentation layer |
| alhambra/ host application | Do not depend on it | It is explicitly transitional and is not the reusable package boundary |

## Compatibility gate

At the time of this assessment:

- Wayang Studio declares Dart SDK >=3.4.0.
- Alhambra alhambra_ui declares Dart >=3.0.0 and Flutter >=3.0.0.
- Alhambra alhambra_plugin_api declares Dart SDK ^3.13.2.

Therefore, the UI package is a plausible candidate for a controlled integration
spike, while the plugin API/runtime cannot currently be introduced into
Wayang's declared SDK range without an explicit toolchain policy change or an
upstream compatibility adjustment. Re-check package constraints at adoption
time; do not infer compatibility from repository-level documentation alone.

## Recommended dependency direction

```mermaid
flowchart TD
  Studio[Wayang Studio host]
  WDS[WDS facade and Wayang visual language]
  WayangPlugin[wy_plugin_core adapter]
  Capability[Wayang capability packages]
  AlhambraUI[alhambra_ui]
  AlhambraAPI[alhambra_plugin_api]
  AlhambraRuntime[alhambra_plugin_runtime]

  Studio --> WDS
  Studio --> WayangPlugin
  Studio --> Capability
  WDS --> AlhambraUI
  WayangPlugin -. adapter when compatible .-> AlhambraAPI
  AlhambraRuntime -. optional host integration .-> Studio
  Capability --> WayangPlugin
  Capability --> WDS
```

The dotted edges are future options, not dependencies introduced by this
change. Alhambra must remain independent of Wayang. The Studio host owns
authorization, plugin activation and product navigation decisions.

## Adoption sequence

1. Keep the existing WDS public API stable and document which components are
   genuinely Wayang-specific versus generic.
2. Compare WDS tokens, components and adaptive shell behavior against
   alhambra_ui; identify duplication and API gaps before migrating.
3. Prototype a narrow alhambra_ui dependency in an isolated branch/package.
   Verify themes, typography, accessibility, responsive behavior, web builds,
   and package resolution in Wayang's actual workspace.
4. If successful, make WDS a thin Wayang visual-language facade over selected
   Alhambra primitives. Do not bulk-copy Alhambra widgets into WDS.
5. Once SDK constraints align, introduce adapters from Wayang capability
   contributions to Alhambra's generic navigation, command and view APIs.
6. Adopt Alhambra runtime services only when Wayang has a concrete host need
   and the runtime can be integrated without duplicating state or lifecycle.

## Rules for future changes

- Prefer an upstream Alhambra contribution when the behavior is truly generic
  and can be reused by another product.
- Keep Wayang-specific visual decisions in WDS tokens/theme adapters, not in
  Alhambra's generic components.
- Never create a second generic command, view or navigation registry in
  Wayang if an Alhambra contract can serve the need after compatibility is
  resolved.
- Do not make Alhambra identity, workspace, database or AI services mandatory
  for a Wayang UI package.
- Do not confuse a compiled Flutter contribution catalog with a dynamic-code
  plugin loader or a security sandbox.
