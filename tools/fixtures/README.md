# Test fixtures

`table-core-8.21.3.umd.js` is the unmodified `@tanstack/table-core@8.21.3` UMD build served by
`https://cdn.jsdelivr.net/npm/@tanstack/table-core@8.21.3/build/umd/index.production.js`.
It is loaded only by the node tests (`tools/real-table-core.mjs`) so table modules are exercised against the real
library (for example its default `columnDef.cell`, which requires a cell context). It is not a runtime dependency and is
not shipped; templates still load the CDN build with SRI. `tools/table-core-fixture.test.mjs` verifies the file still
matches the SRI hash used in the templates.
