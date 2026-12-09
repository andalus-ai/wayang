# Release templates

Status: **increments 1-5 built** (Dockerfile, ignore files, `.env.example`, `deploy/kubernetes.yaml`, `README.md`, the Gamelan `application.properties`, `pom.xml`, and the generated classes `App`, `Agents`, `ReleaseApp`, `ReleaseWiring`, `Wiring`, `Processes`). Only the lock files, `bundle.json` and the dependency-verification script are still produced in `Publisher`, on purpose.

## Why

`Publisher` produced every file of a release from text blocks and `StringBuilder`s: 1,200 lines in one class, positional `%1$s` arguments, escaping chosen by hand at each call. A release file is now a template file plus one manifest line, the way a generator such as JHipster lays out its files: change the Dockerfile by editing the Dockerfile.

## Layout

```
wayang-publish/src/main/resources/tech/kayys/wayang/publish/templates/
  files.manifest              which template becomes which file, and when
  common/                     the same for every target
  jar/                        STANDALONE and SERVICE (a plain jar)
  gamelan/                    GAMELAN (a Quarkus project)
```

A manifest line is `when template output [escape]`:

| field | meaning |
|---|---|
| `when` | `always`, or flags of the model joined by `&`, each optionally `!`-negated: `service&!gamelan`. A flag the model does not define is an error. |
| `template` | path under `templates/` |
| `output` | path in the generated project; `_package_` is the Java package directory |
| `escape` | `text` (default: line breaks in a value become blanks), `xml`, or `java` (for a string literal: quote, backslash, line breaks and non-ASCII are escaped) |

