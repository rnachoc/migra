# Plan de Migra

Migra moderniza aplicaciones Java heredadas (Java 8, Java EE/javax, Spring 4 con XML, Hibernate 4/5) hasta Java 25 y Spring Boot 4.2, en PRs pequeños, y demuestra con pruebas que el comportamiento no ha cambiado antes de abrir cada PR. Lema: **"The model proposes, the tests decide."**

Versiones objetivo y hechos verificados: [ADR 0001](docs/adr/0001-verified-facts-and-pinned-versions.md).

## Principios de diseño

1. **El modelo propone, los tests deciden** ([ADR 0002](docs/adr/0002-the-model-proposes-the-tests-decide.md)). El agente solo propone parches. Un gate determinista en Java decide: `OPEN_PR`, `OPEN_PR_FLAGGED`, `RETRY`, `ESCALATE` o `ABORT_STEP`.
2. **Recetas deterministas primero, agente después** ([ADR 0007](docs/adr/0007-recipes-first-agent-second.md)). OpenRewrite hace lo mecánico; el agente arregla lo que queda roto.
3. **La red de seguridad es intocable para el agente.** Tests de caracterización, grabaciones de tráfico y reglas de normalización viven en rutas protegidas. Un parche que las toque se rechaza antes de aplicarse.
4. **Anti-trampas en código.** El gate rechaza parches que añaden `@Disabled`/`@Ignore`, borran o debilitan aserciones (el número de aserciones por test no puede bajar), añaden `catch` que se tragan excepciones, tocan golden o grabaciones, cambian la configuración de tests para saltarse módulos (`skipTests`, `testFailureIgnore`, exclusiones de surefire) o bajan el umbral de mutation score. Cada intento queda como `CHEAT_ATTEMPT_BLOCKED` en la auditoría.
5. **Sandbox sin red** ([ADR 0004](docs/adr/0004-sandbox-has-no-network-except-maven-proxy.md)), salvo el proxy Maven interno con lista permitida.
6. **PRs pequeños y verdes por sí mismos.** El plan de migración es un DAG de pasos; cada paso es un PR revisable en minutos.
7. **Migra nunca hace merge** ([ADR 0005](docs/adr/0005-migra-never-merges.md)).
8. **El oráculo es secreto.** Tests oráculo ocultos, nunca montados en el sandbox, para medir falsos verdes.

Docker y make son los únicos requisitos ([ADR 0003](docs/adr/0003-docker-and-make-are-the-only-prerequisites.md)). Política de dependencias y licencias: [ADR 0006](docs/adr/0006-dependency-and-licence-policy.md).

## Fases

Cada fase empieza en una sesión limpia con su prompt de `prompts/`, en modo plan, y acaba con tests verdes, `PROGRESS.md` actualizado y commits. Sin push.

