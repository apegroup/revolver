# Documentation update log

## 2026-12-10
* **Update**: Revolver 2.0.0. `RevolverViewModel`'s `state`, `effect` and `emit` are now protected and typed as plain `StateFlow` and `SharedFlow`; every ViewModel overrides them as `public override` with its own types. `RevolverViewModelInterface` is gone. Updated the snippets in the README, [Getting started](getting-started.md), [Core concepts](concepts.md) and [Testing](testing.md), and the [API reference](api-reference.md).
* **Creation**: Added [Migrating to 2.0](migration-2.0.md), the steps to move an app from Revolver 1.x to 2.0.
* **Update**: [iOS integration](ios-integration.md) now covers both the Objective-C framework, observed through the new `FlowObserver`, and Kotlin's Swift export.
* **Update**: Renamed the first parameter of `RevolverErrorHandler.handleError` and of `ErrorHandler` from `exception` to `error`, because a suspend function parameter named `exception` stops Swift export's bridge from compiling. Updated [Error handling](error-handling.md) and the [API reference](api-reference.md).

## 2026-10-14
* **Update**: Registering a second error handler for the same exception type now throws `IllegalStateException`, as event handlers already did. Earlier versions silently replaced the handler. Updated [Core concepts](concepts.md), [Error handling](error-handling.md) and the [API reference](api-reference.md).
* **Update**: Converted `docs/` into an OKF v0.2 bundle. Each concept now has `type`, `title`, `description`, `tags`, `generated` and `sources` frontmatter, and the root [index](index.md) declares `okf_version`.
* **Update**: Checked every page against the library source. Fixed the claims about plain `class` states, duplicate error handlers and overriding the ViewModel scope. Fixed the Compose snippets that emitted events during composition, and documented sequential event processing and dropped effects in [Core concepts](concepts.md).
* **Update**: Removed sections that repeated the README across pages. The README now gives an overview and links here.

## 2026-03-18
* **Creation**: Added the first set of pages: getting started, core concepts, error handling, testing, iOS integration and API reference.
