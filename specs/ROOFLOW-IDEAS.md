# Ideas from RooFlow (Apache-2.0, ideas only, no code copied)
Change only src/mcp.js, src/pipeline.js, src/playbook.js and scripts/memory.mjs. Keep all existing behaviour. ES modules, node 22, zod schemas like the existing tools.

1. **Memory bank** (small always-current files in `mem/bank/`, created empty on first use): `active.md` (what we are working on now), `decisions.md` (rules and choices, user's wording), `progress.md` (done / pending).
   - MCP tool `bank_read` {file?: 'active'|'decisions'|'progress'} -> no file = all three joined with headings.
   - MCP tool `bank_update` {file, text, mode: 'append'|'replace'} -> append adds a dated line block; replace overwrites. Max 20000 chars per file (trim oldest lines of decisions/progress when over; never trim active on replace).
   - A new chat reads bank_read first, then memory_read/memory_search only when needed. "save today" / "UMB" from the user means: the manager calls bank_update for all three.
2. **Ask mode**: submit_task accepts mode 'ask' (besides fast/full). Ask = one write stage only, no review, and the answer is never staged (no `// file:` handling); task becomes ready with the text. For questions, research and summaries.
3. **Compact playbook**: on every deploy, scripts/memory.mjs copies data/playbook.md to mem/playbook-current.md (so workers can read it). New MCP tool `playbook_from_file` {path} sets the playbook from a project file (path inside mem/ only), using the same save function as set_playbook.
