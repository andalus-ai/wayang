
## Worker pools (Gamelan)
One worker image can run as several pools. Gamelan registers every Wayang executor the worker's CDI container offers, and each executor has a switch, **on unless you
turn it off**: `wayang.worker.<name>.enabled` with name `service` (connector calls), `agent` (AI steps), `bpmn` (events and gateways, timers, message catches), `dmn`, `eip`, `human`
(environment form: `WAYANG_WORKER_AGENT_ENABLED=false`). Examples: a pool for connector calls and integration only (`agent` off) next to a pool with the model access and the larger
memory the agent steps need (everything else off). Every executor type must be on in at least one pool of the same Gamelan deployment, otherwise the nodes that need it wait for a worker
that is not there (the run stays in progress): a Wayang node maps to exactly one executor type, there is no fallback to another pool.
The switch is read when a worker starts (Quarkus `@LookupIfProperty`). Not verified: no live Gamelan run, no worker started with a switch off; CI only compiles this and checks the declarations.


## Studio authoring versus generated application deployments

Wayang deliberately uses a broad Studio distribution and narrow generated application distributions.

- The Studio authoring application may be deployed monolithically with the full supported design-time catalog across modes: Agent Builder, Integration/ESB, BPMN/DMN, Intelligent Business Automation and future specialist realms as they become available. This is a convenience and completeness property of the authoring environment, not a requirement to run all domain engines in the Studio process.
- Publishing resolves only the selected design's transitive runtime dependency closure. Generated artifacts do not contain Studio editors, unused mode packs, the marketplace client or unused connectors.
- **Standalone:** a generated application runs on its own host/package without Studio or Console.
- **Microservices:** the target topology splits explicit application/service boundaries into independently deployable units. The current single SERVICE release target must not be represented as full multi-service decomposition.
- **Microservices with Console:** the separate wayang-console product may manage inventory, rollout, desired/observed state and operations. Console is optional management infrastructure; it is not on the synchronous execution path.

See [Studio Authoring to Generated Applications](architecture/STUDIO-AUTHORING-TO-GENERATED-APPLICATIONS.md) for the lifecycle, compiler and deployment contracts. Current implementation and verification status remains documented in [RELEASE.md](RELEASE.md) and [ARCHITECTURE.md](ARCHITECTURE.md).
