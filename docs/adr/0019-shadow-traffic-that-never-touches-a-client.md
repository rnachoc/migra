# ADR 0019: Shadow traffic that never touches a client

- Status: accepted
- Date: 2026-12-26

## Context

The gate replays a scenario that a program made by using the application (ADR 0012). Clients do things that no program thinks of. An example is trap 17 of the catalogue (`docs/TRAPS.md`): `StringUtils.isAlpha("")` is true in commons-lang 2 and false in commons-lang 3. A form with an empty field sends an empty text, the old version takes the product, and the new one refuses it. All the recorded requests have the same answer in both.

So before a new version takes the place of the old one, it should get the traffic of the clients for some time, without any of them noticing.

## Decision

1. `shadow/` is a proxy in front of the old version. The client always gets the answer of the old version. A copy of the request goes to the new version after that. If the new version is slow, wrong or down, no client sees it.
2. **Each version has its own database**, which starts with the same data. The new version must never write to the one of the old version.
3. **The copies go one at a time, in the order in which the old version answered.** The order of the writes decides what the reads see. A request that overlapped with a write has no known order, so a difference there is counted apart as uncertain.
4. The proxy compares with the classes and the rules of the gate (`verifier/`), so there is one definition of "the same answer".
5. A copy that has no space in the queue (128 MB) or a body of more than 1 MB is missed and counted. **After one missed write, the two databases are not the same any more**, so the comparison stops and says it.
6. Each difference goes to the Kafka topic `migra.shadow.divergences` with the operation as the code declares it, both statuses and the places that changed. **It has no path, user or value**, because it goes to other systems. The request itself, with the answer of the old version, stays in a file on this machine, in the format of a recording. A person can add it to the scenario, and then the gate finds the problem in every later step.
7. When a write has another status, the data are different from there on. Later differences carry `afterWrite`, because they may only be consequences. The first one is the one to repair.
8. `PromotionPolicy` decides in code: `REJECT` with one certain difference, `PROMOTE` with 1000 compared requests, 80% of the operations used, at most 1% of uncertain differences and nothing missed, and `WAIT` in between. **These numbers are a choice, not a measurement.** The decision is a report at a port that the clients do not get. Migra does not move traffic: a person does (ADR 0005).

### New dependencies

9. `kafka-clients` (Apache-2.0) and `slf4j-simple` (MIT), with the versions of Spring Boot. The HTTP server and the client are those of the JDK. `verifier/` is a library now, so the jar that runs is called `verifier-app.jar`.

## How it is tested

`make test-shadow` starts the synthetic application after the recipes of the step commons-lang-3. The tests of the application pass, and the recorded scenario finds no difference. Then four clients work with it through the proxy. The first divergence has to be the product with the empty family code, and the verdict `REJECT`. At the same time the legacy application is compared with itself, and the verdict has to be `PROMOTE`.

The unit tests cover a new version that hangs, one that is down, big bodies, a full queue, overlapping requests and each threshold.

## Limitations

- **The traffic of the demo is not real.** `shadow/demo/traffic.py` plays clients from a seed, and we wrote it knowing the trap. It shows that the proxy finds such a request when a client sends it. It does not show how many problems real traffic would find.
- The characterization tests of the gate find this same trap (ADR 0013), in the class and not over HTTP. The demo leaves them out.
- Two writes at the same time can get their numbers in another order in each version, and then later answers differ without an error. This is a false alarm. The demo has one client that writes.
- The new version gets one request at a time, so its speed and its behavior under load are not measured.
- Whatever the new version sends to a third system (mail, payments), it sends for real. That system needs a double, as in the demo.
- Applications with a session in a cookie do not work: the new version does not know the session of the old one.
- The file with the requests has data of clients, without passwords. It needs the same care as the database.
- The proxy keeps nothing after a restart, and a restart needs a new copy of the data.

## Alternatives considered

- **Mirroring in nginx, Envoy or a service mesh.** They send the copy and drop its answer, so the comparison would need the same work again.
- **Sending each write to the new version before the answer to the client.** The order would be exact, and every client would wait for two versions.
- **Both versions on one database.** The writes would happen twice.
