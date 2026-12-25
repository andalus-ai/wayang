# Navigation and home experience

## Navigation model

The primary sidebar is organized around the work a person is doing rather than
a flat list of screens.

| Group | Destinations |
| --- | --- |
| Workspace | Overview, Projects |
| Build | Agents, Skills, Process Designer, Decision Tables, Pipelines, Mapper, Component Catalog |
| Connect | MCP servers, Channels, Secrets |
| Operate | Runs, Task inbox |
| Manage | Configuration, Workspace, UI surfaces, Feedback, Settings |

The mode picker continues to filter destinations using the existing
`StudioMode` projection. Grouping is presentation-only: it does not alter
plugin registration, navigation keys, permissions, server capabilities or
runtime behavior.

Plugin-owned destinations remain supported. Their existing navigation keys
and builders are preserved, and new plugin destinations can be placed into a
group without coupling the design system to feature modules.

## Responsive behavior

- Expanded desktop sidebar shows group headings and destination labels.
- Collapsed desktop sidebar keeps icon navigation and tooltips, hiding group
  headings to preserve width.
- Compact layouts continue to use the bottom navigation for primary
  destinations and the all-sections menu for the full destination list.
- The top bar keeps workspace mode, project context, global navigation search,
  feedback and appearance controls.

## Overview layout

The Overview is a command-center landing page rather than a generic analytics
dashboard. It provides the current workspace mode, primary creation action,
connection state, common actions, first-run guidance, operational attention,
recent design work and recent runs.

The content canvas is centered and capped at 1480px on wide displays. This
prevents cards and text from stretching excessively on ultrawide monitors while
retaining responsive grids at smaller widths.

## Design direction

The overall shell uses a SaaS admin pattern. Creation screens use an IDE-style
workspace with contextual panels. Resource catalogs (Skills, MCP servers,
connectors, models and knowledge sources) use searchable resource-management
patterns. These are complementary patterns within one product, not separate
visual themes.
