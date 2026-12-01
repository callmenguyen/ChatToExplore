# Vendored browser libraries

No bundler (ADR 0010): third-party ES modules are copied here unchanged, except the file extension and the trailing
`//# sourceMappingURL` line (the map is not shipped).

| Library | Version | File | Source | License |
|---|---|---|---|---|
| DOMPurify | 3.5.0 | `dompurify/purify.es.js` | `npm pack dompurify@3.5.0` → `dist/purify.es.mjs` | MPL-2.0 OR Apache-2.0 (`dompurify/LICENSE`) |

To update: `npm pack dompurify@<version>`, copy `dist/purify.es.mjs` as `purify.es.js` (Tomcat serves `.js` as JavaScript) without the source-map line, update this table.
