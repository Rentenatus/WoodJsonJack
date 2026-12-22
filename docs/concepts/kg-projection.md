# Concept: Knowledge-Graph Projection of the wjj Trees (LPG)

**Status:** idea / analysis stage — not implemented. Written up from the KG research round
(2026): LPG vs RDF, JSON-tree → property-graph mapping best practices, graph query standards
(GQL ISO 2024, Cypher), semantic diff tooling (RDF Differ, SemVersion, DynDiff).

## 1. Motivation

Modeling and parsing in wjj means building a graph: every jc tree is already a **labeled property
graph (LPG)** in JSON clothing — nodes carry `_woodObjectId` (identity), `_woodLink` (edges across
files/bundles), member keys and scalar values (properties). What we lack is a *graph view* over it:
querying, traversal, cycle/impact analysis are hand-rolled (`ProjectSearchWorker`, link wiring in
`BundleResolver`). A KG projection gives us a standard query and analysis layer over the trees
without changing the JSON source of truth.

## 2. Content — the projection mapping

| jc/wjj tree element | LPG element |
|---|---|
| object/array node | Node, label = `NodeKind` / `_class` cast (`EditNode`, `SstNode`) |
| `_woodObjectId` | node property `woodId` (+ uniqueness constraint) |
| `_woodLink` | Relationship `[:LINKS_TO {target}]` — resolves across files and bundles |
| object member | Relationship `[:CONTAINS {key}]` to the child node |
| array element | Relationship `[:HAS_ITEM {index}]` |
| scalar value | node property `value` + `valueTag` |
| model description | separate label set (`:JsonType`, `:JsonField`, …) — the "schema nodes" |

Rules:

- **JSON file stays the single source of truth.** The graph is a *re-computable projection*
  (rebuild on open/change, like `EditTree` ↔ `JsonResource`). Never edit the graph and write back —
  that would break the loss-free round trip that is our core USP.
- **In-memory first.** The projection lives in memory (jc) behind a small query API; a persistent
  store (Neo4j/Kuzu/JanusGraph) is optional later for very large projects. No new runtime dependency
  in phase 1 — whitebox/offline preserved.
- **Query language:** GQL (ISO 2024) / Cypher-style API over the in-memory graph. Use cases:
  impact analysis ("which types reference Tarif?"), cycle detection (import cycles, link cycles),
  reachability, dangling-link detection (today: `woodlink.dangling` markers), semantic diff
  input (see below).

## 3. What already exists / what is new

- Exists: `DifferableNode` (kind, objektId, linkTarget, memberKey, value, children) is *exactly*
  the LPG mapping interface; `_woodLink` resolution across bundles (`BundleResolver`,
  `bundleName::id`); markers for dangling links (`ValidationMarkerBridge`); lite trees
  (`javaparser.lite`) are a second graph source (Java sources) with their own adapter
  (`LiteDiffNode`).
- New: the projection builder (tree → graph), the query API (GQL-ish), impact/cycle queries,
  semantic-diff-on-graph (compare two projections meaningfully, cf. RDF Differ/SemVersion ideas),
  optional persistent store and RDF export of the descriptor as ontology (IRIs instead of local
  `file::id` — needs a namespace scheme).

## 4. Interface to the Harness KG Memory (shared graph kernel)

The projection and the harness memory (`jsonCasted_harnes` `docs/concepts/harness-kg-memory.md`) are
two views over **one graph kernel in jc** — never two separate graph implementations:

```
jc GraphKernel (in-memory LPG + query API)
 ├── ProjectionView — read-only, rebuilt from the JSON trees (this concept)
 └── MemoryView     — persistent, quest-fed (harness KG memory)
        ▲
        └── write path: validator-verified facts only (harness)
```

Three contact points:

1. **Shared identity:** `woodId` + Merkle content hash are the node keys in both views. The
   projection provides the *live* nodes; the memory stores *past decisions* about them
   (`:Artifact {path, woodId, contentHash}` references projection nodes). Query: "all past
   decisions for this woodId/contentHash".
