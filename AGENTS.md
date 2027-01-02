# AGENTS.md

Kemi's Backup is a Fabric mod for Minecraft that creates, lists, deletes and restores world snapshots. Snapshot data is stored as content-addressed objects with manifests; configuration is managed through a human-editable file and commands.

## Models

- Model first: a feature finds the model it belongs to, and logic with no model behind it is a design bug, not a shortcut.
- One concern per model, one copy of its rule: the model states its contract and enforces it at its border, so no caller re-checks.
- A feature reuses, extends or reshapes a model, never answers the same question with a parallel structure; reshaping is a refactor that lands in the model itself.
- The model follows the phenomenon, not its callers: when a feature will not fit, the model is wrong, so fix it everywhere at once.
- Rules derive design, and design feeds back into the rules: a derived case exposes a missing capability or concept, which reshapes the model and its rules instead of becoming a one-off exception.
- Reduce effective code by removing repeated rules, state and dead paths. Prefer concise, readable collection operations and functional composition where they make the contract clearer; avoid abstraction that hides the model.
- Shared state has one owner. Callers use the owner's contract instead of storing a parallel copy or revalidating its invariant.
- Prefer the governing design principle over preserving an implementation detail or local convention. When a concrete constraint conflicts with a principle, establish the facts and let the user decide the trade-off.

## Project models

- A snapshot's object identity is its content hash. Reads verify content integrity; garbage collection must stop when references cannot be established safely.
- Snapshot selection has one consistent meaning across listing, suggestions, restore, delete and cleanup.
- Snapshot sequence numbers are durable and monotonic within their sequence scope; deleting a snapshot does not make its number reusable.
- State-changing operations that must not overlap should be coordinated by one model. Keep the invariant with its owner rather than distributing checks among callers.
- Compatibility belongs to the build target model: a jar covers the widest version range its internals allow, runtime API differences are bridged in shared code, and a new target requires a real API, mapping or runtime boundary. Compatibility is a claim bounded by evidence: compile support stays distinct from human-tested behavior, and concrete conflicts are brought to the user for a decision.

## Preferences

- Prefer using ASCII rather than special characters.
- Keep build targets minimal: prefer one jar covering more versions over a separate jar per patch release.
- Keep human-tested versions distinct from the compatibility range.
- Any decision to add a dependency belongs to the user. Present its purpose, costs and alternatives, then let the user decide.
- Do not change README content unless the user requests the change.

## Verification

- Use the language service and available static analysis to inspect changed code, resolve diagnostics and confirm references and types. Report exactly what each check establishes and what it does not; passing checks do not establish general correctness or reliability.
- Build and run the application in its intended environment when runtime behavior is relevant. Distinguish static diagnostics, compilation results, and observed runtime behavior; state the tested versions, conditions and limits, and do not generalize beyond the evidence.
- Build affected targets with `./gradlew ":<node>:build"`, and run `./gradlew buildAll` when shared code or build configuration changes. Compiling and processing mixins does not establish runtime mixin application or in-game behavior; runtime verification needs the running game or CI runtime tests.

## Code style

- The user prefers functional programming style: express transformations and flows with clear composition and collection operations when that makes the code simpler to read.
- Prefer a cohesive routine over many small helpers; extract logic when it gives a model or boundary a clear owner.
- A doc comment opens with a one-line summary, then states purpose and contract briefly. Do not describe implementation detail.
- Order declarations from abstract to concrete, so readers move from concepts to implementation details.
- In Java, use records for compact immutable data models when they fit the phenomenon, and avoid duplicate accessors or state that restates an existing model.
- Use Stonecutter conditionals only for compile-time API splits. Bridge runtime API differences with shared code so a single jar stays compatible across its whole range.

## Commits

- Use one short English subject line in `<type>: <description>` form, at most 50 characters, imperative and without trailing punctuation.
- Prefer `wip` commits while a task is in progress. Do not commit unless requested or the active goal calls for it.
- Keep the local branch exactly one commit ahead of its remote. Fold all work into that single commit.