The model (`ReleaseModel`) holds strings, numbers, booleans (the flags) and lists of maps: `artifactId`, `version`, `port`, `profile`, `packageName`, `packagePath`, `gamelan`, `service`, `standalone`, `http`, `hasTriggers`, `wayangVersion`, `gamelanVersion`, `quarkusVersion`, `extraDeps[].artifactId` (the pom's optional Wayang dependencies), `secrets[].env`, `configs[].env`/`value`, and for the README `title`, `bundleSha`, `target`, `secretCount`, `agents`, `hasProcess`/`firstProcess`, `hasConnectors`, `notes[]` and the inline lists `processes[].id`, `components[].id`, `artifacts[].coordinate`, `connectors[].name`. Every item of an inline list also has `sep` (`, ` except after the last), so `{{#processes}}`{{id}}`{{sep}}{{/processes}}` needs no logic. Add a name there, then use it in a template.

## The template language

A strict, logic-less subset of Mustache (`TemplateEngine`, JDK only, no new dependency): `{{name}}` (escaped), `{{{name}}}`/`{{&name}}` (raw; for fragments the generator built, never tenant text), `{{a.b}}`, `{{.}}`, `{{#x}}…{{/x}}` over a boolean, a list or a map, `{{^x}}…{{/x}}`, `{{! comment }}`. A tag alone on its line leaves no blank line.

Deliberately strict:
- a name that is not in the data is an error, not an empty string;
- only text, numbers and booleans print; only booleans, lists and maps open a section;
- it reads maps and lists, never objects by reflection;
- partials, delimiter changes and lambdas are refused;
- bounded: template 256 KiB, output 4 MiB, 16 levels, 100,000 loop iterations.

Errors name the template and line, never a value. Values are data: a `{{` inside a bundle's config value is printed, not interpreted.

## Safety rules

- Text from the bundle (config values, names) is only ever printed through an escaper. `text` removes CR and LF, so a value cannot start a new line in an env file.
- A manifest line cannot replace a generated file (`pom.xml`, Java sources, the lock files): assembling the project fails if two sources produce the same path.
- Templates ship inside the jar. Operator overrides are not built (see below).

## Verification

`ReleaseTemplatesTest` compares every templated file of all three targets, in up to five variants (plain; with connector, agent, secrets and config; with triggers and a multi-line config value; agents that call agents; an agent on its own), byte for byte against golden files recorded from the Java generators before the move (`src/test/resources/golden/release`, suffix `.golden`). It also checks that each template is listed in the manifest and each manifest line has a template. `TemplateEngineTest` covers the engine.

## Increments

1. **Built:** engine, manifest, model, Dockerfile (both), `.dockerignore`, `.gitignore`, `.env.example`, `deploy/kubernetes.yaml` (both).
2. **Built:** `README.md` (one template for all targets) and the Gamelan `application.properties`; the golden set is 76 files.
   Increment 3 brings it to 89 (a `pom.xml` per release, and one pom with every optional dependency for SERVICE and GAMELAN).
3. **Built:** `pom.xml` (jar and Gamelan), escaped for XML. The eleven optional dependency constants and the `knowledge` string are gone: the pom's optional dependencies are the artifact lock's roots after the runtime itself (`pomRoots`), one list for both, so they cannot drift. `ReleaseArtifactPomVerifier` still checks the rendered pom against the lock.
4a. **Built:** `App`, `Agents`, and the Gamelan `ReleaseApp` and `ReleaseWiring` (templates under `jar/`, `common/`, `gamelan/`; `GamelanTemplates.java` is deleted). Golden set: 112 comparisons.
4b. **Built:** `Wiring.java` and `Processes.java` (`common/`, escape `java`). What is wired is decided in Java and handed over as model (`wireNetwork`, `wireConnectors`, `hasPollSources`, `hasProviders`, `wiredConnectors[]`, `pollSources[]`, `webhookProviders[]`, `processConsts[]` with the constant name, id and version); the templates only print it. Golden set: 138 comparisons. The `java` escaper now writes a line break as `\n`/`\r`: the old `\u000a` form would have ended the line inside the literal (the compiler reads unicode escapes first), so an id with a line break produced code that did not compile.
5. **Built:** operator overrides. `WAYANG_RELEASE_TEMPLATES_DIR` (or the system property `wayang.release.templates.dir`) names a directory laid out like the built-in templates (`jar/Dockerfile.mustache`, `gamelan/kubernetes.yaml.mustache`, `common/README.md.mustache`, ...); `Publisher.generate(bundle, options, dir)` takes it explicitly. A file there replaces the built-in template of the same name and is rendered with the same model and escaper.
   - Only these outputs are overridable: `Dockerfile`, `.dockerignore`, `.gitignore`, `.env.example`, `deploy/kubernetes.yaml`, `README.md`. The pom, the generated Java, the dependency-verification script and the lock files are not, so a template cannot weaken the release's integrity checks; a file for any other template (or one that names nothing) refuses the release, naming the file.
   - The directory is operator configuration, not request data: it is never read from a bundle or an API call. Files must be regular (no symbolic links), UTF-8, at most 256 KiB, at most 50 of them; errors name the file (or template and line), never its content or a model value.
   - A release built with overrides says so: `release.json` gets `templateOverrides` (template name to SHA-256), only for the overrides this release actually used.
   - Not checked: what an override's text does once deployed (an operator's Dockerfile can do anything); that is the operator's responsibility, as with any file they ship.

The Java a release generates is compiled by `GeneratedSourcesCompileTest` (STANDALONE and SERVICE, every variant) against the Wayang modules; the Gamelan sources are not compiled by this test, CI (the `core` and `java` jobs) builds sample releases with Maven (STANDALONE, SERVICE, a RAG agent, a sub-agent release: `ReleaseSmokeGenerator`, then `mvn package`) and runs their jars: `info` and `check` for the first three; for the sub-agent release `serve` next to a scripted model (`.github/scripts/smoke-subagents.sh`, `fake-llm.py`), calling the parent agent over HTTP and checking its sub-agent's answer comes back. `GeneratedReleaseRunsTest` does the same from the unit-test classpath without Maven. The `java` job also builds a GAMELAN sample (with a sub-agent) with `mvn package` against the installed Gamelan SDK and checks the Quarkus jar exists (it compiles the generated worker sources for the first time; the project is not started, that needs a Gamelan server). Still not covered: running a Gamelan release, a real model, a real connector endpoint, the other targets' packaging (Dockerfile, Kubernetes manifest).