| Fase | Entrega | Criterio de aceptación | Tiempo orientativo |
|---|---|---|---|
| 0 | Repo, Makefile, CI (GitHub Actions), pre-commit con gitleaks, LICENSE (Apache-2.0), SECURITY.md, ADRs iniciales, PROGRESS.md, compose con Postgres, Kafka, Temporal, Gitea, proxy Maven y OTel/Grafana; esqueletos de `core`, `agent` y `sandbox` | `make up` y `make test` pasan; CI verde; hechos verificados en ADR 0001 | 1 día |
| 1 | Generador de Brisa Pedidos con semilla, catálogo de trampas reproducidas, oráculos ocultos, conjuntos dev/eval; compila y arranca en JDK 8 | `make targets` reproducible; cada trampa tiene test que la reproduce; un test impide que el sandbox monte el oráculo | 3 días |
| 2 | Sandbox: imágenes por JDK, proxy Maven con lista permitida, servidor de herramientas con rutas protegidas y chequeos anti-trampas | Tests de escape fallan como deben; cada patrón de trampa tiene un test que lo bloquea | 2 días |
| 3 | Analizador: inventario, riesgos, CVEs y plan como DAG | Tests golden sobre las variantes y los objetivos open source; el DAG es válido y ordenado | 2 días |
| 4 | Red de seguridad I: grabación de tráfico, normalización declarativa, replay diferencial, detección de inestables | Replay 3 de 3 idéntico sobre la app heredada; trampas de comportamiento HTTP detectadas al comparar | 2,5 días |
| 5 | Red de seguridad II: agente de tests de caracterización filtrados por PIT (con modelo falso) | Solo se quedan tests que pasan 3/3 y suben el mutation score; antes y después medido | 2,5 días |
| 6 | Ejecutor de recetas OpenRewrite por paso del DAG | Ablación A (solo recetas) medida sobre el conjunto dev | 1,5 días |
| 7 | Core Java: workflow Temporal del run, gate declarativo, auditoría encadenada con verificador, outbox a Kafka, API keys | Tests del gate por cada resultado posible; el verificador de auditoría detecta manipulación | 2,5 días |
| 8 | Agente de migración (Claude Agent SDK + modelo falso): arregla compilación y tests por paso, con presupuestos | Run completo keyless sobre una variante dev, de punta a punta | 3 días |
| 9 | Gate completo + PR en Gitea con informe de evidencia | Un run abre PRs verdes y bloquea los que tocan la red de seguridad | 2 días |
| 10 | Consola Angular: runs, DAG, evidencia, diff lado a lado, cola de aprobaciones, trazas | Tests e2e con Playwright; capturas para el README | 3 días |
| 11 | Shadow traffic: proxy, comparador, divergencias en Kafka, umbrales de promoción | Demo con una trampa que solo aparece con tráfico real y se detecta | 2 días |
| 12 | Benchmark completo en el conjunto eval: métricas, ablaciones A/B/C, objetivos open source | `make eval` reproduce los informes; definiciones previas respetadas | 2,5 días |
| 13 | Run con Claude real (suscripción con `claude -p` o API key con límite de gasto fijado antes) | Números publicados con modelo y fecha; coste por KLOC | 1,5 días |
| 14 | Servidor MCP de solo lectura + dashboards de coste y observabilidad | Preguntas de ejemplo respondidas desde Claude Desktop/Code | 1,5 días |
| 15 | Cierre: README final, case study, replay en GitHub Pages, vídeo corto del demo, v1.0.0 | Todo lo del README es reproducible con `make`; sección de limitaciones honesta | 2 días |

**Corte mínimo publicable (v0.5): fases 0 a 9 más una mini-evaluación de las ablaciones A y C.**

## Notas de la verificación del 2026-12-21 que afectan al plan

- **Objetivo final: Java 25 + Spring Boot 4.2.** Las recetas abiertas de OpenRewrite llegan a Boot 4.0 y Hibernate 7.1; el salto 4.0 → 4.2 y 7.1 → 7.4 lo hace el agente, y el informe lo dice (ADR 0001).
- **Recetas congeladas en la última versión de Maven Central** (agosto de 2026). Las versiones nuevas solo están en un repositorio con autenticación. La mayoría de módulos de recetas son MSAL, no Apache-2.0; se usan como dependencia externa sin redistribuirlos (ADR 0006, aceptada por el autor el 2026-12-21).
- **PIT:** 1.17.4 en JDK 8 (última que corre en Java 8) y 1.31.1 en JDK 17+. La red de seguridad se mide siempre con la misma versión.
- **Petclinic:** se usa el tag `v5.3.22` (Java 8, Spring 5.3, XML). Ningún objetivo open source empieza en Spring 4, así que ese salto solo lo cubre Brisa Pedidos.
- **Modo suscripción (`claude -p`):** solo como uso personal de quien lo ejecuta en su máquina. Para cualquier uso por terceros, API key.
- **Trampa 9 (charset):** en contenedores Linux hay que arrancar JDK 8 con `-Dfile.encoding=Cp1252` para simular el servidor Windows.

## Fuera de alcance

Código que no sea Java/Maven (Gradle opcional al final si sobra tiempo), migraciones de frontend (JSP pesado, GWT), bases de datos distintas de PostgreSQL, código real de empresas, merge automático, ejecución en la nube del cliente.
