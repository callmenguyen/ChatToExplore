# 0002. Keep Servlet/JSP on Tomcat 9; move to Java 21

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
The owner keeps Servlet/JSP on purpose (project's "nostalgic" stack). The code targets Java 11; the
machine has JDK 25. Tomcat 9 (`javax.*`) runs on Java 8 and later.

## Options
| Option | Pros | Cons |
|---|---|---|
| **Java 21 LTS** (recommended) | Current LTS; records, pattern matching, virtual threads for the TCP servers; official `tomcat:9.0-jdk21-temurin` image | Small source changes |
| Java 17 LTS | Also LTS, widely used | Older; no virtual threads |
| Stay on Java 11 | No change | Out of free support; weaker interview story |

## Decision
Java 21 for every Java service; Tomcat 9.0 (`javax.servlet`) in Docker; Maven builds.

## Consequences
- Gain: modern language features, one JDK everywhere. Lose: nothing material.
- Revisit when: moving to Tomcat 10+ (`jakarta.*` namespace change).
