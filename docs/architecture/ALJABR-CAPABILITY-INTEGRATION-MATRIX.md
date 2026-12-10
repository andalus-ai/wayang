# Aljabr-to-Wayang Capability Integration Matrix

**Status:** Source-backed planning inventory; not an implementation or compatibility certification.  
**Audit date:** 2026-12-10  
**Aljabr repository:** \`andalus-ai/aljabr\`  
**Aljabr inventory baseline referenced:** \`00adb922b8bfd73cb31a9aa8bc4f9f6656626bbc\` (2026-12-02 inventory)  
**Purpose:** identify which Java computational capabilities Wayang can reasonably integrate, what evidence exists, and what must be verified before exposing them in the catalog.

> This document intentionally distinguishes documented API scope, source/build topology, build/test evidence, publication evidence, and runtime compatibility. A README, Gradle project, or roadmap entry is not proof of a production-ready capability.

## 1. Executive decision

Wayang should integrate Aljabr as its preferred Java computational foundation, but only through narrow, independently selectable capability adapters.

The first useful Wayang integration should be **numerical/linear algebra**, not a broad "statistics and ML" pack. Aljabr documents concrete APIs for numerical primitives and dense CPU reference linear algebra. Those are suitable candidates for a focused source/build/test spike. A general statistics suite, broad classical ML suite, DataFrame engine and general NLP pipeline are not established by the current inventory and must remain planned/unavailable in the Wayang catalog until verified.

The first release should prove:
1. one numerical or linear-algebra operator backed by an Aljabr artifact;
2. one ordinary external-system connector independent of Aljabr;
3. one composite that reuses both atomics through explicit dependencies;
4. a clean consumer build with a documented JDK profile and no unrelated Aljabr modules.

## 2. Evidence and maturity vocabulary

Use these states when documenting capability availability:

| State | Meaning |
|---|---|
| Documented | Aljabr documentation describes an API or capability |
| Source-located | Current source implementation has been inspected |
| Build-visible | Gradle includes the project in the selected profile |
| Build-validated | Focused compile succeeds under a named JDK/profile |
| Test-validated | Focused correctness tests pass |
| Conformance-validated | Numerical/behavioral semantics pass reusable contract fixtures |
| Published | Exact artifact/version is available from the declared Maven repository |
| Consumer-validated | Clean external Wayang consumer resolves and executes it |
| Production-supported | Supported JDK/platform/provider combinations and operational behavior are documented |

Do not promote a capability to a higher state based only on its module name, README or architecture proposal.

## 3. Current Aljabr evidence

The source baseline used here is Aljabr's current repository documentation and the 2026-12-02 source inventory. The inventory itself states that its review was static: no Gradle command, source compilation, test task, resolved dependency report or clean consumer build was executed. It also explicitly says that project inclusion does not prove buildability or publication.

### 3.1 Numerics

**Documented API:** \`plugins/ml/aljabr-numerics/README.md\` describes:

- \`NumericalPrecision\`: FLOAT32/FLOAT64 profiles and comparison tolerances.
- \`Tolerance\`: combined absolute/relative floating-point comparison.
- \`NumericalChecks\`: finite and positive-finite boundary validation.
- \`NonFinitePolicy\`: explicit NaN/infinity acceptance policy.
- \`RandomSource\` and \`SplitMix64\`: deterministic seedable random streams.

The README explicitly characterizes this module as a shared numerical contract foundation, not a linear-algebra or statistical algorithm implementation. The module build file uses \`java-library\` and declares JUnit Jupiter for tests.

**Wayang use:** numerical validation, tolerance-aware comparisons and reproducible random sources shared by computational operators. Do not expose cryptographic randomness semantics.

**Maturity:** documented; build/test/publication/consumer status not verified in this integration audit.

### 3.2 Dense linear algebra

**Documented API:** \`plugins/ml/aljabr-linear-algebra/README.md\` describes:

- immutable dense \`Vector\` and \`Matrix\`;
- LU with partial pivoting;
- Householder QR and pivoted QR;
- Cholesky for symmetric positive-definite systems;
- one-sided Jacobi thin SVD;
- symmetric Jacobi eigendecomposition;
- Hessenberg reduction and shifted-QR real Schur decomposition;
- condition-number and rank diagnostics;
- least-squares and minimum-norm solve paths.

The module README states that it depends only on \`aljabr-numerics\`, and that these are transparent dense CPU reference algorithms, not optimized BLAS/LAPACK replacements. Sparse storage/solvers and iterative Krylov methods are future work. The Gradle build declares \`api(project(":plugins:ml:aljabr-numerics"))\`, because \`Tolerance\` is part of public decomposition signatures.

**Wayang use:** initial CPU numerical operators such as solve-linear-system, least-squares, matrix decomposition and condition diagnostics. Each operator must define shape constraints, rank/failure behavior, precision/tolerance configuration and payload limits. Do not route tensor kernels through dense Matrix/Vector types.

**Maturity:** documented; source algorithm and test inspection, focused Gradle build/test, artifact publication and consumer execution still required.

### 3.3 Tensor and neural-network foundations

The current root Gradle substitution map and module build files identify \`plugins/ml/aljabr-tensor\` and \`plugins/ml/aljabr-nn\`. The inspected tensor build exposes diagnostics and uses the CPU backend as a test dependency; the NN build exposes tensor as an API dependency.

This establishes module/build relationships only. It does not establish complete operator coverage, stable tensor semantics, end-to-end model execution, autograd readiness, or a supported Wayang execution adapter. Aljabr's inventory marks tensor and NN maturity for revalidation.

**Wayang use:** later tensor/NN capability packs, only after tensor lifecycle, dtype/shape, backend availability, CPU parity and model execution are tested. Keep these optional and separate from the numerics-only profile.

### 3.4 Clustering

The inventory identifies the current clustering engine area and a K-means project at \`:engine:clustering:aljabr-clustering-kmeans\`. The inspected module build exposes the clustering API and uses the CPU backend in tests.

This is evidence of a project and dependency topology, not a claim of a complete clustering suite or successful build. Verify current source, algorithm semantics, convergence diagnostics, deterministic initialization, tests and artifact publication before catalog exposure.

**Wayang use:** a later classical-ML atomic operator/provider. It must not be labeled as proof that regression, classification, PCA, anomaly detection or model selection are available.

### 3.5 Tokenizer and model execution

Aljabr's README describes tokenizer contracts and model/format modules, including GGUF, Safetensors and selected ONNX/LiteRT integrations. It explicitly warns that parser/loader presence does not imply every model can execute or that all models/backends are compatible.

The general-purpose NLP inventory does not establish a complete NLP algorithm suite. Tokenizer/model execution primitives are not equivalent to NER, sentiment, language detection, translation, document parsing or a full NLP pipeline.

**Wayang use:** later tokenization and model-execution adapters with exact model/provider compatibility metadata. For embeddings, reranking and inference, respect the AQLI/Andalus ownership boundaries rather than creating duplicate serving implementations.

### 3.6 Statistics, broad classical ML and DataFrames

The Aljabr computational capability inventory explicitly makes no current source-level coverage claim for probability/statistics, broad classical ML, scientific computing or DataFrame APIs. These are architecture targets requiring source discovery and tests.

**Wayang decision:** do not ship a generic Statistics Pack, Data Science Pack or DataFrame component catalog based on roadmap scope alone. Track each concrete method as planned until its API, assumptions, correctness fixtures and supported artifact are verified.

## 4. JDK and distribution constraints

Aljabr's README and Gradle root build document JDK 25 as the supported toolchain baseline. The root build applies Java 25 to subprojects. Some projects require the incubating Vector API, and optional native integrations have separate native-access requirements.

Consequences for Wayang:

1. Do not add Aljabr to Wayang Core or to shared contract modules.
2. Do not assume the current Wayang runtime JDK can load Aljabr artifacts. Inspect the actual Wayang build/toolchain and verify bytecode/runtime compatibility.
3. A direct embedded adapter is allowed only in a runtime profile whose JDK, compiler flags, dependency graph and deployment environment satisfy the selected Aljabr artifact.
4. If the production Wayang runtime cannot meet JDK 25, use a separately versioned worker/service boundary or defer that integration. Do not silently raise Wayang's baseline.
5. Keep Vector API, native access, GPU SDKs and model-format dependencies out of a numerics-only deployment unless the selected implementation demonstrably requires them.
6. Aljabr documents GitHub Packages as its Maven publication destination and says artifacts are published when a release publishes them. Exact coordinates, versions, generated POMs, package visibility and clean consumer resolution must be verified before adding a Wayang dependency.

## 5. Candidate Wayang integration mapping

| Wayang capability | Aljabr foundation | Proposed status | Initial action |
|---|---|---|---|
| Numerical checks and tolerance | \`aljabr-numerics\` | Candidate atomic operator/provider | Verify source/tests and publishable artifact |
| Deterministic random source | \`aljabr-numerics\` | Candidate utility/provider | Define deterministic workflow semantics and seed policy |
| Dense matrix/vector operations | \`aljabr-linear-algebra\` | Candidate atomic operator pack | Build/test and validate payload/schema mapping |
| Linear solve / least squares | \`aljabr-linear-algebra\` | Candidate atomic operators | Define rank/singularity errors and numerical diagnostics |
| PCA / covariance eigensolver | Linear algebra foundation | Planned composite/algorithm | Verify source and add algorithm-level tests; do not assume PCA already exists |
| Clustering | \`engine:clustering\` K-means | Candidate future operator | Verify source, convergence, deterministic behavior and publication |
| Tensor operations | \`aljabr-tensor\` + selected backend | Planned optional pack | Verify tensor API and CPU reference behavior |
| Neural-network operations | \`aljabr-nn\` + tensor/backend | Planned optional pack | Verify end-to-end model execution and supported layer set |
| Statistics | no established complete module | Planned | Source audit and select concrete methods |
| General DataFrame | no established API | Planned | Decide ownership/API before creating adapters |
| NLP algorithms | tokenizer/model primitives only established by docs | Planned granular capabilities | Audit tokenization, vectorization, NER and evaluation separately |
| Embeddings / reranking | model/inference integration boundary | Planned provider adapters | Integrate with AQLI/Andalus ownership and actual model support |
| PDF/OCR/document extraction | not established as Aljabr computation | Separate Wayang connector/provider family | Select Java libraries and test formats independently |

## 6. First vertical-slice proposal

### Slice A — Aljabr-backed numerical operator

Choose one narrow operator after source review, preferably a solve/least-squares operation or a tolerance-aware numerical validation operator.

Acceptance:
- uses only exact supported Aljabr artifact coordinates;
- compiles and executes in a named JDK profile;
- has deterministic unit/contract fixtures;
- validates matrix dimensions, finite values, tolerance and failure semantics;
- does not pull tensor, NN, model formats, GPU or serving dependencies;
- exposes portable Wayang input/output schemas, not Aljabr implementation types.

### Slice B — independent database connector

Use an existing supported Wayang connector or a focused JDBC connector. It must not depend on Aljabr. This proves that connector and computational operator contributions share packaging/discovery but retain distinct execution contracts.

### Slice C — composite capability

Create one composite that declares exact dependencies on the numerical operator and database connector. The composite must reference their versioned IDs and configuration contracts; it must not copy either implementation.

### Slice D — clean consumer and release proof

Build the selected Wayang runtime from the composite roots. Record:
- resolved component/package/artifact closure;
- exact Maven coordinates and digests;
- JDK and runtime flags;
- absence of unrelated Aljabr modules;
- reproducible lock/provenance;
- test level (unit, contract, integration with fake, integration with real database).

Do not call the integration complete until a clean external consumer resolves the published Aljabr artifact without composite-build substitution or Maven Local leakage.

## 7. Verification tasks before coding

1. Run \`./gradlew projects\` in Aljabr and record the exact current module graph.
2. Run focused compile and tests for \`:plugins:ml:aljabr-numerics\` and \`:plugins:ml:aljabr-linear-algebra\`.
3. Inspect public source and tests for the API and algorithms listed above.
4. Generate runtime dependency reports and outgoing variants for both artifacts.
5. Generate publication POM/module metadata and inspect transitive dependencies.
6. Resolve both artifacts from GitHub Packages in a clean external Java 25 consumer.
7. Inspect Wayang's actual JDK baseline and decide direct embedded integration versus isolated worker.
8. Only then implement the first operator adapter.

This audit did not execute those commands. No build, test, package download or runtime compatibility result is claimed.

## 8. Source references

Aljabr source-of-truth documents and files:

- [Aljabr README](https://github.com/andalus-ai/aljabr/blob/main/README.md)
- [Aljabr contributor guidance](https://github.com/andalus-ai/aljabr/blob/main/AGENTS.md)
- [Computational Capability Inventory](https://github.com/andalus-ai/aljabr/blob/main/docs/architecture/COMPUTATIONAL_CAPABILITY_INVENTORY.md)
- [Computational Framework Scope](https://github.com/andalus-ai/aljabr/blob/main/docs/architecture/COMPUTATIONAL_FRAMEWORK_SCOPE.md)
- [Numerics README](https://github.com/andalus-ai/aljabr/blob/main/plugins/ml/aljabr-numerics/README.md)
- [Numerics Gradle build](https://github.com/andalus-ai/aljabr/blob/main/plugins/ml/aljabr-numerics/build.gradle.kts)
- [Linear Algebra README](https://github.com/andalus-ai/aljabr/blob/main/plugins/ml/aljabr-linear-algebra/README.md)
- [Linear Algebra Gradle build](https://github.com/andalus-ai/aljabr/blob/main/plugins/ml/aljabr-linear-algebra/build.gradle.kts)
- [Tensor Gradle build](https://github.com/andalus-ai/aljabr/blob/main/plugins/ml/aljabr-tensor/build.gradle.kts)
- [NN Gradle build](https://github.com/andalus-ai/aljabr/blob/main/plugins/ml/aljabr-nn/build.gradle.kts)
- [K-means Gradle build](https://github.com/andalus-ai/aljabr/blob/main/engine/clustering/aljabr-clustering-kmeans/build.gradle.kts)
- [Aljabr JDK compatibility policy](https://github.com/andalus-ai/aljabr/blob/main/docs/JDK_COMPATIBILITY.md)
- [Aljabr modular distribution architecture](https://github.com/andalus-ai/aljabr/blob/main/docs/architecture/MODULAR_DISTRIBUTION.md)