2. **Query direction is read-only on both sides:** memory → projection ("all `:Decision` nodes
   SIMILAR_TO this conflict member key" — the projection supplies the signature keys/structure);
   projection → memory ("which rules were already verified on nodes of this type?"). The memory
   never writes into the projection; the projection never writes into the memory.
3. **Promotion path:** quest end → validator (Lane A/C or Lane D/SHACL) confirms the result → only
   then a `:Rule`/`:Decision` enters the memory. The projection supplies the context (which nodes
   were affected), the memory the experience; the next quest reads both.

Concrete first use: the phase-2 merge agent (wjj `generator-as-model.md` §6.4) — an OPEN conflict
from `GenRunReport` (member key + base/ours/theirs hashes) queries the memory view for similar past
decisions and shows them in the wjj diff view before anything is written.

Identity drift guard: if wood ids change (rename/move), memory links resolve via content hash —
exactly the MOVE detection of our tree diff. The full drift/consistency rules (hash-anchored entries,
bitemporal provenance, retract-not-overwrite, policy-vs-fact separation, reconciliation loop) live in
the harness concept §5 (`jsonCasted_harnes` `docs/concepts/harness-kg-memory.md`).

## 5. Risks / non-goals

- **Dual truth:** graph must never become editable state; JSON is authoritative. Enforce by
  construction (projection is read-only, rebuilt from JSON).
- **Sync cost** on large trees — incremental projection on edit commands (the `EditCommand`/undo
  stack is the natural change feed).
- **Not RDF in phase 1:** RDF/OWL only if interoperability or reasoning is really needed (see
  `shacl-validation-layer.md` in jc); LPG is the pragmatic 80%.
- Non-goal: replacing the wjj tree UI by a graph visualization (out of scope; graph view is for
  analysis, the tree stays the editor).

## 6. Cross-references

- jc `docs/concepts/tree-diff.md`, `sstnode.md` (node view), `wood-id-notation.md` (identity/links)
- jc `docs/concepts/validation.md` (marker lane the queries feed)
- wjj `docs/concepts/project-imports.md`, `search-scopes.md`, `validation-markers.md`
- jc `docs/concepts/lite-parse-model.md` §9 (lite trees as second graph source)
- jc `docs/concepts/shacl-validation-layer.md` (RDF/SHACL sibling layer)
- harnes `docs/concepts/harness-kg-memory.md` — the memory view over the same graph kernel (§4)

## 7. Open questions

- GQL vs. a small Cypher-subset API for the in-memory graph?
- Incremental projection via edit commands vs. rebuild-on-demand?
- IRI/namespace scheme for wood ids if we ever export RDF?

## 8. References (research, 2025–2026)

LPG vs RDF / graph data models:
- "RDF vs LPG in 2026, Choosing a Knowledge Graph Model" — https://www.getgalaxy.io/articles/rdf-vs-lpg-knowledge-graphs
- Ontotext, "Choosing a Graph Data Model to Best Serve Your Use Case" — https://www.ontotext.com/blog/choosing-a-graph-data-model-to-best-serve-your-use-case/
- "LPG, PG and RDF: Structural Models, Semantics, and Applied Reality" — https://sergeyvasiliev.substack.com/p/lpg-pg-and-rdf-structural-models
- Neo4j, "The Labeled Property Graph Model" — https://www.cosmiclearn.com/neo4j/labeled-property-graph-model.php

JSON/tree → property graph mapping, KG construction from MDE, digital twins:
- Neo4j engineers blog (JSON → LPG deep dive) — https://joudwawad.medium.com/neo4j-graph-database-a-deep-dive-for-engineers-who-already-know-databases-5ddc82a28f20
- "Knowledge Graph Construction Techniques" — https://www.emergentmind.com/topics/knowledge-graph-construction
- "Model-driven engineering for digital twins: a systematic mapping study" (SoSyM 2025) — https://link.springer.com/article/10.1007/s10270-025-01264-7
- "A Knowledge Graph Enhanced Digital Twin Framework for Discrete Industrial Production Systems" — https://link.springer.com/chapter/10.1007/978-981-95-4717-3_4
- KGCompass: "Enhancing Repository-Level Software Repair via Repository-Aware Knowledge Graphs" — https://arxiv.org/abs/2503.21710

Semantic diff / versioning of models (input for the graph diff view):
- RDF Differ (SEMANTiCS 2025 demo paper) — https://meaningfy.ws/wp-content/uploads/2025/08/rdf-differ_semantics25_demo_paper.pdf (code: https://github.com/meaningfy-ws/rdf-differ-ws)
- "The Fundamentals of Semantic Versioned Querying" — https://rdfostrich.github.io/article-versioned-reasoning/
- DynDiff: comparing versions of large ontologies — https://ceur-ws.org/Vol-3573/paper6.pdf
